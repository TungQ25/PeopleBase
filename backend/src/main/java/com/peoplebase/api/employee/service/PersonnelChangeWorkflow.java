package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.employee.service.PersonnelChangeRouting.*;
import com.peoplebase.api.organization.service.LeadershipGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;
import static com.peoplebase.api.employee.service.PersonnelChangeRouting.*;
import static com.peoplebase.api.workflow.enums.WorkflowRequestStatus.*;

@Service
@RequiredArgsConstructor
public class PersonnelChangeWorkflow {
    private final JdbcTemplate sql;
    private final AuthorizationService auth;
    private final PersonnelChangeQuery query;
    private final PersonnelChangeRouting routing;
    private final LeadershipGuard audit;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final ObjectMapper json;

    private record Task(long id, long version, int step, String code, Long assignee, long permissionId,
                        String permission, Route route) {}

    private Task task(long request, boolean lock) {
        return sql.query("""
                select t.id,t.version,t.step_no,t.step_code,t.assigned_to_id,p.id,p.code,w.routing_snapshot::text
                from workflow_requests w join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                join permissions p on p.id=t.required_permission_id
                where w.id=? and w.request_type='PERSONNEL_CHANGE' and w.status='PENDING' and t.status='PENDING'
                  and jsonb_exists(w.routing_snapshot,'draftVersion')
                """ + (lock?" for update of t":""),
                (r,n)->new Task(r.getLong(1),r.getLong(2),r.getInt(3),r.getString(4),r.getObject(5,Long.class),
                        r.getLong(6),r.getString(7),json.readValue(r.getString(8),Route.class)),request)
                .stream().findFirst().orElse(null);
    }

    private static boolean pinned(Task t, long account) {
        return t != null && t.route().candidates(t.step()).contains(account)
                && (t.assignee()==null || t.assignee()==account);
    }

    private static String problem(Plan plan, Task t) {
        if (plan.problem()!=null) return plan.problem();
        var d = plan.detail();
        if (d.entry().blocked()) return "BLOCKED";
        if (t==null || !Objects.equals(d.entry().currentStep(),t.step())
                || t.route().draftVersion()+t.step()!=d.version()
                || t.route().source()!=d.source().id() || !t.route().proposedDate().equals(d.entry().proposedEffectiveDate())
                || !t.route().kind().equals(plan.kind()) || !plan.code(t.step()).equals(t.code())
                || !plan.permission(t.step()).equals(t.permission())
                || t.step()==2 && (!plan.twoSteps() || d.steps().stream().noneMatch(s ->
                        s.number()==1 && "MAJOR_HR".equals(s.code()) && "APPROVE".equals(s.decision())
                        && t.route().first().contains(s.actorId())))) return "ROUTE_CHANGED";
        return null;
    }

    private static String message(String problem) {
        return switch(problem) {
            case "DATE_PASSED" -> "Ngày đề xuất hiệu lực đã qua.";
            case "SOURCE_CHANGED" -> "Phân công nguồn đã thay đổi hoặc hết hiệu lực.";
            case "NO_APPROVER" -> "Không có đủ người duyệt hợp lệ cho tuyến này.";
            case "AUTHORITY_CHANGED" -> "Người duyệt không còn đủ thẩm quyền.";
            case "BLOCKED" -> "Đề xuất đang có vấn đề chặn xử lý.";
            case "ROUTE_CHANGED" -> "Tuyến hoặc phiên bản đề xuất đã thay đổi.";
            default -> "Kế hoạch hoặc điều kiện nhân sự không còn hợp lệ.";
        };
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Commands commands(String username, long id, long version) {
        var a = reader(auth.access(username));
        var d = query.detail(a,id);
        if (version!=d.version()) throw stale();
        var status = d.entry().status();
        if (status!=DRAFT && status!=PENDING) {
            String cancellation = status==CANCELLED ? sql.queryForObject(
                    "select cancellation_reason from workflow_requests where id=?",String.class,id) : null;
            String kind = sql.queryForObject("select routing_snapshot->>'kind' from workflow_requests where id=?",String.class,id);
            return new Commands(version,false,false,false,kind,null,null,null,null,null,cancellation);
        }
        Plan p = routing.inspect(d,a.date());
        boolean own = d.requesterId()==a.accountId();
        boolean cancel = own && routing.allows(a,p,CANCEL);
        boolean submit = own && status==DRAFT && routing.allows(a,p,SUBMIT);
        Task t = status==PENDING ? task(id,false) : null;
        String problem = status==PENDING ? problem(p,t) : d.entry().blocked()?"BLOCKED":p.problem();
        if (submit && problem==null && routing.route(a,p)==null) problem="NO_APPROVER";
        boolean decide = problem==null && pinned(t,a.accountId()) && routing.eligible(a,p,t.step());
        return new Commands(version,submit && problem==null,cancel && (status==DRAFT || t!=null),decide,t==null?p.kind():t.route().kind(),
                decide?t.id():null,d.entry().currentStep(),decide?t.version():null,t==null?null:t.code(),
                problem==null?null:message(problem),null);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Inbox inbox(String username, String search, int page, int size) {
        var a = reader(auth.access(username));
        if (!has(a,MINOR) && !has(a,HR) && !has(a,CEO_STEP)) throw AuthorizationService.denied();
        if (page<0 || size<1 || size>100) throw new BusinessRuleException("Phân trang không hợp lệ.");
        String term = PersonnelChangeQuery.searchText(search).toLowerCase(Locale.ROOT);
        if (a.owner()) return new Inbox(List.of(),0,page,size);
        // V4 guarantees one task per request/step. Only pinned candidates reach the live plan checks.
        var ids = sql.queryForList("""
                select w.id from workflow_requests w join approval_tasks t on w.id=t.request_id and t.step_no=w.current_step_no
                where w.status='PENDING' and w.request_type='PERSONNEL_CHANGE' and t.status='PENDING'
                  and (t.assigned_to_id=? or (t.assigned_to_id is null and t.step_no=1
                    and w.routing_snapshot->'first' @> jsonb_build_array(?::bigint)))
                order by t.created_at,t.id
                """,Long.class,a.accountId(),a.accountId());
        List<InboxItem> items = new ArrayList<>();
        int total=0;
        for (long id : ids) {
            Task t = task(id,false);
            if (!pinned(t,a.accountId())) continue;
            Detail d;
            try { d = query.detail(a,id); }
            catch (com.peoplebase.api.common.exception.ResourceNotFoundException hidden) { continue; }
            Plan p = routing.inspect(d,a.date());
            if (problem(p,t)!=null || !routing.eligible(a,p,t.step())) continue;
            Entry entry=d.entry();
            if (!List.of(entry.code(),entry.employee().employeeCode(),entry.employee().fullName()).stream()
                    .anyMatch(s->s.toLowerCase(Locale.ROOT).contains(term))) continue;
            if (total++ >= (long)page*size && items.size()<size)
                items.add(new InboxItem(entry,d.version(),t.id(),t.version(),t.step(),t.code()));
        }
        return new Inbox(items,total,page,size);
    }

    private static ConflictException stale() {
        return new ConflictException("Bước duyệt hoặc phiên bản đã thay đổi. Vui lòng tải lại.");
    }

    private record Header(long version, String status, long requester, long employee) {}
    private record Context(Access actor, Plan plan, Task task) {}

    private record Locked(Access actor, Header header, Task task) {}

    private Context context(Locked locked, long id, long version) {
        var a=reader(locked.actor());
        var d=query.detail(a,id);
        if (locked.header().version()!=version || version!=d.version()) throw stale();
        return new Context(a,routing.inspect(d,a.date()),locked.task());
    }

    private Locked lock(String username, long id) {
        Header header = sql.query("""
                select version,status,requester_id,target_employee_id from workflow_requests
                where request_type='PERSONNEL_CHANGE' and id=? for update
                """,(r,n)->new Header(r.getLong(1),r.getString(2),r.getLong(3),r.getLong(4)),id)
                .stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
        // Different requests for one employee must serialize before inspecting the reservation.
        if (header.status().equals("PENDING")) PersonnelChangeApplication.lockPlans(sql,header.employee());
        var date=calendar.lockBusinessDate(clock).date();
        // Acquire source and role locks before resolving access, including after waiting for a competing decision.
        sql.queryForList("select id from user_accounts where username=? for share",username);
        sql.queryForList("select id from employees where id=? for share",header.employee());
        sql.queryForList("""
                select a.id from employee_assignments a where a.employee_id=? and a.effective_period @> ?::date for share
                """,header.employee(),date);
        sql.queryForList("""
                select t.id from personnel_change_requests b
                left join personnel_change_actions c on c.request_id=b.request_id and c.new_team_id is not null
                join teams t on t.id=coalesce(c.new_team_id,b.old_team_id) join departments h on h.id=t.department_id
                where b.request_id=? for share of t,h
                """,id);
        sql.queryForList("""
                select m.id from manager_assignments m where m.effective_period @> ?::date and
                 (exists(select from departments h where h.id=m.department_id and h.is_hr_department)
                  or exists(select from user_accounts u where u.employee_id=m.manager_id and u.username=?))
                order by m.id for share of m
                """,date,username);
        sql.queryForList("""
                select u.id from user_accounts u join employees e on e.id=u.employee_id
                join employee_assignments a on a.employee_id=e.id and a.effective_period @> ?::date
                where u.username=? or a.management_level='CEO' or exists(
                   select from account_roles g join roles r on r.id=g.role_id where g.account_id=u.id
                   and r.code in ('HR_SPECIALIST','HR_MANAGER') and (g.valid_to is null or g.valid_to>clock_timestamp()))
                order by u.id for share of u,e,a
                """,date,username);
        sql.queryForList("""
                select g.id from account_roles g join roles r on r.id=g.role_id join user_accounts u on u.id=g.account_id
                where (u.username=? or r.code in ('HR_MANAGER','HR_SPECIALIST'))
                  and (g.valid_to is null or g.valid_to>clock_timestamp()) order by g.id for share of g,r
                """,username);
        sql.queryForList("""
                select m.id from role_permissions m join permissions p on p.id=m.permission_id
                where p.module='LIFECYCLE' or p.code in ('employee.view','employee.view_protected','employee.update_protected')
                order by m.id for share of m,p
                """);
        sql.queryForList("""
                select m.id from management_level_permissions m join permissions p on p.id=m.permission_id
                where p.module='LIFECYCLE' or p.code in ('employee.view','employee.view_protected','employee.update_protected')
                order by m.id for share of m,p
                """);
        var a = auth.access(username);
        if (!date.equals(a.date())) throw stale();
        return new Locked(a,header,header.status().equals("PENDING")?task(id,true):null);
    }

    @Transactional
    public Outcome submit(String username, long id, Submit input) {
        Context c=context(lock(username,id),id,input.version());
        var a=c.actor();
        var p=c.plan();
        var d=p.detail();
        if (d.requesterId()!=a.accountId() || !routing.allows(a,p,SUBMIT)) throw AuthorizationService.denied();
        if (d.entry().status()!=DRAFT || !d.steps().isEmpty() || d.entry().blocked()) throw stale();
        if (p.problem()!=null) throw new ConflictException(message(p.problem()));
        var route=routing.route(a,p);
        if (route==null) throw new ConflictException(message("NO_APPROVER"));
        String snapshot=json.writeValueAsString(route);
        open(a,p,route,1,snapshot);
        int rows=sql.update("""
                update workflow_requests set status='PENDING',current_step_no=1,submitted_at=clock_timestamp(),
                    routing_snapshot=?::jsonb,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and status='DRAFT' and version=? and requester_id=? and evidence_asset_id is null
                """,snapshot,a.accountId(),id,d.version(),a.accountId());
        if (rows!=1) throw stale();
        return result(c,"SUBMITTED","PENDING",d.reason(),null);
    }

    private void open(Access a,Plan p,Route route,int step,String snapshot) {
        var candidates=route.candidates(step);
        Long assigned=candidates.size()==1?candidates.getFirst():null;
        long request=p.detail().entry().id();
        long task=sql.queryForObject("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,original_approver_id,
                    assigned_to_id,routing_business_date,assigned_at,status,updated_by_id)
                values(?,?,?,?,?,?,?,case when ?::bigint is null then null else clock_timestamp() end,'PENDING',?)
                returning id
                """,Long.class,request,step,p.code(step),routing.permissionId(p.permission(step)),assigned,assigned,
                p.day(),assigned,a.accountId());
        sql.update("""
                insert into approval_routing_events(task_id,request_id,to_account_id,actor_id,business_date,
                    reason,authorization_snapshot) values(?,?,?,?,?,?,?::jsonb)
                """,task,request,assigned,a.accountId(),p.day(),route.reason(),snapshot);
    }

    @Transactional
    public Outcome cancel(String username,long id,Cancel input) {
        Context c=context(lock(username,id),id,input.version());
        var a=c.actor();
        var d=c.plan().detail();
        if (a.accountId()!=d.requesterId() || !routing.allows(a,c.plan(),CANCEL)) throw AuthorizationService.denied();
        if (d.entry().status()==PENDING) {
            if (c.task()==null) throw stale();
            int rows=sql.update("""
                    update approval_tasks set status='CANCELLED',completed_at=clock_timestamp(),
                      updated_at=clock_timestamp(),updated_by_id=?,version=version+1
                    where request_id=? and status in ('PENDING','WAITING')
                    """,a.accountId(),id);
            if (rows<1) throw stale();
        } else if (d.entry().status()!=DRAFT) throw stale();
        if (sql.update("""
                update workflow_requests set status='CANCELLED',current_step_no=null,cancellation_reason=?,
                    cancelled_at=clock_timestamp(),updated_at=clock_timestamp(),updated_by_id=?,version=version+1
                where id=? and status in ('DRAFT','PENDING') and version=? and requester_id=?
                """,input.reason().strip(),a.accountId(),id,d.version(),a.accountId())!=1) throw stale();
        return result(c,"CANCELLED","CANCELLED",input.reason(),null);
    }

    @Transactional
    public Outcome decide(String username,long id,Decision input,boolean approve) {
        String reason=input.reason()==null?null:input.reason().strip();
        if (reason!=null && reason.isEmpty()) reason=null;
        if (!approve && reason==null) throw new BusinessRuleException("Cần nhập lý do từ chối.");
        Locked locked=lock(username,id);
        if (!query.canRead(locked.actor(),locked.header().employee())) {
            // A previously assigned reviewer may have lost even read access. Never project the target here.
            Task current=locked.task();
            Access actor=locked.actor();
            if (current==null || actor.owner() || actor.accountId()==locked.header().requester()
                    || Objects.equals(actor.employeeId(),locked.header().employee())
                    || !Objects.equals(current.assignee(),actor.accountId()) || !pinned(current,actor.accountId())
                    || current.id()!=input.taskId() || current.step()!=input.step() || current.version()!=input.taskVersion()
                    || locked.header().version()!=input.version() || current.route().draftVersion()+current.step()!=input.version())
                throw AuthorizationService.denied();
            recordIssue(id,actor,"AUTHORITY_CHANGED");
            audit.audit(actor,"PERSONNEL_CHANGE_BLOCKED","PersonnelChange",id,
                    Map.of("version",input.version().toString()),Map.of("issue","AUTHORITY_CHANGED",
                    "task",input.taskId().toString()),message("AUTHORITY_CHANGED"));
            return new Outcome(id,input.version()+1,"PENDING","ACCESS_REVOKED");
        }
        Context c=context(locked,id,input.version());
        var a=c.actor();
        var p=c.plan();
        var d=p.detail();
        var t=c.task();
        if (d.entry().status()!=PENDING || t==null || t.id()!=input.taskId()
                || t.version()!=input.taskVersion() || t.step()!=input.step()) throw stale();
        if (!pinned(t,a.accountId()) || a.owner() || a.accountId()==d.requesterId()
                || Objects.equals(a.employeeId(),p.target())) throw AuthorizationService.denied();
        if (d.entry().blocked()) throw new ConflictException(message("BLOCKED"));
        String invalid=problem(p,t);
        if (invalid!=null) return block(c,invalid);
        if (!routing.eligible(a,p,t.step())) {
            if (!routing.candidates(p,t.step(),t.route().candidates(t.step())).isEmpty())
                throw AuthorizationService.denied();
            return block(c,"AUTHORITY_CHANGED");
        }
        boolean advance=approve && p.twoSteps() && t.step()==1;
        if (approve && !advance && ResignationChecks.conflict(sql,p.target(),d.entry().proposedEffectiveDate()))
            throw new ConflictException("Ngày áp dụng sau ngày làm việc cuối cùng đã duyệt.");
        if (approve && !advance && TemporaryInactiveChecks.reserved(sql,p.target(),d.entry().proposedEffectiveDate()))
            throw new ConflictException("Ngày áp dụng trùng kế hoạch tạm ngừng đã duyệt.");
        // The source and destination locks also exclude deactivation until this decision commits.
        if (approve && !advance && PersonnelChangeApplication.reserved(sql,p.target(),id))
            throw new ConflictException("Nhân viên còn đề xuất đã duyệt chưa áp dụng. Đề xuất này vẫn chờ duyệt.");
        if (advance && routing.candidates(p,2,t.route().candidates(2)).size()!=1)
            return block(c,"AUTHORITY_CHANGED");
        var evidence=routing.evidence(a,p,t.permission());
        String outcome=approve?"APPROVED":"REJECTED";
        var at=sql.queryForObject("select clock_timestamp()",OffsetDateTime.class);
        if (sql.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,
                    status=?,updated_at=?,updated_by_id=?,version=version+1
                where id=? and request_id=? and step_no=? and status='PENDING' and version=?
                    and (assigned_to_id is null or assigned_to_id=?)
                """,a.accountId(),at,at,outcome,at,a.accountId(),t.id(),id,t.step(),t.version(),a.accountId())!=1) throw stale();
        var proof=evidence.authority();
        String snapshot=json.writeValueAsString(Map.of("authority",evidence,"version",d.version(),
                "taskVersion",t.version(),"step",t.code(),"route",t.route()));
        sql.update("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
                values(?,?,?,'PERSONNEL_CHANGE',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb)
                """,t.id(),id,d.requesterId(),p.target(),a.accountId(),approve?"APPROVE":"REJECT",at,p.day(),reason,
                "PC:"+id+":"+t.id()+":"+d.version(),t.permissionId(),evidence.protectedPermissionId(),proof.source(),
                proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId(),proof.level(),snapshot);
        if (advance) open(a,p,t.route(),2,snapshot);
        String state=advance?"PENDING":outcome;
        if (sql.update("""
                update workflow_requests set status=?,current_step_no=?,decided_at=?,effective_date=?,
                    updated_at=?,updated_by_id=?,version=version+1
                where id=? and version=? and status='PENDING' and current_step_no=?
                """,state,advance?2:null,advance?null:at,approve && !advance?d.entry().proposedEffectiveDate():null,
                at,a.accountId(),id,d.version(),t.step())!=1) throw stale();
        return result(c,advance?"STEP_APPROVED":outcome,state,reason==null?"Phê duyệt đề xuất":reason,null);
    }

    // Commit the issue and audit, then let the controller return 409 outside this transaction.
    private Outcome block(Context c,String code) {
        recordIssue(c.plan().detail().entry().id(),c.actor(),code);
        return result(c,"BLOCKED","PENDING",message(code),code);
    }

    private void recordIssue(long id,Access actor,String code) {
        sql.update("insert into workflow_issues(request_id,code,blocking,reason,created_by_id) values(?,?,true,?,?)",
                id,code,message(code),actor.accountId());
        sql.update("update workflow_requests set version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=?",
                actor.accountId(),id);
    }

    private Outcome result(Context c,String action,String state,String reason,String blocked) {
        var d=c.plan().detail();
        long id=d.entry().id();
        long version=sql.queryForObject("select version from workflow_requests where id=?",Long.class,id);
        audit.audit(c.actor(),"PERSONNEL_CHANGE_"+action,"PersonnelChange",id,
                Map.of("status",d.entry().status().name(),"version",String.valueOf(d.version())),
                Map.of("status",state,"version",String.valueOf(version),"step",String.valueOf(d.entry().currentStep()),
                        "route",c.plan().kind()),reason);
        return new Outcome(id,version,state,blocked==null?null:message(blocked));
    }
}
