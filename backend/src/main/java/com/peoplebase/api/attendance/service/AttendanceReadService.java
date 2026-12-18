package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceOverviewDtos.EmployeeRef;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Resolution;
import com.peoplebase.api.attendance.entity.AttendanceIssue.State;
import com.peoplebase.api.attendance.repository.AttendanceExceptionReadRepository;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Match;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Result;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.repository.AttendanceReadRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** One consistent read snapshot. Never calculates, resolves an issue or writes an audit. */
@Service
@RequiredArgsConstructor
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ,
        propagation = Propagation.REQUIRES_NEW)
public class AttendanceReadService {
    public static final String VIEW = "attendance.view", PROTECTED = "attendance.view_protected";
    private final AttendanceReadRepository repository;
    private final AttendanceExceptionReadRepository exceptions;
    private final AttendanceReadinessChecks checks;
    private final AuthorizationService authorization;
    private final EmployeeRepository employees;
    private final AttendanceCalculationService calculations;
    private final ScheduleSourceReconciliationService reconciliations;
    private final Clock clock;
    private final ScheduledShiftPreviewService schedules;
    private final EmployeeIdentityService businessTime;

    public DailyExceptions dailyExceptions(LocalDate workDate, Code code, Boolean blocking, int page, int size, String username) {
        paging(page,size);
        var actor = authorization.access(username).withoutSelfGrants();
        if (!actor.has(VIEW)) throw AuthorizationService.denied();
        var time = businessTime.businessDateContext(clock);
        var day = workDate == null ? time.date() : workDate;
        if (day.getYear() < 1 || day.getYear() > 9999) throw new BusinessRuleException("Ngày công không hợp lệ.");
        var scope = authorization.employeeScope(actor,VIEW,PROTECTED);
        if (!day.equals(actor.date())) scope = scope.and(authorization.employeeScope(actor,VIEW,PROTECTED,day));
        var ids = employees.findAll(scope).stream().map(e -> e.getId()).toList();
        if (ids.isEmpty()) return new DailyExceptions(day,time.timezone(),new Page<>(page,size,0,List.of()));
        var args = new HashMap<String,Object>();
        args.put("employees",ids);
        args.put("day",day);
        args.put("code",code == null ? null : code.name());
        args.put("blocking",blocking);
        args.put("now",Timestamp.from(time.checkedAt()));
        args.put("limit",size);
        args.put("offset",(long)page*size);
        var rows = exceptions.dailySearch(args).stream().map(row -> new DailyException(
                new EmployeeRef(number(row.get("employee_id")),(String)row.get("employee_code"),(String)row.get("employee_name"),null,null),
                summary(row),(String)row.get("slot"))).toList();
        return new DailyExceptions(day,time.timezone(),new Page<>(page,size,exceptions.dailyCount(args),rows));
    }

    public ExceptionSearch exceptions(Long employee, LocalDate from, LocalDate to, Code code, State state,
                                      int page, int size, String username) {
        paging(page, size);
        var ctx = context(employee, username);
        ctx.allow(ctx.access.date());
        var params = new HashMap<>(range(ctx, from, to, page, size, false));
        params.put("code", code == null ? null : code.name());
        params.put("state", state == null ? null : state.name());
        var items = exceptions.search(params).stream().map(this::summary).toList();
        return new ExceptionSearch(employee, from, to, ctx.observedAt,
                new Page<>(page, size, exceptions.count(params), items));
    }

    private ExceptionSummary summary(Map<String,Object> row) {
        var base = number(row.get("calculation_run_id"));
        var corrected = number(row.get("source_reconciliation_run_id"));
        var source = base != null ? SourceType.BASE : corrected != null ? SourceType.CORRECTED : null;
        var result = number(row.get(source == SourceType.BASE ? "calculation_result_id"
                : source == SourceType.CORRECTED ? "source_reconciliation_result_id" : "result_id"));
        var state = State.valueOf((String) row.get("state"));
        var resolution = (String) row.get("resolution");
        return new ExceptionSummary(number(row.get("id")), date(row.get("anchor")),
                Code.valueOf((String) row.get("code")), state, state == State.OPEN && Boolean.TRUE.equals(row.get("blocking")),
                source, base != null ? base : corrected, result, number(row.get("log_id")),
                number(row.get("scheduled_shift_id")), instant(row.get("created_at")),
                resolution == null ? null : Resolution.valueOf(resolution), instant(row.get("resolved_at")));
    }

    public ExceptionHistory exceptionHistory(Long employee, long issue, LocalDate day, String username) {
        return exceptionHistory(context(employee, username),issue,day);
    }

    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public ExceptionHistory exceptionHistoryForManagement(Long employee, long issue, LocalDate day, AuthorizationService.Access actor) {
        if (!actor.has(VIEW)) throw AuthorizationService.denied();
        return exceptionHistory(new Context(employee,actor,clock.instant()),issue,day);
    }

    private ExceptionHistory exceptionHistory(Context ctx, long issue, LocalDate day) {
        var employee = ctx.employee;
        ctx.allow(ctx.access.date());
        var params = new HashMap<String,Object>();
        params.put("employee", employee);
        params.put("issue", issue);
        params.put("day", day);
        params.put("now", Timestamp.from(ctx.observedAt));
        var row = exceptions.history(params);
        if (row == null) throw new ResourceNotFoundException("Không tìm thấy ngoại lệ của nhân viên.");
        ctx.allow(date(row.get("anchor")));
        Long base = number(row.get("resolved_base")), corrected = number(row.get("resolved_corrected"));
        return new ExceptionHistory(employee, summary(row), number(row.get("created_by_id")),
                number(row.get("resolved_by_id")), (String) row.get("resolution_reason"),
                number(row.get("review_period")), number(row.get("schedule_assignment_id")),
                number(row.get("missing_request_id")), number(row.get("leave_request_id")),
                number(row.get("leave_revision")), number(row.get("overtime_match_id")),
                base != null ? SourceType.BASE : corrected != null ? SourceType.CORRECTED : null,
                base != null ? base : corrected);
    }

    public FinalizationReadiness readiness(Long employee, long period, String username) {
        var ctx = context(employee, username);
        ctx.allow(ctx.access.date());
        var header = exceptions.period(period);
        if (header == null) throw new ResourceNotFoundException("Không tìm thấy kỳ công.");
        var start = date(header.get("start_date"));
        var end = date(header.get("end_date"));
        var state = (String) header.get("state");
        var params = new HashMap<>(range(ctx, start, end.plusDays(1), 0, 1, true));
        params.put("period", period);
        params.put("cycle", header.get("cycle_id"));
        var days = exceptions.days(params);
        if (days.isEmpty()) throw new ResourceNotFoundException("Nhân viên không thuộc kỳ công.");
        var reasons = new LinkedHashSet<String>();
        if (!"REVIEWING".equals(state)) reasons.add("NOT_REVIEWING");
        if (!end.isBefore(ctx.observedAt.atZone(zone(ctx.setting(end).timezone())).toLocalDate()))
            reasons.add("PERIOD_NOT_ENDED");
        var blocked = checks.blockers(employee, period, number(header.get("cycle_id")), days,
                date -> ctx.setting(date).timezone());
        return new FinalizationReadiness(employee, period, state, start, end, ctx.observedAt,
                reasons.isEmpty() && blocked.isEmpty(), List.copyOf(reasons), List.copyOf(blocked));
    }

    public LogSearch logs(
            Long employee, LocalDate from, LocalDate to, int page, int size, String username) {
        paging(page, size);
        var ctx = context(employee, username);
        var args = range(ctx, from, to, page, size, true);
        for (var date : repository.logDates(args)) ctx.allow(date);
        var rows = repository.logs(args);
        var output = new ArrayList<LogEntry>();
        for (var row : rows) {
            var date = date(row.get("work_date"));
            var version =
                    version(
                            ctx,
                            row,
                            number(row.get("log_revision_id")),
                            integer(row.get("revision_no")));
            var timezone = (String) row.get("business_timezone");
            ctx.allow(version.eventAt().atZone(zone(timezone)).toLocalDate());
            String status =
                    Boolean.TRUE.equals(row.get("voided"))
                            ? "VOIDED"
                            : Boolean.TRUE.equals(row.get("excluded"))
                                    ? "EXCLUDED"
                                    : !version.eventAt()
                                                    .atZone(zone(timezone))
                                                    .toLocalDate()
                                                    .equals(date)
                                            ? "OUT_OF_DAY"
                                            : "ACTIVE";
            output.add(
                    new LogEntry(
                            date,
                            number(row.get("settings_id")),
                            timezone,
                            number(row.get("log_id")),
                            (String) row.get("source"),
                            (String) row.get("event_type"),
                            status,
                            version,
                            number(row.get("missing_request_id"))));
        }
        return new LogSearch(
                employee,
                from,
                to,
                ctx.observedAt,
                new Page<>(page, size, repository.logCount(args), List.copyOf(output)));
    }

    public LogHistory log(Long employee, Long log, int page, int size, String username) {
        paging(page, size);
        var ctx = context(employee, username);
        var rawRow = repository.raw(employee, log);
        if (rawRow == null) throw new ResourceNotFoundException("Không tìm thấy Attendance Log.");
        var raw = version(ctx, rawRow, null, 0);
        var related = new TreeSet<>(repository.logHistoryDates(log, ctx.observedAt));
        related.add(raw.workDate());
        for (var date : related) ctx.allow(date);
        var latest = repository.latestRevision(log);
        var effective =
                latest == null
                        ? raw
                        : version(
                                ctx,
                                latest,
                                number(latest.get("id")),
                                integer(latest.get("revision_no")));
        related.add(effective.workDate());
        var revisions =
                repository.revisions(log, size, (long) page * size).stream()
                        .map(
                                row ->
                                        version(
                                                ctx,
                                                row,
                                                number(row.get("id")),
                                                integer(row.get("revision_no"))))
                        .toList();
        return new LogHistory(
                employee,
                log,
                (String) rawRow.get("source"),
                (String) rawRow.get("event_type"),
                number(rawRow.get("missing_request_id")),
                ctx.observedAt,
                raw,
                effective,
                Boolean.TRUE.equals(rawRow.get("excluded")),
                new Page<>(page, size, repository.revisionCount(log), revisions),
                List.copyOf(related));
    }

    public CurrentResults current(Long employee, LocalDate from, LocalDate to, String username) {
        return currentInSnapshot(employee, from, to, username);
    }

    public ManagementDay managementDay(Long employee, LocalDate date, String username) {
        if (date == null || date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày công không hợp lệ.");
        var access = authorization.access(username).withoutSelfGrants();
        if (!access.has(VIEW) || !authorization.canEmployee(access, VIEW, PROTECTED, employee, access.date())
                || !authorization.canEmployee(access, VIEW, PROTECTED, employee, date)) throw AuthorizationService.denied();
        var ctx = new Context(employee,access,clock.instant());
        var projection = schedules.project(employee,new PreviewRequest(date,date.plusDays(1)),username,VIEW,PROTECTED,false,false);
        var day = projection.days().getFirst();
        var publications = repository.publishedDay(employee,date);
        if (publications.size() > 1) throw new ConflictException("Có nhiều bản chốt cho cùng ngày công.");
        var published = publications.isEmpty() ? null : publications.getFirst();
        var periodRow = published != null ? published : day.cycle() == null ? null : repository.managementPeriod(day.cycle().cycleId(),date);
        var period = periodRow == null ? null : new ManagementPeriod(number(periodRow.get("period_id")),
                (String)periodRow.get("state"),periodRow.get("version_no") == null ? null : integer(periodRow.get("version_no")));
        boolean locked = period != null && "FINALIZED".equals(period.state());
        Long schedule = published != null ? number(published.get("schedule_id")) : day.scheduleId();
        var shifts = day.candidates().stream().map(c -> new ManagementShift(c.slot().name(),
                c.revision() == null ? null : c.revision().startTime(), c.revision() == null ? null : c.revision().endTime(),
                c.revision() == null ? null : c.revision().lateGraceMinutes(),
                c.revision() == null ? null : c.revision().earlyGraceMinutes())).toList();
        CalculationVersion calculation = null;
        String status = "NOT_CALCULATED";
        List<Issue> blockers;
        if (locked) {
            var current = exceptions.openIssues(range(ctx,date,date.plusDays(1),0,1,false));
            blockers = issues(current);
            if (published != null) {
                var baseRun = number(published.get("base_run_id"));
                var correctedRun = number(published.get("corrected_run_id"));
                if (baseRun != null) calculation = read(ctx,SourceType.BASE,baseRun);
                if (correctedRun != null) calculation = read(ctx,SourceType.CORRECTED,correctedRun);
            }
            shifts = calculation == null ? List.of() : calculation.results().stream()
                    .map(r -> repository.managementShift(r.slot(),r.shiftRevisionId())).toList();
            status = calculation == null ? "FINALIZED_UNAVAILABLE" : "FINALIZED";
        } else {
            var live = currentInSnapshot(employee,date,date.plusDays(1),username).days().getFirst();
            calculation = live.calculation();
            status = live.status();
            blockers = live.openBlockingIssues();
        }
        boolean writable = !locked && !date.isAfter(projection.businessDate()) && !Objects.equals(employee,access.employeeId());
        boolean evidence = "RESIGNED".equals(employees.getReferenceById(employee).getStatus().name());
        return new ManagementDay(employee,date,projection.businessDate(),ctx.setting(date).timezone(),
                schedule == null ? null : repository.scheduleName(schedule),period,shifts,status,calculation,blockers,evidence,
                writable && authorization.canEmployee(access,ManualAttendanceService.ENTRY,ManualAttendanceService.PROTECTED,employee,date),
                writable && authorization.canEmployee(access,ManualAttendanceRevisionService.EDIT,ManualAttendanceRevisionService.EDIT_PROTECTED,employee,date),
                writable && authorization.canEmployee(access,ManualAttendanceRevisionService.VOID,ManualAttendanceRevisionService.VOID_PROTECTED,employee,date),
                locked ? Map.of() : exceptions.incompleteIssues(employee,date));
    }

    /** Compose a SELF projection in the caller's consistent read snapshot; never a writer. */
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public CurrentResults currentInSnapshot(Long employee, LocalDate from, LocalDate to, String username) {
        var ctx = context(employee, username);
        var params = range(ctx, from, to, 0, 1, true);
        var open = exceptions.openIssues(params);
        var output = new ArrayList<DayResult>();
        for (var date = from; date.isBefore(to); date = date.plusDays(1)) {
            var setting = ctx.setting(date);
            var workDate = date;
            var blockers = open.stream().filter(i -> !workDate.isBefore(date(i.get("first_day")))
                    && workDate.isBefore(date(i.get("until_day")))).toList();
            var current = repository.current(employee, date);
            if (current.size() > 1)
                throw new ConflictException(
                        "Nguồn Attendance có nhiều run current; cần đối soát nguồn.");
            CalculationVersion calculation =
                    current.isEmpty()
                            ? null
                            : read(
                                    ctx,
                                    SourceType.valueOf(
                                            (String) current.getFirst().get("source_type")),
                                    number(current.getFirst().get("id")), true);
            String status =
                    calculation != null
                            ? "CALCULATED"
                            : repository.runCount(args(ctx, date, date.plusDays(1), 0, 1)) > 0
                                    ? "STALE"
                                    : "NOT_CALCULATED";
            var last = repository.lastAttempt(employee, date);
            LastAttempt attempt =
                    last == null
                            ? null
                            : new LastAttempt(
                                    number(last.get("log_id")),
                                    number(last.get("revision_id")),
                                    (String) last.get("status"),
                                    (String) last.get("pending_code"),
                                    instant(last.get("recorded_at")));
            output.add(
                    new DayResult(
                            date,
                            setting.id(),
                            setting.timezone(),
                            status,
                            repository.currentCorrection(employee, date),
                            calculation,
                            attempt,
                            issues(blockers)));
        }
        return new CurrentResults(employee, from, to, ctx.observedAt, List.copyOf(output));
    }

    public CalculationHistory history(
            Long employee, LocalDate from, LocalDate to, int page, int size, String username) {
        paging(page, size);
        var ctx = context(employee, username);
        var args = range(ctx, from, to, page, size, false);
        var items =
                repository.runs(args).stream()
                        .map(
                                row ->
                                        read(
                                                ctx,
                                                SourceType.valueOf((String) row.get("source_type")),
                                                number(row.get("id"))))
                        .toList();
        return new CalculationHistory(
                employee,
                from,
                to,
                ctx.observedAt,
                new Page<>(page, size, repository.runCount(args), items));
    }

    public CalculationVersion calculation(
            Long employee, SourceType source, Long id, String username) {
        if (source == null || id == null || id <= 0)
            throw new BusinessRuleException("Source type và run ID không hợp lệ.");
        return read(context(employee, username), source, id);
    }

    private CalculationVersion read(Context ctx, SourceType source, Long id) {
        return read(ctx, source, id, false);
    }

    private CalculationVersion read(Context ctx, SourceType source, Long id, boolean effectiveLeave) {
        var metadata = repository.run(ctx.employee, source, id);
        if (metadata == null)
            throw new ResourceNotFoundException(
                    "Không tìm thấy Attendance run trong Employee/source type này.");
        var date = date(metadata.get("work_date"));
        ctx.allow(date);
        var timezone = (String) metadata.get("business_timezone");
        List<Match> matches;
        List<Result> results;
        boolean current;
        if (source == SourceType.BASE) {
            var run = calculations.read(id, effectiveLeave);
            matches = run.matches();
            results = run.results();
            current = run.current();
        } else {
            var run = reconciliations.read(id);
            matches = run.matches();
            results = run.results();
            current = run.current();
        }
        for (var match : matches) ctx.allow(match.eventAt().atZone(zone(timezone)).toLocalDate());
        return new CalculationVersion(
                source,
                id,
                number(metadata.get("correction_id")),
                integer(metadata.get("source_revision_no")),
                ctx.employee,
                date,
                integer(metadata.get("revision_no")),
                number(metadata.get("organization_settings_id")),
                timezone,
                number(metadata.get("schedule_id")),
                number(metadata.get("policy_id")),
                number(metadata.get("actor_id")),
                (String) metadata.get("reason"),
                instant(metadata.get("created_at")),
                instant(metadata.get("evaluated_at")),
                current,
                matches,
                results,
                issues(repository.runIssues(source, id)),
                repository.resolutions(source, id));
    }

    private List<Issue> issues(List<Map<String, Object>> rows) {
        return rows.stream()
                .map(
                        r ->
                                new Issue(
                                        number(r.get("id")),
                                        (String) r.get("code"),
                                        (Boolean) r.get("blocking"),
                                        (String) r.get("state"),
                                        number(r.get("log_id")),
                                        (String) r.get("details")))
                .toList();
    }

    private LogVersion version(
            Context ctx, Map<String, Object> row, Long revision, int revisionNo) {
        var at = instant(row.get("event_at"));
        var pin = date(row.get("pin_date"));
        Setting setting;
        String source;
        if (pin != null) {
            ctx.allow(pin);
            setting =
                    new Setting(
                            number(row.get("pin_settings_id")), (String) row.get("pin_timezone"));
            source = "PINNED";
        } else {
            var dates = repository.datesFor(at, ctx.observedAt);
            for (var date : dates) ctx.allow(date);
            if (dates.size() != 1)
                throw new ConflictException(
                        "Không xác định duy nhất ngày/timezone của legacy log; cần đối soát"
                                + " nguồn.");
            pin = dates.getFirst();
            setting = ctx.setting(pin);
            source = "AS_OF_SETTINGS";
        }
        if (setting.id() == null || setting.timezone() == null)
            throw new ConflictException("Thiếu Settings đã pin của log.");
        ctx.allow(at.atZone(zone(setting.timezone())).toLocalDate());
        return new LogVersion(
                revision,
                revisionNo,
                at,
                Boolean.TRUE.equals(row.get("is_voided")) || Boolean.TRUE.equals(row.get("voided")),
                number(row.get("actor_id")),
                instant(row.get("recorded_at")),
                (String) row.get("reason"),
                number(row.get("evidence_asset_id")),
                pin,
                setting.id(),
                setting.timezone(),
                source,
                instant(row.get("previous_event_at")));
    }

    private Map<String, Object> range(
            Context ctx, LocalDate from, LocalDate to, int page, int size, boolean settings) {
        if (from == null || to == null) throw new BusinessRuleException("Cần from và to.");
        ScheduleGenerationService.validateRange(from, to);
        for (var date = from; date.isBefore(to); date = date.plusDays(1)) {
            ctx.allow(date);
            if (settings) ctx.setting(date);
        }
        return args(ctx, from, to, page, size);
    }

    private Map<String, Object> args(
            Context ctx, LocalDate from, LocalDate to, int page, int size) {
        return Map.of(
                "employee",
                ctx.employee,
                "from",
                from,
                "to",
                to,
                "now",
                Timestamp.from(ctx.observedAt),
                "limit",
                size,
                "offset",
                (long) page * size);
    }

    private Context context(Long employee, String username) {
        var access = authorization.access(username);
        if (!access.has(VIEW)) throw AuthorizationService.denied();
        if (!employees.existsById(employee))
            throw new ResourceNotFoundException("Không tìm thấy Employee.");
        return new Context(employee, access, clock.instant());
    }

    private void paging(int page, int size) {
        if (page < 0 || size < 1 || size > 100)
            throw new BusinessRuleException("page phải không âm; size từ 1 đến 100.");
    }

    private ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException invalid) {
            throw new ConflictException("Business Timezone của nguồn không khả dụng.");
        }
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private int integer(Object value) {
        return ((Number) value).intValue();
    }

    private Instant instant(Object value) {
        return value == null ? null : ((Timestamp) value).toInstant();
    }

    private LocalDate date(Object value) {
        return value == null
                ? null
                : value instanceof LocalDate d ? d : ((java.sql.Date) value).toLocalDate();
    }

    private record Setting(Long id, String timezone) {}

    private final class Context {
        final Long employee;
        final AuthorizationService.Access access;
        final Instant observedAt;
        final Set<LocalDate> checked = new HashSet<>();
        final Map<LocalDate, Setting> settings = new HashMap<>();

        Context(Long employee, AuthorizationService.Access access, Instant observedAt) {
            this.employee = employee;
            this.access = access;
            this.observedAt = observedAt;
        }

        void allow(LocalDate date) {
            if (checked.contains(date)) return;
            if (!authorization.canEmployee(access, VIEW, PROTECTED, employee, date))
                throw AuthorizationService.denied();
            checked.add(date);
        }

        Setting setting(LocalDate date) {
            return settings.computeIfAbsent(
                    date,
                    d -> {
                        var rows = repository.settings(d, observedAt);
                        if (rows.size() != 1)
                            throw new ConflictException(
                                    "Cần đúng một Settings đã duyệt cover ngày tra cứu.");
                        return new Setting(
                                number(rows.getFirst().get("id")),
                                (String) rows.getFirst().get("business_timezone"));
                    });
        }
    }
}
