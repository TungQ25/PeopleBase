package com.peoplebase.api.leave.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.attendance.service.WorkCalendarDateLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Approver;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Review;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Step;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.*;
import com.peoplebase.api.leave.service.LeaveApprovalAuthority.*;
import com.peoplebase.api.leave.service.LeaveSettlementService.Kind;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

import static com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Operation.*;

@Service
@Validated
@Transactional
@RequiredArgsConstructor
public class LeaveWorkflowService {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final ScheduleAssignmentEmployeeLock employees;
    private final WorkCalendarDateLock calendarDates;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final LeaveRequestService requests;
    private final LeaveRequestSources sources;
    private final LeaveSettlementService settlements;
    private final LeaveApprovalAuthority authority;
    private final EntityManager em;

    private record State(long id, long original, long requester, String type, String status, long version) {
        boolean cancellation() { return id!=original; }
    }
    private record Action(Long employee, State state, Access actor, Command input, BusinessDateContext time,
                          List<LocalDate> dates) {
        long id() { return state.id(); }
        long actorId() { return actor.accountId(); }
        Timestamp at() { return Timestamp.from(time.checkedAt()); }
        String reason() { return input.reason().trim(); }
    }

    public Result act(Long employee, Long workflow, @NotNull @Valid Command input, String username) {
        if ((input.operation()==REROUTE)!=(input.alternateAccountId()!=null))
            throw new BusinessRuleException("Chỉ định tài khoản thay thế khi đổi người duyệt.");
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        employees.lock(employee);
        var state = lock(workflow,employee);
        var dates = new ArrayList<>(requests.stored(state.original()).stream().map(s -> s.detail().date()).distinct().toList());
        dates.forEach(calendarDates::lock);
        var time = calendar.lockBusinessDate(clock);
        dates.addFirst(time.date());
        var action = new Action(employee,state,auth.access(username),input,time,dates);
        if (action.actorId()!=actor.accountId()) throw AuthorizationService.denied();
        authorize(action);
        var prior = replay(action);
        if (prior!=null) return prior;
        if (state.version()!=input.expectedVersion()) throw new ConflictException("Phiên bản đơn đã thay đổi.");
        long resultId = workflow;
        switch (input.operation()) {
            case WITHDRAW -> withdraw(action);
            case REQUEST_CANCEL -> resultId = requestCancellation(action);
            case REROUTE -> reroute(action,current(action));
            case APPROVE, REJECT -> decide(action,current(action));
        }
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(actor.accountId())) throw AuthorizationService.denied();
        authorize(new Action(employee,state,fresh,input,time,dates));
        var now = calendar.lockBusinessDate(clock);
        if (!time.settingsId().equals(now.settingsId()) || !time.date().equals(now.date()))
            throw new ConflictException("Ngày nghiệp vụ hoặc cấu hình đã thay đổi.");
        if (input.operation()==REQUEST_CANCEL || state.cancellation() && input.operation()==APPROVE)
            requireFuture(state.original(),now);
        return record(action,resultId);
    }

    private State lock(long id, Long employee) {
        return jdbc.query("""
                select w.id,coalesce(c.original_leave_request_id,w.id),w.requester_id,w.request_type,w.status,w.version
                from workflow_requests w left join leave_cancellation_requests c on c.request_id=w.id
                where w.id=? and w.target_employee_id=? and w.request_type in ('LEAVE','LEAVE_CANCELLATION')
                for update of w
                """,(rs,n) -> new State(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getString(4),rs.getString(5),rs.getLong(6)),
                id,employee).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn."));
    }

    private void authorize(Action a) {
        boolean self = a.employee().equals(a.actor().employeeId());
        var op = a.input().operation();
        if (op==WITHDRAW || op==REQUEST_CANCEL) {
            if (a.state().cancellation() || (!self && a.actorId()!=a.state().requester())) throw AuthorizationService.denied();
            if (self && op==WITHDRAW && !auth.canSelf(a.actor(),"leave.create",a.employee()))
                throw AuthorizationService.denied();
            for (var date : a.dates()) {
                if (!self) sources.authorize(a.actor(),a.employee(),date);
                if (op==REQUEST_CANCEL && !auth.canEmployee(a.actor(),"leave.cancel_request","leave.request_protected",a.employee(),date))
                    throw AuthorizationService.denied();
            }
            return;
        }
        if (self || a.actorId()==a.state().requester()) throw AuthorizationService.denied();
        String permission = switch (op) {
            case REROUTE -> "leave.reroute";
            case REJECT -> "leave.reject";
            default -> a.state().cancellation() ? "leave.cancel_approve" : null;
        };
        for (var date : a.dates()) {
            if (permission!=null) {
                if (!auth.canEmployee(a.actor(),permission,"leave.approve_protected",a.employee(),date)) throw AuthorizationService.denied();
            } else if (!auth.canEmployee(a.actor(),"leave.approve_hr","leave.approve_protected",a.employee(),date)
                    && !auth.canEmployee(a.actor(),"leave.approve_manager","leave.approve_protected",a.employee(),date))
                throw AuthorizationService.denied();
        }
    }

    private Task current(Action a) {
        return task(a.id(),true).orElseThrow(() -> new ConflictException("Đơn không còn bước chờ duyệt."));
    }

    private Optional<Task> task(long workflowId, boolean lock) {
        return jdbc.query("""
                select t.id,t.step_no,t.step_code,p.id,p.code,t.assigned_to_id,
                    exists(select from approval_routing_events e where e.task_id=t.id and e.to_account_id=t.assigned_to_id)
                from approval_tasks t join workflow_requests w on w.id=t.request_id and w.current_step_no=t.step_no
                join permissions p on p.id=t.required_permission_id
                where w.id=? and w.status='PENDING' and t.status='PENDING'
                """+(lock?" for update of t":""),(rs,n) -> new Task(rs.getLong(1),rs.getInt(2),rs.getString(3),rs.getLong(4),
                rs.getString(5),rs.getObject(6,Long.class),rs.getBoolean(7)),workflowId).stream().findFirst();
    }

    Optional<Review> review(Access actor,long employee,long original,Step step,BusinessDateContext time,boolean includeCandidates) {
        if (Objects.equals(actor.employeeId(),employee) || step.mine()) return Optional.empty();
        boolean cancellation = "CANCELLATION".equals(step.code());
        if (!actor.has("leave.reroute") && !actor.has("leave.reject") && !actor.has("leave.approve_manager")
                && !actor.has("leave.approve_hr") && !actor.has("leave.cancel_approve")) return Optional.empty();
        var task = task(step.workflowId(),false).orElse(null);
        if (task==null) return Optional.empty();
        var requester = jdbc.queryForObject("select requester_id from workflow_requests where id=?",Long.class,step.workflowId());
        var dates = new ArrayList<>(requests.stored(original).stream().map(s -> s.detail().date()).distinct().toList());
        dates.addFirst(time.date());
        boolean assigned = Objects.equals(task.assigned(),actor.accountId()) || cancellation && task.assigned()==null;
        boolean approve = assigned && qualifies(actor,task,requester,employee,dates,false,task.alternate());
        boolean reject = assigned && qualifies(actor,task,requester,employee,dates,true,task.alternate());
        String blocker = approve && step.blocked() ? "Đơn còn vấn đề chặn duyệt." : null;
        if (approve && cancellation && blocker==null) blocker=cancellationBlocker(original,time);
        var dispatcher = !cancellation && dates.stream().allMatch(date ->
                auth.canEmployee(actor,"leave.reroute","leave.approve_protected",employee,date));
        boolean reroute = dispatcher && (task.assigned()==null || !accounts.findById(task.assigned()).map(account ->
                qualifies(account.getUsername(),task,requester,employee,dates,task.alternate())).orElse(false));
        if (!approve && !reject && !reroute) return Optional.empty();
        var originalApprover = jdbc.queryForObject("select original_approver_id from approval_tasks where id=?",Long.class,task.id());
        List<Approver> candidates = reroute && includeCandidates ? jdbc.query("""
                select a.id,a.username,a.employee_id,concat_ws(' ',e.first_name,e.last_name)
                from user_accounts a left join employees e on e.id=a.employee_id
                where a.status='ACTIVE' and a.id not in (?,?) and a.id<>coalesce(cast(? as bigint),-1)
                    and (a.employee_id is null or a.employee_id<>?) order by a.id
                """,(rs,n) -> {
            long id=rs.getLong(1);
            if (!qualifies(rs.getString(2),task,requester,employee,dates,true)) return null;
            var target=rs.getObject(3,Long.class);
            var label=target!=null && auth.canEmployee(actor,"account.view","account.manage_protected",target,time.date())
                    ? rs.getString(4) : null;
            return new Approver(id,label);
        },actor.accountId(),requester,task.assigned(),employee).stream().filter(Objects::nonNull).toList() : List.of();
        return Optional.of(new Review(step.workflowId(),approve && blocker==null,reject,reroute,blocker,originalApprover,candidates));
    }

    private boolean qualifies(String username,Task task,long requester,long employee,List<LocalDate> dates,boolean alternate) {
        try {
            return qualifies(auth.access(username),task,requester,employee,dates,false,alternate);
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private boolean qualifies(Access actor,Task task,long requester,long employee,List<LocalDate> dates,boolean reject,boolean alternate) {
        try {
            authority.qualify(actor,task,requester,employee,dates,reject,alternate);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private void withdraw(Action a) {
        if (!Set.of("PENDING","DRAFT").contains(a.state().status()))
            throw new ConflictException("Chỉ được rút đơn nháp hoặc chờ duyệt.");
        closeTasks(a);
        cancel(a.id(),a);
        if ("PENDING".equals(a.state().status())) settlements.settle(a.id(),a.employee(),a.actorId(),a.input(),Kind.RELEASE);
    }

    private void cancel(long id, Action a) {
        jdbc.update("""
                update workflow_requests set status='CANCELLED',current_step_no=null,decided_at=null,
                    cancelled_at=?,cancellation_reason=?,updated_by_id=?,updated_at=current_timestamp,version=version+1 where id=?
                """,a.at(),a.reason(),a.actorId(),id);
    }

    private void requireFuture(long original, BusinessDateContext now) {
        var blocker = cancellationBlocker(original,now);
        if (blocker!=null) throw new ConflictException(blocker);
    }

    String cancellationBlocker(long original, BusinessDateContext now) {
        var start = jdbc.queryForObject("""
                select min((s.work_date+r.start_time) at time zone s.business_timezone)
                from leave_request_days d join scheduled_shifts s on s.id=d.scheduled_shift_id
                join shift_revisions r on r.id=s.shift_revision_id where d.request_id=?
                """,Timestamp.class,original);
        if (start==null || !now.checkedAt().isBefore(start.toInstant()))
            return "Đơn đã bắt đầu. Cần thực hiện hiệu chỉnh có đối soát.";
        return consumptionBlocker(original);
    }

    void requireUnconsumed(long original) {
        var blocker = consumptionBlocker(original);
        if (blocker!=null) throw new ConflictException(blocker);
    }

    String consumptionBlocker(long original) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from attendance_results where approved_leave_request_id=?)
                  or exists(select from payroll_source_references where leave_request_id=?)
                  or %s
                  or exists(select from overtime_issues where leave_request_id=?)
                  or exists(select from attendance_issues where leave_request_id=? and leave_revision is null)
                  or exists(select from leave_current_days d join scheduled_shifts s on s.id=d.scheduled_shift_id
                     join attendance_cycle_schedules cs on cs.schedule_id=s.schedule_id and cs.effective_period @> d.work_date
                     join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> d.work_date
                     where d.request_id=? and p.state='FINALIZED')
                """.formatted(kpiReferences.leave("?")),Boolean.class,original,original,original,original,original,original)))
            return "Đơn có dữ liệu liên kết cần đối soát trước khi hủy.";
        return null;
    }

    private long requestCancellation(Action a) {
        if (!"APPROVED".equals(a.state().status())) throw new ConflictException("Chỉ đề nghị hủy đơn đã duyệt.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from leave_cancellation_requests where original_leave_request_id=? and blocks_cancellation)
                """,Boolean.class,a.id())))
            throw new ConflictException("Đơn đã có yêu cầu hủy đang chờ duyệt.");
        requireFuture(a.id(),a.time());
        long id = jdbc.queryForObject("""
                insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                values (?,'LEAVE_CANCELLATION',?,?,?,?) returning id
                """,Long.class,"LC-"+a.input().requestKey(),a.actorId(),a.employee(),a.reason(),a.actorId());
        jdbc.update("insert into leave_cancellation_requests(request_id,employee_id,original_leave_request_id) values (?,?,?)",
                id,a.employee(),a.id());
        long permission = jdbc.queryForObject("select id from permissions where code='leave.cancel_approve'",Long.class);
        jdbc.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,routing_business_date,status)
                values (?,1,'CANCELLATION',?,?,'PENDING')
                """,id,permission,a.time().date());
        var route = new RoutingSnapshot(1,List.of(new ApprovalStep(1,"CANCELLATION",permission,null,"PERMISSION_QUEUE")),
                false,null,null,null,null,"LEAVE_CANCELLATION");
        jdbc.update("""
                update workflow_requests set status='PENDING',current_step_no=1,routing_snapshot=cast(? as jsonb),
                    submitted_at=?,version=version+1 where id=?
                """,json.writeValueAsString(route),a.at(),id);
        return id;
    }

    private void reroute(Action a, Task task) {
        Long target = a.input().alternateAccountId();
        if (target.equals(task.assigned()) || target.equals(a.actorId()) || a.state().cancellation())
            throw new ConflictException("Người thay thế không hợp lệ.");
        if (task.assigned()!=null) {
            var current = accounts.lockById(task.assigned()).orElseThrow(AuthorizationService::denied);
            try {
                authority.qualify(auth.access(current.getUsername()),task,a.state().requester(),a.employee(),a.dates(),
                        false,task.alternate());
                throw new ConflictException("Người duyệt hiện tại vẫn đủ điều kiện.");
            } catch (AccessDeniedException unavailable) {
                // Only an unavailable or no longer authorized assignee may be replaced.
            }
        }
        var account = accounts.lockById(target).orElseThrow(AuthorizationService::denied);
        var candidate = auth.access(account.getUsername());
        var proof = authority.qualify(candidate,task,a.state().requester(),a.employee(),a.dates(),false,true);
        jdbc.update("""
                insert into approval_routing_events(task_id,request_id,from_account_id,to_account_id,actor_id,
                    business_date,reason,occurred_at,authorization_snapshot) values (?,?,?,?,?,?,?,?,cast(? as jsonb))
                """,task.id(),a.id(),task.assigned(),target,a.actorId(),a.time().date(),a.reason(),a.at(),proof.snapshot());
        jdbc.update("update approval_tasks set assigned_to_id=?,assigned_at=?,version=version+1,updated_by_id=? where id=?",
                target,a.at(),a.actorId(),task.id());
        resolveIssue(a,"LEAVE_"+task.code()+"_UNAVAILABLE");
        jdbc.update("update workflow_requests set version=version+1,updated_by_id=?,updated_at=current_timestamp where id=?",
                a.actorId(),a.id());
    }

    private void decide(Action a, Task task) {
        boolean approve = a.input().operation()==APPROVE;
        boolean cancellation = a.state().cancellation();
        if (!(cancellation && task.assigned()==null) && !a.actor().accountId().equals(task.assigned()))
            throw AuthorizationService.denied();
        var proof = authority.qualify(a.actor(),task,a.state().requester(),a.employee(),a.dates(),!approve,task.alternate());
        boolean manager = "MANAGER".equals(task.code());
        if (approve && Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from workflow_issues where request_id=? and blocking and state='OPEN'
                    and not (? and code='LEAVE_HR_UNAVAILABLE'))
                """,Boolean.class,a.id(),manager))) throw new ConflictException("Đơn còn vấn đề chặn duyệt.");
        long original = a.state().original();
        if (approve && cancellation) {
            if (!"APPROVED".equals(lock(original,a.employee()).status())) throw new ConflictException("Đơn gốc đã thay đổi.");
            requireFuture(original,a.time());
        } else if (approve && !manager) {
            var slots = requests.stored(original);
            var verified = sources.resolve(a.employee(),a.actor(),a.time(),
                    slots.stream().map(LeaveRequestSources.Slot::detail).toList(),new LinkedHashSet<>(),original);
            if (slots.isEmpty() || !slots.equals(verified)) throw new ConflictException("Nguồn lịch đã thay đổi.");
        }
        var live = auth.access(accounts.getReferenceById(a.actorId()).getUsername());
        if (!proof.equals(authority.qualify(live,task,a.state().requester(),a.employee(),a.dates(),!approve,task.alternate())))
            throw new ConflictException("Nguồn quyền đã thay đổi trong lúc quyết định.");
        long decision = writeDecision(a,task,proof,approve);
        if (approve && manager) {
            if (jdbc.update("""
                    update approval_tasks set status='PENDING',version=version+1,updated_by_id=?
                    where request_id=? and step_no=? and status='WAITING' and step_code='HR'
                    """,a.actorId(),a.id(),task.step()+1)!=1) throw new ConflictException("Thiếu bước HR.");
            jdbc.update("update workflow_requests set current_step_no=?,version=version+1,updated_by_id=?,updated_at=current_timestamp where id=?",
                    task.step()+1,a.actorId(),a.id());
            return;
        }
        if (!approve) closeTasks(a);
        jdbc.update("""
                update workflow_requests set status=?,decided_at=?,current_step_no=null,version=version+1,
                    updated_by_id=?,updated_at=current_timestamp where id=?
                """,approve ? "APPROVED" : "REJECTED",a.at(),a.actorId(),a.id());
        if (approve) {
            jdbc.update("""
                    insert into leave_approval_evidence(request_id,employee_id,request_type,decision_id,approved_at,original_leave_request_id)
                    values (?,?,?,?,?,?)
                    """,a.id(),a.employee(),a.state().type(),decision,a.at(),cancellation ? original : null);
            if (cancellation) cancel(original,a);
            reconcileAttendance(original, a.actorId(), a.input().reason());
        }
        if (!cancellation || approve)
            settlements.settle(original,a.employee(),a.actorId(),a.input(),cancellation ? Kind.REFUND : approve ? Kind.CONSUME : Kind.RELEASE);
    }

    void reconcileAttendance(long request, long actor, String reason) {
        jdbc.update("""
                update attendance_issues i set state='RESOLVED',resolution='SOURCE_RESOLVED',
                    resolution_reason=?,resolved_by_id=?,resolved_at=clock_timestamp()
                where i.leave_request_id=? and i.state='OPEN' and leave_conflict_removed(i,?)
                """, reason.strip(), actor, request, actor);
        jdbc.queryForObject("select record_leave_conflicts(null,?,?)", Integer.class, request, actor);
    }

    private long writeDecision(Action a, Task task, Evidence evidence, boolean approve) {
        var proof = evidence.action();
        jdbc.update("""
                update approval_tasks set status=?,assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,
                    updated_at=current_timestamp,updated_by_id=?,version=version+1 where id=?
                """,approve ? "APPROVED" : "REJECTED",a.actorId(),a.at(),a.at(),a.actorId(),task.id());
        return jdbc.queryForObject("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,cast(? as jsonb)) returning id
                """,Long.class,task.id(),a.id(),a.state().requester(),a.state().type(),a.employee(),a.actorId(),
                approve ? "APPROVE" : "REJECT",a.at(),a.time().date(),a.reason(),"leave:"+a.input().requestKey(),
                task.permissionId(),evidence.protectedPermission(),proof.source(),proof.scope(),proof.grant(),
                proof.role(),proof.placement(),proof.level(),evidence.snapshot());
    }

    private void resolveIssue(Action a, String code) {
        jdbc.update("""
                update workflow_issues set state='RESOLVED',resolved_at=?,resolved_by_id=?,resolution_reason=?,version=version+1
                where request_id=? and state='OPEN' and code=?
                """,a.at(),a.actorId(),a.reason(),a.id(),code);
    }

    private void closeTasks(Action a) {
        jdbc.update("""
                update approval_tasks set status='CANCELLED',version=version+1,updated_by_id=?,updated_at=current_timestamp
                where request_id=? and status in ('PENDING','WAITING')
                """,a.actorId(),a.id());
        for (String code : List.of("LEAVE_MANAGER_UNAVAILABLE","LEAVE_HR_UNAVAILABLE","LEAVE_CEO_MANAGER_HR_UNAVAILABLE"))
            resolveIssue(a,code);
    }

    private Result replay(Action a) {
        return jdbc.query("""
                select result,workflow_id=? and actor_id=? and payload=cast(? as jsonb) as matches
                from leave_workflow_commands where request_key=?
                """,(rs,n) -> {
            if (!rs.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(rs.getString(1),Result.class);
        },a.id(),a.actorId(),json.writeValueAsString(a.input()),a.input().requestKey()).stream().findFirst().orElse(null);
    }

    private Result record(Action a, long id) {
        var state = lock(id,a.employee());
        var original = state.cancellation() ? lock(state.original(),a.employee()) : state;
        String status = state.status();
        if (status.equals("PENDING")) {
            var step = jdbc.queryForObject("""
                    select step_code from approval_tasks where request_id=? and status='PENDING'
                    """,String.class,id);
            status = "CEO_MANAGER_HR".equals(step) ? "PENDING_MANAGER_APPROVAL" : "PENDING_"+step+"_APPROVAL";
        }
        var result = new Result(id,original.id(),status,state.version(),original.status(),original.version());
        jdbc.update("""
                insert into leave_workflow_commands(request_key,workflow_id,actor_id,operation,payload,result)
                values (?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,a.input().requestKey(),a.id(),a.actorId(),a.input().operation().name(),
                json.writeValueAsString(a.input()),json.writeValueAsString(result));
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(a.actorId()));
        log.setActorUsername(log.getActor().getUsername());
        log.setAction("LEAVE_"+a.input().operation().name());
        log.setEntityType("WorkflowRequest");
        log.setEntityId(id);
        log.setReason(a.reason());
        log.setOccurredAt(LocalDateTime.ofInstant(a.time().checkedAt(),ZoneOffset.UTC));
        log.setBeforeData(new AuditData(1,Map.of("status",a.state().status(),"version",Long.toString(a.state().version()))));
        log.setAfterData(new AuditData(1,Map.of("status",status,"version",Long.toString(state.version()),
                "original",Long.toString(original.id()),"originalStatus",original.status(),
                "employeeId",a.employee().toString(),"requestKey",a.input().requestKey().toString())));
        em.persist(log);
        em.flush();
        return result;
    }
}
