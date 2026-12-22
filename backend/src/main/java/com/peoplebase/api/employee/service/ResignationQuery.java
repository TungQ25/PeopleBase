package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.dto.PersonnelChange.Issue;
import com.peoplebase.api.employee.dto.PersonnelChange.Step;
import com.peoplebase.api.employee.dto.Resignation.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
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
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ResignationQuery {
    private final NamedParameterJdbcTemplate db;
    private final AuthorizationService auth;

    // The receipt records execution. The workflow can still be APPROVED while reconciliation is open.
    private static final String REQUESTS = """
            select w.id,w.request_code,w.status,w.version,w.requester_id,w.created_at,w.submitted_at,
                   w.decided_at,w.cancelled_at,w.cancellation_reason,w.reason,
                   p.proposed_last_working_date,p.approved_last_working_date,p.effective_date,
                   p.reconciliation_completed_at,x.applied_at,u.employee_id,u.employee_code,u.full_name,
                   u.employee_status,d.name department,g.name team,o.name position_name,
                   exists(select from workflow_issues i where i.request_id=w.id and i.state='OPEN' and i.blocking) blocked,
                   case when w.status='APPROVED' and x.request_id is null and s.id is null
                             then case when p.effective_date>:today then 'UPCOMING'
                                       when p.effective_date=:today then 'DUE' else 'OVERDUE' end
                        when x.request_id is not null and s.id is not null and u.employee_status='RESIGNED'
                             and p.effective_date<=:today then
                             case when w.status='COMPLETED' and p.reconciliation_completed_at is not null then 'COMPLETED'
                                  when w.status='APPROVED' then 'RECONCILING' else 'INCONSISTENT' end
                        when w.status in ('APPROVED','COMPLETED') then 'INCONSISTENT'
                        else 'NONE' end phase
            from visible u join resignation_requests p on p.target_employee_id=u.employee_id
            join workflow_requests w on w.id=p.request_id and w.request_type='RESIGNATION'
            left join workflow_applications x on x.request_id=w.id
            left join employee_status_periods s on s.resignation_source_id=w.id
            left join departments d on d.id=u.department_id left join teams g on g.id=u.team_id
            left join positions o on o.id=u.position_id
            """;
    private static final Set<String> PHASES = Set.of("NONE","UPCOMING","DUE","OVERDUE","RECONCILING",
            "COMPLETED","INCONSISTENT","BLOCKED","SCHEDULED");

    boolean self(Access actor) {
        return actor.employeeId()!=null && actor.level()!=null && actor.level()!=ManagementLevel.CEO
                && auth.canSelf(actor,"employee.view_self",actor.employeeId());
    }

    private static MapSqlParameterSource params(Access actor) {
        return parameters(actor).addValue("me",actor.employeeId(),Types.BIGINT);
    }

    private static String plans(String scope) {
        return "with visible as ("+PersonnelChangeQuery.PEOPLE+scope+"), plans as ("+REQUESTS+") ";
    }

    public Directory directory(String username,Filter filter,boolean mine) {
        var actor=auth.access(username);
        if (mine && !self(actor)) throw AuthorizationService.denied();
        String source=plans(mine ? "e.id=:me" : visible(reader(actor)));
        if (filter.page()<0 || filter.size()<1 || filter.size()>100
                || filter.phase()!=null && !PHASES.contains(filter.phase())
                || filter.status()==WorkflowRequestStatus.APPLIED
                || filter.from()!=null && filter.to()!=null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var args=params(actor).addValue("keyword",PersonnelChangeQuery.searchText(filter.search()))
                .addValue("limit",filter.size()).addValue("offset",(long)filter.page()*filter.size());
        String sql="""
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
                case "SCHEDULED" -> " and phase in ('UPCOMING','DUE','OVERDUE')";
                default -> " and phase=:phase";
            };
            args.addValue("phase",filter.phase());
        }
        if (filter.from()!=null) {
            sql+=" and coalesce(approved_last_working_date,proposed_last_working_date)>=:from";
            args.addValue("from",filter.from());
        }
        if (filter.to()!=null) {
            sql+=" and coalesce(approved_last_working_date,proposed_last_working_date)<=:to";
            args.addValue("to",filter.to());
        }
        var counts=db.queryForObject(source+"""
                select count(*),count(*) filter(where status='PENDING'),
                    count(*) filter(where phase in ('UPCOMING','DUE','OVERDUE')),
                    count(*) filter(where phase='RECONCILING'),count(*) filter(where phase='COMPLETED'),
                    count(*) filter(where blocked) from (
                """+sql+") f",args,(r,n)->new Counts(r.getLong(1),r.getLong(2),r.getLong(3),
                r.getLong(4),r.getLong(5),r.getLong(6)));
        var rows=db.query(source+sql+" order by created_at desc,id desc limit :limit offset :offset",args,
                (r,n)->entry(r));
        // V5 guarantees at most one processing request per employee, independent of history filters.
        var current=mine ? db.query(source+"select * from plans where status in ('PENDING','APPROVED')",
                args,(r,n)->entry(r)).stream().findFirst().orElse(null) : null;
        return new Directory(rows,counts,filter.page(),filter.size(),actor.date(),current);
    }

    private static Entry entry(ResultSet r) throws SQLException {
        var person=new Person(r.getLong("employee_id"),r.getString("employee_code"),r.getString("full_name"),
                EmployeeStatus.valueOf(r.getString("employee_status")),r.getString("department"),
                r.getString("team"),r.getString("position_name"));
        return new Entry(r.getLong("id"),r.getString("request_code"),person,
                WorkflowRequestStatus.valueOf(r.getString("status")),r.getObject("proposed_last_working_date",LocalDate.class),
                r.getObject("approved_last_working_date",LocalDate.class),r.getObject("effective_date",LocalDate.class),
                r.getString("phase"),r.getBoolean("blocked"),r.getLong("version"));
    }

    private static Instant instant(ResultSet r,String name) throws SQLException {
        var ts=r.getObject(name,OffsetDateTime.class);
        return ts==null ? null : ts.toInstant();
    }

    private record Header(Entry entry,String reason,long requester,Instant created,Instant submitted,Instant decided,
                          Instant cancelled,String cancellation,Instant applied,Instant reconciled) {}

    public Detail detail(String username,long id) {
        return detail(username,id,false);
    }

    public Detail detail(String username,long id,boolean mine) {
        return detail(auth.access(username),id,mine);
    }

    Detail detail(Access actor,long id,boolean mine) {
        boolean managed=!mine && has(actor,VIEW) && has(actor,PROFILE);
        boolean own=self(actor);
        if (!managed && !own) throw AuthorizationService.denied();
        String scope=managed ? "("+visible(actor)+")" : "false";
        if (own) scope="(e.id=:me or "+scope+")";
        var args=params(actor).addValue("id",id);
        var h=db.query(plans(scope)+"select * from plans where id=:id",args,
                (r,n)->new Header(entry(r),r.getString("reason"),r.getLong("requester_id"),
                        instant(r,"created_at"),instant(r,"submitted_at"),instant(r,"decided_at"),
                        instant(r,"cancelled_at"),r.getString("cancellation_reason"),
                        instant(r,"applied_at"),instant(r,"reconciliation_completed_at")))
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy đơn nghỉ việc."));
        long target=h.entry().employee().employeeId();
        boolean personal=Long.valueOf(target).equals(actor.employeeId());
        // SELF receives only the request milestones. Even a manager viewing their own request has no internal trail.
        List<Step> approvals=personal ? List.of() : db.query("""
                select t.step_no,t.step_code,t.status,d.decision,d.actor_id,d.decided_at,d.reason
                from approval_tasks t left join approval_decisions d on d.task_id=t.id
                where t.request_id=:id order by t.step_no
                """,args,(r,n)->new Step(r.getInt(1),r.getString(2),r.getString(3),r.getString(4),
                r.getObject(5,Long.class),instant(r,"decided_at"),r.getString(7)));
        List<Issue> issues=personal ? List.of() : db.query("""
                select code,state,blocking,created_at,resolved_at from workflow_issues
                where request_id=:id order by created_at,id
                """,args,(r,n)->new Issue(r.getString(1),r.getString(2),r.getBoolean(3),
                instant(r,"created_at"),instant(r,"resolved_at")));
        String account=null;
        if (auth.canEmployee(actor,"account.view","account.manage_protected",target,actor.date())) {
            account=db.query("select status from user_accounts where employee_id=:target",
                    args.addValue("target",target),(r,n)->r.getString(1)).stream().findFirst().orElse("NONE");
        }
        var history=new History(h.created(),h.submitted(),h.decided(),h.cancelled(),
                personal?null:h.cancellation(),approvals,issues);
        var completion=new Completion(h.entry().phase(),h.applied(),h.reconciled(),account,h.entry().blocked());
        return new Detail(h.entry(),personal && actor.accountId()!=h.requester()?null:h.reason(),
                personal?null:h.requester(),actor.date(),history,completion);
    }
}
