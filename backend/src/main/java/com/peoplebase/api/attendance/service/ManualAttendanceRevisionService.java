package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceLog;
import com.peoplebase.api.attendance.repository.AttendanceLogRepository;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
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

/** One append-only revision and all affected day calculations commit together. */
@Service
@Validated
@RequiredArgsConstructor
public class ManualAttendanceRevisionService {
    public static final String EDIT = "attendance.edit_manual_log",
            EDIT_PROTECTED = "attendance.edit_manual_log_protected";
    public static final String VOID = "attendance.void_manual_log",
            VOID_PROTECTED = "attendance.void_manual_log_protected";
    private final AttendanceLogRepository logs;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduleSourceCorrectionService corrections;
    private final ScheduledShiftPreviewService projection;
    private final AttendanceCalculationService calculations;
    private final ManualAttendanceService manual;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManualRevisionResponse edit(
            Long employee,
            Long log,
            @NotNull @Valid EditManualLogRequest request,
            String username) {
        return revise(
                employee,
                log,
                "EDIT",
                request.expectedRevisionNo(),
                request.expectedWorkDate(),
                request.workDate(),
                request.eventAt(),
                request.reason(),
                request.idempotencyKey(),
                request.evidenceAssetId(),
                username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManualRevisionResponse voidLog(
            Long employee,
            Long log,
            @NotNull @Valid VoidManualLogRequest request,
            String username) {
        return revise(
                employee,
                log,
                "VOID",
                request.expectedRevisionNo(),
                request.workDate(),
                request.workDate(),
                null,
                request.reason(),
                request.idempotencyKey(),
                request.evidenceAssetId(),
                username);
    }

    private ManualRevisionResponse revise(
            Long employee,
            Long logId,
            String action,
            int expected,
            LocalDate from,
            LocalDate to,
            Instant proposed,
            String reason,
            String key,
            Long evidence,
            String username) {
        finite(from);
        finite(to);
        if (proposed != null && proposed.getNano() % 1000 != 0)
            throw new BusinessRuleException("Attendance Time chỉ hỗ trợ độ chính xác microsecond.");
        reason = TextNormalizer.required(reason);
        key = TextNormalizer.required(key);
        String permission = "VOID".equals(action) ? VOID : EDIT,
                protectedPermission = "VOID".equals(action) ? VOID_PROTECTED : EDIT_PROTECTED;
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = access(employee, from, username, permission, protectedPermission);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        access(employee, to, username, permission, protectedPermission);
        var repeated =
                jdbc.queryForList(
                        "select revision_id from attendance_manual_revision_commands where"
                            + " idempotency_key=?",
                        Long.class,
                        key);
        if (!repeated.isEmpty()) {
            var original = response(repeated.getFirst(), true);
            if (!Objects.equals(original.logId(), logId)
                    || !Objects.equals(original.employeeId(), employee)
                    || !Objects.equals(original.actorId(), actor.accountId())
                    || !original.action().equals(action)
                    || original.revisionNo() != expected + 1
                    || !original.previousWorkDate().equals(from)
                    || !original.workDate().equals(to)
                    || (proposed != null && !original.eventAt().equals(proposed))
                    || !original.reason().equals(reason)
                    || !Objects.equals(original.evidenceAssetId(), evidence))
                throw new ConflictException("Idempotency key đã được dùng cho command khác.");
            for (var day : original.calculations())
                access(employee, day.workDate(), username, permission, protectedPermission);
            return original;
        }
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var raw =
                logs.findById(logId)
                        .filter(l -> Objects.equals(l.getEmployeeId(), employee))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy Attendance Log."));
        if (raw.getSource() != AttendanceLog.Source.MANUAL)
            throw new ConflictException("Chỉ sửa/VOID MANUAL log; raw SELF_CHECKIN bất biến.");
        if (raw.getMissingRequestId() != null)
            throw new ConflictException(
                    "MANUAL log từ Missing Request cần owning approval/reconciliation trước khi"
                        + " sửa.");
        var latest =
                jdbc.queryForList(
                        "select * from attendance_log_revisions where log_id=? order by revision_no"
                            + " desc limit 1",
                        logId);
        var prior = latest.isEmpty() ? null : latest.getFirst();
        int revision = prior == null ? 0 : ((Number) prior.get("revision_no")).intValue();
        Instant before =
                prior == null ? raw.getEventAt() : ((Timestamp) prior.get("event_at")).toInstant();
        Long previousEvidence =
                prior == null ? raw.getEvidenceAssetId() : number(prior.get("evidence_asset_id"));
        if (revision != expected) throw stale();
        if (prior != null && Boolean.TRUE.equals(prior.get("is_voided")))
            throw new ConflictException(
                    "MANUAL log đã VOID; không khôi phục hoặc ghi revision tiếp.");
        Instant next = proposed == null ? before : proposed;
        if ("EDIT".equals(action)
                && next.equals(before)
                && Objects.equals(evidence, previousEvidence))
            throw new BusinessRuleException("Không có thay đổi Attendance Time hoặc evidence.");
        var dates =
                jdbc.queryForList(
                        "select work_date from attendance_manual_revision_required_days(?,cast(? as"
                            + " date),cast(? as date)) order by work_date",
                        LocalDate.class,
                        logId,
                        from,
                        to);
        var initial = new TreeMap<LocalDate, DayPreview>();
        var schedules = new TreeSet<Long>();
        for (var date : dates) {
            finite(date);
            access(employee, date, username, permission, protectedPermission);
            var day = project(employee, date, username, permission, protectedPermission);
            initial.put(date, day);
            if (day.scheduleId() != null) schedules.add(day.scheduleId());
        }
        scheduleLock.lockAll(schedules);
        for (var date : dates) dateLock.lock(date);
        var business = businessTime.lockBusinessDate(clock);
        var settings = new TreeMap<LocalDate, EmployeeIdentityService.SettingsDateContext>();
        for (var date : dates) {
            var setting = businessTime.lockSettingsAt(date, clock);
            settings.put(date, setting);
            var day = project(employee, date, username, permission, protectedPermission);
            if (!Objects.equals(day.scheduleId(), initial.get(date).scheduleId())
                    || !Objects.equals(
                            day.sourceCorrectionId(), initial.get(date).sourceCorrectionId()))
                throw stale();
            corrections.guardManualRevision(employee, date, setting.timezone(), day.sourceCorrectionId() == null);
            if (date.isAfter(business.date()))
                throw new BusinessRuleException("Không sửa/VOID ngày chấm công tương lai.");
        }
        requireDate(before, from, settings.get(from).timezone());
        requireDate(next, to, settings.get(to).timezone());
        if (next.isAfter(clock.instant()))
            throw new BusinessRuleException("Attendance Time không được ở tương lai.");
        manual.requireEmployment(
                employee,
                project(employee, from, username, permission, protectedPermission),
                evidence);
        if (!from.equals(to))
            manual.requireEmployment(
                    employee,
                    project(employee, to, username, permission, protectedPermission),
                    evidence);
        if (evidence != null) manual.requireEvidence(evidence, actor);
        revalidate(employee, dates, username, permission, protectedPermission, business);
        Long id =
                jdbc.queryForObject(
                        """
insert into attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason,evidence_asset_id,recorded_at)
values (?,?,?,?,?,?,?,clock_timestamp()) returning id
""",
                        Long.class,
                        logId,
                        expected + 1,
                        Timestamp.from(next),
                        "VOID".equals(action),
                        actor.accountId(),
                        reason,
                        evidence);
        jdbc.update(
                """
insert into attendance_manual_revision_commands(revision_id,log_id,employee_id,revision_no,expected_revision_no,idempotency_key,action,previous_event_at,from_work_date,work_date)
values (?,?,?,?,?,?,?,?,?,?)
""",
                id,
                logId,
                employee,
                expected + 1,
                expected,
                key,
                action,
                Timestamp.from(before),
                from,
                to);
        for (var date : dates) {
            String status,
                    kind = initial.get(date).sourceCorrectionId() == null ? "BASE" : "CORRECTED",
                    pending = null;
            Long baseRun = null,
                    reconciledRun = null,
                    correction = initial.get(date).sourceCorrectionId(),
                    issue = null;
            try {
                var result =
                        calculations.calculateForCommand(
                                employee,
                                new CalculateRequest(date, reason),
                                username,
                                permission,
                                protectedPermission);
                status = result.status();
                kind = result.sourceType();
                correction = result.sourceCorrectionId();
                if ("BASE".equals(kind)) baseRun = result.id();
                else reconciledRun = result.id();
            } catch (AttendanceCalculationNotReadyException notReady) {
                status = "PENDING_SOURCE";
                pending = notReady.code();
                issue =
                        jdbc.queryForObject(
                                """
insert into attendance_issues(employee_id,log_id,code,blocking,details,created_by_id)
values (?,?,'ATTENDANCE_CALCULATION_PENDING',true,?,?) returning id
""",
                                Long.class,
                                employee,
                                logId,
                                "MANUAL revision="
                                        + id
                                        + "; workDate="
                                        + date
                                        + "; "
                                        + pending
                                        + "; "
                                        + notReady.getMessage(),
                                actor.accountId());
            }
            var setting = settings.get(date);
            jdbc.update(
                    """
insert into attendance_manual_revision_days(revision_id,employee_id,work_date,organization_settings_id,business_timezone,status,source_type,
    base_run_id,reconciliation_run_id,correction_id,pending_code,pending_issue_id) values (?,?,?,?,?,?,?,?,?,?,?,?)
""",
                    id,
                    employee,
                    date,
                    setting.settingsId(),
                    setting.timezone(),
                    status,
                    kind,
                    baseRun,
                    reconciledRun,
                    correction,
                    pending,
                    issue);
        }
        var account = em.getReference(UserAccount.class, actor.accountId());
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction(
                "VOID".equals(action)
                        ? "ATTENDANCE_MANUAL_LOG_VOIDED"
                        : "ATTENDANCE_MANUAL_LOG_REVISED");
        audit.setEntityType("AttendanceLogRevision");
        audit.setEntityId(id);
        audit.setReason(reason);
        audit.setBeforeData(
                new AuditData(
                        1,
                        Map.of(
                                "logId",
                                logId.toString(),
                                "revisionNo",
                                Integer.toString(expected),
                                "workDate",
                                from.toString(),
                                "eventAt",
                                before.toString(),
                                "voided",
                                "false",
                                "evidenceAssetId",
                                Objects.toString(previousEvidence, ""))));
        audit.setAfterData(
                new AuditData(
                        1,
                        Map.of(
                                "logId",
                                logId.toString(),
                                "revisionNo",
                                Integer.toString(expected + 1),
                                "workDate",
                                to.toString(),
                                "eventAt",
                                next.toString(),
                                "voided",
                                Boolean.toString("VOID".equals(action)),
                                "evidenceAssetId",
                                Objects.toString(evidence, ""))));
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(audit);
        revalidate(employee, dates, username, permission, protectedPermission, business);
        em.flush();
        return response(id, false);
    }

    private AuthorizationService.Access access(
            Long employee,
            LocalDate date,
            String username,
            String permission,
            String protectedPermission) {
        var actor = authorization.access(username);
        if (Objects.equals(actor.employeeId(), employee)
                || !authorization.canEmployee(
                        actor, permission, protectedPermission, employee, date))
            throw AuthorizationService.denied();
        return actor;
    }

    private DayPreview project(
            Long employee,
            LocalDate date,
            String username,
            String permission,
            String protectedPermission) {
        return projection
                .project(
                        employee,
                        new PreviewRequest(date, date.plusDays(1)),
                        username,
                        permission,
                        protectedPermission,
                        false,
                        false)
                .days()
                .getFirst();
    }

    private void revalidate(
            Long employee,
            List<LocalDate> dates,
            String username,
            String permission,
            String protectedPermission,
            EmployeeIdentityService.BusinessDateContext before) {
        for (var date : dates) access(employee, date, username, permission, protectedPermission);
        var after = businessTime.lockBusinessDate(clock);
        if (!before.settingsId().equals(after.settingsId()) || !before.date().equals(after.date()))
            throw stale();
    }

    private void requireDate(Instant at, LocalDate date, String timezone) {
        var zone = ZoneId.of(timezone);
        if (at.isBefore(date.atStartOfDay(zone).toInstant())
                || !at.isBefore(date.plusDays(1).atStartOfDay(zone).toInstant()))
            throw new BusinessRuleException(
                    "Attendance Time không thuộc workDate theo Business Timezone.");
    }

    private void finite(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày chấm công phải hữu hạn.");
    }

    private ConflictException stale() {
        return new ConflictException(
                "MANUAL log revision hoặc nguồn đã thay đổi; vui lòng tải lại.");
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private ManualRevisionResponse response(Long id, boolean replayed) {
        var r =
                jdbc.queryForMap(
                        "select"
                            + " c.*,v.event_at,v.is_voided,v.actor_id,v.recorded_at,v.reason,v.evidence_asset_id"
                            + " from attendance_manual_revision_commands c join"
                            + " attendance_log_revisions v on v.id=c.revision_id where"
                            + " c.revision_id=?",
                        id);
        var days =
                jdbc.query(
                        """
select d.*,case when d.source_type='BASE' then exists(select 1 from current_attendance_calculations c where c.id=d.base_run_id)
    else exists(select 1 from current_schedule_source_reconciliations c where c.id=d.reconciliation_run_id) end as current,
    exists(select 1 from attendance_issues i where i.id=d.pending_issue_id and i.state='OPEN') as pending_open
from attendance_manual_revision_days d where revision_id=? order by work_date
""",
                        (rs, n) ->
                                new DayCalculation(
                                        rs.getObject("work_date", LocalDate.class),
                                        rs.getLong("organization_settings_id"),
                                        rs.getString("business_timezone"),
                                        new CalculationOutcome(
                                                rs.getString("status"),
                                                rs.getString("source_type"),
                                                rs.getObject(
                                                        "BASE".equals(rs.getString("source_type"))
                                                                ? "base_run_id"
                                                                : "reconciliation_run_id",
                                                        Long.class),
                                                rs.getObject("correction_id", Long.class),
                                                rs.getBoolean("current"),
                                                rs.getString("pending_code"),
                                                rs.getObject("pending_issue_id", Long.class),
                                                rs.getBoolean("pending_open"))),
                        id);
        return new ManualRevisionResponse(
                id,
                number(r.get("log_id")),
                number(r.get("employee_id")),
                ((Number) r.get("revision_no")).intValue(),
                (String) r.get("action"),
                ((java.sql.Date) r.get("from_work_date")).toLocalDate(),
                ((java.sql.Date) r.get("work_date")).toLocalDate(),
                ((Timestamp) r.get("previous_event_at")).toInstant(),
                ((Timestamp) r.get("event_at")).toInstant(),
                (Boolean) r.get("is_voided"),
                number(r.get("actor_id")),
                ((Timestamp) r.get("recorded_at")).toInstant(),
                (String) r.get("reason"),
                number(r.get("evidence_asset_id")),
                replayed,
                days);
    }
}
