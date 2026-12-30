package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.employee.dto.LifecycleTasks.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.LifecycleTaskAccess.Target;
import com.peoplebase.api.organization.service.LeadershipGuard;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.persistence.EntityManager;
import java.sql.Date;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.peoplebase.api.employee.service.LifecycleTaskAccess.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class LifecycleTaskService {
    private final JdbcTemplate sql;
    private final AuthorizationService auth;
    private final LifecycleTaskAccess permissions;
    private final EmployeeIdentityService calendar;
    private final LeadershipGuard audit;
    private final AccountService accounts;
    private final EntityManager em;
    private final Clock clock;
    private final ResignationChecks resignation;

    private static final String CASES="""
            select c.*,to_jsonb(c)::text snapshot,e.employee_code,e.first_name||' '||e.last_name employee_name
            from lifecycle_cases c join employees e on e.id=c.employee_id
            """;
    private static final String TASKS="""
            select t.*,to_jsonb(t)::text snapshot,c.employee_id,c.case_type,c.resource_date,c.resignation_request_id,
                c.status case_status,c.version case_version,e.employee_code,e.first_name||' '||e.last_name employee_name,
                p.first_name||' '||p.last_name assignee_name
            from lifecycle_tasks t join lifecycle_cases c on c.id=t.lifecycle_case_id
            join employees e on e.id=c.employee_id join employees p on p.id=t.assigned_employee_id
            """;
    private static ConflictException stale() { return new ConflictException("Nhiệm vụ hoặc hồ sơ đã thay đổi. Vui lòng tải lại."); }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Không tìm thấy nhiệm vụ hoặc hồ sơ trong phạm vi được cấp."); }
    private static long number(Map<String,Object> r,String k) { return ((Number)r.get(k)).longValue(); }
    private static Long nullableNumber(Map<String,Object> r,String k) { return r.get(k)==null?null:number(r,k); }
    private static String text(Map<String,Object> r,String k) { return Objects.toString(r.get(k),null); }
    private static String id(Map<String,Object> r,String k) { return r.get(k)==null?null:Long.toString(number(r,k)); }
    private static LocalDate date(Map<String,Object> r,String k) { return r.get(k)==null?null:((Date)r.get(k)).toLocalDate(); }
    private static Instant time(Map<String,Object> r,String k) {
        Object value=r.get(k);
        return value==null?null:value instanceof OffsetDateTime t?t.toInstant():((java.sql.Timestamp)value).toInstant();
    }
    private Map<String,Object> one(String q,Object...args) { return sql.queryForList(q,args).stream().findFirst().orElseThrow(LifecycleTaskService::missing); }
    private Map<String,Object> caseRow(long id) { return one(CASES+" where c.id=?",id); }
    private Map<String,Object> taskRow(long id) { return one(TASKS+" where t.id=?",id); }
    private Access reader(Authentication actor) {
        var a=auth.access(actor.getName());
        // Never substitute a server/default timezone for approved Settings.
        if(!a.date().equals(calendar.businessDate(clock.instant()))) throw stale();
        return a;
    }
    private static String reason(String reason) {
        if(reason==null || reason.isBlank() || reason.length()>2000) throw new BusinessRuleException("Cần nhập lý do có nội dung, tối đa 2.000 ký tự.");
        return reason.strip();
    }
    private Target target(Access a,Map<String,Object> row) { return permissions.target(a,number(row,"employee_id"),date(row,"resource_date")); }
    private boolean self(Access a,Map<String,Object> r) {
        return selfGrant(a,"view_self") && permissions.assignee(a,number(r,"assigned_account_id"),number(r,"assigned_employee_id"))
                && permissions.protectedAccess(a,target(a,r),false);
    }
    private boolean canRead(Access a,Map<String,Object> r,boolean own) { return own?self(a,r):permissions.read(a,target(a,r)); }
    private boolean independent(Access a,Map<String,Object> r) {
        return a.accountId()!=number(r,"created_by_id") && a.accountId()!=number(r,"assigned_account_id")
                && !a.accountId().equals(nullableNumber(r,"completed_by_id"))
                && !Objects.equals(a.employeeId(),number(r,"employee_id"));
    }
    private boolean authorizedCommand(Access a,Map<String,Object> task,String action) {
        var t=target(a,task);
        if(Set.of("start","progress","complete").contains(action))
            return permissions.assignee(a,number(task,"assigned_account_id"),number(task,"assigned_employee_id"))
                    && selfGrant(a,"progress_self") && permissions.protectedAccess(a,t,true);
        if(Set.of("verify","waive").contains(action)) return independent(a,task) && permissions.action(a,t,action);
        return (action.equals("cancel") || action.equals("assign"))
                && permissions.action(a,t,action.equals("assign")?"manage":action);
    }
    private boolean sourceOpen(Map<String,Object> c) {
        if(text(c,"case_type").equals("OFFBOARDING")) return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from workflow_requests where id=? and target_employee_id=? and status in ('APPROVED','COMPLETED'))
                """,Boolean.class,number(c,"resignation_request_id"),number(c,"employee_id")))
                && resignation.evidence(number(c,"resignation_request_id"));
        return sql.query("select status,actual_join_date,onboarding_closed_at from employees where id=?",(r,n)->
                LifecycleCaseEligibility.onboarding(EmployeeStatus.valueOf(r.getString(1)),r.getObject(2,LocalDate.class),
                        r.getTimestamp(3)==null?null:r.getTimestamp(3).toInstant()),number(c,"employee_id")).getFirst();
    }
    private List<String> actions(Access a,Map<String,Object> r) {
        if(!"OPEN".equals(text(r,"case_status"))) return List.of();
        String state=text(r,"status");
        if(Set.of("VERIFIED","WAIVED","CANCELLED").contains(state)) return List.of();
        var t=target(a,r);var result=new ArrayList<String>();
        if(permissions.assignee(a,number(r,"assigned_account_id"),number(r,"assigned_employee_id"))
                && selfGrant(a,"progress_self") && permissions.protectedAccess(a,t,true)) {
            if(state.equals("TODO")) result.add("start");
            if(state.equals("IN_PROGRESS")) result.addAll(List.of("progress","complete"));
        }
        if(!state.equals("DONE")) {
            if(sourceOpen(r) && permissions.action(a,t,"manage")) result.addAll(List.of("edit","assign"));
            if(permissions.action(a,t,"cancel")) result.add("cancel");
        }
        if(independent(a,r)) {
            if(state.equals("DONE") && permissions.action(a,t,"verify")) result.add("verify");
            if(permissions.action(a,t,"waive")) result.add("waive");
        }
        return List.copyOf(result);
    }
    private TaskView view(Access a,Map<String,Object> r,boolean own) {
        var state=State.valueOf(text(r,"status"));var deadline=date(r,"due_date");
        boolean overdue=deadline!=null && deadline.isBefore(a.date()) && !Set.of(State.VERIFIED,State.WAIVED,State.CANCELLED).contains(state);
        var allowed=actions(a,r);
        if(own) allowed=allowed.stream().filter(action->Set.of("start","progress","complete").contains(action)).toList();
        return new TaskView(id(r,"id"),own?null:id(r,"lifecycle_case_id"),own?null:id(r,"employee_id"),
                own?null:text(r,"employee_code"),own?null:text(r,"employee_name"),Kind.valueOf(text(r,"case_type")),own?null:id(r,"resignation_request_id"),
                text(r,"title"),text(r,"description"),own?null:id(r,"assigned_account_id"),own?null:text(r,"assignee_name"),
                deadline,(Boolean)r.get("mandatory"),state,number(r,"version"),own?null:number(r,"case_version"),text(r,"result"),
                time(r,"completed_at"),time(r,"verified_at"),time(r,"waived_at"),time(r,"cancelled_at"),overdue,own,allowed);
    }
    private boolean caseReady(long id) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from lifecycle_tasks where lifecycle_case_id=?) and not exists(
                    select from lifecycle_tasks where lifecycle_case_id=?
                    and (status not in ('VERIFIED','WAIVED','CANCELLED') or mandatory and status='CANCELLED'))
                """,Boolean.class,id,id));
    }
    private CaseView caseView(Access a,Map<String,Object> c) {
        var t=target(a,c);var commands=new ArrayList<String>();
        if("OPEN".equals(text(c,"status")) && permissions.action(a,t,"manage")) {
            if(sourceOpen(c)) commands.add("create-task");
            if(caseReady(number(c,"id"))) commands.add("complete-case");
        }
        var tasks=sql.queryForList(TASKS+" where c.id=? order by t.id",number(c,"id")).stream().map(r->view(a,r,false)).toList();
        return new CaseView(id(c,"id"),id(c,"employee_id"),text(c,"employee_code"),text(c,"employee_name"),
                Kind.valueOf(text(c,"case_type")),id(c,"resignation_request_id"),date(c,"resource_date"),text(c,"status"),
                number(c,"version"),commands,tasks);
    }
    public CaseView detail(Authentication actor,long id) {
        var a=reader(actor);var c=caseRow(id);
        if(!permissions.read(a,target(a,c))) throw missing();
        return caseView(a,c);
    }
    public CaseOptions cases(Authentication actor,long employee,Kind kind,Long resignation) {
        var a=reader(actor);
        // Retain the pinned scope date after employment has ended.
        var existing=sql.queryForList(CASES+" where c.employee_id=? and c.case_type=? and c.resignation_request_id is not distinct from ? order by c.id",
                employee,kind.name(),resignation);
        if(!existing.isEmpty()) {
            var visible=existing.stream().filter(c->permissions.read(a,target(a,c))).map(c->caseView(a,c)).toList();
            if(visible.isEmpty()) throw AuthorizationService.denied();
            return new CaseOptions(false,visible);
        }
        var source=source(employee,kind,resignation,a.date());
        var target=permissions.target(a,employee,(LocalDate)source.get("date"));
        if(!permissions.read(a,target)) throw AuthorizationService.denied();
        return new CaseOptions((Boolean)source.get("eligible") && permissions.action(a,target,"manage"),List.of());
    }
    public Page tasks(Authentication actor,boolean own,String search,State state,int page,int size) {
        if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) throw new BusinessRuleException("Phân trang không hợp lệ.");
        var a=reader(actor);
        if(own?!selfGrant(a,"view_self"):!a.has(PREFIX+"view")) throw AuthorizationService.denied();
        String filter=search==null?"":search.strip().toLowerCase(Locale.ROOT);
        if(filter.length()>150) throw new BusinessRuleException("Tìm kiếm tối đa 150 ký tự.");
        var visible=sql.queryForList(TASKS+(own?" where t.assigned_account_id=?":"")+" order by t.due_date nulls last,t.id",
                own?new Object[]{a.accountId()}:new Object[]{}).stream().filter(r->canRead(a,r,own))
                .filter(r->text(r,"title").toLowerCase(Locale.ROOT).contains(filter))
                .filter(r->state==null || state.name().equals(text(r,"status"))).map(r->view(a,r,own)).toList();
        return new Page(visible.stream().skip((long)page*size).limit(size).toList(),visible.size(),
                visible.stream().filter(t->Set.of(State.TODO,State.IN_PROGRESS,State.DONE).contains(t.status())).count(),
                visible.stream().filter(TaskView::overdue).count(),visible.stream().filter(t->t.status()==State.VERIFIED || t.status()==State.WAIVED).count(),
                page,size,a.date());
    }
    public TaskDetail task(Authentication actor,long id,boolean own) {
        var a=reader(actor);var r=taskRow(id);
        if(!canRead(a,r,own)) throw missing();
        var events=sql.queryForList("""
                select *,after_data->>'result' event_result,before_data->>'status' previous_status,after_data->>'status' resulting_status,
                    before_data->>'assigned_account_id' previous_assignee,after_data->>'assigned_account_id' resulting_assignee
                from lifecycle_task_events where task_id=? order by task_version
                """,id).stream()
                .map(e->new EventView(own?id(e,"task_version"):id(e,"id"),text(e,"action"),time(e,"occurred_at"),own?null:id(e,"actor_id"),
                        own && number(e,"actor_id")!=a.accountId()?null:text(e,"reason"),text(e,"event_result"),
                        nullableNumber(e,"task_version"),own?null:number(e,"case_version"),text(e,"previous_status"),text(e,"resulting_status"),
                        own?null:text(e,"previous_assignee"),own?null:text(e,"resulting_assignee"))).toList();
        return new TaskDetail(view(a,r,own),events);
    }
    public List<Assignee> assignees(Authentication actor,long caseId,String search) {
        var a=reader(actor);var c=caseRow(caseId);var t=target(a,c);
        if(!permissions.action(a,t,"manage")) throw AuthorizationService.denied();
        String filter=search==null?"":search.strip().toLowerCase(Locale.ROOT);
        if(filter.length()>150) throw new BusinessRuleException("Tìm kiếm tối đa 150 ký tự.");
        return sql.queryForList("""
                select u.id,e.id employee_id,e.first_name||' '||e.last_name name,e.employee_code from user_accounts u
                join employees e on e.id=u.employee_id where u.status='ACTIVE' and u.account_type='MEMBER' and e.status='ACTIVE'
                order by e.employee_code
                """).stream().filter(r->(text(r,"name")+" "+text(r,"employee_code")).toLowerCase(Locale.ROOT).contains(filter))
                .filter(r->permissions.eligibleAssignee(a,t,number(r,"id"))).limit(30)
                .map(r->new Assignee(id(r,"id"),id(r,"employee_id"),text(r,"name"),text(r,"employee_code"))).toList();
    }

    private Map<String,Object> source(long employee,Kind kind,Long resignation,LocalDate today) {
        if((kind==Kind.OFFBOARDING)!=(resignation!=null)) throw new BusinessRuleException("Nguồn hồ sơ không phù hợp loại checklist.");
        var e=one("select status,actual_join_date,onboarding_closed_at from employees where id=?",employee);
        if(kind==Kind.ONBOARDING) return Map.of("date",today,"eligible",LifecycleCaseEligibility.onboarding(
                EmployeeStatus.valueOf(text(e,"status")),date(e,"actual_join_date"),time(e,"onboarding_closed_at")));
        var w=one("""
                select r.target_employee_id,w.status,r.approved_last_working_date from resignation_requests r
                join workflow_requests w on w.id=r.request_id where r.request_id=?
                """,resignation);
        var anchor=date(w,"approved_last_working_date");
        return Map.of("date",anchor==null?today:anchor.isBefore(today)?anchor:today,
                "eligible",LifecycleCaseEligibility.offboarding(employee,number(w,"target_employee_id"),WorkflowRequestStatus.valueOf(text(w,"status")))
                        && this.resignation.evidence(resignation));
    }
    private record Locked(Access actor,EmployeeIdentityService.BusinessDateContext day) {}
    private Locked lock(Authentication actor,long employee,Long resignation,Long assignee) {
        // Same workflow-first ordering as Resignation; case/task locks always come last.
        if(resignation!=null) sql.queryForList("select id from workflow_requests where id=? for update",resignation);
        PersonnelChangeApplication.lockPlans(sql,employee);
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update");
        var initial=auth.access(actor.getName());
        sql.queryForList("""
                select id from employees where id=? or id=? or id in (select employee_id from user_accounts where id=?)
                order by id for update
                """,employee,initial.employeeId(),assignee);
        sql.queryForList("""
                select id from user_accounts where employee_id=? or id=? or id=? order by id for update
                """,employee,initial.accountId(),assignee);
        var day=calendar.lockBusinessDate(clock);
        audit.lockPersonnelHierarchy();
        em.clear();var a=auth.access(actor.getName());
        if(!a.date().equals(day.date()) || !a.date().equals(calendar.businessDate(clock.instant()))) throw stale();
        if(!(actor.getDetails() instanceof TokenIdentity token) || !a.accountId().equals(token.accountId()))
            throw new UnauthorizedException("Phiên đăng nhập không hợp lệ.");
        try { var session=accounts.sessionForToken(token);
            if(!actor.getName().equals(session.username()) || session.inactive()) throw AuthorizationService.denied();
        } catch(org.springframework.security.core.userdetails.UsernameNotFoundException revoked) {
            throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
        }
        return new Locked(a,day);
    }
    private Map<String,Object> lockCase(long id) {
        sql.queryForList("select id from lifecycle_cases where id=? for update",id);return caseRow(id);
    }
    private void requireOpen(Map<String,Object> c) { if(!"OPEN".equals(text(c,"status"))) throw stale(); }
    private long advanceCase(long id,long actor) {
        return sql.queryForObject("""
                update lifecycle_cases set version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=? returning version
                """,Long.class,actor,id);
    }
    private void event(Locked l,Map<String,Object> c,Map<String,Object> task,String action,String before,String reason) {
        long caseId=number(c,"id"),caseVersion=number(c,"version");
        Long taskId=task==null?null:number(task,"id"),taskVersion=task==null?null:number(task,"version");
        Long ev=sql.queryForObject("""
                insert into lifecycle_task_events(lifecycle_case_id,task_id,case_version,task_version,action,actor_id,
                    business_date,settings_id,reason,before_data,after_data) values(?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb) returning id
                """,Long.class,caseId,taskId,caseVersion,taskVersion,action,l.actor().accountId(),l.day().date(),l.day().settingsId(),
                reason,before,task==null?text(c,"snapshot"):text(task,"snapshot"));
        try {
            audit.audit(l.actor(),"LIFECYCLE_"+action,task==null?"LifecycleCase":"LifecycleTask",task==null?caseId:taskId,Map.of(),
                    Map.of("event",ev.toString(),"case",Long.toString(caseId),"caseVersion",Long.toString(caseVersion)),reason);
        } catch(jakarta.persistence.PersistenceException failure) {
            throw new ConflictException("Không thể ghi nhật ký nhiệm vụ. Toàn bộ giao dịch đã được hủy.");
        }
    }
    private Receipt receipt(Map<String,Object> c,Map<String,Object> task) {
        return receipt(c,task,false);
    }
    private Receipt receipt(Map<String,Object> c,Map<String,Object> task,boolean own) {
        return new Receipt(task==null?id(c,"id"):id(task,"id"),own?null:id(c,"id"),task==null?number(c,"version"):number(task,"version"),
                own?null:number(c,"version"),task==null?text(c,"status"):text(task,"status"));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt createCase(Authentication actor,CreateCase input) {
        var l=lock(actor,input.employeeId(),input.resignationId(),null);
        var source=source(input.employeeId(),input.kind(),input.resignationId(),l.day().date());
        if(!permissions.action(l.actor(),permissions.target(l.actor(),input.employeeId(),(LocalDate)source.get("date")),"manage"))
            throw AuthorizationService.denied();
        if(!(Boolean)source.get("eligible")) throw stale();
        String reason=reason(input.reason());
        Long id=sql.queryForObject("""
                insert into lifecycle_cases(employee_id,case_type,resignation_request_id,resource_date,created_by_id,updated_by_id)
                values(?,?,?,?,?,?) returning id
                """,Long.class,input.employeeId(),input.kind().name(),input.resignationId(),source.get("date"),l.actor().accountId(),l.actor().accountId());
        var c=caseRow(id);event(l,c,null,"CASE_CREATED",null,reason);return receipt(c,null);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt saveTask(Authentication actor,long caseId,Long taskId,SaveTask input) {
        var initial=caseRow(caseId);var l=lock(actor,number(initial,"employee_id"),nullableNumber(initial,"resignation_request_id"),input.assigneeId());
        var c=lockCase(caseId);
        if(!permissions.action(l.actor(),target(l.actor(),c),"manage")) throw AuthorizationService.denied();
        requireOpen(c);
        if(!sourceOpen(c) || taskId==null && number(c,"version")!=input.version()) throw stale();
        if(!permissions.eligibleAssignee(l.actor(),target(l.actor(),c),input.assigneeId())) throw AuthorizationService.denied();
        if(input.title()==null || input.title().isBlank() || input.title().length()>150 || input.description()!=null && input.description().length()>2000
                || input.mandatory()==null || input.dueDate()!=null && input.dueDate().getYear()>9999) throw new BusinessRuleException("Nội dung nhiệm vụ không hợp lệ.");
        String reason=reason(input.reason()),before=null;
        if(taskId==null) taskId=sql.queryForObject("""
                insert into lifecycle_tasks(lifecycle_case_id,title,description,assigned_account_id,assigned_employee_id,due_date,mandatory,
                    created_by_id,updated_by_id) select ?,?,?,u.id,u.employee_id,?,?,?,? from user_accounts u where u.id=? returning id
                """,Long.class,caseId,input.title().strip(),input.description(),input.dueDate(),input.mandatory(),l.actor().accountId(),l.actor().accountId(),input.assigneeId());
        else {
            sql.queryForList("select id from lifecycle_tasks where id=? and lifecycle_case_id=? for update",taskId,caseId);
            var old=taskRow(taskId);
            if(number(old,"lifecycle_case_id")!=caseId || number(old,"version")!=input.version()
                    || !Set.of("TODO","IN_PROGRESS").contains(text(old,"status"))) throw stale();
            if(Boolean.TRUE.equals(old.get("mandatory")) && !input.mandatory())
                throw new BusinessRuleException("Không thể chuyển nhiệm vụ bắt buộc thành tùy chọn.");
            before=text(old,"snapshot");
            sql.update("""
                    update lifecycle_tasks set title=?,description=?,assigned_account_id=?,assigned_employee_id=(select employee_id from user_accounts where id=?),
                        due_date=?,mandatory=?,version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=?
                    """,input.title().strip(),input.description(),input.assigneeId(),input.assigneeId(),input.dueDate(),input.mandatory(),l.actor().accountId(),taskId);
        }
        advanceCase(caseId,l.actor().accountId());c=caseRow(caseId);var task=taskRow(taskId);
        event(l,c,task,before==null?"CREATED":"EDITED",before,reason);return receipt(c,task);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt command(Authentication actor,long id,String action,Command input) {
        var initial=taskRow(id);long caseId=number(initial,"lifecycle_case_id");
        var l=lock(actor,number(initial,"employee_id"),nullableNumber(initial,"resignation_request_id"),
                input.assigneeId()==null?number(initial,"assigned_account_id"):input.assigneeId());
        var c=lockCase(caseId);
        sql.queryForList("select id from lifecycle_tasks where id=? for update",id);var task=taskRow(id);
        if(!authorizedCommand(l.actor(),task,action)) throw AuthorizationService.denied();
        requireOpen(c);
        if(number(task,"version")!=input.version() || !Boolean.TRUE.equals(input.confirmed())) throw stale();
        if(!actions(l.actor(),task).contains(action)) throw AuthorizationService.denied();
        if(!Set.of("progress","complete").contains(action) && input.result()!=null
                || !action.equals("assign") && input.assigneeId()!=null) throw new BusinessRuleException("Trường lệnh không phù hợp hành động.");
        String reason=reason(input.reason()),before=text(task,"snapshot");
        String state=switch(action) { case "start"->"IN_PROGRESS";case "complete"->"DONE";case "verify"->"VERIFIED";
            case "waive"->"WAIVED";case "cancel"->"CANCELLED";default->text(task,"status"); };
        switch(action) {
            case "progress","complete" -> {
                if(input.result()==null || input.result().isBlank() || input.result().length()>2000) throw new BusinessRuleException("Cần nhập kết quả thực hiện, tối đa 2.000 ký tự.");
                sql.update("""
                        update lifecycle_tasks set result=?,completed_by_id=case when ?='DONE' then ? else null end,
                            completed_at=case when ?='DONE' then clock_timestamp() else null end,
                            status=?,version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=?
                        """,input.result().strip(),state,l.actor().accountId(),state,state,l.actor().accountId(),id);
            }
            case "assign" -> {
                if(input.assigneeId()==null || input.assigneeId()==number(task,"assigned_account_id")
                        || !permissions.eligibleAssignee(l.actor(),target(l.actor(),c),input.assigneeId())) throw AuthorizationService.denied();
                // Keep prior progress and its author in immutable events; the new assignee must claim completion.
                sql.update("""
                        update lifecycle_tasks set assigned_account_id=?,assigned_employee_id=(select employee_id from user_accounts where id=?),
                            version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=?
                        """,input.assigneeId(),input.assigneeId(),l.actor().accountId(),id);
            }
            default -> {
                String columns=switch(action) {
                    case "verify"->",verified_by_id=?,verified_at=clock_timestamp()";
                    case "waive"->",waived_by_id=?,waived_at=clock_timestamp(),waiver_reason=?";
                    case "cancel"->",cancelled_by_id=?,cancelled_at=clock_timestamp(),cancellation_reason=?";
                    default->"";
                };
                var args=new ArrayList<Object>(List.of(state,l.actor().accountId()));
                if(!columns.isEmpty()) { args.add(l.actor().accountId());if(!action.equals("verify")) args.add(reason); }
                args.add(id);
                sql.update("update lifecycle_tasks set status=?,version=version+1,updated_by_id=?,updated_at=clock_timestamp()"+columns+" where id=?",args.toArray());
            }
        }
        advanceCase(caseId,l.actor().accountId());c=caseRow(caseId);task=taskRow(id);
        String eventAction=switch(action) {case "start"->"STARTED";case "progress"->"PROGRESS";case "complete"->"COMPLETED";
            case "assign"->"ASSIGNED";case "verify"->"VERIFIED";case "waive"->"WAIVED";case "cancel"->"CANCELLED";default->throw new IllegalArgumentException();};
        event(l,c,task,eventAction,before,reason);return receipt(c,task,Set.of("start","progress","complete").contains(action));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt completeCase(Authentication actor,long id,Command input) {
        var c=caseRow(id);var l=lock(actor,number(c,"employee_id"),nullableNumber(c,"resignation_request_id"),null);
        c=lockCase(id);
        if(!permissions.action(l.actor(),target(l.actor(),c),"manage")) throw AuthorizationService.denied();
        requireOpen(c);
        if(!Boolean.TRUE.equals(input.confirmed()) || number(c,"version")!=input.version() || !caseReady(id)) throw stale();
        if(input.assigneeId()!=null || input.result()!=null) throw new BusinessRuleException("Lệnh hoàn tất checklist không nhận người được giao hoặc kết quả nhiệm vụ.");
        String before=text(c,"snapshot"),reason=reason(input.reason());
        sql.update("""
                update lifecycle_cases set status='COMPLETED',version=version+1,updated_by_id=?,updated_at=clock_timestamp(),
                    completed_by_id=?,completed_at=clock_timestamp() where id=?
                """,l.actor().accountId(),l.actor().accountId(),id);
        c=caseRow(id);event(l,c,null,"CASE_COMPLETED",before,reason);return receipt(c,null);
    }
}
