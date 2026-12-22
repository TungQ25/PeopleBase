package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PersonnelChangeQuery {
    private final NamedParameterJdbcTemplate db;
    private final AuthorizationService authorization;

    // Authorization is part of the relation used for both the aggregate and the page.
    static final String PEOPLE = """
            select e.id employee_id, e.employee_code, concat_ws(' ',e.first_name,e.last_name) full_name,
                   e.status employee_status, e.actual_join_date, c.id current_id, c.department_id, c.team_id,
                   c.management_level, c.position_id, c.effective_from, c.effective_to
            from employees e left join employee_assignments c
              on c.employee_id=e.id and c.effective_period @> :today
            where
            """;
    private static final String CHANGES = """
            select w.id,w.request_code,w.status,w.version,w.requester_id,w.created_at,w.updated_at,w.reason,
                   w.effective_date,w.current_step_no,p.proposed_effective_date,p.from_assignment_id,
                   u.employee_id,u.employee_code,u.full_name,u.current_id,app.applied_at,
                   (w.evidence_asset_id is null and u.employee_status='ACTIVE' and u.actual_join_date<=:today
                     and u.management_level<>'CEO') editable,
                   coalesce(m.new_department_id,p.old_department_id) dest_department,
                   coalesce(m.new_team_id,p.old_team_id) dest_team,
                   coalesce(l.new_management_level,p.old_management_level) dest_level,
                   case when m.id is not null and l.id is not null then 'COMBINED'
                        else coalesce(m.action_type,l.action_type,'MANAGER_ASSIGNMENT') end kind,
                   exists(select 1 from workflow_issues i where i.request_id=w.id and i.state='OPEN' and i.blocking) blocked
            from visible u join personnel_change_requests p on p.target_employee_id=u.employee_id
            join workflow_requests w on w.id=p.request_id and w.target_employee_id=p.target_employee_id
              and w.request_type='PERSONNEL_CHANGE'
            left join personnel_change_actions m on m.request_id=w.id and m.action_type in ('TEAM_TRANSFER','DEPARTMENT_TRANSFER')
            left join personnel_change_actions l on l.request_id=w.id and l.action_type in ('PROMOTION','DEMOTION')
            left join workflow_applications app on app.request_id=w.id
            """;
    static final String ASSIGNMENTS = """
            select a.id,a.department_id,d.name department,a.team_id,t.name team,o.name position_name,
                   a.management_level,a.effective_from,a.effective_to
            from employee_assignments a left join departments d on d.id=a.department_id
            left join teams t on t.id=a.team_id join positions o on o.id=a.position_id
            """;

    private static final Set<String> KINDS = Set.of("TEAM_TRANSFER","DEPARTMENT_TRANSFER","PROMOTION",
            "DEMOTION","COMBINED","MANAGER_ASSIGNMENT");

    public Directory directory(String username, Filter filter) {
        Access actor = reader(authorization.access(username));
        String search = searchText(filter.search());
        if (filter.page() < 0 || filter.size() < 1 || filter.size() > 100
                || filter.kind() != null && !KINDS.contains(filter.kind())
                || filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var args = parameters(actor).addValue("search", search).addValue("size", filter.size())
                .addValue("offset", (long) filter.page() * filter.size());
        String sql = changes(actor) + """
                select * from changes where
                  (strpos(lower(employee_code),lower(:search))>0 or strpos(lower(full_name),lower(:search))>0
                    or strpos(lower(request_code),lower(:search))>0)
                """;
        if (filter.kind() != null) {
            args.addValue("kind", filter.kind());
            sql += " and kind=:kind";
        }
        if (filter.status() != null) {
            args.addValue("status", filter.status().name());
            sql += " and status=:status";
        }
        if (filter.from() != null) {
            args.addValue("dateFrom", filter.from());
            sql += " and coalesce(effective_date,proposed_effective_date)>=:dateFrom";
        }
        if (filter.to() != null) {
            args.addValue("dateTo", filter.to());
            sql += " and coalesce(effective_date,proposed_effective_date)<=:dateTo";
        }
        Summary summary = db.queryForObject("""
                select count(*),count(*) filter(where status='PENDING'),count(*) filter(where status='APPROVED'),
                       count(*) filter(where status='APPLIED'),count(*) filter(where status='DRAFT')
                from (
                """ + sql + ") filtered", args,
                (r,n) -> new Summary(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5)));
        var items = db.query(sql + " order by created_at desc,id desc limit :size offset :offset", args, (r,n) -> entry(r));
        return new Directory(items, summary, filter.page(), filter.size(), actor.date(), has(actor, CREATE));
    }

    static String searchText(String value) {
        if (value != null && value.length() > 150) throw new BusinessRuleException("Từ khóa quá dài.");
        return value == null ? "" : value.strip();
    }

    private static String changes(Access actor) {
        return "with visible as (" + PEOPLE + visible(actor) + "), changes as (" + CHANGES + ") ";
    }

    private record Header(Entry entry, long version, long requester, Instant created, Instant updated, String reason,
                          long source, Long current, long department, long team, ManagementLevel level, boolean editable) {}

    public Detail detail(String username, long id) {
        return detail(reader(authorization.access(username)), id);
    }

    Receipt receipt(Entry entry) {
        return db.query("""
                    select x.application_key,x.business_date,x.applied_at,x.actor_id,a.id,a.reason
                    from workflow_applications x join employee_assignments a
                      on a.source_request_id=x.request_id and a.employee_id=x.target_employee_id
                    where x.request_type='PERSONNEL_CHANGE' and x.request_id=:id and x.target_employee_id=:employee
                    """,new MapSqlParameterSource("id",entry.id()).addValue("employee",entry.employee().employeeId()),
                    (r,n) -> new Receipt(r.getString(1),r.getObject(2,LocalDate.class),instant(r,"applied_at"),
                            r.getLong(4),r.getLong(5),r.getString(6))).stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
    }

    // V4 pins the actor, request, permission, outcome and timestamp through deferred foreign keys.
    // Compare the immutable events, decisions and audit, never the approver's present-day grants.
    boolean approvalEvidenceComplete(Detail detail) {
        if (detail.steps().isEmpty() || detail.steps().size()>2
                || !detail.entry().proposedEffectiveDate().equals(detail.entry().effectiveDate())) return false;
        return Boolean.TRUE.equals(db.queryForObject("""
                with root as (
                    select w.*, w.routing_snapshot route, w.routing_snapshot->>'kind' kind,
                           w.routing_snapshot->>'kind'='MAJOR' two_steps
                    from workflow_requests w join personnel_change_requests p on p.request_id=w.id
                    where w.id=:id and w.request_type='PERSONNEL_CHANGE' and w.status in ('APPROVED','APPLIED')
                      and w.routing_snapshot->'source'=to_jsonb(p.from_assignment_id)
                      and w.routing_snapshot->'proposedDate'=to_jsonb(w.effective_date)
                      and w.routing_snapshot#>'{submittedBy,account}'=to_jsonb(w.requester_id)
                      and w.routing_snapshot#>>'{submittedBy,permission}'='personnel_change.submit'
                      and (w.routing_snapshot->>'kind'=:kind and w.routing_snapshot->>'reason'='STANDARD'
                           or w.routing_snapshot->>'kind'=concat('ESCALATED_',cast(:kind as text))
                           and w.routing_snapshot->>'reason'='HR_HEAD_REQUESTER_OR_TARGET'
                           and w.routing_snapshot->>'replacedStep'=concat(cast(:kind as text),'_HR')
                           and w.routing_snapshot#>'{submittedBy,head}' in
                               (to_jsonb(w.target_employee_id),(select to_jsonb(u.employee_id) from user_accounts u where u.id=w.requester_id)))
                ), evidence as (
                    select w.*, t.step_no, t.step_code, t.id task, t.version task_version,
                           d.actor_id, d.business_date, d.idempotency_key, d.decided_at decision_time,
                           d.authorization_snapshot snap, p.code permission, d.authority_source, d.authority_scope,
                           d.role_grant_id, d.role_id, d.level_assignment_id, d.management_level, d.protected_permission_id,
                           lag(d.authorization_snapshot) over (order by t.step_no) previous_snapshot,
                           lag(d.decided_at) over (order by t.step_no) previous_time
                    from root w join approval_tasks t on t.request_id=w.id
                    join approval_decisions d on d.task_id=t.id and d.request_id=w.id
                    join permissions p on p.id=d.permission_id
                    where t.status='APPROVED' and d.decision='APPROVE'
                )
                select count(*)=:steps and count(distinct actor_id)=:steps and bool_and((
                    :steps=case when two_steps then 2 else 1 end and step_no between 1 and :steps
                    and snap->'route'=route and snap->>'step'=step_code
                    and case when jsonb_typeof(route->'draftVersion')='number' then
                        snap->'version'=to_jsonb((route->>'draftVersion')::numeric+step_no)
                        and (route->>'draftVersion')::numeric+step_no<version else false end
                    and snap->'taskVersion'=to_jsonb(task_version-1)
                    and snap#>'{authority,account}'=to_jsonb(actor_id)
                    and snap#>'{authority,day}'=to_jsonb(business_date)
                    and snap#>>'{authority,permission}'=permission
                    and snap#>>'{authority,lifecycleRead,permission}'='lifecycle.view'
                    and snap#>>'{authority,employeeRead,permission}'='employee.view'
                    and (protected_permission_id is null or
                         (snap#>>'{authority,protectedRead,permission}'='employee.view_protected' and
                          snap#>>'{authority,protectedWrite,permission}'='employee.update_protected'))
                    and snap#>'{authority,authority}'=jsonb_build_object(
                        'scope',authority_scope,'source',authority_source,'grantId',role_grant_id,'roleId',role_id,
                        'assignmentId',level_assignment_id,'level',management_level)
                    and (snap#>>'{authority,protectedPermissionId}') is not distinct from protected_permission_id::text
                    and idempotency_key=concat('PC:',id,':',task,':',snap->>'version')
                    and decision_time>=coalesce(previous_time,submitted_at)
                    and (step_no<>:steps or decision_time=decided_at)
                    and case when step_no=1 then route->'first' @> jsonb_build_array(actor_id)
                             else route->'ceo'=to_jsonb(actor_id) end
                    and case when kind='MINOR' then step_code='MINOR_HR' and permission=:minor
                             when kind like 'ESCALATED_%' then step_code='CEO_ESCALATION' and permission=:ceo
                             when step_no=1 then step_code='MAJOR_HR' and permission=:hr
                             else step_code='MAJOR_CEO' and permission=:ceo end
                    and exists(select from approval_routing_events r where r.request_id=e.id and r.task_id=e.task
                        and r.authorization_snapshot=coalesce(e.previous_snapshot,e.route))
                    and exists(select from audit_logs l where l.entity_type='PersonnelChange' and l.entity_id=e.id
                        and l.actor_id=e.actor_id and l.after_data#>>'{values,route}'=e.kind
                        and case when jsonb_typeof(e.snap->'version')='number' then
                            l.after_data#>>'{values,version}'=((e.snap->>'version')::numeric+1)::text else false end
                        and l.after_data#>>'{values,step}'=e.step_no::text
                        and l.action=case when e.step_no=:steps then 'PERSONNEL_CHANGE_APPROVED'
                                          else 'PERSONNEL_CHANGE_STEP_APPROVED' end)
                ) is true) from evidence e
                """,new MapSqlParameterSource("id",detail.entry().id()).addValue("steps",detail.steps().size())
                .addValue("kind",PersonnelChangeRouting.major(detail)?"MAJOR":"MINOR")
                .addValue("minor",PersonnelChangeRouting.MINOR).addValue("hr",PersonnelChangeRouting.HR)
                .addValue("ceo",PersonnelChangeRouting.CEO_STEP),Boolean.class));
    }

    boolean canRead(Access actor, long employee) {
        return has(actor, VIEW) && has(actor, PROFILE) && Boolean.TRUE.equals(db.queryForObject(
                "select exists(" + PEOPLE + visible(actor) + " and e.id=:employee)",
                parameters(actor).addValue("employee",employee),Boolean.class));
    }

    Detail detail(Access actor, long id) {
        var params = parameters(actor).addValue("id", id);
        Header h = db.query(changes(actor) + "select * from changes where id=:id", params,
                (r,n) -> new Header(entry(r),r.getLong("version"),r.getLong("requester_id"),instant(r,"created_at"),
                        instant(r,"updated_at"),r.getString("reason"),r.getLong("from_assignment_id"),
                        r.getObject("current_id", Long.class),r.getLong("dest_department"),r.getLong("dest_team"),
                        ManagementLevel.valueOf(r.getString("dest_level")),r.getBoolean("editable")))
                .stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
        var source = assignment(h.source());
        var current = h.current() == null ? null : assignment(h.current());
        var proposed = db.queryForObject("""
                select d.name,t.name from departments d join teams t on d.id=t.department_id
                where d.id=:department and t.id=:team
                """, params.addValue("department",h.department()).addValue("team",h.team()),
                (r,n) -> new Proposal(h.department(),r.getString(1),h.team(),r.getString(2),source.position(),h.level()));
        var actions = db.query("""
                select action_type,new_department_id,new_team_id,new_management_level
                from personnel_change_actions where request_id=:id order by sequence_no
                """, params, (r,n) -> new Action(PersonnelChangeActionType.valueOf(r.getString(1)),
                r.getObject(2,Long.class),r.getObject(3,Long.class),
                r.getString(4) == null ? null : ManagementLevel.valueOf(r.getString(4))));
        var steps = db.query("""
                select t.step_no,t.step_code,t.status,d.decision,d.actor_id,d.decided_at,d.reason
                from approval_tasks t left join approval_decisions d on d.task_id=t.id and d.request_id=t.request_id
                where t.request_id=:id order by t.step_no,t.id
                """,params,(r,n) -> new Step(r.getInt(1),r.getString(2),r.getString(3),r.getString(4),
                r.getObject(5,Long.class),instant(r,"decided_at"),r.getString(7)));
        var issues = db.query("""
                select code,state,blocking,created_at,resolved_at from workflow_issues
                where request_id=:id order by created_at,id
                """,params,(r,n) -> new Issue(r.getString(1),r.getString(2),r.getBoolean(3),
                instant(r,"created_at"),instant(r,"resolved_at")));
        boolean edit = h.editable() && h.entry().status() == WorkflowRequestStatus.DRAFT && h.requester() == actor.accountId()
                && current != null && current.id() == source.id()
                && actions.stream().noneMatch(a -> a.type() == PersonnelChangeActionType.MANAGER_ASSIGNMENT)
                && coversMove(actor, UPDATE, current, h.department(), h.team())
                && (!authorization.protectedEmployees(actor.date()).contains(h.entry().employee().employeeId())
                    || covers(actor, WRITE_PROTECTED, current.departmentId(), current.teamId()));
        return new Detail(h.entry(),h.version(),h.requester(),h.created(),h.updated(),h.reason(),source,current,
                proposed,actions,steps,issues,edit);
    }

    private Assignment assignment(long id) {
        return db.queryForObject(ASSIGNMENTS + " where a.id=:id", java.util.Map.of("id", id),
                (r,n) -> assignment(r));
    }

    public History history(String username, long employeeId) {
        Access actor = reader(authorization.access(username));
        var params = parameters(actor).addValue("id", employeeId);
        Person employee = db.query(PEOPLE + visible(actor) + " and e.id=:id", params, (r,n) -> person(r))
                .stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
        var history = db.query(ASSIGNMENTS + " where a.employee_id=:id and " + scope(actor, VIEW, "a")
                + " and " + scope(actor, PROFILE, "a") + " and " + historyGuard(actor)
                + " order by a.effective_from desc,a.id desc", params, (r,n) -> assignment(r));
        var managers = db.query("""
                select d.name,t.name,m.effective_from,m.effective_to
                from manager_assignments m
                left join teams t on t.id=m.team_id
                join departments d on d.id=coalesce(m.department_id,t.department_id)
                where m.manager_id=:id and
                """ + unitScope(actor, VIEW, "d.id","t.id") + " and " + unitScope(actor, PROFILE,"d.id","t.id")
                + " and (not d.is_hr_department or m.team_id is not null or "
                + unitScope(actor, PROTECTED,"d.id","t.id") + ") order by m.effective_from desc,m.id desc",
                params, (r,n) -> new Appointment(r.getString(1),r.getString(2),
                        r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class)));
        return new History(employee, actor.date(), history, managers);
    }

    private static String historyGuard(Access actor) {
        return "(" + scope(actor, PROTECTED, "a") + """
                 or (a.management_level <> 'CEO' and not exists(
                     select 1 from manager_assignments m join departments d on d.id=m.department_id
                     where m.manager_id=a.employee_id and d.is_hr_department and m.effective_period && a.effective_period)))
                """;
    }

    static Person person(ResultSet r) throws SQLException {
        return new Person(r.getLong("employee_id"),r.getString("employee_code"),r.getString("full_name"));
    }

    static Assignment assignment(ResultSet r) throws SQLException {
        return new Assignment(r.getLong("id"),r.getObject("department_id",Long.class),r.getString("department"),
                r.getObject("team_id",Long.class),r.getString("team"),r.getString("position_name"),
                ManagementLevel.valueOf(r.getString("management_level")),
                r.getObject("effective_from",LocalDate.class),r.getObject("effective_to",LocalDate.class));
    }

    private static Instant instant(ResultSet r, String key) throws SQLException {
        var value = r.getObject(key, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Entry entry(ResultSet r) throws SQLException {
        return new Entry(r.getLong("id"),r.getString("request_code"),person(r),r.getString("kind"),
                WorkflowRequestStatus.valueOf(r.getString("status")),r.getObject("proposed_effective_date",LocalDate.class),
                r.getObject("effective_date",LocalDate.class),r.getObject("current_step_no",Integer.class),
                instant(r,"applied_at"),r.getBoolean("blocked"));
    }

    static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy dữ liệu trong phạm vi được xem.");
    }
}
