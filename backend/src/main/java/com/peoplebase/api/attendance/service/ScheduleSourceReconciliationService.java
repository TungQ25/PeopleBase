package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.repository.*;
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

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Operational reconciliation of corrected, unsealed source days; never publishes a Period. */
@Service
@Validated
@RequiredArgsConstructor
public class ScheduleSourceReconciliationService {
    public static final String RECONCILE = "attendance.reconcile_schedule_source";
    public static final String PROTECTED = "attendance.reconcile_schedule_source_protected";
    public static final String VIEW = "attendance.view_schedule_reconciliation";
    public static final String VIEW_PROTECTED = "attendance.view_schedule_reconciliation_protected";
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduleSourceCorrectionService corrections;
    private final ScheduledShiftPreviewService projection;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reconciliation reconcile(
            Long employee,
            LocalDate date,
            @NotNull @Valid ReconcileRequest request,
            String username) {
        finite(date);
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorize(employee, date, username, RECONCILE, PROTECTED);
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var ids =
                jdbc.queryForList(
                        "select id from current_schedule_source_corrections where employee_id=? and"
                                + " work_date=?",
                        Long.class,
                        employee,
                        date);
        if (ids.isEmpty())
            throw new ResourceNotFoundException("Ngày chưa có correction nguồn lịch.");
        Long correction = ids.getFirst();
        if (!correction.equals(request.expectedCorrectionId())) throw stale();
        scheduleLock.lockAll(
                jdbc.queryForList(
                        "select schedule_id from schedule_source_corrections where id=?",
                        Long.class,
                        correction));
        dateLock.lock(date);
        var business = businessTime.lockBusinessDate(clock);
        if (date.isAfter(business.date()))
            throw new ConflictException("Chưa đối soát kết quả Attendance cho ngày tương lai.");
        var day =
                projection
                        .project(
                                employee,
                                new PreviewRequest(date, date.plusDays(1)),
                                username,
                                RECONCILE,
                                PROTECTED,
                                false)
                        .days()
                        .getFirst();
        if (!correction.equals(day.sourceCorrectionId())) throw stale();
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
            throw new ConflictException("Nguồn Lifecycle/cấu hình chưa đủ để đối soát.");
        if (day.contexts().contains("RESIGNED") && !day.contexts().contains("AFTER_APPROVED_LWD"))
            throw new ConflictException(
                    "Thiếu nguồn Last Working Date hợp lệ cho Employee đã nghỉ việc.");
        corrections.guardConsumers(employee, date, day.settings().timezone());
        for (var candidate : day.candidates())
            if (clock.instant()
                    .isBefore(
                            instant(
                                    date,
                                    candidate.revision().endTime(),
                                    ZoneId.of(day.settings().timezone()))))
                throw new ConflictException("Ca chưa kết thúc; chưa chốt kết quả đối soát nguồn.");
        var policies =
                jdbc.queryForList(
                        "select id from attendance_policy_versions where effective_period @> cast(?"
                                + " as date) and approved_at<=? for share",
                        Long.class,
                        date,
                        java.sql.Timestamp.from(clock.instant()));
        if (policies.size() != 1)
            throw new ConflictException(
                    "Cần đúng một Attendance Policy đã duyệt cover ngày đối soát.");
        Long policy = policies.getFirst();
        String key =
                jdbc.queryForObject(
                        "select schedule_reconciliation_input_key(?)", String.class, correction);
        var existing =
                jdbc.queryForList(
                        "select id from schedule_source_reconciliations where correction_id=? and"
                                + " input_key=?",
                        Long.class,
                        correction,
                        key);
        if (!existing.isEmpty()) {
            var result = read(existing.getFirst());
            authorizeEvidenceDates(result, username, RECONCILE, PROTECTED);
            return result;
        }

        var logs = inputs(correction);
        for (LocalDate inputDate :
                logs.stream()
                        .map(l -> l.at().atZone(ZoneId.of(day.settings().timezone())).toLocalDate())
                        .distinct()
                        .toList()) authorize(employee, inputDate, username, RECONCILE, PROTECTED);
        if (logs.stream()
                .anyMatch(l -> !l.voided() && !l.excluded() && l.at().isAfter(clock.instant())))
            throw new ConflictException("Evidence có thời điểm tương lai; chưa thể đối soát.");
        String cover =
                day.contexts().contains("AFTER_APPROVED_LWD")
                        ? "AFTER_APPROVED_LWD"
                        : day.calendar() != null
                                ? "HOLIDAY"
                                : day.contexts().contains("TEMPORARILY_INACTIVE")
                                        ? "TEMPORARY_INACTIVE"
                                        : null;
        var matches = match(logs, day, cover);
        var results = calculate(day, matches, cover);
        int revision =
                jdbc.queryForObject(
                        "select coalesce(max(revision_no),0)+1 from schedule_source_reconciliations"
                                + " where correction_id=?",
                        Integer.class,
                        correction);
        Long run =
                jdbc.queryForObject(
                        """
insert into schedule_source_reconciliations(correction_id,employee_id,work_date,revision_no,policy_id,input_key,match_count,result_count,reason,actor_id)
values (?,?,?,?,?,?,?,?,?,?) returning id
""",
                        Long.class,
                        correction,
                        employee,
                        date,
                        revision,
                        policy,
                        key,
                        matches.size(),
                        results.size(),
                        request.reason().strip(),
                        access.accountId());
        for (int i = 0; i < logs.size(); i++) {
            var log = logs.get(i);
            var m = matches.get(i);
            jdbc.update(
                    """
insert into schedule_source_reconciliation_matches(run_id,correction_id,log_id,log_revision_id,event_type,event_at,voided,excluded,status,slot)
values (?,?,?,?,?,?,?,?,?,?)
""",
                    run,
                    correction,
                    log.id(),
                    log.revision(),
                    log.type(),
                    timestamp(log.at()),
                    log.voided(),
                    log.excluded(),
                    m.status(),
                    m.slot());
            if (Set.of("UNMATCHED", "UNSCHEDULED_ATTENDANCE").contains(m.status()))
                issue(employee, day, run, null, m.logId(), m.status(), access.accountId());
        }
        for (var r : results) {
            Long result =
                    jdbc.queryForObject(
                            """
insert into schedule_source_reconciliation_results(run_id,correction_id,employee_id,work_date,slot,shift_revision_id,
    requirement,completion,presence,covering_reason,in_log_id,out_log_id,effective_check_in,effective_check_out,
    late_seconds,early_leave_seconds,late_violation,early_leave_violation,normal_working_seconds)
values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
""",
                            Long.class,
                            run,
                            correction,
                            employee,
                            date,
                            r.slot(),
                            r.shiftRevisionId(),
                            r.requirement(),
                            r.completion(),
                            r.presence(),
                            r.coveringReason(),
                            r.inLogId(),
                            r.outLogId(),
                            timestamp(r.effectiveCheckIn()),
                            timestamp(r.effectiveCheckOut()),
                            r.lateSeconds(),
                            r.earlyLeaveSeconds(),
                            r.lateViolation(),
                            r.earlyLeaveViolation(),
                            r.normalWorkingSeconds());
            if ("INCOMPLETE".equals(r.presence()))
                issue(employee, day, run, result, null, "INCOMPLETE", access.accountId());
        }
        // Resolve only invalidations for this employee/day, including superseded predecessors.
        var pending =
                jdbc.queryForList(
                        """
select issue_id from pending_schedule_source_reconciliation where employee_id=? and work_date=?
union select i.id from attendance_issues i join schedule_source_reconciliations r on r.id=i.source_reconciliation_run_id
where r.employee_id=? and r.work_date=? and r.id<>? and i.state='OPEN'
union select i.id from attendance_issues i where i.employee_id=? and i.state='OPEN'
and i.source_reconciliation_run_id is null and (
    (i.code='INCOMPLETE' and exists(select 1 from schedule_source_invalidations v where v.result_id=i.result_id and v.employee_id=? and v.work_date=?))
    or (i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and exists(select 1 from schedule_source_reconciliation_matches m where m.run_id=? and m.log_id=i.log_id))) order by 1
""",
                        Long.class,
                        employee,
                        date,
                        employee,
                        date,
                        run,
                        employee,
                        employee,
                        date,
                        run);
        for (Long issue : pending) {
            jdbc.update(
                    "insert into schedule_source_reconciliation_resolutions(issue_id,run_id) values"
                            + " (?,?)",
                    issue,
                    run);
            jdbc.update(
                    "update attendance_issues set"
                        + " state='RESOLVED',resolution='SOURCE_RESOLVED',resolution_reason=?,resolved_by_id=?,resolved_at=CURRENT_TIMESTAMP"
                        + " where id=? and state='OPEN'",
                    request.reason().strip(),
                    access.accountId(),
                    issue);
        }
        authorize(employee, date, username, RECONCILE, PROTECTED);
        var after = businessTime.lockBusinessDate(clock);
        if (!business.settingsId().equals(after.settingsId())
                || !business.date().equals(after.date())) throw stale();
        AuditLog audit = new AuditLog();
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("SCHEDULE_SOURCE_RECONCILED");
        audit.setEntityType("ScheduleSourceReconciliation");
        audit.setEntityId(run);
        audit.setReason(request.reason().strip());
        audit.setAfterData(
                new AuditData(
                        1,
                        Map.of(
                                "correctionId",
                                correction.toString(),
                                "runId",
                                run.toString(),
                                "policyId",
                                policy.toString())));
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return read(run);
    }

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ,
            propagation = Propagation.REQUIRES_NEW)
    public Reconciliation current(Long employee, LocalDate date, String username) {
        finite(date);
        authorize(employee, date, username, VIEW, VIEW_PROTECTED);
        var ids =
                jdbc.queryForList(
                        "select id from current_schedule_source_reconciliations where employee_id=?"
                                + " and work_date=?",
                        Long.class,
                        employee,
                        date);
        if (ids.isEmpty())
            throw new ConflictException(
                    "Nguồn hoặc log đã đổi/chưa đối soát; chưa có kết quả current.");
        var result = read(ids.getFirst());
        authorizeEvidenceDates(result, username, VIEW, VIEW_PROTECTED);
        return result;
    }

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ,
            propagation = Propagation.REQUIRES_NEW)
    public List<Reconciliation> history(
            Long employee, LocalDate from, LocalDate to, String username) {
        // Reuse the historical reader's whole-range authorization and response bounds.
        projection.project(
                employee, new PreviewRequest(from, to), username, VIEW, VIEW_PROTECTED, false);
        var ids =
                jdbc.queryForList(
                        "select id from schedule_source_reconciliations where employee_id=? and"
                                + " work_date>=? and work_date<? order by"
                                + " work_date,correction_id,revision_no limit 1001",
                        Long.class,
                        employee,
                        from,
                        to);
        if (ids.size() > 1000)
            throw new BusinessRuleException(
                    "Lịch sử có hơn 1000 phiên; vui lòng thu hẹp khoảng ngày.");
        return ids.stream()
                .map(
                        id -> {
                            var result = read(id);
                            authorizeEvidenceDates(result, username, VIEW, VIEW_PROTECTED);
                            return result;
                        })
                .toList();
    }

    private void authorizeEvidenceDates(
            Reconciliation run, String username, String permission, String protectedPermission) {
        String timezone =
                jdbc.queryForObject(
                        "select business_timezone from schedule_source_corrections where id=?",
                        String.class,
                        run.correctionId());
        for (LocalDate inputDate :
                run.matches().stream()
                        .map(m -> m.eventAt().atZone(ZoneId.of(timezone)).toLocalDate())
                        .distinct()
                        .toList())
            authorize(run.employeeId(), inputDate, username, permission, protectedPermission);
    }

    private record Input(
            Long id, Long revision, String type, Instant at, boolean voided, boolean excluded) {}

    private List<Input> inputs(Long correction) {
        return jdbc.query(
                "select * from schedule_reconciliation_inputs(?)",
                (rs, n) ->
                        new Input(
                                rs.getLong("log_id"),
                                rs.getObject("log_revision_id", Long.class),
                                rs.getString("event_type"),
                                rs.getTimestamp("event_at").toInstant(),
                                rs.getBoolean("voided"),
                                rs.getBoolean("excluded")),
                correction);
    }

    private List<Match> match(List<Input> logs, DayPreview day, String cover) {
        ZoneId zone = ZoneId.of(day.settings().timezone());
        List<Match> matches = new ArrayList<>();
        for (var l : logs) {
            String status;
            String slot = null;
            if (l.voided()) status = "VOIDED";
            else if (l.excluded()) status = "EXCLUDED";
            else if (!l.at().atZone(zone).toLocalDate().equals(day.workDate()))
                status = "OUT_OF_DAY";
            else if (cover != null || day.candidates().isEmpty()) status = "UNSCHEDULED_ATTENDANCE";
            else {
                var candidates =
                        day.candidates().stream()
                                .filter(
                                        c -> {
                                            var r = c.revision();
                                            var from =
                                                    l.type().equals("CHECK_IN")
                                                            ? r.checkinFrom()
                                                            : r.checkoutFrom();
                                            var to =
                                                    l.type().equals("CHECK_IN")
                                                            ? r.checkinTo()
                                                            : r.checkoutTo();
                                            return !l.at().isBefore(
                                                                    instant(
                                                                            day.workDate(),
                                                                            from,
                                                                            zone))
                                                    && !l.at().isAfter(
                                                                    instant(
                                                                            day.workDate(),
                                                                            to,
                                                                            zone));
                                        })
                                .toList();
                if (candidates.size() > 1)
                    throw new ConflictException("Matching window có ambiguity; không tự chọn ca.");
                status = candidates.isEmpty() ? "UNMATCHED" : "MATCHED";
                if (!candidates.isEmpty()) slot = candidates.getFirst().slot().name();
            }
            matches.add(new Match(l.id(), l.revision(), l.type(), l.at(), status, slot));
        }
        return List.copyOf(matches);
    }

    private List<Result> calculate(DayPreview day, List<Match> matches, String cover) {
        ZoneId zone = ZoneId.of(day.settings().timezone());
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < day.candidates().size(); i++)
            for (int j = i + 1; j < day.candidates().size(); j++) {
                var a = day.candidates().get(i).revision();
                var b = day.candidates().get(j).revision();
                if (a.startTime().isBefore(b.endTime()) && b.startTime().isBefore(a.endTime()))
                    throw new ConflictException(
                            "Khung làm việc của các ca chồng lấn; cần sửa nguồn trước khi tính phút"
                                    + " bình thường.");
            }
        for (var c : day.candidates()) {
            var in =
                    matches.stream()
                            .filter(
                                    m ->
                                            c.slot().name().equals(m.slot())
                                                    && m.eventType().equals("CHECK_IN"))
                            .min(Comparator.comparing(Match::eventAt).thenComparing(Match::logId))
                            .orElse(null);
            var out =
                    matches.stream()
                            .filter(
                                    m ->
                                            c.slot().name().equals(m.slot())
                                                    && m.eventType().equals("CHECK_OUT"))
                            .max(Comparator.comparing(Match::eventAt).thenComparing(Match::logId))
                            .orElse(null);
            if (in != null && out != null && in.eventAt().isAfter(out.eventAt()))
                throw new ConflictException(
                        "CHECK_OUT trước CHECK_IN; cần correction evidence trước khi tính lại.");
            var r = c.revision();
            Instant start = instant(day.workDate(), r.startTime(), zone),
                    end = instant(day.workDate(), r.endTime(), zone);
            BigDecimal late = in == null ? BigDecimal.ZERO : seconds(start, in.eventAt());
            BigDecimal early = out == null ? BigDecimal.ZERO : seconds(out.eventAt(), end);
            BigDecimal normal = BigDecimal.ZERO;
            if (in != null && out != null)
                normal =
                        seconds(
                                in.eventAt().isAfter(start) ? in.eventAt() : start,
                                out.eventAt().isBefore(end) ? out.eventAt() : end);
            String completion =
                    in == null && out == null
                            ? "NO_ATTENDANCE"
                            : in != null && out != null ? "COMPLETE" : "INCOMPLETE";
            results.add(
                    new Result(
                            c.slot().name(),
                            r.id(),
                            cover == null ? "REQUIRED" : "NOT_REQUIRED",
                            completion,
                            cover != null
                                    ? "NOT_REQUIRED"
                                    : completion.equals("COMPLETE")
                                            ? "ATTENDED"
                                            : completion.equals("INCOMPLETE")
                                                    ? "INCOMPLETE"
                                                    : "ABSENT",
                            cover,
                            in == null ? null : in.logId(),
                            out == null ? null : out.logId(),
                            in == null ? null : in.eventAt(),
                            out == null ? null : out.eventAt(),
                            late,
                            early,
                            cover == null
                                    && late.compareTo(
                                                    BigDecimal.valueOf(r.lateGraceMinutes() * 60L))
                                            > 0,
                            cover == null
                                    && early.compareTo(
                                                    BigDecimal.valueOf(r.earlyGraceMinutes() * 60L))
                                            > 0,
                            normal));
        }
        return List.copyOf(results);
    }

    private static Instant instant(LocalDate d, LocalTime t, ZoneId z) {
        var local = LocalDateTime.of(d, t);
        var offsets = z.getRules().getValidOffsets(local);
        if (offsets.size() != 1)
            throw new ConflictException(
                    "Giờ ca rơi vào timezone gap/overlap; cần cấu hình rõ trước đối soát.");
        return local.toInstant(offsets.getFirst());
    }

    private static BigDecimal seconds(Instant from, Instant to) {
        return to.isAfter(from)
                ? BigDecimal.valueOf(Duration.between(from, to).toNanos(), 9)
                : BigDecimal.ZERO;
    }

    private void issue(
            Long employee,
            DayPreview day,
            Long run,
            Long result,
            Long log,
            String code,
            Long actor) {
        // Each calculated version owns its exceptions; no old evidence or issue is silently waived.
        jdbc.update(
                """
insert into attendance_issues(employee_id,scheduled_shift_id,log_id,source_reconciliation_result_id,source_reconciliation_run_id,code,blocking,details,created_by_id)
values (?,?,?,?,?,?,true,?,?)
""",
                employee,
                day.storedShifts().getFirst().id(),
                log,
                result,
                run,
                code,
                "Source reconciliation=" + run + "; correction=" + day.sourceCorrectionId(),
                actor);
    }

    private Reconciliation read(Long run) {
        var row =
                jdbc.queryForMap(
                        "select r.*,exists(select 1 from current_schedule_source_reconciliations c"
                            + " where c.id=r.id) as current from schedule_source_reconciliations r"
                            + " where id=?",
                        run);
        var matches =
                jdbc.query(
                        "select * from schedule_source_reconciliation_matches where run_id=? order"
                                + " by log_id",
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
                        "select * from schedule_source_reconciliation_results where run_id=? order"
                                + " by slot",
                        (rs, n) ->
                                new Result(
                                        rs.getString("slot"),
                                        rs.getLong("shift_revision_id"),
                                        rs.getString("requirement"),
                                        rs.getString("completion"),
                                        rs.getString("presence"),
                                        rs.getString("covering_reason"),
                                        rs.getObject("in_log_id", Long.class),
                                        rs.getObject("out_log_id", Long.class),
                                        value(rs.getTimestamp("effective_check_in")),
                                        value(rs.getTimestamp("effective_check_out")),
                                        rs.getBigDecimal("late_seconds"),
                                        rs.getBigDecimal("early_leave_seconds"),
                                        rs.getBoolean("late_violation"),
                                        rs.getBoolean("early_leave_violation"),
                                        rs.getBigDecimal("normal_working_seconds")),
                        run);
        var resolved =
                jdbc.queryForList(
                        "select issue_id from schedule_source_reconciliation_resolutions where"
                                + " run_id=? order by issue_id",
                        Long.class,
                        run);
        var blocking =
                jdbc.queryForList(
                        """
select i.id from attendance_issues i where i.employee_id=? and i.state='OPEN' and i.blocking
and (i.source_reconciliation_result_id in (select id from schedule_source_reconciliation_results where run_id=?)
    or i.log_id in (select log_id from schedule_source_reconciliation_matches where run_id=?)) order by i.id
""",
                        Long.class,
                        row.get("employee_id"),
                        run,
                        run);
        return new Reconciliation(
                run,
                (Long) row.get("correction_id"),
                (Long) row.get("employee_id"),
                ((java.sql.Date) row.get("work_date")).toLocalDate(),
                (Integer) row.get("revision_no"),
                (Long) row.get("policy_id"),
                (Boolean) row.get("current"),
                matches,
                results,
                resolved,
                blocking,
                (String) row.get("reason"),
                (Long) row.get("actor_id"),
                ((java.sql.Timestamp) row.get("created_at")).toInstant());
    }

    private AuthorizationService.Access authorize(
            Long employee,
            LocalDate date,
            String username,
            String permission,
            String protectedPermission) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, permission);
        if (!authorization.canEmployee(access, permission, protectedPermission, employee, date))
            throw AuthorizationService.denied();
        return access;
    }

    private static java.sql.Timestamp timestamp(Instant i) {
        return i == null ? null : java.sql.Timestamp.from(i);
    }

    private static Instant value(java.sql.Timestamp i) {
        return i == null ? null : i.toInstant();
    }

    private static void finite(LocalDate d) {
        if (d == null || d.getYear() < 1 || d.getYear() > 9999)
            throw new BusinessRuleException("Ngày đối soát phải hữu hạn.");
    }

    private static ConflictException stale() {
        return new ConflictException("Nguồn correction đã đổi; vui lòng tải lại.");
    }
}
