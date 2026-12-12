package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.repository.MissingAttendanceRequestRepository;
import com.peoplebase.api.attendance.service.AttendanceCalculationEngine.Input;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Validated
@RequiredArgsConstructor
public class MissingAttendanceService {
    public static final String CREATE = "attendance.create_missing_request";
    public static final String APPROVE = "attendance.approve_missing_request";
    private final AuthorizationService auth;
    private final UserAccountRepository accounts;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final ScheduleSourceCorrectionService corrections;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduledShiftPreviewService preview;
    private final ManualAttendanceService manual;
    private final AttendanceCalculationEngine engine;
    private final EmployeeIdentityService calendar;
    private final MissingAttendanceRequestRepository requests;
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final Clock clock;
    private final ObjectMapper json;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt submitSelf(@Valid @NotNull SelfRequest input, String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor, CREATE, employee)) throw AuthorizationService.denied();
        var account = accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(actor.accountId()) || !auth.canSelf(fresh, CREATE, employee)
                || !auth.canEmployee(fresh, CREATE, null, employee, fresh.date()))
            throw AuthorizationService.denied();

        String code = "MA-" + input.requestKey();
        String reason = input.reason().strip();
        Instant proposed = input.proposedEventAt();
        if (proposed.getNano() % 1000 != 0)
            throw new BusinessRuleException("Thời điểm chấm công chỉ hỗ trợ đến microsecond.");
        var shift = jdbc.queryForList("""
                select work_date, schedule_id from scheduled_shifts where id=? and employee_id=?
                """, input.scheduledShiftId(), employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy ca làm việc."));
        LocalDate date = ((java.sql.Date) shift.get("work_date")).toLocalDate();
        if (!auth.canEmployee(fresh, CREATE, null, employee, date)) throw AuthorizationService.denied();
        var existing = jdbc.queryForList("select id from workflow_requests where request_code=?", Long.class, code);
        if (!existing.isEmpty()) {
            var stored = requests.findWithWorkflow(existing.getFirst()).orElseThrow(this::keyConflict);
            var w = stored.getWorkflowRequest();
            if (!stored.getTargetEmployeeId().equals(employee) || !w.getRequester().getId().equals(actor.accountId())
                    || !stored.getScheduledShiftId().equals(input.scheduledShiftId())
                    || stored.getEventType() != input.eventType() || !stored.getProposedEventAt().equals(proposed)
                    || !reason.equals(w.getReason()) || !stored.getIntakeSource().name().equals("SELF_SERVICE"))
                throw keyConflict();
            return new Receipt(w.getId(), w.getStatus().name(), w.getVersion(), stored.getReceivedAt(), true);
        }

        scheduleLock.lockAll(List.of(((Number) shift.get("schedule_id")).longValue()));
        dateLock.lock(date);
        calendar.lockBusinessDate(clock);
        var settings = calendar.lockSettingsAt(date, clock);
        var day = preview.project(employee, new PreviewRequest(date, date.plusDays(1)), username,
                CREATE, null, false, false).days().getFirst();
        manual.requireEmployment(employee, day, null);
        var cutoff = jdbc.queryForList("""
                select missing_cutoff_days from attendance_policy_versions
                where effective_period @> cast(? as date) and approved_at<=? for share
                """, Integer.class, date, Timestamp.from(clock.instant()));
        if (cutoff.size() != 1) throw new ConflictException("Chưa xác định được chính sách chấm công.");
        if (proposed.isAfter(clock.instant())) throw new BusinessRuleException("Thời điểm chấm công chưa xảy ra.");
        requireMissing(employee, day, input);
        long permission = jdbc.queryForList("select id from permissions where code=? and active for share",
                Long.class, APPROVE).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu quyền duyệt bổ sung chấm công."));
        var business = calendar.lockBusinessDate(clock);
        Instant now = business.checkedAt().truncatedTo(ChronoUnit.MICROS);
        MissingAttendanceRules.validateReceipt(date, cutoff.getFirst(), ZoneId.of(settings.timezone()), now, now);
        return enqueue(input, account, employee, permission, now, business.date());
    }

    private Receipt enqueue(SelfRequest input, UserAccount account, Long employee, long permission,
                            Instant now, LocalDate routingDate) {
        String reason = input.reason().strip();
        Instant proposed = input.proposedEventAt();
        long id = jdbc.queryForObject("""
                insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                values (?,'MISSING_ATTENDANCE',?,?,?,?) returning id
                """, Long.class, "MA-" + input.requestKey(), account.getId(), employee, reason, account.getId());
        if (requests.insertDraftPayload(id, input.scheduledShiftId(), input.eventType().name(),
                proposed, "SELF_SERVICE", now) != 1) throw new ConflictException("Không thể lưu yêu cầu.");
        var route = new RoutingSnapshot(1, List.of(new ApprovalStep(1, "MISSING_ATTENDANCE", permission,
                null, "PERMISSION_QUEUE")), false, null, null, null, null, "MISSING_ATTENDANCE");
        jdbc.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,routing_business_date,status)
                values (?,1,'MISSING_ATTENDANCE',?,?,'PENDING')
                """, id, permission, routingDate);
        long version = jdbc.queryForObject("""
                update workflow_requests set status='PENDING',submitted_at=?,routing_snapshot=cast(? as jsonb),
                    current_step_no=1,version=version+1 where id=? returning version
                """, Long.class, Timestamp.from(now), json.writeValueAsString(route), id);
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction("MISSING_ATTENDANCE_SUBMITTED");
        audit.setEntityType("MissingAttendanceRequest");
        audit.setEntityId(id);
        audit.setReason(reason);
        audit.setOccurredAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        audit.setAfterData(new AuditData(1, Map.of("scheduledShiftId", input.scheduledShiftId().toString(),
                "employeeId", employee.toString(), "eventType", input.eventType().name(),
                "proposedEventAt", proposed.toString(), "source", "SELF_SERVICE", "status", "PENDING")));
        em.persist(audit);
        return new Receipt(id, "PENDING", version, now, false);
    }

    private void requireMissing(Long employee, DayPreview day, SelfRequest input) {
        var shift = day.storedShifts().stream().filter(s -> s.id().equals(input.scheduledShiftId())
                && Boolean.TRUE.equals(s.matchesPreviewSources())).findFirst()
                .orElseThrow(() -> new ConflictException("Ca làm việc không còn khớp lịch."));
        if (day.sourceCorrectionId() != null || day.calendar() != null
                || day.contexts().contains("TEMPORARILY_INACTIVE"))
            throw new ConflictException("Ca làm việc không đủ điều kiện bổ sung chấm công.");
        String event = input.eventType().name();
        var proposed = new Input(null, null, event, input.proposedEventAt(), false, false);
        if (!shift.slot().name().equals(engine.match(List.of(proposed), day, null).getFirst().slot()))
            throw new BusinessRuleException("Thời điểm đề nghị nằm ngoài cửa sổ chấm công của ca.");
        var logs = jdbc.query("select * from attendance_day_inputs(?,cast(? as date),?) where event_type=?",
                (rs, n) -> new Input(rs.getLong("log_id"), rs.getObject("log_revision_id", Long.class),
                        event, rs.getTimestamp("event_at").toInstant(), rs.getBoolean("voided"),
                        rs.getBoolean("excluded")), employee, day.workDate(), day.settings().timezone(), event);
        if (engine.match(logs, day, null).stream().anyMatch(m -> shift.slot().name().equals(m.slot())))
            throw new ConflictException("Ca đã có lượt chấm công này.");
        if (jdbc.queryForObject("""
                select exists(select from missing_attendance_requests m join workflow_requests w on w.id=m.request_id
                where scheduled_shift_id=? and event_type=? and w.status in ('PENDING','APPROVED'))
                """, Boolean.class, shift.id(), event))
            throw new ConflictException("Đã có yêu cầu bổ sung cho lượt chấm công này.");
    }

    private ConflictException keyConflict() {
        return new ConflictException("Mã gửi yêu cầu đã được sử dụng cho dữ liệu khác.");
    }
}
