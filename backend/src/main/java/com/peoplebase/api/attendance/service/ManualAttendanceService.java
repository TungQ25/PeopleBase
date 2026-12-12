package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceLog;
import com.peoplebase.api.attendance.repository.AttendanceLogRepository;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;

import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service
@Validated
@RequiredArgsConstructor
public class ManualAttendanceService {
    public static final String ENTRY = "attendance.manual_entry";
    public static final String PROTECTED = "attendance.manual_entry_protected";
    private static final Set<String> LIFECYCLE_DIAGNOSTICS =
            Set.of(
                    "JOIN_CONFIRMATION_HISTORY_UNRESOLVED",
                    "STATUS_SOURCE_MISSING",
                    "STATUS_SOURCE_AMBIGUOUS",
                    "STATUS_REQUEST_UNAPPROVED",
                    "APPROVED_LWD_UNRESOLVED",
                    "UNPUBLISHED_PERSONNEL_CHANGE",
                    "INACTIVE_SOURCE_MISSING",
                    "UNPUBLISHED_INACTIVE_PLAN",
                    "RETURN_NOT_CONFIRMED",
                    "RETURN_SOURCE_UNCONFIRMED",
                    "RESIGNATION_NOT_APPLIED");
    private final UserAccountRepository accounts;
    private final EmployeeRepository employees;
    private final AttendanceLogRepository logs;
    private final AuthorizationService authorization;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduleSourceCorrectionService corrections;
    private final ScheduledShiftPreviewService projection;
    private final AttendanceCalculationService calculations;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManualLogResponse create(
            Long employee, @NotNull @Valid CreateManualLogRequest request, String username) {
        LocalDate date = request.workDate();
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày chấm công phải hữu hạn.");
        if (request.eventAt().getNano() % 1000 != 0)
            throw new BusinessRuleException("Attendance Time chỉ hỗ trợ độ chính xác microsecond.");
        String key = TextNormalizer.required(request.idempotencyKey()),
                reason = TextNormalizer.required(request.reason());
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = access(employee, date, username);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        actor = access(employee, date, username);
        var existing = logs.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            AttendanceLog log = existing.get();
            var receipt = receipt(log.getId());
            if (log.getSource() != AttendanceLog.Source.MANUAL
                    || !Objects.equals(log.getEmployeeId(), employee)
                    || !Objects.equals(log.getActorId(), actor.accountId())
                    || log.getMissingRequestId() != null
                    || log.getEventType() != request.eventType()
                    || !log.getEventAt().equals(request.eventAt())
                    || !Objects.equals(log.getEvidenceAssetId(), request.evidenceAssetId())
                    || !log.getReason().equals(reason)
                    || receipt == null
                    || !((java.sql.Date) receipt.get("work_date")).toLocalDate().equals(date))
                throw new ConflictException("Idempotency key đã được dùng cho command khác.");
            return response(log, receipt, true);
        }
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var first = project(employee, date, username);
        if (first.scheduleId() != null) scheduleLock.lockAll(List.of(first.scheduleId()));
        dateLock.lock(date);
        var business = businessTime.lockBusinessDate(clock);
        var settings = businessTime.lockSettingsAt(date, clock);
        var day = project(employee, date, username);
        if (!Objects.equals(day.scheduleId(), first.scheduleId())
                || !Objects.equals(day.sourceCorrectionId(), first.sourceCorrectionId()))
            throw stale();
        ZoneId zone = ZoneId.of(settings.timezone());
        if (date.isAfter(business.date()) || request.eventAt().isAfter(clock.instant()))
            throw new BusinessRuleException("Không tạo MANUAL log cho thời điểm tương lai.");
        if (request.eventAt().isBefore(date.atStartOfDay(zone).toInstant())
                || !request.eventAt().isBefore(date.plusDays(1).atStartOfDay(zone).toInstant()))
            throw new BusinessRuleException(
                    "Attendance Time không thuộc workDate theo Business Timezone.");
        requireEmployment(employee, day, request.evidenceAssetId());
        if (day.sourceCorrectionId()==null) corrections.guardBaseEvidence(employee,date,zone.getId());
        else corrections.guardConsumers(employee,date,zone.getId());
        if (request.evidenceAssetId() != null) requireEvidence(request.evidenceAssetId(), actor);
        actor = access(employee, date, username);
        var beforeWrite = businessTime.lockBusinessDate(clock);
        if (!beforeWrite.settingsId().equals(business.settingsId())
                || !beforeWrite.date().equals(business.date())) throw stale();
        if (request.eventAt().isAfter(beforeWrite.checkedAt()))
            throw new BusinessRuleException("Attendance Time không được ở tương lai.");
        Long id =
                jdbc.queryForObject(
                        """
insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,evidence_asset_id,reason,recorded_at,idempotency_key)
values (?,'MANUAL',?,?,?,?,?,clock_timestamp(),?) returning id
""",
                        Long.class,
                        employee,
                        request.eventType().name(),
                        Timestamp.from(request.eventAt()),
                        actor.accountId(),
                        request.evidenceAssetId(),
                        reason,
                        key);
        String status,
                sourceType = day.sourceCorrectionId() == null ? "BASE" : "CORRECTED",
                pendingCode = null;
        Long baseRun = null,
                reconciliationRun = null,
                correction = day.sourceCorrectionId(),
                pendingIssue = null;
        try {
            var result =
                    calculations.calculateForCommand(
                            employee,
                            new CalculateRequest(date, reason),
                            username,
                            ENTRY,
                            PROTECTED);
            status = result.status();
            sourceType = result.sourceType();
            correction = result.sourceCorrectionId();
            if ("BASE".equals(sourceType)) baseRun = result.id();
            else reconciliationRun = result.id();
        } catch (AttendanceCalculationNotReadyException notReady) {
            // This exception is raised only during preparation, before calculation writes.
            status = "PENDING_SOURCE";
            pendingCode = notReady.code();
            pendingIssue =
                    jdbc.queryForObject(
                            """
insert into attendance_issues(employee_id,log_id,code,blocking,details,created_by_id)
values (?,?,'ATTENDANCE_CALCULATION_PENDING',true,?,?) returning id
""",
                            Long.class,
                            employee,
                            id,
                            "MANUAL log="
                                    + id
                                    + "; workDate="
                                    + date
                                    + "; "
                                    + pendingCode
                                    + "; "
                                    + notReady.getMessage(),
                            actor.accountId());
        }
        jdbc.update(
                """
insert into attendance_manual_log_receipts(log_id,employee_id,work_date,organization_settings_id,business_timezone,status,source_type,
    base_run_id,reconciliation_run_id,correction_id,pending_code,pending_issue_id) values (?,?,?,?,?,?,?,?,?,?,?,?)
""",
                id,
                employee,
                date,
                settings.settingsId(),
                zone.getId(),
                status,
                sourceType,
                baseRun,
                reconciliationRun,
                correction,
                pendingCode,
                pendingIssue);
        var facts = new LinkedHashMap<String, String>();
        facts.put("logId", id.toString());
        facts.put("employeeId", employee.toString());
        facts.put("workDate", date.toString());
        facts.put("settingsId", settings.settingsId().toString());
        facts.put("businessTimezone", zone.getId());
        facts.put("eventType", request.eventType().name());
        facts.put("eventAt", request.eventAt().toString());
        facts.put("calculationStatus", status);
        if (pendingCode != null) facts.put("pendingCode", pendingCode);
        var account = em.getReference(UserAccount.class, actor.accountId());
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction("ATTENDANCE_MANUAL_LOG_CREATED");
        audit.setEntityType("AttendanceLog");
        audit.setEntityId(id);
        audit.setReason(reason);
        audit.setAfterData(new AuditData(1, facts));
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(audit);
        access(employee, date, username);
        var after = businessTime.lockBusinessDate(clock);
        if (!after.settingsId().equals(beforeWrite.settingsId())
                || !after.date().equals(beforeWrite.date())) throw stale();
        em.flush();
        return response(
                logs.findById(id).orElseThrow(), Objects.requireNonNull(receipt(id)), false);
    }

    private Access access(Long employee, LocalDate date, String username) {
        var actor = authorization.access(username);
        if (Objects.equals(actor.employeeId(), employee)
                || !authorization.canEmployee(actor, ENTRY, PROTECTED, employee, date))
            throw AuthorizationService.denied();
        return actor;
    }

    private DayPreview project(Long employee, LocalDate date, String username) {
        return projection
                .project(
                        employee,
                        new PreviewRequest(date, date.plusDays(1)),
                        username,
                        ENTRY,
                        PROTECTED,
                        false,
                        false)
                .days()
                .getFirst();
    }

    void requireEmployment(Long employee, DayPreview day, Long evidence) {
        var target =
                employees
                        .findById(employee)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy Employee."));
        em.refresh(target);
        if (day.contexts().stream()
                        .anyMatch(
                                c ->
                                        Set.of(
                                                        "ACTUAL_JOIN_UNCONFIRMED",
                                                        "BEFORE_ACTUAL_JOIN",
                                                        "ONBOARDING_CLOSED",
                                                        "AFTER_APPROVED_LWD")
                                                .contains(c))
                || day.diagnostics().stream()
                        .anyMatch(d -> LIFECYCLE_DIAGNOSTICS.contains(d.code())))
            throw new ConflictException(
                    "Nguồn Lifecycle chưa hợp lệ cho MANUAL Attendance Time này.");
        if (target.getStatus() == EmployeeStatus.RESIGNED) {
            if (day.employment().approvedLastWorkingDate() == null
                    || !Objects.equals(
                            target.getTerminationDate(), day.employment().approvedLastWorkingDate())
                    || day.workDate().isAfter(day.employment().approvedLastWorkingDate()))
                throw new ConflictException(
                        "Chỉ điều chỉnh lịch sử hợp lệ đến Last Working Date đã duyệt.");
            if (evidence == null)
                throw new BusinessRuleException(
                        "MANUAL cho nhân viên đã nghỉ việc cần evidence asset.");
        }
    }

    void requireEvidence(Long asset, Access actor) {
        var available =
                jdbc.queryForList(
                        "select id from document_assets where id=? and (uploaded_by_id=? or ?) and"
                            + " uploaded_at<=clock_timestamp() for share",
                        Long.class,
                        asset,
                        actor.accountId(),
                        actor.owner());
        if (available.isEmpty())
            throw new ResourceNotFoundException(
                    "Evidence asset không tồn tại hoặc không khả dụng cho actor.");
    }

    private Map<String, Object> receipt(Long id) {
        var rows =
                jdbc.queryForList(
                        """
select r.*,case when r.source_type='BASE' then exists(select 1 from current_attendance_calculations c where c.id=r.base_run_id)
    else exists(select 1 from current_schedule_source_reconciliations c where c.id=r.reconciliation_run_id) end as current,
    exists(select 1 from attendance_issues i where i.id=r.pending_issue_id and i.state='OPEN') as pending_open
from attendance_manual_log_receipts r where log_id=?
""",
                        id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private ManualLogResponse response(
            AttendanceLog log, Map<String, Object> receipt, boolean replayed) {
        String kind = (String) receipt.get("source_type");
        var outcome =
                new CalculationOutcome(
                        (String) receipt.get("status"),
                        kind,
                        number(
                                receipt.get(
                                        "BASE".equals(kind)
                                                ? "base_run_id"
                                                : "reconciliation_run_id")),
                        number(receipt.get("correction_id")),
                        (Boolean) receipt.get("current"),
                        (String) receipt.get("pending_code"),
                        number(receipt.get("pending_issue_id")),
                        (Boolean) receipt.get("pending_open"));
        return new ManualLogResponse(
                log.getId(),
                log.getEmployeeId(),
                log.getSource().name(),
                log.getEventType(),
                log.getEventAt(),
                ((java.sql.Date) receipt.get("work_date")).toLocalDate(),
                number(receipt.get("organization_settings_id")),
                (String) receipt.get("business_timezone"),
                log.getActorId(),
                log.getRecordedAt(),
                log.getReason(),
                log.getEvidenceAssetId(),
                replayed,
                outcome);
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private ConflictException stale() {
        return new ConflictException(
                "Nguồn hoặc ngày nghiệp vụ đã thay đổi; vui lòng thực hiện lại.");
    }
}
