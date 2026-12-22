package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.organization.service.LeadershipGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;
import static com.peoplebase.api.employee.service.PersonnelChangePlan.invalid;
import static com.peoplebase.api.employee.service.PersonnelChangeQuery.*;

@Service
@RequiredArgsConstructor
public class PersonnelChangeDrafts {
    private final NamedParameterJdbcTemplate db;
    private final AuthorizationService authorization;
    private final UserAccountRepository accounts;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final PersonnelChangeQuery query;
    private final LeadershipGuard audit;

    private static final String ELIGIBLE = """
             and e.status='ACTIVE' and e.actual_join_date<=:today and c.management_level<>'CEO'
             and c.department_id is not null and c.team_id is not null
            """;

    private static Access writer(Access actor, String permission) {
        if (!has(reader(actor),permission)) throw AuthorizationService.denied();
        return actor;
    }

    private static String targets(Access actor, String permission) {
        return PEOPLE + visible(actor) + " and " + scope(actor,permission,"c") + " and "
                + guarded(actor,WRITE_PROTECTED) + ELIGIBLE;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Options options(String username, Long requestId, String search, int page) {
        String permission = requestId == null ? CREATE : UPDATE;
        Access actor = writer(authorization.access(username),permission);
        if (page < 0) throw new BusinessRuleException("Trang không hợp lệ.");
        var params = parameters(actor).addValue("search",searchText(search)).addValue("offset", (long) page * 30);
        String people = targets(actor,permission);
        if (requestId != null) {
            Detail detail = query.detail(actor,requestId);
            if (!detail.canEdit()) throw AuthorizationService.denied();
            people += " and e.id=:employee";
            params.addValue("employee",detail.entry().employee().employeeId());
        }
        var rows = db.query("with people as (" + people + "), units as (" + ASSIGNMENTS + """
                ) select p.employee_id,p.employee_code,p.full_name,u.* from people p join units u on u.id=p.current_id
                where strpos(lower(p.employee_code),lower(:search))>0 or strpos(lower(p.full_name),lower(:search))>0
                order by p.employee_code,p.employee_id limit 31 offset :offset
                """, params,(r,n) -> new Candidate(person(r),assignment(r)));
        var destinations = db.query("""
                select d.id,d.name,t.id,t.name from teams t join departments d on d.id=t.department_id
                where t.active and d.active and
                """ + unitScope(actor,permission,"d.id","t.id") + " order by d.name,t.name,t.id",params,
                (r,n) -> new Unit(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4)));
        return new Options(actor.date(),rows.stream().limit(30).toList(),destinations,rows.size()>30);
    }

    @Transactional
    public Detail save(String username, Long id, Draft input) {
        String permission = id == null ? CREATE : UPDATE;
        Access initial = writer(authorization.access(username),permission);
        if ((id == null) != (input.version() == null))
            throw invalid("version", "Chỉ gửi phiên bản hiện tại khi sửa bản nháp.");
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        var date = calendar.lockBusinessDate(clock).date();
        Access actor = writer(authorization.access(username),permission);
        if (!actor.accountId().equals(initial.accountId()) || !actor.date().equals(date)) throw stale();
        var params = parameters(actor).addValue("employee",input.employeeId()).addValue("actor",actor.accountId())
                .addValue("id",id).addValue("reason",input.reason().strip()).addValue("proposed",input.proposedEffectiveDate());
        Detail before = null;
        if (id != null) {
            before = query.detail(actor,id);
            if (before.requesterId() != actor.accountId()) throw AuthorizationService.denied();
            if (before.entry().employee().employeeId() != input.employeeId() || before.source().id() != input.fromAssignmentId()
                    || !before.canEdit() || before.version() != input.version()) throw stale();
        }
        var source = db.query("with eligible as (" + targets(actor,permission)
                + " and e.id=:employee for update of e) " + ASSIGNMENTS
                + " join eligible q on q.current_id=a.id for share of a", params,
                (r,n) -> assignment(r)).stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
        if (source.id() != input.fromAssignmentId()) throw stale();
        LocalDate proposed = input.proposedEffectiveDate();
        if (proposed.isBefore(date) || proposed.getYear() > 9999 || source.to() != null && !proposed.isBefore(source.to()))
            throw invalid("proposedEffectiveDate", "Chọn ngày từ hôm nay, trong thời hạn phân công nguồn.");
        var plan = PersonnelChangePlan.validate(input,source);
        if (!coversMove(actor,permission,source,plan.department(),plan.team())) throw AuthorizationService.denied();
        var unit = db.query("""
                select t.id from teams t join departments d on t.department_id=d.id
                where t.id=:team and d.id=:department and t.active and d.active for share of t,d
                """,params.addValue("team",plan.team()).addValue("department",plan.department()), (r,n) -> r.getLong(1));
        if (unit.isEmpty()) throw invalid("teamId", "Phòng ban và nhóm phải đang hoạt động và khớp nhau.");
        if (id == null) {
            id = db.queryForObject("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                    values(:code,'PERSONNEL_CHANGE',:actor,:employee,:reason,:actor) returning id
                    """,params.addValue("code","PC-" + UUID.randomUUID().toString().toUpperCase(java.util.Locale.ROOT)),Long.class);
            params.addValue("id",id);
        } else {
            int changed = db.update("""
                    update workflow_requests set reason=:reason,updated_at=clock_timestamp(),updated_by_id=:actor,version=version+1
                    where id=:id and request_type='PERSONNEL_CHANGE' and requester_id=:actor and target_employee_id=:employee
                      and status='DRAFT' and version=:version and evidence_asset_id is null
                    """,params.addValue("version",input.version()));
            if (changed != 1) throw stale();
            db.update("delete from personnel_change_actions where request_id=:id",params);
        }

        // Both reciprocal V5 keys are deferred. Insert the ordered actions and bind the first one in this transaction.
        int sequence = 0;
        for (Action action : plan.actions()) {
            Long actionId = db.queryForObject("""
                    insert into personnel_change_actions(request_id,target_employee_id,sequence_no,action_type,
                                                         new_department_id,new_team_id,new_management_level)
                    values(:id,:employee,:seq,:type,:newDept,:newTeam,:level) returning id
                    """,params.addValue("seq",++sequence).addValue("type",action.type().name())
                    .addValue("newDept",action.departmentId()).addValue("newTeam",action.teamId())
                    .addValue("level",action.level() == null ? null : action.level().name()),Long.class);
            if (sequence == 1) params.addValue("primary",actionId);
        }
        params.addValue("source",source.id());
        int bound = before == null ? db.update("""
                insert into personnel_change_requests(request_id,target_employee_id,from_assignment_id,old_department_id,
                    old_team_id,old_position_id,old_management_level,proposed_effective_date,primary_action_id)
                select :id,:employee,id,department_id,team_id,position_id,management_level,:proposed,:primary
                from employee_assignments where id=:source and employee_id=:employee
                """,params) : db.update("""
                update personnel_change_requests set proposed_effective_date=:proposed,primary_action_id=:primary
                where request_id=:id and target_employee_id=:employee and from_assignment_id=:source
                """,params);
        if (bound != 1) throw stale();
        // V5 increments the root version on every payload write; never predict version + 1.
        Detail result = query.detail(actor,id);
        audit.audit(actor,before == null ? "PERSONNEL_CHANGE_DRAFT_CREATED" : "PERSONNEL_CHANGE_DRAFT_UPDATED",
                "PersonnelChange",id,before == null ? Map.of() : snapshot(before),snapshot(result),input.reason());
        return result;
    }

    private static Map<String,String> snapshot(Detail value) {
        return Map.of("version",Long.toString(value.version()), "employeeId",Long.toString(value.entry().employee().employeeId()),
                "source",Long.toString(value.source().id()), "proposedEffectiveDate",value.entry().proposedEffectiveDate().toString(),
                "actions",value.actions().toString());
    }

    private static ConflictException stale() {
        return new ConflictException("Bản nháp hoặc phân công đã thay đổi. Vui lòng tải lại.");
    }
}
