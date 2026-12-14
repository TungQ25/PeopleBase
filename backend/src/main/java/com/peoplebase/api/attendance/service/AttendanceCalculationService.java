package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.service.AttendanceCalculationEngine.Input;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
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
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Validated
@RequiredArgsConstructor
public class AttendanceCalculationService {
    public static final String CALCULATE = "attendance.calculate";
    public static final String PROTECTED = "attendance.calculate_protected";
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduleSourceCorrectionService corrections;
    private final ScheduleSourceReconciliationService reconciliation;
    private final ScheduledShiftPreviewService projection;
    private final AttendanceCalculationEngine engine;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Calculation calculate(
            Long employee, @NotNull @Valid CalculateRequest request, String username) {
        return calculateForCommand(employee, request, username, CALCULATE, PROTECTED);
    }

    Long correctionSchedule(Long employee, LocalDate date, String username) {
        return project(employee, date, username, AttendanceExceptionFoundation.RESOLVE,
                AttendanceExceptionFoundation.PROTECTED).scheduleId();
    }

    // Internal callers supply their own fixed command permission; it is never a request field.
    Calculation calculateForCommand(
            Long employee,
            CalculateRequest request,
            String username,
            String permission,
            String protectedPermission) {
        return calculateForCommand(employee, request, username, permission, protectedPermission, null, null);
    }

    Calculation calculateForMissing(Long employee, CalculateRequest request, String username, long period) {
        return calculateForCommand(employee, request, username, MissingAttendanceService.APPROVE, null, period, null);
    }

    Calculation calculateForCorrection(Long employee, CalculateRequest request, String username, long period) {
        return calculateForCommand(employee, request, username, AttendanceExceptionFoundation.RESOLVE,
                AttendanceExceptionFoundation.PROTECTED, null, period);
    }

    private Calculation calculateForCommand(Long employee, CalculateRequest request, String username,
            String permission, String protectedPermission, Long missingPeriod, Long correctionPeriod) {
        LocalDate date = request.workDate();
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày chấm công phải hữu hạn.");
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorize(employee, date, username, permission, protectedPermission);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        access = authorize(employee, date, username, permission, protectedPermission);
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var first = project(employee, date, username, permission, protectedPermission);
        if (first.scheduleId() == null)
            throw new AttendanceCalculationNotReadyException(
                    "SCHEDULE_NOT_ASSIGNED", "Chưa có lịch hiệu lực cho ngày chấm công.");
        scheduleLock.lockAll(List.of(first.scheduleId()));
        dateLock.lock(date);
        var business = businessTime.lockBusinessDate(clock);
        if (date.isAfter(business.date()))
            throw new ConflictException("Chưa tính kết quả cho ngày tương lai.");
        var day = project(employee, date, username, permission, protectedPermission);
        if (!Objects.equals(day.scheduleId(), first.scheduleId())
                || !Objects.equals(day.sourceCorrectionId(), first.sourceCorrectionId()))
            throw stale();
        guardSources(day);
        businessTime.lockSettingsAt(date, clock);
        if (correctionPeriod != null) {
            corrections.guardExceptionCorrection(employee, date, day.settings().timezone(), correctionPeriod);
        } else if (missingPeriod != null) {
            if (!corrections.canApplyMissing(employee, date, missingPeriod))
                throw stale();
        } else if (day.sourceCorrectionId()==null) corrections.guardBaseEvidence(employee,date,day.settings().timezone());
        else corrections.guardConsumers(employee,date,day.settings().timezone());
        var policies =
                jdbc.queryForList(
                        "select id from attendance_policy_versions where effective_period @> cast(?"
                            + " as date) and approved_at<=? for share",
                        Long.class,
                        date,
                        stamp(clock.instant()));
        if (policies.size() != 1)
            throw new AttendanceCalculationNotReadyException(
                    "POLICY_NOT_READY", "Cần đúng một Attendance Policy đã duyệt cover ngày tính.");
        Long policy = policies.getFirst();
        ZoneId zone = ZoneId.of(day.settings().timezone());
        var inputs =
                jdbc.query(
                        "select * from attendance_day_inputs(?,cast(? as date),?)",
                        (rs, n) ->
                                new Input(
                                        rs.getLong("log_id"),
                                        rs.getObject("log_revision_id", Long.class),
                                        rs.getString("event_type"),
                                        rs.getTimestamp("event_at").toInstant(),
                                        rs.getBoolean("voided"),
                                        rs.getBoolean("excluded")),
                        employee,
                        date,
                        zone.getId());
        for (var input : inputs) {
            authorize(
                    employee,
                    input.at().atZone(zone).toLocalDate(),
                    username,
                    permission,
                    protectedPermission);
            if (!input.voided() && !input.excluded() && input.at().isAfter(clock.instant()))
                throw new ConflictException(
                        "Evidence có thời điểm tương lai; chưa thể tính kết quả.");
        }
        String cover =
                day.contexts().contains("AFTER_APPROVED_LWD")
                        ? "AFTER_APPROVED_LWD"
                        : day.calendar() != null
                                ? "HOLIDAY"
                                : day.contexts().contains("TEMPORARILY_INACTIVE")
                                        ? "TEMPORARY_INACTIVE"
                                        : null;
        var matches = prepare(() -> engine.match(inputs, day, cover));
        Instant evaluated = clock.instant();
        boolean pending =
                prepare(
                        () ->
                                day.candidates().stream()
                                        .anyMatch(
                                                c ->
                                                        evaluated.isBefore(
                                                                AttendanceCalculationEngine.instant(
                                                                        date,
                                                                        c.revision().endTime(),
                                                                        zone))));
        if (pending)
            return new Calculation(
                    day.sourceCorrectionId() == null ? "BASE" : "CORRECTED",
                    null,
                    day.sourceCorrectionId(),
                    employee,
                    date,
                    "PENDING_SHIFT_END",
                    0,
                    policy,
                    false,
                    matches,
                    List.of(),
                    day.pendingCorrectionIssueIds(),
                    evaluated);
        // Validate pure calculation before delegating to a corrected-source writer as well.
        var results = prepare(() -> engine.calculate(day, matches, cover));
        if (day.sourceCorrectionId() != null) {
            var result = missingPeriod!=null?reconciliation.reconcileForMissing(employee,date,new ReconcileRequest(day.sourceCorrectionId(),request.reason()),username,permission,protectedPermission,missingPeriod):
                    reconciliation.reconcileForAttendance(
                            employee,
                            date,
                            new ReconcileRequest(day.sourceCorrectionId(), request.reason()),
                            username,
                            permission,
                            protectedPermission, correctionPeriod);
            return new Calculation(
                    "CORRECTED",
                    result.id(),
                    result.correctionId(),
                    employee,
                    date,
                    "CALCULATED",
                    result.revisionNo(),
                    result.policyId(),
                    result.current(),
                    result.matches(),
                    result.results(),
                    result.blockingIssueIds(),
                    evaluated);
        }
        if (day.storedShifts().size() != day.candidates().size()
                || day.storedShifts().stream()
                        .anyMatch(s -> !Boolean.TRUE.equals(s.matchesPreviewSources())))
            throw new AttendanceCalculationNotReadyException(
                    "SCHEDULE_NOT_MATERIALIZED",
                    "Nguồn lịch chưa materialize đầy đủ; cần sinh ca hoặc correction phù hợp.");
        var stored =
                day.storedShifts().stream().collect(Collectors.toMap(s -> s.slot().name(), s -> s));
        String key =
                jdbc.queryForObject(
                        "select attendance_calculation_input_key(?,cast(? as date),?)",
                        String.class,
                        employee,
                        date,
                        zone.getId());
        var existing =
                jdbc.queryForList(
                        "select id from current_attendance_calculations where employee_id=? and"
                            + " work_date=? and input_key=?",
                        Long.class,
                        employee,
                        date,
                        key);
        if (!existing.isEmpty()) {
            // An approval may postdate the run, including runs predating conflict tracking.
            trackLeave(existing.getFirst(), access.accountId());
            return read(existing.getFirst(), true);
        }
        int revision =
                jdbc.queryForObject(
                        "select coalesce(max(revision_no),0)+1 from attendance_calculation_runs"
                            + " where employee_id=? and work_date=?",
                        Integer.class,
                        employee,
                        date);
        Long run =
                jdbc.queryForObject(
                        """
insert into attendance_calculation_runs(employee_id,work_date,revision_no,schedule_assignment_id,schedule_id,organization_settings_id,business_timezone,
    policy_id,input_key,match_count,result_count,evaluated_at,actor_id,reason) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
""",
                        Long.class,
                        employee,
                        date,
                        revision,
                        day.assignmentId(),
                        day.scheduleId(),
                        day.settings().id(),
                        zone.getId(),
                        policy,
                        key,
                        matches.size(),
                        results.size(),
                        stamp(evaluated),
                        access.accountId(),
                        request.reason().strip());
        var tracker = new AttendanceExceptionTracker(jdbc, employee, access.accountId(), run, null);
        for (int i = 0; i < inputs.size(); i++) {
            var input = inputs.get(i);
            var match = matches.get(i);
            jdbc.update(
                    """
insert into attendance_calculation_matches(run_id,employee_id,log_id,log_revision_id,event_type,event_at,voided,excluded,status,slot,scheduled_shift_id)
values (?,?,?,?,?,?,?,?,?,?,?)
""",
                    run,
                    employee,
                    input.id(),
                    input.revision(),
                    input.type(),
                    stamp(input.at()),
                    input.voided(),
                    input.excluded(),
                    match.status(),
                    match.slot(),
                    match.slot() == null ? null : stored.get(match.slot()).id());
            tracker.match(input.id(), match.status());
        }
        for (var result : results) {
            var shift = stored.get(result.slot());
            Long id =
                    jdbc.queryForObject(
                            """
insert into attendance_calculation_results(run_id,employee_id,work_date,slot,shift_revision_id,scheduled_shift_id,schedule_id,is_holiday,
    requirement,completion,presence,covering_reason,in_log_id,out_log_id,effective_check_in,effective_check_out,late_seconds,early_leave_seconds,
    late_violation,early_leave_violation,normal_working_seconds) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
""",
                            Long.class,
                            run,
                            employee,
                            date,
                            result.slot(),
                            result.shiftRevisionId(),
                            shift.id(),
                            day.scheduleId(),
                            day.calendar() != null,
                            result.requirement(),
                            result.completion(),
                            result.presence(),
                            result.coveringReason(),
                            result.inLogId(),
                            result.outLogId(),
                            stamp(result.effectiveCheckIn()),
                            stamp(result.effectiveCheckOut()),
                            result.lateSeconds(),
                            result.earlyLeaveSeconds(),
                            result.lateViolation(),
                            result.earlyLeaveViolation(),
                            result.normalWorkingSeconds());
            tracker.result(id, result.presence(), shift.id());
        }
        trackLeave(run, access.accountId());
        var oldIssues =
                jdbc.queryForList(
                        """
select i.id from attendance_issues i where i.employee_id=? and i.state='OPEN' and (
    exists(select 1 from attendance_calculation_runs old where old.id=i.calculation_run_id and old.work_date=? and old.id<>?)
    or manual_pending_issue_for_day(i.id,i.employee_id,cast(? as date))
    or (i.code='INCOMPLETE' and exists(select 1 from attendance_results old join attendance_calculation_results n on n.scheduled_shift_id=old.scheduled_shift_id where old.id=i.result_id and n.run_id=?))
    or (i.calculation_run_id is null and i.source_reconciliation_run_id is null and i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and exists(select 1 from attendance_calculation_matches m where m.run_id=? and m.log_id=i.log_id))) order by i.id
""",
                        Long.class,
                        employee,
                        date,
                        run,
                        date,
                        run,
                        run);
        for (Long issue : oldIssues) {
            jdbc.update(
                    "insert into attendance_calculation_resolutions(issue_id,run_id) values (?,?)",
                    issue,
                    run);
            jdbc.update(
                    "update attendance_issues set"
                        + " state='RESOLVED',resolution='SOURCE_RESOLVED',resolution_reason=?,resolved_by_id=?,resolved_at=clock_timestamp()"
                        + " where id=? and state='OPEN'",
                    request.reason().strip(),
                    access.accountId(),
                    issue);
        }
        authorize(employee, date, username, permission, protectedPermission);
        var after = businessTime.lockBusinessDate(clock);
        if (!after.settingsId().equals(business.settingsId())
                || !after.date().equals(business.date())) throw stale();
        var actor = em.getReference(UserAccount.class, access.accountId());
        var audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("ATTENDANCE_CALCULATED");
        audit.setEntityType("AttendanceCalculationRun");
        audit.setEntityId(run);
        audit.setReason(request.reason().strip());
        audit.setAfterData(
                new AuditData(
                        1,
                        Map.of(
                                "runId",
                                run.toString(),
                                "policyId",
                                policy.toString(),
                                "inputKey",
                                key)));
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return read(run, true);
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

    private void guardSources(DayPreview day) {
        if (day.diagnostics().stream()
                        .anyMatch(
                                d ->
                                        !Set.of(
                                                        "PENDING_SOURCE_RECONCILIATION",
                                                        "STALE_SOURCE_RECONCILIATION",
                                                        "RESIGNATION_NOT_APPLIED")
                                                .contains(d.code()))
                || day.contexts().stream()
                        .anyMatch(
                                c ->
                                        Set.of(
                                                        "ACTUAL_JOIN_UNCONFIRMED",
                                                        "BEFORE_ACTUAL_JOIN",
                                                        "ONBOARDING_CLOSED")
                                                .contains(c)))
            throw new AttendanceCalculationNotReadyException(
                    "SOURCE_NOT_READY", "Nguồn Lifecycle/lịch/cấu hình chưa đủ để tính chấm công.");
        if (day.contexts().contains("RESIGNED") && !day.contexts().contains("AFTER_APPROVED_LWD"))
            throw new AttendanceCalculationNotReadyException(
                    "LIFECYCLE_NOT_READY",
                    "Thiếu Last Working Date đã duyệt cho Employee nghỉ việc.");
    }

    private AuthorizationService.Access authorize(
            Long employee,
            LocalDate date,
            String username,
            String permission,
            String protectedPermission) {
        var access = authorization.access(username);
        if (!authorization.canEmployee(access, permission, protectedPermission, employee, date))
            throw AuthorizationService.denied();
        return access;
    }

    private void trackLeave(long run, long actor) {
        jdbc.queryForObject("select record_leave_conflicts(?,null,?)", Integer.class, run, actor);
    }

    Calculation read(Long run, boolean effectiveLeave) {
        var r =
                jdbc.queryForMap(
                        "select r.*,exists(select 1 from current_attendance_calculations c where"
                            + " c.id=r.id) as current from attendance_calculation_runs r where"
                            + " id=?",
                        run);
        var matches =
                jdbc.query(
                        "select * from attendance_calculation_matches where run_id=? order by"
                            + " log_id",
                        (rs, n) ->
                                new Match(
                                        rs.getLong("log_id"),
                                        rs.getObject("log_revision_id", Long.class),
                                        rs.getString("event_type"),
                                        rs.getTimestamp("event_at").toInstant(),
                                        rs.getString("status"),
                                        rs.getString("slot")),
                        run);
        var results =
                jdbc.query(
                        """
                        select v.*,coalesce(l.presence,v.presence) as effective_presence,
                               coalesce(l.covering_reason,v.covering_reason) as effective_cover
                        from attendance_calculation_results v
                        left join current_attendance_leave_results l on l.result_id=v.id and ?
                        where v.run_id=? order by v.slot
                        """,
                        (rs, n) ->
                                new Result(
                                        rs.getString("slot"),
                                        rs.getLong("shift_revision_id"),
                                        rs.getString("requirement"),
                                        rs.getString("completion"),
                                        rs.getString("effective_presence"),
                                        rs.getString("effective_cover"),
                                        rs.getObject("in_log_id", Long.class),
                                        rs.getObject("out_log_id", Long.class),
                                        instant(rs.getTimestamp("effective_check_in")),
                                        instant(rs.getTimestamp("effective_check_out")),
                                        rs.getBigDecimal("late_seconds"),
                                        rs.getBigDecimal("early_leave_seconds"),
                                        rs.getBoolean("late_violation"),
                                        rs.getBoolean("early_leave_violation"),
                                        rs.getBigDecimal("normal_working_seconds")),
                        effectiveLeave, run);
        var issues =
                jdbc.queryForList(
                        "select id from attendance_issues where calculation_run_id=? and"
                            + " state='OPEN' and blocking order by id",
                        Long.class,
                        run);
        return new Calculation(
                "BASE",
                run,
                null,
                ((Number) r.get("employee_id")).longValue(),
                ((java.sql.Date) r.get("work_date")).toLocalDate(),
                "CALCULATED",
                ((Number) r.get("revision_no")).intValue(),
                ((Number) r.get("policy_id")).longValue(),
                (Boolean) r.get("current"),
                matches,
                results,
                issues,
                ((Timestamp) r.get("evaluated_at")).toInstant());
    }

    private <T> T prepare(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ConflictException conflict) {
            throw new AttendanceCalculationNotReadyException(
                    "CALCULATION_INPUT_CONFLICT", conflict.getMessage());
        }
    }

    private static Timestamp stamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static ConflictException stale() {
        return new ConflictException(
                "Nguồn hoặc ngày nghiệp vụ đã thay đổi; vui lòng thực hiện lại.");
    }
}
