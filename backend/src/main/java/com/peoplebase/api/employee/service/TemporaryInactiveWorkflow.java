package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.employee.dto.TemporaryInactive.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.TemporaryInactiveRouting.Route;
import com.peoplebase.api.employee.service.TemporaryInactiveRouting.Target;
import com.peoplebase.api.organization.service.LeadershipGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static com.peoplebase.api.employee.service.TemporaryInactiveRouting.*;
import static com.peoplebase.api.workflow.enums.WorkflowRequestStatus.*;

@Service
@RequiredArgsConstructor
public class TemporaryInactiveWorkflow {
    private final JdbcTemplate sql;
    private final NamedParameterJdbcTemplate named;
    private final AuthorizationService auth;
    private final TemporaryInactiveQuery query;
    private final TemporaryInactiveRouting routing;
    private final TemporaryInactiveChecks checks;
    private final TemporaryInactiveApplication application;
    private final LeadershipGuard audit;
    private final EmployeeIdentityService calendar;
    private final ObjectMapper json;
    private final Clock clock;

    record Task(long id,int step,long version,String code,long permission,Route selection,Long prior) {}
    record Context(Access actor,Target target,Detail detail,long author,Task task) {
        Entry entry() { return detail.entry(); }
        long id() { return entry().id(); }
        long version() { return entry().version(); }
        LocalDate day() { return actor.date(); }
    }

    static ConflictException stale() {
        return new ConflictException("Đề xuất hoặc bước duyệt đã thay đổi. Vui lòng tải lại.");
    }

    private Access lock(String username,long employee) {
        PersonnelChangeApplication.lockPlans(sql,employee);
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
        sql.queryForList("select id from employees where id=? for update",employee);
        sql.queryForList("select id from user_accounts where employee_id=? or username=? order by id for update",employee,username);
        var date=calendar.lockBusinessDate(clock).date();
        audit.lockPersonnelHierarchy();
        sql.execute("lock table employee_status_periods,account_roles,roles,permissions,role_permissions,management_level_permissions in share row exclusive mode");
        var a=auth.access(username);
        if (!date.equals(a.date()) || !date.equals(calendar.businessDate(clock.instant()))) throw stale();
        return a;
    }

    private Context locked(String username,long id,long version) {
        long employee=sql.query("""
                select target_employee_id from workflow_requests where id=? and request_type='TEMPORARY_INACTIVE' for update
                """,(r,n)->r.getLong(1),id).stream().findFirst().orElseThrow(TemporaryInactiveQuery::missing);
        var a=lock(username,employee);
        sql.queryForList("select id from approval_tasks where request_id=? for update",id);
        sql.queryForList("select id from workflow_issues where request_id=? for update",id);
        return context(a,id,version);
    }

    private Context context(Access a,long id,long version) {
        var d=query.detail(a,id);
        if (d.entry().version()!=version) throw stale();
        var t=routing.target(d.entry().employee().employeeId(),a.date());
        var author=sql.queryForObject("select requester_id from workflow_requests where id=?",Long.class,id);
        Task task=d.entry().status()!=PENDING ? null : sql.query("""
                select t.id,t.step_no,t.version,t.step_code,t.required_permission_id,
                       (select e.authorization_snapshot::text from approval_routing_events e where e.task_id=t.id order by e.id desc limit 1),
                       (select d.actor_id from approval_decisions d where d.request_id=t.request_id order by d.id desc limit 1)
                  from approval_tasks t join workflow_requests w on w.id=t.request_id
                  join permissions p on p.id=t.required_permission_id
                 where w.id=? and t.status='PENDING' and t.step_no=w.current_step_no and p.active
                   and p.code=case t.step_code when 'TI_MANAGER' then 'temporary_inactive.decide_manager'
                       when 'TI_HR' then 'temporary_inactive.decide_hr' end
                   and jsonb_exists(w.routing_snapshot,'first')
                """,(r,n)->new Task(r.getLong(1),r.getInt(2),r.getLong(3),r.getString(4),r.getLong(5),
                r.getString(6)==null?null:json.readValue(r.getString(6),Route.class),r.getObject(7,Long.class)),id)
                .stream().findFirst().orElse(null);
        return new Context(a,t,d,author,task);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public CandidatePage candidates(String username,String search) {
        var a=auth.access(username);
        var args=PersonnelChangeAccess.parameters(a).addValue("me",a.employeeId(),java.sql.Types.BIGINT)
                .addValue("search",PersonnelChangeQuery.searchText(search));
        var people=named.query("with employees_in_scope as ("+PersonnelChangeQuery.PEOPLE+query.visibility(a,false)+") "+"""
                select u.*,d.name department,t.name team from employees_in_scope u
                join departments d on d.id=u.department_id join teams t on t.id=u.team_id
                where u.employee_status='ACTIVE' and u.actual_join_date<=:today and u.management_level<>'CEO'
                  and (strpos(lower(u.employee_code),lower(:search))>0 or strpos(lower(u.full_name),lower(:search))>0)
                order by u.employee_id is distinct from :me,u.employee_code
                """,args,(r,n)->new Person(r.getLong("employee_id"),r.getString("employee_code"),r.getString("full_name"),
                EmployeeStatus.ACTIVE,r.getString("department"),r.getString("team")));
        return new CandidatePage(people.stream().filter(p->routing.create(a,routing.target(p.employeeId(),a.date())))
                .limit(30).toList(),a.date());
    }

    @Transactional
    public Outcome save(String username,Long id,Draft input) {
        if ((id==null)!=(input.version()==null)) throw stale();
        var existing=id==null?null:locked(username,id,input.version());
        var a=existing==null?lock(username,input.employeeId()):existing.actor();
        var target=existing==null?routing.target(input.employeeId(),a.date()):existing.target();
        if (existing!=null && (existing.entry().status()!=DRAFT || target.employee()!=input.employeeId())) throw stale();
        if (!routing.create(a,target) || existing!=null && (existing.author()!=a.accountId()
                || !routing.authored(a,target,PREFIX+"update_draft"))) throw AuthorizationService.denied();
        TemporaryInactivePeriod.validate(input,a.date());
        String problem=checks.plan(target.employee(),id==null?0:id,input.startDate(),input.endDate(),a.date());
        if (problem!=null) throw new ConflictException(message(problem));
        if (id==null) {
            id=sql.queryForObject("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                    values(?,'TEMPORARY_INACTIVE',?,?,?,?) returning id
                    """,Long.class,"TI-"+UUID.randomUUID().toString().toUpperCase(Locale.ROOT),a.accountId(),
                    target.employee(),input.reason().strip(),a.accountId());
            sql.update("insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date) values(?,?,?,?)",
                    id,target.employee(),input.startDate(),input.endDate());
        } else {
            if (sql.update("""
                    update workflow_requests set reason=?,updated_by_id=?,updated_at=clock_timestamp()
                    where id=? and status='DRAFT' and version=? and evidence_asset_id is null
                    """,input.reason().strip(),a.accountId(),id,input.version())!=1) throw stale();
            sql.update("update temporary_inactive_requests set start_date=?,end_date=? where request_id=?",
                    input.startDate(),input.endDate(),id);
        }
        // The V5 payload trigger advances the request version.
        return finish(a,id,existing==null?"CREATED":"EDITED",input.reason(),null,null);
    }

    private String plan(Context c) {
        return checks.plan(c.target().employee(),c.id(),c.entry().startDate(),c.entry().endDate(),c.day());
    }

    private boolean decide(Context c) {
        var task=c.task();
        if (task==null || task.selection()==null || !task.code().equals(task.selection().code())
                || !task.selection().candidates().contains(c.actor().accountId())) return false;
        return routing.route(c.target(),task.code(),c.author(),task.prior(),c.day()).candidates().contains(c.actor().accountId());
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Inbox inbox(String username,String search,int page,int size) {
        if (page<0 || size<1 || size>100) throw new BusinessRuleException("Phân trang không hợp lệ.");
        var a=auth.access(username);
        var keyword=PersonnelChangeQuery.searchText(search);
        var pending=sql.query("""
                select w.id,w.version from workflow_requests w join employees e on e.id=w.target_employee_id
                join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                where w.status='PENDING' and w.request_type='TEMPORARY_INACTIVE'
                  and (select r.authorization_snapshot->'candidates' @> jsonb_build_array(?::bigint)
                       from approval_routing_events r where r.task_id=t.id order by r.id desc limit 1)
                  and (strpos(lower(w.request_code),lower(?))>0 or strpos(lower(e.employee_code),lower(?))>0
                    or strpos(lower(concat_ws(' ',e.first_name,e.last_name)),lower(?))>0)
                order by w.submitted_at,w.id
                """,(r,n)->new long[]{r.getLong(1),r.getLong(2)},a.accountId(),keyword,keyword,keyword);
        List<Entry> visible=new ArrayList<>();
        for (var row:pending) {
            try {
                var c=context(a,row[0],row[1]);
                if (!c.entry().blocked() && decide(c)) visible.add(c.entry());
            } catch (com.peoplebase.api.common.exception.ResourceNotFoundException | AccessDeniedException ignored) {
                // An old route is not a current read grant.
            }
        }
        return new Inbox(visible.stream().skip((long)page*size).limit(size).toList(),visible.size(),page,size);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Availability actions(String username,long id,long version) {
        return actions(context(auth.access(username),id,version));
    }

    private Availability actions(Context c) {
        var a=c.actor();
        var t=c.target();
        var task=c.task();
        var status=c.entry().status();
        List<String> list=new ArrayList<>();
        String problem=null;
        boolean complete=false;
        if (status==DRAFT || status==PENDING) {
            if (c.author()==a.accountId()) {
                if (routing.authored(a,t,CANCEL_TI)) list.add("cancel");
                if (status==DRAFT && routing.create(a,t)) {
                    if (routing.authored(a,t,PREFIX+"update_draft")) list.add("edit");
                    problem=plan(c);
                    if (problem==null && routing.authored(a,t,PREFIX+"submit")) list.add("submit");
                }
            }
            if (task!=null) {
                if (routing.operate(a,t,PREFIX+"reroute") && c.author()!=a.accountId()
                        && !Objects.equals(task.prior(),a.accountId())) list.add("reroute");
                if (!c.entry().blocked() && decide(c)) {
                    list.add("reject");
                    problem=plan(c);
                    if (problem==null) list.add("approve");
                }
            }
        } else if (status==APPROVED || status==COMPLETED) {
            complete=checks.evidence(c.id());
            if (status==APPROVED && routing.operate(a,t,APPLY))
                problem=application.availability(c,list,complete);
        }
        return new Availability(c.version(),task==null?null:task.id(),task==null?null:task.version(),list,problem,complete);
    }

    @Transactional
    public Outcome command(String username,long id,String action,Command input) {
        var c=locked(username,id,input.version());
        if (Set.of("approve","reject","reroute").contains(action)) {
            if (c.task()==null || !Objects.equals(input.taskId(),c.task().id())
                    || !Objects.equals(input.taskVersion(),c.task().version())) throw stale();
        } else if (input.taskId()!=null || input.taskVersion()!=null) throw stale();
        String reason=input.reason().strip();
        if (Set.of("apply","return","early-return","recover","record-issue").contains(action)) {
            if (c.entry().status()!=APPROVED) throw stale();
            if (!routing.operate(c.actor(),c.target(),APPLY)) throw AuthorizationService.denied();
            checks.lockSources();
            String problem=application.execute(c,action,reason);
            if (problem!=null) return block(c,problem,reason);
            resolve(c,reason);
            return finish(c.actor(),id,switch(action) {
                case "apply" -> "STARTED";
                case "recover" -> "RECOVERED";
                default -> "RETURNED";
            },reason,null,null);
        }
        if (!actions(c).actions().contains(action)) {
            if (action.equals("approve") && decide(c) && plan(c)!=null) return block(c,plan(c));
            if (c.task()!=null && c.task().selection()!=null && Set.of("approve","reject").contains(action)
                    && c.task().selection().candidates().contains(c.actor().accountId())
                    && routing.route(c.target(),c.task().code(),c.author(),c.task().prior(),c.day()).candidates().stream()
                    .noneMatch(c.task().selection().candidates()::contains)) return block(c,"AUTHORITY_CHANGED");
            throw AuthorizationService.denied();
        }
        return switch(action) {
            case "submit" -> submit(c,reason);
            case "cancel" -> cancel(c,reason);
            case "reroute" -> reroute(c,reason);
            case "approve","reject" -> decision(c,action.equals("approve"),reason);
            default -> throw new BusinessRuleException("Thao tác không hợp lệ.");
        };
    }

    private Outcome submit(Context c,String reason) {
        var code=c.target().noManager()?HR:MANAGER;
        var route=routing.route(c.target(),code,c.author(),null,c.day());
        String snapshot=json.writeValueAsString(Map.of("author",c.author(),"employee",c.target().employee(),
                "first",code,"start",c.entry().startDate(),"end",c.entry().endDate(),
                "initial",route,"version",c.version(),"day",c.day(),"reason",reason));
        if (sql.update("""
                update workflow_requests set status='PENDING',submitted_at=clock_timestamp(),current_step_no=1,
                  routing_snapshot=?::jsonb,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status='DRAFT' and evidence_asset_id is null
                """,snapshot,c.actor().accountId(),c.id(),c.version())!=1) throw stale();
        long task=open(c,1,route,reason);
        var result=finish(c.actor(),c.id(),"SUBMITTED",reason,task,null);
        return route.candidates().isEmpty()?block(c,"NO_APPROVER"):result;
    }

    private long permissionId(String code) {
        return sql.query("select id from permissions where code=? and active",(r,n)->r.getLong(1),code)
                .stream().findFirst().orElseThrow(AuthorizationService::denied);
    }

    private long open(Context c,int number,Route route,String reason) {
        Long account=route.assigned();
        long task=sql.queryForObject("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,original_approver_id,
                  assigned_to_id,routing_business_date,assigned_at,status,updated_by_id)
                values(?,?,?,?,?,?,?,case when ?::bigint is null then null else clock_timestamp() end,'PENDING',?)
                returning id
                """,Long.class,c.id(),number,route.code(),permissionId(permission(route.code())),route.original(),
                account,c.day(),account,c.actor().accountId());
        event(c,task,route.original(),route,reason);
        return task;
    }

    private void event(Context c,long task,Long from,Route route,String reason) {
        sql.update("""
                insert into approval_routing_events(request_id,task_id,from_account_id,to_account_id,actor_id,
                  business_date,reason,authorization_snapshot) values(?,?,?,?,?,?,?,?::jsonb)
                """,c.id(),task,from,route.assigned(),c.actor().accountId(),c.day(),reason,json.writeValueAsString(route));
    }

    private Outcome reroute(Context c,String reason) {
        var task=c.task();
        var route=routing.route(c.target(),task.code(),c.author(),task.prior(),c.day());
        if (route.candidates().isEmpty()) return block(c,"NO_APPROVER");
        if (task.selection()==null || route.equals(task.selection()) && !c.entry().blocked()) throw stale();
        if (sql.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=case when ?::bigint is null then null else clock_timestamp() end,
                  routing_business_date=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and status='PENDING' and version=?
                """,route.assigned(),route.assigned(),c.day(),c.actor().accountId(),task.id(),task.version())!=1) throw stale();
        event(c,task.id(),task.selection().assigned(),route,reason);
        sql.update("""
                update workflow_issues i set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                    resolution_reason=?,version=version+1 where request_id=? and blocking and state='OPEN'
                    and code in ('NO_APPROVER','AUTHORITY_CHANGED')
                    and exists(select from audit_logs l where l.entity_type='TemporaryInactive'
                      and l.entity_id=i.request_id and l.action='TEMPORARY_INACTIVE_BLOCKED'
                      and l.after_data#>>'{values,issue}'=i.id::text)
                """,c.actor().accountId(),reason,c.id());
        touch(c);
        return finish(c.actor(),c.id(),"REROUTED",reason,task.id(),null);
    }

    private Outcome cancel(Context c,String reason) {
        if (c.task()!=null) sql.update("""
                update approval_tasks set status='CANCELLED',completed_at=clock_timestamp(),updated_by_id=?,
                       updated_at=clock_timestamp(),version=version+1 where id=? and status='PENDING'
                """,c.actor().accountId(),c.task().id());
        if (sql.update("""
                update workflow_requests set status='CANCELLED',current_step_no=null,cancelled_at=clock_timestamp(),
                    cancellation_reason=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status in ('DRAFT','PENDING')
                """,reason,c.actor().accountId(),c.id(),c.version())!=1) throw stale();
        resolve(c,reason);
        return finish(c.actor(),c.id(),"CANCELLED",reason,null,null);
    }

    private Outcome decision(Context c,boolean approve,String reason) {
        var a=c.actor();
        var task=c.task();
        String permission=permission(task.code());
        var proof=routing.proof(a,c.target(),permission);
        var route=sql.queryForObject("select routing_snapshot::text from workflow_requests where id=?",String.class,c.id());
        String snapshot=json.writeValueAsString(Map.of("route",json.readTree(route),"selection",task.selection(),
                "version",c.version(),"taskVersion",task.version(),"step",task.code(),"actor",a.accountId(),
                "day",c.day(),"proof",proof,"permission",permission,"protected",c.target().guarded()));
        var at=sql.queryForObject("select clock_timestamp()",OffsetDateTime.class);
        String status=approve?"APPROVED":"REJECTED";
        if (sql.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,status=?,
                    updated_at=?,updated_by_id=?,version=version+1 where id=? and request_id=? and status='PENDING'
                    and version=? and (assigned_to_id is null or assigned_to_id=?)
                """,a.accountId(),at,at,status,at,a.accountId(),task.id(),c.id(),task.version(),a.accountId())!=1) throw stale();
        sql.update("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
                values(?,?,?,'TEMPORARY_INACTIVE',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb)
                """,task.id(),c.id(),c.author(),c.target().employee(),a.accountId(),approve?"APPROVE":"REJECT",
                at,c.day(),reason,"TI:"+c.id()+":"+task.id()+":"+c.version(),task.permission(),
                c.target().guarded()?permissionId(PersonnelChangeAccess.WRITE_PROTECTED):null,proof.source(),
                proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId(),proof.level(),snapshot);
        boolean advance=approve && MANAGER.equals(task.code());
        Route next=advance?routing.route(c.target(),HR,c.author(),a.accountId(),c.day()):null;
        if (advance) open(c,2,next,reason);
        if (sql.update("""
                update workflow_requests set status=?,current_step_no=?,decided_at=?,effective_date=?,updated_at=?,
                    updated_by_id=?,version=version+1 where id=? and version=? and status='PENDING' and current_step_no=?
                """,advance?"PENDING":status,advance?2:null,advance?null:at,approve&&!advance?c.entry().startDate():null,
                at,a.accountId(),c.id(),c.version(),task.step())!=1) throw stale();
        var result=finish(a,c.id(),status,reason,task.id(),null);
        return advance && next.candidates().isEmpty()?block(c,"NO_APPROVER"):result;
    }

    private void touch(Context c) {
        sql.update("update workflow_requests set updated_by_id=?,updated_at=clock_timestamp(),version=version+1 where id=?",
                c.actor().accountId(),c.id());
    }

    private Outcome block(Context c,String problem) {
        return block(c,problem,message(problem));
    }

    private Outcome block(Context c,String problem,String reason) {
        if (checks.exists("select from workflow_issues where request_id=? and state='OPEN' and code=?",c.id(),problem))
            throw new ConflictException(message(problem));
        long issue=sql.queryForObject("""
                insert into workflow_issues(request_id,code,blocking,reason,created_by_id) values(?,?,true,?,?) returning id
                """,Long.class,c.id(),problem,message(problem),c.actor().accountId());
        touch(c);
        var result=finish(c.actor(),c.id(),"BLOCKED",reason,null,issue);
        return new Outcome(c.id(),result.version(),result.status(),message(problem));
    }

    private void resolve(Context c,String reason) {
        sql.update("""
                update workflow_issues i set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                 resolution_reason=?,version=version+1 where request_id=? and state='OPEN' and blocking and exists(
                  select from audit_logs l where l.entity_type='TemporaryInactive' and l.entity_id=i.request_id
                    and l.action='TEMPORARY_INACTIVE_BLOCKED' and l.after_data#>>'{values,issue}'=i.id::text)
                """,c.actor().accountId(),reason,c.id());
    }

    private Outcome finish(Access a,long id,String event,String reason,Long task,Long issue) {
        if (!a.date().equals(calendar.businessDate(clock.instant()))) throw stale();
        var result=sql.queryForObject("select version,status from workflow_requests where id=?",
                (r,n)->new Outcome(id,r.getLong(1),r.getString(2),issue==null?null:reason),id);
        Map<String,String> after=new LinkedHashMap<>();
        after.put("version",Long.toString(result.version()));
        after.put("status",result.status());
        if (task!=null) after.put("task",task.toString());
        if (issue!=null) after.put("issue",issue.toString());
        audit.audit(a,"TEMPORARY_INACTIVE_"+event,"TemporaryInactive",id,Map.of(),after,reason.strip());
        return result;
    }

    static String message(String problem) {
        return switch(problem) {
            case "DATE_PASSED" -> "Đã quá ngày bắt đầu. Không thể áp dụng hồi tố.";
            case "NOT_ELIGIBLE" -> "Nhân viên không còn đủ điều kiện tạm ngừng.";
            case "STATUS_CONFLICT" -> "Kỳ trạng thái hiện tại không thể kết thúc vào ngày này.";
            case "OVERLAP" -> "Kỳ tạm ngừng trùng hoặc liền kề kỳ đã duyệt.";
            case "PERSONNEL_CONFLICT" -> "Có biến động nhân sự đã duyệt trong kỳ.";
            case "LWD_CONFLICT" -> "Ngày quay lại vượt quá ngày làm việc cuối cùng.";
            case "NO_APPROVER","AUTHORITY_CHANGED" -> "Không có người duyệt hợp lệ trên tuyến hiện tại.";
            case "LEAVE_CONFLICT" -> "Có nghỉ phép đã duyệt trong kỳ.";
            case "OVERTIME_CONFLICT" -> "Có tăng ca đã duyệt trong kỳ.";
            case "ATTENDANCE_FINAL","ATTENDANCE_SOURCE" -> "Cần đối soát dữ liệu chấm công trước khi thực hiện.";
            case "PAYROLL_FINAL","PAYROLL_SOURCE" -> "Cần đối soát dữ liệu lương trước khi thực hiện.";
            case "RETURN_OVERDUE" -> "Đã quá ngày quay lại. Cần xử lý ngoại lệ.";
            case "APPROVAL_EVIDENCE" -> "Thiếu bằng chứng phê duyệt hợp lệ.";
            default -> "Trạng thái hoặc lịch sử kỳ tạm ngừng không hợp lệ.";
        };
    }
}
