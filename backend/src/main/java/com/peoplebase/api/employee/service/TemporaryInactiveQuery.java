package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.dto.PersonnelChange.Issue;
import com.peoplebase.api.employee.dto.PersonnelChange.Step;
import com.peoplebase.api.employee.dto.TemporaryInactive.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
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
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class TemporaryInactiveQuery {
    private final NamedParameterJdbcTemplate db;
    private final AuthorizationService auth;

    // A start receipt and a V5 period are required. APPROVED alone never means an absence.
    private static final String REQUESTS = """
            select w.id,w.request_code,w.status,w.version,w.requester_id,w.created_at,w.submitted_at,
                   w.cancelled_at,w.cancellation_reason,w.reason,t.step_code,
                   p.start_date,p.end_date,p.actual_end_date,case when exists(select from employee_status_periods a
                     where a.return_source_id=w.id) then p.return_date end return_date,p.ended_at,p.ended_by_id,p.end_reason,
                   x.applied_at,x.actor_id applied_by,u.employee_id,u.employee_code,u.full_name,u.employee_status,
                   d.name department,g.name team,
                   exists(select from workflow_issues i where i.request_id=w.id and i.state='OPEN' and i.blocking) blocked,
                   case when w.status='COMPLETED' and p.return_date is not null and x.request_id is not null
                             and s.effective_to=p.return_date and exists(select from employee_status_periods a
                                where a.return_source_id=w.id and a.effective_from=p.return_date) then 'RETURNED'
                        when w.status='COMPLETED' and s.effective_to=p.return_date and x.request_id is not null
                             and exists(select from employee_status_periods r join workflow_applications v
                                on v.request_id=r.resignation_source_id where r.employee_id=u.employee_id
                                and r.effective_from=p.return_date) then 'ENDED_BY_RESIGNATION'
                        when w.status='APPROVED' and x.request_id is not null and s.id is not null
                             and s.effective_from<=:today and u.employee_status='TEMPORARILY_INACTIVE'
                             then case when :today>p.end_date+1 then 'RETURN_OVERDUE'
                                       when :today=p.end_date+1 then 'RETURN_DUE' else 'ACTIVE' end
                        when w.status='APPROVED' and x.request_id is null and s.id is null
                             then case when p.start_date>:today then 'UPCOMING'
                                       when p.start_date=:today then 'DUE' else 'EXPIRED' end
                        when w.status in ('APPROVED','COMPLETED') then 'INCONSISTENT'
                        else 'NONE' end phase
            from visible u join temporary_inactive_requests p on p.target_employee_id=u.employee_id
            join workflow_requests w on w.id=p.request_id and w.request_type='TEMPORARY_INACTIVE'
            left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
            left join workflow_applications x on x.request_id=w.id
            left join employee_status_periods s on s.source_request_id=w.id and s.status='TEMPORARILY_INACTIVE'
            left join departments d on d.id=u.department_id left join teams g on g.id=u.team_id
            """;

    static final Set<String> PHASES = Set.of("NONE","UPCOMING","DUE","EXPIRED","ACTIVE",
            "RETURN_DUE","RETURN_OVERDUE","RETURNED","ENDED_BY_RESIGNATION","INCONSISTENT","BLOCKED");

    private static MapSqlParameterSource params(Access a) {
        return parameters(a).addValue("me",a.employeeId(),java.sql.Types.BIGINT);
    }

    private String requests(Access a, boolean mine) {
        return "with visible as ("+PersonnelChangeQuery.PEOPLE+visibility(a,mine)+"), plans as ("+REQUESTS+") ";
    }

    public Directory directory(String username,Filter filter,boolean mine) {
        var actor=auth.access(username);
        if (filter.page()<0 || filter.size()<1 || filter.size()>100
                || filter.phase()!=null && !PHASES.contains(filter.phase())
                || filter.from()!=null && filter.to()!=null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var args=params(actor).addValue("keyword",PersonnelChangeQuery.searchText(filter.search()))
                .addValue("limit",filter.size()).addValue("offset",(long)filter.page()*filter.size());
        String sql=requests(actor,mine)+"""
                select * from plans where (strpos(lower(employee_code),lower(:keyword))>0
                    or strpos(lower(full_name),lower(:keyword))>0 or strpos(lower(request_code),lower(:keyword))>0)
                """;
        if (filter.department()!=null) {
            sql+=" and strpos(lower(department),lower(:department))>0";
            args.addValue("department",PersonnelChangeQuery.searchText(filter.department()));
        }
        if (filter.employeeStatus()!=null) {
            sql+=" and employee_status=:employeeStatus";
            args.addValue("employeeStatus",filter.employeeStatus().name());
        }
        if (filter.status()!=null) {
            sql+=" and status=:status";
            args.addValue("status",filter.status().name());
        }
        if (filter.phase()!=null) {
            sql+=switch (filter.phase()) {
                case "BLOCKED" -> " and blocked";
                case "ACTIVE" -> " and phase in ('ACTIVE','RETURN_DUE','RETURN_OVERDUE')";
                default -> " and phase=:phase";
            };
            args.addValue("phase",filter.phase());
        }
        if (filter.from()!=null) {
            sql+=" and coalesce(actual_end_date,end_date)>=:from";
            args.addValue("from",filter.from());
        }
        if (filter.to()!=null) {
            sql+=" and start_date<=:to";
            args.addValue("to",filter.to());
        }
        var counts=db.queryForObject("""
                select count(*),count(*) filter(where status='PENDING'),count(*) filter(where phase='UPCOMING'),
                    count(*) filter(where phase in ('ACTIVE','RETURN_DUE','RETURN_OVERDUE')),
                    count(*) filter(where phase='RETURNED'),count(*) filter(where blocked) from (
                """+sql+") f",args,(r,n)->new Counts(r.getLong(1),r.getLong(2),r.getLong(3),
                r.getLong(4),r.getLong(5),r.getLong(6)));
        var rows=db.query(sql+" order by start_date desc,id desc limit :limit offset :offset",args,
                (r,n)->entry(r));
        return new Directory(rows,counts,filter.page(),filter.size(),actor.date());
    }

    private static Entry entry(ResultSet r) throws SQLException {
        var person=new Person(r.getLong("employee_id"),r.getString("employee_code"),r.getString("full_name"),
                EmployeeStatus.valueOf(r.getString("employee_status")),r.getString("department"),r.getString("team"));
        return new Entry(r.getLong("id"),r.getString("request_code"),person,
                WorkflowRequestStatus.valueOf(r.getString("status")),r.getString("step_code"),
                r.getObject("start_date",LocalDate.class),r.getObject("end_date",LocalDate.class),
                r.getObject("actual_end_date",LocalDate.class),r.getObject("return_date",LocalDate.class),
                r.getString("phase"),r.getBoolean("blocked"),r.getLong("version"));
    }

    private static Instant instant(ResultSet r,String name) throws SQLException {
        var ts=r.getObject(name,OffsetDateTime.class);
        return ts==null ? null : ts.toInstant();
    }

    static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy đề xuất tạm ngừng làm việc.");
    }

    public Detail detail(String username,long id) {
        return detail(auth.access(username),id);
    }

    private record Header(Entry entry,String reason,long requester,Instant created,Instant submitted,
                          Instant cancelled,String cancellation,Instant applied,Long appliedBy,Instant ended,
                          Long endedBy,String endReason,LocalDate lastWorkingDate) {}

    Detail detail(Access a,long id) {
        var args=params(a).addValue("id",id);
        var h=db.query(requests(a,false)+"""
                select plans.*,(select min(x.approved_last_working_date) from resignation_requests x
                    join workflow_requests w on w.id=x.request_id
                    where x.target_employee_id=plans.employee_id and w.status in ('APPROVED','COMPLETED')) lwd
                from plans where id=:id
                """,args,(r,n)->new Header(entry(r),r.getString("reason"),r.getLong("requester_id"),
                instant(r,"created_at"),instant(r,"submitted_at"),instant(r,"cancelled_at"),
                r.getString("cancellation_reason"),instant(r,"applied_at"),r.getObject("applied_by",Long.class),
                instant(r,"ended_at"),r.getObject("ended_by_id",Long.class),r.getString("end_reason"),
                r.getObject("lwd",LocalDate.class))).stream().findFirst().orElseThrow(TemporaryInactiveQuery::missing);
        long target=h.entry().employee().employeeId();
        boolean personal=Long.valueOf(target).equals(a.employeeId());
        var steps=db.query("""
                select t.step_no,t.step_code,t.status,d.decision,d.actor_id,d.decided_at,d.reason
                from approval_tasks t left join approval_decisions d on d.task_id=t.id
                where t.request_id=:id order by t.step_no
                """,args,(r,n)->new Step(r.getInt(1),r.getString(2),r.getString(3),r.getString(4),
                personal?null:r.getObject(5,Long.class),instant(r,"decided_at"),personal?null:r.getString(7)));
        List<AssignmentEvent> routes=personal ? List.of() : db.query("""
                select t.step_no,e.from_account_id,e.to_account_id,e.actor_id,e.reason,e.occurred_at
                from approval_routing_events e join approval_tasks t on t.id=e.task_id
                where e.request_id=:id order by e.id
                """,args,(r,n)->new AssignmentEvent(r.getInt(1),r.getObject(2,Long.class),r.getObject(3,Long.class),
                r.getLong(4),r.getString(5),instant(r,"occurred_at")));
        var issues=db.query("""
                select code,state,blocking,created_at,resolved_at from workflow_issues
                where request_id=:id order by created_at,id
                """,args,(r,n)->new Issue(r.getString(1),r.getString(2),r.getBoolean(3),
                instant(r,"created_at"),instant(r,"resolved_at")));
        var history=new History(steps,routes,issues,h.created(),h.submitted(),h.cancelled(),
                personal?null:h.cancellation(),h.applied(),personal?null:h.appliedBy(),h.ended(),
                personal?null:h.endedBy(),personal?null:h.endReason());
        return new Detail(h.entry(),personal && a.accountId()!=h.requester()?null:h.reason(),
                personal?null:h.requester(),a.date(),h.lastWorkingDate(),history,periods(a,target));
    }

    public List<Period> periods(String username,long employee) {
        var a=auth.access(username);
        if (db.query(PersonnelChangeQuery.PEOPLE+"("+visibility(a,false)+") and e.id=:id",
                params(a).addValue("id",employee),(r,n)->r.getLong(1)).isEmpty()) throw missing();
        return periods(a,employee);
    }

    private List<Period> periods(Access a,long employee) {
        return db.query(requests(a,false)+"""
                select id,start_date,end_date,actual_end_date,return_date,applied_at,ended_at,phase
                from plans where employee_id=:employee and status in ('APPROVED','COMPLETED')
                order by start_date desc,id desc
                """,params(a).addValue("employee",employee),(r,n)->new Period(r.getLong(1),
                r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),
                r.getObject(5,LocalDate.class),instant(r,"applied_at"),instant(r,"ended_at"),r.getString(8)));
    }

    // SELF never widens the unit predicate. No history row supplies a location or an office.
    String visibility(Access actor, boolean mine) {
        boolean self=actor.employeeId()!=null && auth.canSelf(actor,"employee.view_self",actor.employeeId());
        if (mine) {
            if (!self) throw AuthorizationService.denied();
            return "e.id=:me";
        }
        boolean managed=has(actor,VIEW) && has(actor,PROFILE);
        if (!managed && !self) throw AuthorizationService.denied();
        String scope=managed ? "("+visible(actor)+")" : "false";
        return self ? "(e.id=:me or "+scope+")" : scope;
    }
}
