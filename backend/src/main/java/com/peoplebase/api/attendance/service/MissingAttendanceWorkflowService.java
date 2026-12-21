package com.peoplebase.api.attendance.service;

import static com.peoplebase.api.attendance.dto.MissingAttendanceDtos.Operation.WITHDRAW;
import static com.peoplebase.api.attendance.service.MissingAttendanceService.*;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.DayPreview;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Validated
public class MissingAttendanceWorkflowService {
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final ScheduleAssignmentEmployeeLock employees;
    private final ScheduleSourceCorrectionService corrections;
    private final AttendanceCycleScheduleLock schedules;
    private final WorkCalendarDateLock dates;
    private final ScheduledShiftPreviewService preview;
    private final ManualAttendanceService manual;
    private final MissingAttendanceService missing;
    private final MissingAttendanceApplicationService applications;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final EntityManager em;

    record Request(long id, long employee, long requester, long version, String status,
                           LocalDate date, long schedule, long shift, String event, Instant proposed,
                           Long evidence, String source) {}
    private record Task(long id, long permission, Long assigned, Long decision) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorkflowResult act(@Positive @NotNull Long id, @NotNull @Valid WorkflowCommand cmd, String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        var account = accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        String permission = cmd.operation() == WITHDRAW ? CREATE : APPROVE;
        if (!initial.has(permission)) throw AuthorizationService.denied();
        long employee = jdbc.queryForList("select target_employee_id from missing_attendance_requests where request_id=?",
                Long.class, id).stream().findFirst().orElseThrow(this::notFound);
        employees.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var r = lockRequest(id, employee);
        var actor = auth.access(username);
        if (!actor.accountId().equals(account.getId())) throw AuthorizationService.denied();
        var proof = authorize(actor, r, cmd.operation());
        var prior = replay(r, cmd, actor);
        if (prior.isPresent()) return prior.get();
        boolean apply = cmd.operation() == Operation.APPLY;
        if (!(apply ? "APPROVED" : "PENDING").equals(r.status()) || r.version() != cmd.expectedVersion())
            throw new ConflictException("Đơn đã thay đổi hoặc không còn ở trạng thái yêu cầu.");
        Task task = apply ? approvedTask(r.id()) : lockTask(r.id());
        if (!apply && cmd.operation() != WITHDRAW && task.assigned() != null && !task.assigned().equals(actor.accountId()))
            throw AuthorizationService.denied();
        var day = apply || cmd.operation() == Operation.APPROVE ? checkSource(r, username) : null;
        var time = calendar.lockBusinessDate(clock);
        var result = apply
                ? new WorkflowResult(id, r.status(), r.version(), task.decision())
                : transition(r, task, actor, proof, cmd, time);
        if (day != null)
            result = applications.applyIfReady(r, day, result, account, time, cmd, apply);
        // Deferred approval still needs application. Never clear another request's blocker.
        if (Set.of("CANCELLED", "REJECTED", "COMPLETED").contains(result.status())) {
            jdbc.update("""
                    update attendance_issues set state='RESOLVED',resolution='SOURCE_RESOLVED',
                        resolution_reason=?,resolved_by_id=?,resolved_at=clock_timestamp()
                    where missing_request_id=? and employee_id=? and code='PENDING_MISSING_ATTENDANCE'
                        and state='OPEN'
                    """, cmd.reason().strip(), account.getId(), id, employee);
        }
        var fresh = auth.access(username);
        if (!actor.accountId().equals(fresh.accountId()) || !proof.equals(authorize(fresh, r, cmd.operation())))
            throw AuthorizationService.denied();
        var end = calendar.lockBusinessDate(clock);
        if (!time.date().equals(end.date()) || !time.settingsId().equals(end.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ đã thay đổi.");
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setEntityType("MissingAttendanceRequest");
        audit.setEntityId(id);
        audit.setAction("MISSING_ATTENDANCE_" + cmd.operation());
        audit.setCorrelationId("ma:" + cmd.requestKey());
        audit.setReason(cmd.reason().strip());
        audit.setOccurredAt(LocalDateTime.ofInstant(time.checkedAt(), ZoneOffset.UTC));
        audit.setBeforeData(new AuditData(1, Map.of("status", r.status(), "version", Long.toString(r.version()))));
        audit.setAfterData(new AuditData(1, Map.of("status", result.status(), "version", Long.toString(result.version()),
                "employeeId", Long.toString(employee), "taskId", Long.toString(task.id()),
                "decisionId", Objects.toString(result.decisionId(), ""), "authority", json.writeValueAsString(proof))));
        em.persist(audit);
        return result;
    }

    private ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Không tìm thấy yêu cầu bổ sung chấm công.");
    }

    private Request lockRequest(long id, long employee) {
        return jdbc.query("""
                select w.requester_id,w.version,w.status,s.work_date,coalesce(c.schedule_id,s.schedule_id),s.id,m.event_type,
                       m.proposed_event_at,w.evidence_asset_id,m.intake_source
                from workflow_requests w join missing_attendance_requests m on m.request_id=w.id
                join scheduled_shifts s on s.id=m.scheduled_shift_id
                left join missing_attendance_schedule_sources pin on pin.request_id=m.request_id
                left join schedule_source_corrections c on c.id=pin.source_correction_id
                where w.id=? and w.target_employee_id=? and w.request_type='MISSING_ATTENDANCE'
                for update of w,m
                """, (rs,n) -> new Request(id, employee, rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getObject(4, LocalDate.class), rs.getLong(5), rs.getLong(6), rs.getString(7),
                rs.getTimestamp(8).toInstant(), rs.getObject(9, Long.class), rs.getString(10)), id, employee)
                .stream().findFirst().orElseThrow(this::notFound);
    }

    private Proof authorize(Access actor, Request r, Operation operation) {
        return authorize(actor,r.employee(),r.requester(),r.source(),r.date(),operation);
    }

    boolean permits(Access actor, Detail detail, Operation operation) {
        var request = detail.request();
        return permits(actor, request.employeeId(), detail.requesterId(), request.intakeSource().name(), request.workDate(), operation);
    }

    boolean canDecide(Access actor, long employee, long requester, LocalDate day, Long assigned) {
        return (assigned == null || assigned.equals(actor.accountId()))
                && permits(actor, employee, requester, null, day, Operation.APPROVE);
    }

    private boolean permits(Access actor, long employee, long requester, String source, LocalDate day, Operation operation) {
        try {
            authorize(actor,employee,requester,source,day,operation);
            return true;
        } catch (org.springframework.security.access.AccessDeniedException denied) {
            return false;
        }
    }

    private Proof authorize(Access actor,long employee,long requester,String source,LocalDate date,Operation operation) {
        boolean target = Objects.equals(actor.employeeId(), employee);
        boolean sender = actor.accountId() == requester;
        if (operation == WITHDRAW) {
            if (!sender || (target != "SELF_SERVICE".equals(source))
                    || (target && !auth.canSelf(actor, CREATE, employee))) throw AuthorizationService.denied();
        } else if (target || sender) throw AuthorizationService.denied();
        var checks = List.of(auth.employeeAccess(actor, employee, actor.date()),
                auth.employeeAccess(actor, employee, date));
        if (checks.stream().anyMatch(AuthorizationService.EmployeeAccess::protectedTarget))
            throw AuthorizationService.denied();
        return grants.proof(actor, operation == WITHDRAW ? CREATE : APPROVE, checks);
    }

    private Task approvedTask(long id) {
        return jdbc.query("""
                select t.id,t.required_permission_id,t.assigned_to_id,d.id
                from approval_tasks t join approval_decisions d on d.task_id=t.id
                join permissions p on p.id=t.required_permission_id
                where t.request_id=? and t.step_no=1 and t.step_code='MISSING_ATTENDANCE'
                  and t.status='APPROVED' and d.decision='APPROVE' and p.code=? and p.active
                for update of t for share of p
                """, (rs,n) -> new Task(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4)), id, APPROVE)
                .stream().findFirst().orElseThrow(() -> new ConflictException("Không có quyết định duyệt hợp lệ."));
    }

    private Task lockTask(long id) {
        return jdbc.query("""
                select t.id,p.id,t.assigned_to_id from workflow_requests w
                join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                join permissions p on p.id=t.required_permission_id
                where w.id=? and t.step_no=1 and t.step_code='MISSING_ATTENDANCE' and t.status='PENDING'
                and p.code=? and p.active and not exists(select from approval_decisions where request_id=w.id)
                for update of t for share of p
                """, (rs,n) -> new Task(rs.getLong(1), rs.getLong(2), rs.getObject(3,Long.class), null), id, APPROVE)
                .stream().findFirst().orElseThrow(() -> new ConflictException("Bước duyệt không còn hợp lệ."));
    }

    private DayPreview checkSource(Request r, String username) {
        schedules.lockAll(List.of(r.schedule()));
        dates.lock(r.date());
        calendar.lockBusinessDate(clock);
        calendar.lockSettingsAt(r.date(), clock);
        var day = preview.project(r.employee(), new PreviewRequest(r.date(), r.date().plusDays(1)), username,
                APPROVE, null, false, false).days().getFirst();
        manual.requireEmployment(r.employee(), day, r.evidence());
        if ("HR_ON_BEHALF".equals(r.source()) && r.evidence() == null)
            throw new ConflictException("Thiếu chứng từ HR tiếp nhận.");
        missing.requireMissing(r.employee(), day, r.shift(), r.event(), r.proposed(), r.id());
        return day;
    }

    // Each command has an immutable audit read under the workflow lock.
    private Optional<WorkflowResult> replay(Request r, WorkflowCommand cmd, Access actor) {
        return jdbc.query("""
                select actor_id,action,reason,before_data->'values'->>'version',
                       after_data->'values'->>'status',after_data->'values'->>'version',
                       nullif(after_data->'values'->>'decisionId','')::bigint
                from audit_logs where entity_type='MissingAttendanceRequest' and entity_id=? and correlation_id=?
                """, (rs,n) -> {
            if (rs.getLong(1) != actor.accountId() || !rs.getString(2).equals("MISSING_ATTENDANCE_" + cmd.operation())
                    || !cmd.reason().strip().equals(rs.getString(3)) || rs.getLong(4) != cmd.expectedVersion())
                throw new ConflictException("Mã thao tác đã được sử dụng cho dữ liệu khác.");
            return new WorkflowResult(r.id(), rs.getString(5), rs.getLong(6), rs.getObject(7, Long.class));
        }, r.id(), "ma:" + cmd.requestKey()).stream().findFirst();
    }

    private WorkflowResult transition(Request r, Task task, Access actor, Proof proof,
                                      WorkflowCommand cmd, BusinessDateContext time) {
        Timestamp at = Timestamp.from(time.checkedAt());
        long who = actor.accountId();
        String reason = cmd.reason().strip();
        if (cmd.operation() == WITHDRAW) {
            jdbc.update("""
                    update approval_tasks set status='CANCELLED',completed_at=?,updated_at=?,updated_by_id=?,
                        version=version+1 where id=?
                    """, at, at, who, task.id());
            jdbc.update("""
                    update workflow_requests set status='CANCELLED',cancelled_at=?,cancellation_reason=?,
                        current_step_no=null,updated_at=?,updated_by_id=?,version=version+1 where id=?
                    """, at, reason, at, who, r.id());
            return new WorkflowResult(r.id(), "CANCELLED", r.version()+1, null);
        }
        String status = cmd.operation() == Operation.APPROVE ? "APPROVED" : "REJECTED";
        jdbc.update("""
                update approval_tasks set status=?,assigned_to_id=?,assigned_at=coalesce(assigned_at,?),
                    completed_at=?,updated_at=?,updated_by_id=?,version=version+1 where id=?
                """, status, who, at, at, at, who, task.id());
        long decision = jdbc.queryForObject("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,
                    authorization_snapshot)
                values (?,?,?,'MISSING_ATTENDANCE',?,?,?,?,?,?,?,?,?,?,?,?,?,?,cast(? as jsonb)) returning id
                """, Long.class, task.id(), r.id(), r.requester(), r.employee(), who, cmd.operation().name(),
                at, time.date(), reason, "ma:" + r.id() + ":" + cmd.requestKey(), task.permission(),
                proof.source(), proof.scope(), proof.grantId(), proof.roleId(), proof.assignmentId(), proof.level(),
                json.writeValueAsString(Map.of("schemaVersion",1, "grant",proof, "workDate",r.date(),
                        "scheduledShiftId",r.shift(), "eventType",r.event(), "proposedEventAt",r.proposed())));
        jdbc.update("""
                update workflow_requests set status=?,current_step_no=null,decided_at=?,updated_at=?,
                    updated_by_id=?,version=version+1 where id=?
                """, status, at, at, who, r.id());
        return new WorkflowResult(r.id(), status, r.version()+1, decision);
    }
}
