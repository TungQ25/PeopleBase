package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.*;
import com.peoplebase.api.overtime.service.OvertimeApprovalAuthority.Authority;
import com.peoplebase.api.overtime.service.OvertimeRequestService.*;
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
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

import static com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation.*;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED)
public class OvertimeWorkflowService {
    private final OvertimeRequestService requests;
    private final OvertimeRequestSources sources;
    private final OvertimeApprovalAuthority authority;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final EntityManager em;

    private record Task(long id, long permission, Long assigned) {}
    private record Action(long id, long employee, Header header, Command input, Access actor,
                          Authority proof, List<LocalDate> dates, BusinessDateContext time, String prior) {
        long actorId() { return actor.accountId(); }
        Timestamp at() { return Timestamp.from(time.checkedAt()); }
        String reason() { return input.reason().trim(); }
        boolean approval() { return input.operation()==APPROVE; }
    }

    public Result act(Long employee, Long id, @NotNull @Valid Command input, String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        var header = requests.header(id,employee);
        var lines = requests.read(id);
        var dates = lines.stream().map(row -> row.source().detail().workDate()).distinct().sorted().toList();
        var actor = auth.access(username);
        if (!actor.accountId().equals(initial.accountId())) throw AuthorizationService.denied();
        var proof = authority.require(actor,employee,header,input.operation(),dates);
        var previous = jdbc.query("""
                select result,actor_id=? and request_id=? and payload=cast(? as jsonb)
                from overtime_workflow_commands where request_key=?
                """,(r,n) -> {
            if (!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Result.class);
        },actor.accountId(),id,json.writeValueAsString(input),input.requestKey());
        if (!previous.isEmpty()) return previous.getFirst();
        if (header.version()!=input.expectedVersion() || lines.isEmpty())
            throw new ConflictException("Đơn OT đã thay đổi.");
        boolean pending = "PENDING".equals(header.status());
        if (!pending && (input.operation()!=CANCEL || !Set.of("DRAFT","APPROVED").contains(header.status())))
            throw new ConflictException("Trạng thái đơn không cho phép thao tác này.");
        var task = pending ? task(id,true).orElseThrow(() -> new ConflictException("Bước duyệt không còn chờ xử lý.")) : null;
        if (task!=null && task.assigned()!=null && !task.assigned().equals(actor.accountId())
                && (input.operation()==APPROVE || input.operation()==REJECT))
            throw AuthorizationService.denied();
        var now = calendar.lockBusinessDate(clock);
        var prior = jdbc.queryForObject("""
                select jsonb_build_object('workflow',to_jsonb(w),'task',to_jsonb(t),'request',to_jsonb(o),
                    'details',(select jsonb_agg(to_jsonb(d) order by detail_no) from overtime_request_details d
                               where d.request_id=w.id))::text
                from workflow_requests w join overtime_requests o on o.request_id=w.id
                left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no where w.id=?
                """,String.class,id);
        var a = new Action(id,employee,header,input,actor,proof,dates,now,prior);
        Result result = switch (input.operation()) {
            case WITHDRAW -> withdraw(a,task);
            case CANCEL -> cancel(a,task);
            case APPROVE, REJECT -> decide(a,task,lines);
        };
        if (input.operation()!=WITHDRAW) record(a,result);
        if (result.issueId()==null) resolveEligibility(a);
        var checked = calendar.lockBusinessDate(clock);
        var fresh = auth.access(username);
        if (!checked.date().equals(now.date()) || !checked.settingsId().equals(now.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ đã thay đổi.");
        if (!fresh.accountId().equals(actor.accountId())
                || !authority.require(fresh,employee,header,input.operation(),dates).equals(proof))
            throw AuthorizationService.denied();
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(a.actorId()));
        log.setActorUsername(username);
        log.setEntityType("OvertimeRequest");
        log.setEntityId(id);
        log.setAction(result.issueId()==null ? "OVERTIME_"+input.operation() : "OVERTIME_APPROVAL_BLOCKED");
        log.setReason(a.reason());
        log.setOccurredAt(LocalDateTime.ofInstant(checked.checkedAt(),ZoneOffset.UTC));
        log.setBeforeData(new AuditData(1,Map.of("status",header.status(),"version",Long.toString(header.version()))));
        log.setAfterData(new AuditData(1,Map.of("status",result.status(),"version",Long.toString(result.version()),
                "employeeId",employee.toString(),"requestKey",input.requestKey().toString(),
                "decisionId",Objects.toString(result.decisionId(),""),"issueId",Objects.toString(result.issueId(),""))));
        em.persist(log);
        em.flush();
        return result;
    }

    boolean canReview(Access actor,long employee,long request,long requester,String status,List<LocalDate> dates) {
        if (!"PENDING_APPROVAL".equals(status) || !actor.has("overtime.approve")
                || Objects.equals(actor.employeeId(),employee) || actor.accountId()==requester) return false;
        try {
            authority.review(actor,employee,requester,dates);
        } catch (AccessDeniedException denied) {
            return false;
        }
        return task(request,false).filter(task -> task.assigned()==null || task.assigned().equals(actor.accountId())).isPresent();
    }

    private Optional<Task> task(long id,boolean lock) {
        return jdbc.query("""
                select t.id,p.id,t.assigned_to_id from approval_tasks t join permissions p on p.id=t.required_permission_id
                where t.request_id=? and t.step_no=1 and t.step_code='OT' and t.status='PENDING'
                    and p.code='overtime.approve' and not exists(select from approval_decisions where request_id=t.request_id)
                """+(lock ? " for update of t" : ""),(r,n) -> new Task(r.getLong(1),r.getLong(2),r.getObject(3,Long.class)),id)
                .stream().findFirst();
    }

    private void record(Action a,Result result) {
        jdbc.update("""
                insert into overtime_workflow_commands(request_key,request_id,actor_id,operation,from_version,payload,prior_state,result)
                values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb),cast(? as jsonb))
                """,a.input().requestKey(),a.id(),a.actorId(),a.input().operation().name(),a.header().version(),
                json.writeValueAsString(a.input()),a.prior(),json.writeValueAsString(result));
    }

    private void stopTask(Task task,Action a) {
        if (task!=null) jdbc.update("""
                update approval_tasks set status='CANCELLED',updated_at=?,updated_by_id=?,version=version+1 where id=?
                """,a.at(),a.actorId(),task.id());
    }

    private Result withdraw(Action a,Task task) {
        var result = new Result(a.id(),a.header().version()+1,"DRAFT",null,null);
        record(a,result);
        stopTask(task,a);
        jdbc.update("""
                update workflow_requests set status='DRAFT',current_step_no=null,submitted_at=null,routing_snapshot=null,
                    updated_at=?,updated_by_id=?,version=version+1 where id=?
                """,a.at(),a.actorId(),a.id());
        return result;
    }

    boolean canCancelSelf(Access actor,long employee,long request,String status,List<LocalDate> dates) {
        if (!Objects.equals(actor.employeeId(),employee) || !auth.canSelf(actor,"overtime.cancel",employee)
                || !Set.of("DRAFT","PENDING_APPROVAL","APPROVED").contains(status)) return false;
        try {
            authority.cancel(actor,employee,dates);
        } catch (AccessDeniedException denied) {
            return false;
        }
        return !"APPROVED".equals(status) || !approvedCancellationBlocked(request);
    }

    private boolean approvedCancellationBlocked(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from overtime_request_details d where d.request_id=? and (
                    lower(d.approved_span)<=clock_timestamp() or d.last_confirmation_no>0
                    or exists(select from attendance_log_matches m where m.overtime_detail_id=d.id)
                    or exists(select from attendance_cycle_schedules cs join attendance_periods p on p.cycle_id=cs.cycle_id
                        where cs.schedule_id=d.schedule_id and cs.effective_period @> d.work_date
                          and p.period_span @> d.work_date and p.state='FINALIZED')))
                """,Boolean.class,id));
    }

    private Result cancel(Action a,Task task) {
        if ("APPROVED".equals(a.header().status()) && approvedCancellationBlocked(a.id()))
            throw new ConflictException("OT đã bắt đầu, có bằng chứng hoặc kỳ đã chốt.");
        stopTask(task,a);
        long version = jdbc.queryForObject("""
                update workflow_requests set status='CANCELLED',current_step_no=null,decided_at=null,cancelled_at=?,
                    cancellation_reason=?,updated_by_id=?,updated_at=?,version=version+1 where id=? returning version
                """,Long.class,a.at(),a.reason(),a.actorId(),a.at(),a.id());
        return new Result(a.id(),version,"CANCELLED",null,null);
    }

    private Result decide(Action a,Task task,List<Stored> lines) {
        var status = a.approval() ? "APPROVED" : "REJECTED";
        if (a.approval()) {
            var saved = lines.stream().map(Stored::source).toList();
            try {
                var resolved = sources.review(a.employee(),a.id(),a.header().type(),
                        saved.stream().map(OvertimeRequestSources.Source::detail).toList(),a.time());
                if (resolved.policy().id()!=a.header().policy() || !resolved.lines().equals(saved))
                    throw new ConflictException("Nguồn OT đã thay đổi. Cần rút đơn và gửi lại.");
            } catch (OvertimeRequestSources.Ineligible ex) {
                return blocked(a,ex.getMessage());
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select from workflow_issues where request_id=? and blocking and state='OPEN'
                        and code<>'OT_ELIGIBILITY')
                    or exists(select from overtime_issues i join overtime_request_details d on d.id=i.detail_id
                        where d.request_id=? and i.blocking and i.resolved_at is null)
                    """,Boolean.class,a.id(),a.id()))) throw new ConflictException("Đơn OT còn ngoại lệ chặn duyệt.");
            jdbc.update("""
                    update overtime_request_details set approved_start=requested_start,approved_end=requested_end
                    where request_id=?
                    """,a.id());
        }
        jdbc.update("""
                update approval_tasks set status=?,assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,
                    updated_at=?,updated_by_id=?,version=version+1 where id=?
                """,status,a.actorId(),a.at(),a.at(),a.at(),a.actorId(),task.id());
        var p = a.proof().grant();
        long decision = jdbc.queryForObject("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
                values (?,?,?,'OVERTIME',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,cast(? as jsonb)) returning id
                """,Long.class,task.id(),a.id(),a.header().requester(),a.employee(),a.actorId(),a.input().operation().name(),
                a.at(),a.time().date(),a.reason(),"ot:"+a.input().requestKey(),task.permission(),a.proof().protectedPermissionId(),
                p.source(),p.scope(),p.grantId(),p.roleId(),p.assignmentId(),p.level(),
                json.writeValueAsString(Map.of("schemaVersion",1,"authority",a.proof(),"dates",a.dates(),
                        "employeeId",a.employee(),"policyId",a.header().policy(),"compensationType",a.header().type())));
        long version = jdbc.queryForObject("""
                update workflow_requests set status=?,current_step_no=null,decided_at=?,updated_at=?,updated_by_id=?,
                    version=version+1 where id=? returning version
                """,Long.class,status,a.at(),a.at(),a.actorId(),a.id());
        if (a.approval()) jdbc.update("""
                insert into overtime_approvals(request_id,employee_id,decision_id,approved_at) values (?,?,?,?)
                """,a.id(),a.employee(),decision,a.at());
        return new Result(a.id(),version,status,decision,null);
    }

    private Result blocked(Action a,String reason) {
        var ids = jdbc.queryForList("""
                select id from workflow_issues where request_id=? and code='OT_ELIGIBILITY' and state='OPEN' for update
                """,Long.class,a.id());
        long issue = ids.isEmpty() ? jdbc.queryForObject("""
                insert into workflow_issues(request_id,code,blocking,reason,created_by_id)
                values (?,'OT_ELIGIBILITY',true,?,?) returning id
                """,Long.class,a.id(),reason,a.actorId()) : ids.getFirst();
        return new Result(a.id(),a.header().version(),"PENDING_APPROVAL",null,issue);
    }

    private void resolveEligibility(Action a) {
        jdbc.update("""
                update workflow_issues set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                    resolution_reason=?,version=version+1 where request_id=? and code='OT_ELIGIBILITY' and state='OPEN'
                """,a.actorId(),a.input().operation().name(),a.id());
    }
}
