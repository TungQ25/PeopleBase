package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.employee.dto.Resignation.*;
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
import com.peoplebase.api.employee.service.LifecycleApprovals.Task;
import java.util.*;

import static com.peoplebase.api.employee.service.TemporaryInactiveRouting.*;
import static com.peoplebase.api.workflow.enums.WorkflowRequestStatus.*;

@Service
@RequiredArgsConstructor
public class ResignationWorkflow {
    private static final String PREFIX="resignation.";
    private final JdbcTemplate sql;
    private final NamedParameterJdbcTemplate named;
    private final AuthorizationService auth;
    private final ResignationQuery query;
    private final TemporaryInactiveRouting routing;
    private final ResignationChecks checks;
    private final ResignationApplication application;
    private final LeadershipGuard audit;
    private final EmployeeIdentityService calendar;
    private final ObjectMapper json;
    private final Clock clock;

    private final LifecycleApprovals approvals;
    record Context(Access actor,Target target,Detail detail,long author,Task task) implements LifecycleApprovals.Request {
        Entry entry() { return detail.entry(); }
        public long id() { return entry().id(); }
        public long version() { return entry().version(); }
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
        sql.queryForList("select id from employee_status_periods where employee_id=? order by id for update",employee);
        sql.queryForList("select id from account_roles where account_id in (select id from user_accounts where employee_id=? or username=?) order by id for update",employee,username);
        sql.queryForList("select id from permissions where module='LIFECYCLE' order by id for share");
        var a=auth.access(username);
        if (!date.equals(a.date()) || !date.equals(calendar.businessDate(clock.instant()))) throw stale();
        return a;
    }

    private Context locked(String username,long id,long version) {
        long employee=sql.query("""
                select target_employee_id from workflow_requests where id=? and request_type='RESIGNATION' for update
                """,(r,n)->r.getLong(1),id).stream().findFirst().orElseThrow(()->new com.peoplebase.api.common.exception.ResourceNotFoundException("Không tìm thấy đơn nghỉ việc."));
        var a=lock(username,employee);
        sql.queryForList("select id from approval_tasks where request_id=? for update",id);
        sql.queryForList("select id from workflow_issues where request_id=? for update",id);
        sql.queryForList("select request_id from resignation_requests where request_id=? for update",id);
        return context(a,id,version);
    }

    private Context context(Access a,long id,long version) {
        var d=query.detail(a,id,false);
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
                   and p.code=case t.step_code when 'RES_MANAGER' then 'resignation.decide_manager'
                       when 'RES_HR' then 'resignation.decide_hr' end
                   and jsonb_exists(w.routing_snapshot,'first')
                """,(r,n)->new Task(r.getLong(1),r.getInt(2),r.getLong(3),r.getString(4),r.getLong(5),
                r.getString(6)==null?null:json.readValue(r.getString(6),Route.class),r.getObject(7,Long.class)),id)
                .stream().findFirst().orElse(null);
        return new Context(a,t,d,author,task);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public CandidatePage candidates(String username,String search) {
        var a=auth.access(username);
        if (!query.self(a) && !PersonnelChangeAccess.has(a,PersonnelChangeAccess.VIEW))
            throw AuthorizationService.denied();
        boolean managed=PersonnelChangeAccess.has(a,PersonnelChangeAccess.VIEW) && PersonnelChangeAccess.has(a,PersonnelChangeAccess.PROFILE);
        String scope=managed?"("+PersonnelChangeAccess.visible(a)+")":"false";
        if (query.self(a)) scope="(e.id=:me or "+scope+")";
        var args=PersonnelChangeAccess.parameters(a).addValue("me",a.employeeId(),java.sql.Types.BIGINT)
                .addValue("search",PersonnelChangeQuery.searchText(search));
        var people=named.query("with employees_in_scope as ("+PersonnelChangeQuery.PEOPLE+scope+") "+"""
                select u.*,d.name department,t.name team from employees_in_scope u
                join departments d on d.id=u.department_id join teams t on t.id=u.team_id
                where u.employee_status in ('ACTIVE','TEMPORARILY_INACTIVE') and u.actual_join_date<=:today and u.management_level<>'CEO'
                  and (strpos(lower(u.employee_code),lower(:search))>0 or strpos(lower(u.full_name),lower(:search))>0)
                  and not exists(select from workflow_requests w where w.target_employee_id=u.employee_id
                       and w.request_type='RESIGNATION' and w.status in ('PENDING','APPROVED'))
                order by u.employee_id is distinct from :me,u.employee_code
                """,args,(r,n)->new Person(r.getLong("employee_id"),r.getString("employee_code"),r.getString("full_name"),
                EmployeeStatus.valueOf(r.getString("employee_status")),r.getString("department"),r.getString("team"),null));
        return new CandidatePage(people.stream().filter(p->create(a,routing.target(p.employeeId(),a.date()),p.employeeStatus()))
                .limit(30).toList(),a.date());
    }

    private boolean create(Access actor,Target target,EmployeeStatus status) {
        boolean self=Objects.equals(actor.employeeId(),target.employee());
        return (!self || status==EmployeeStatus.ACTIVE && query.self(actor))
                && routing.authored(actor,target,PREFIX+(self?"create_self":"create_for_others"));
    }

    @Transactional
    public Outcome save(String username,Long id,Draft input) {
        if ((id==null)!=(input.version()==null)) throw stale();
        var existing=id==null?null:locked(username,id,input.version());
        var a=existing==null?lock(username,input.employeeId()):existing.actor();
        var target=existing==null?routing.target(input.employeeId(),a.date()):existing.target();
        if (existing!=null && (existing.entry().status()!=DRAFT || target.employee()!=input.employeeId())) throw stale();
        if (!create(a,target,checks.status(target.employee())) || existing!=null && (existing.author()!=a.accountId()
                || !routing.authored(a,target,PREFIX+"update_draft"))) throw AuthorizationService.denied();
        if (input.reason()==null || input.reason().isBlank() || input.reason().length()>2000)
            throw new BusinessRuleException("Cần nhập lý do nghỉ việc, tối đa 2.000 ký tự.");
        if (existing!=null && !existing.entry().proposedLwd().equals(input.proposedLwd()))
            throw new ConflictException("Muốn đổi ngày làm việc cuối cùng, hãy hủy đơn và lập lại.");
        String problem=checks.plan(target.employee(),id==null?0:id,input.proposedLwd(),a.date());
        if (problem!=null) throw new ConflictException(message(problem));
        if (id==null) {
            id=sql.queryForObject("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                    values(?,'RESIGNATION',?,?,?,?) returning id
                    """,Long.class,"RES-"+UUID.randomUUID().toString().toUpperCase(Locale.ROOT),a.accountId(),
                    target.employee(),input.reason().strip(),a.accountId());
            sql.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date) values(?,?,?)",
                    id,target.employee(),input.proposedLwd());
        } else {
            if (sql.update("""
                    update workflow_requests set reason=?,updated_by_id=?,updated_at=clock_timestamp()
                    where id=? and status='DRAFT' and version=? and evidence_asset_id is null
                    """,input.reason().strip(),a.accountId(),id,input.version())!=1) throw stale();
            sql.update("update resignation_requests set proposed_last_working_date=? where request_id=?",
                    input.proposedLwd(),id);
        }
        // The V5 payload trigger advances the request version.
        return finish(a,id,existing==null?"CREATED":"EDITED",input.reason(),null,null);
    }

    private String plan(Context c) {
        return checks.plan(c.target().employee(),c.id(),c.entry().proposedLwd(),c.day());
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
                where w.status='PENDING' and w.request_type='RESIGNATION'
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
                if (create(a,t,c.entry().employee().employeeStatus()) && routing.authored(a,t,PREFIX+"cancel")) list.add("cancel");
                if (status==DRAFT && create(a,t,c.entry().employee().employeeStatus())) {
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
                    if (problem==null && RES_HR.equals(task.code())) {
                        problem=task.step()==1 && !t.noManager()?"AUTHORITY_CHANGED"
                                :checks.conflicts(t.employee(),c.entry().proposedLwd());
                    }
                    if (problem==null) list.add("approve");
                }
            }
        } else if (status==APPROVED || status==COMPLETED) {
            complete=checks.evidence(c.id());
            if (status==APPROVED && c.detail().completion().appliedAt()==null && routing.operate(a,t,APPLY)) {
                problem=application.problem(c);
                if (problem==null) list.add(c.entry().blocked()?"retry":"apply");
                else if (!"UPCOMING".equals(problem) && !c.entry().blocked()) list.add("record-issue");
            }
            if (c.entry().approvedLwd()!=null && application.canReconcile(c)) {
                list.add("exceptions");
                if (status==APPROVED && complete && application.ready(c)) list.add("reconcile");
            }
        }
        boolean showTask=task!=null && (list.contains("reject") || list.contains("reroute"));
        return new Availability(c.version(),showTask?task.id():null,showTask?task.version():null,list,problem,complete,
                list.stream().anyMatch(x->x.equals("apply") || x.equals("retry")) && checks.hrHead(t.employee(),c.day()));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Sources exceptions(String username,long id) {
        var actor=auth.access(username);
        var d=query.detail(actor,id,false);
        var c=context(actor,id,d.entry().version());
        if (!application.canReconcile(c) || c.entry().approvedLwd()==null) throw AuthorizationService.denied();
        return application.sources(c);
    }

    @Transactional
    public Outcome command(String username,long id,String action,Command input) {
        if (!Boolean.TRUE.equals(input.confirmed()) || input.reason()==null || input.reason().isBlank()
                || input.reason().length()>2000) throw new BusinessRuleException("Cần xác nhận và nhập lý do.");
        var c=locked(username,id,input.version());
        if (Set.of("approve","reject","reroute").contains(action)) {
            if (c.task()==null || !Objects.equals(input.taskId(),c.task().id())
                    || !Objects.equals(input.taskVersion(),c.task().version())) throw stale();
        } else if (input.taskId()!=null || input.taskVersion()!=null) throw stale();
        String reason=input.reason().strip();
        if (Set.of("apply","retry","record-issue","reconcile").contains(action)) {
            if (c.entry().status()!=APPROVED) throw stale();
            if (action.equals("reconcile")) {
                application.reconcile(c);
                resolve(c,reason);
                return finish(c.actor(),id,"RECONCILED",reason,null,null);
            }
            if (!routing.operate(c.actor(),c.target(),APPLY)) throw AuthorizationService.denied();
            if (c.detail().completion().appliedAt()!=null) throw stale();
            String problem=application.problem(c);
            if ("UPCOMING".equals(problem)) throw new ConflictException(message(problem));
            if (problem!=null) return block(c,problem,reason);
            if (action.equals("record-issue") || action.equals("retry")!=c.entry().blocked()) throw stale();
            application.apply(username,c,input,reason);
            resolve(c,reason);
            finish(c.actor(),id,"EFFECTIVE",reason,null,null);
            long issue=issue(c,"RECONCILIATION_REQUIRED");
            var result=finish(c.actor(),id,"BLOCKED",reason,null,issue);
            return new Outcome(id,result.version(),result.status(),null);
        }
        if (!actions(c).actions().contains(action)) {
            if (action.equals("approve") && decide(c) && !c.entry().blocked()) {
                String problem=actions(c).problem();
                if (problem!=null) throw new ConflictException(message(problem));
            }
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
        var code=c.target().noManager()?RES_HR:RES_MANAGER;
        var route=routing.route(c.target(),code,c.author(),null,c.day());
        String snapshot=json.writeValueAsString(Map.of("author",c.author(),"employee",c.target().employee(),
                "first",code,"lwd",c.entry().proposedLwd(),
                "initial",route,"version",c.version(),"day",c.day(),"reason",reason));
        if (sql.update("""
                update workflow_requests set status='PENDING',submitted_at=clock_timestamp(),current_step_no=1,
                  routing_snapshot=?::jsonb,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status='DRAFT' and evidence_asset_id is null
                """,snapshot,c.actor().accountId(),c.id(),c.version())!=1) throw stale();
        long task=approvals.open(c,1,route,reason);
        var result=finish(c.actor(),c.id(),"SUBMITTED",reason,task,null);
        return route.candidates().isEmpty()?block(c,"NO_APPROVER"):result;
    }

    private Outcome reroute(Context c,String reason) {
        var task=c.task();
        if (RES_HR.equals(task.code()) && task.step()==1 && !c.target().noManager())
            return block(c,"AUTHORITY_CHANGED",reason);
        var route=routing.route(c.target(),task.code(),c.author(),task.prior(),c.day());
        if (route.candidates().isEmpty()) return block(c,"NO_APPROVER");
        if (task.selection()==null || route.equals(task.selection()) && !c.entry().blocked()) throw stale();
        approvals.reassign(c,route,reason);
        sql.update("""
                update workflow_issues i set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                    resolution_reason=?,version=version+1 where request_id=? and blocking and state='OPEN'
                    and code in ('NO_APPROVER','AUTHORITY_CHANGED')
                    and exists(select from audit_logs l where l.entity_type='Resignation'
                      and l.entity_id=i.request_id and l.action='RESIGNATION_BLOCKED'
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
        var at=approvals.recordDecision(c,approve,reason);
        String status=approve?"APPROVED":"REJECTED";
        boolean advance=approve && RES_MANAGER.equals(task.code());
        Route next=advance?routing.route(c.target(),RES_HR,c.author(),a.accountId(),c.day()):null;
        if (advance) approvals.open(c,2,next,reason);
        long revision=c.version();
        LocalDate effective=null;
        if (approve && !advance) {
            if (!RES_HR.equals(task.code()) || !checks.pendingEvidence(c)) throw stale();
            effective=sql.queryForObject("""
                    update resignation_requests set approved_last_working_date=proposed_last_working_date
                    where request_id=? and approved_last_working_date is null returning effective_date
                    """,LocalDate.class,c.id());
            // V5 advances the parent version on a payload change.
            revision++;
        }
        if (sql.update("""
                update workflow_requests set status=?,current_step_no=?,decided_at=?,effective_date=?,updated_at=?,
                    updated_by_id=?,version=version+1 where id=? and version=? and status='PENDING' and current_step_no=?
                """,advance?"PENDING":status,advance?2:null,advance?null:at,effective,
                at,a.accountId(),c.id(),revision,task.step())!=1) throw stale();
        var result=finish(a,c.id(),status,reason,task.id(),null);
        if (approve && !advance && !checks.evidence(c.id())) throw stale();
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
        long issue=issue(c,problem);
        var result=finish(c.actor(),c.id(),"BLOCKED",reason,null,issue);
        return new Outcome(c.id(),result.version(),result.status(),message(problem));
    }

    private long issue(Context c,String problem) {
        long issue=sql.queryForObject("""
                insert into workflow_issues(request_id,code,blocking,reason,created_by_id) values(?,?,true,?,?) returning id
                """,Long.class,c.id(),problem,message(problem),c.actor().accountId());
        touch(c);
        return issue;
    }

    private void resolve(Context c,String reason) {
        sql.update("""
                update workflow_issues i set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                 resolution_reason=?,version=version+1 where request_id=? and state='OPEN' and blocking and exists(
                  select from audit_logs l where l.entity_type='Resignation' and l.entity_id=i.request_id
                    and l.action='RESIGNATION_BLOCKED' and l.after_data#>>'{values,issue}'=i.id::text)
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
        audit.audit(a,"RESIGNATION_"+event,"Resignation",id,Map.of(),after,reason.strip());
        return result;
    }

    static String message(String problem) {
        return switch(problem) {
            case "DATE_PASSED" -> "Ngày làm việc cuối cùng không được trước ngày nghiệp vụ.";
            case "NOT_ELIGIBLE" -> "Nhân viên không đủ điều kiện nghỉ việc.";
            case "OVERLAP" -> "Đã có đơn nghỉ việc đang xử lý.";
            case "NO_APPROVER","AUTHORITY_CHANGED" -> "Không có người duyệt hợp lệ trên tuyến hiện tại.";
            case "PERSONNEL_CONFLICT" -> "Có kế hoạch nhân sự hoặc phân công tương lai xung đột.";
            case "INACTIVE_CONFLICT" -> "Cần xử lý kế hoạch tạm ngừng trước.";
            case "APPROVAL_EVIDENCE" -> "Thiếu bằng chứng duyệt.";
            case "UPCOMING" -> "Chưa đến ngày áp dụng.";
            case "OVERDUE" -> "Đã quá ngày áp dụng. Cần báo chủ sở hữu.";
            case "HR_BINDING" -> "Cần kiểm tra nhiệm kỳ và quyền Trưởng phòng Nhân sự.";
            case "RECONCILIATION_REQUIRED" -> "Chờ đối soát hợp đồng, phép và làm thêm giờ.";
            case "TEMPORAL_CONFLICT" -> "Dữ liệu nguồn đang tham chiếu kỳ trạng thái hoặc phân công cần kết thúc.";
            default -> "Cần kiểm tra trạng thái và dữ liệu nguồn.";
        };
    }
}
