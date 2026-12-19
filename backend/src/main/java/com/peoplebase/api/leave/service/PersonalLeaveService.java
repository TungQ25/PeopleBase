package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.DayPreview;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.service.ScheduledShiftPreviewService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.Balance;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Shift;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Type;
import com.peoplebase.api.leave.repository.CompensatoryJournal;
import com.peoplebase.api.organization.enums.ManagementLevel;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PersonalLeaveService {
    private final AuthorizationService auth;
    private final JdbcTemplate jdbc;
    private final LeaveBalanceService balances;
    private final CompensatoryJournal compensatory;
    private final LeaveAssignmentChecks checks;
    private final LeavePolicyGuard guard;
    private final ScheduledShiftPreviewService schedules;

    public record Policy(long assignmentId, String name, BigDecimal monthly, BigDecimal carry, LocalDate start,
                         LocalDate end, String verification, String code, int revisionNo, BigDecimal annualDays) {}
    public record Window(LocalDate last, LocalTime morning, LocalTime afternoon, LocalTime day) {}
    public record Year(LocalDate yearStart, LocalDate nextYearStart) {}
    public record Overview(LocalDate today, Window window, List<String> types, List<Shift> calendar,
                           Policy policy, Balance annual, BigDecimal compensatorySeconds, List<Year> years,
                           CompensatoryLeaveDtos.Balance compensatory) {}
    public record PolicyWorkspace(LocalDate today, String timezone, Window window, List<String> types, Policy annual) {}
    public enum DayKind { WORKING, SUNDAY_OFF, PATTERN_OFF, PUBLIC_HOLIDAY, COMPANY_DAY_OFF, UNCONFIRMED, OUTSIDE_EMPLOYMENT }
    public record CalendarShift(String unit, LocalTime start, LocalTime end) {}
    public record CalendarEvent(LocalDate date, long requestId, String requestCode, Type leaveType, Unit unit,
                                String status, boolean cancellationPending) {}
    public record CalendarDay(LocalDate date, DayKind kind, List<CalendarShift> shifts, List<CalendarEvent> events) {}
    public record Calendar(LocalDate today, YearMonth month, List<CalendarDay> days) {}
    public record DraftBalance(LocalDate yearStart, LocalDate nextYearStart, BigDecimal available, boolean closed) {}
    public record DraftContext(LocalDate today, Window window, List<String> types, List<Shift> shifts,
                               List<DraftBalance> annual, BigDecimal compensatorySeconds) {}

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Overview read(String username, YearMonth month, LocalDate yearStart) {
        var actor = auth.access(username);
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor, "leave.view", employee)) throw AuthorizationService.denied();
        var today = actor.date();
        var first = (month == null ? YearMonth.from(today) : month).atDay(1);
        var shifts = registeredShifts(employee,first,first.plusMonths(1));
        var years = jdbc.query("""
                select year_start,next_year_start from leave_entitlements where employee_id=? order by year_start desc
                """,(r,n) -> new Year(r.getObject(1,LocalDate.class),r.getObject(2,LocalDate.class)),employee).stream()
                .filter(year -> auth.canEmployee(actor,"leave.view","leave.view_protected",employee,year.yearStart())).toList();
        var comp = compensatory.hasAccount(employee) ? compensatory.balance(employee) : null;
        return new Overview(today,window(today),activeTypes(),shifts,policy(employee,today),balances.personal(actor,yearStart),
                comp == null ? BigDecimal.ZERO : comp.availableSeconds(),years,comp);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public DraftContext draftContext(String username) {
        var actor = personalViewer(username);
        var employee = actor.employeeId();
        if (!auth.canSelf(actor,"leave.create",employee)) throw AuthorizationService.denied();
        var today = actor.date();
        var window = window(today);
        var shifts = draftShifts(actor,employee,"leave.create",window);
        var years = jdbc.queryForList("""
                select year_start from leave_entitlements where employee_id=?
                    and year_start<=? and next_year_start>? order by year_start
                """,LocalDate.class,employee,window.last(),today);
        var annual = years.stream()
                .filter(start -> auth.canEmployee(actor,"leave.view","leave.view_protected",employee,start))
                .map(start -> balances.personal(actor,start))
                .map(balance -> new DraftBalance(balance.yearStart(),balance.nextYearStart(),balance.available(),balance.closed()))
                .toList();
        var comp = compensatory.hasAccount(employee) ? compensatory.balance(employee).availableSeconds() : null;
        return new DraftContext(today,window,activeTypes(),shifts,annual,comp);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public DraftContext onBehalfContext(long employee, String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (java.util.Objects.equals(actor.employeeId(),employee)
                || !auth.canEmployee(actor,"leave.view","leave.view_protected",employee,actor.date())
                || !auth.canEmployee(actor,"leave.create_for_others","leave.request_protected",employee,actor.date()))
            throw AuthorizationService.denied();
        var window = window(actor.date());
        return new DraftContext(actor.date(),window,activeTypes(),draftShifts(actor,employee,"leave.create_for_others",window),List.of(),null);
    }

    private List<Shift> draftShifts(Access actor,long employee,String permission,Window window) {
        return registeredShifts(employee,actor.date(),window.last().plusDays(1)).stream()
                .filter(shift -> auth.canEmployee(actor,permission,"leave.request_protected",employee,shift.date())).toList();
    }

    private List<Shift> registeredShifts(long employee, LocalDate first, LocalDate to) {
        return jdbc.query("""
                select distinct on (s.work_date,s.slot) s.work_date,s.slot,s.id
                from scheduled_shifts s where s.employee_id=? and s.work_date>=? and s.work_date<?
                and not s.is_holiday and not exists(select from work_calendar_days c where c.calendar_date=s.work_date)
                order by s.work_date,s.slot,s.revision_no desc
                """,(r,n) -> new Shift(r.getObject(1,LocalDate.class),Unit.valueOf(r.getString(2)),r.getLong(3)),
                employee,first,to);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public PolicyWorkspace policy(String username) {
        var actor = personalViewer(username);
        var time = guard.businessTime();
        return new PolicyWorkspace(time.date(),time.timezone(),window(time.date()),activeTypes(),
                policy(actor.employeeId(),time.date()));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Calendar calendar(String username, YearMonth month) {
        var actor = personalViewer(username);
        var selected = month == null ? YearMonth.from(actor.date()) : month;
        if (selected.getYear() < 1 || selected.isAfter(YearMonth.of(9999,11)))
            throw new BusinessRuleException("Tháng ngoài phạm vi được hỗ trợ.");
        var from = selected.atDay(1);
        var to = from.plusMonths(1);
        var source = schedules.personalLeave(new PreviewRequest(from,to),actor);
        var events = events(actor.employeeId(),from,to).stream().collect(Collectors.groupingBy(CalendarEvent::date));
        var days = source.days().stream().map(day -> calendarDay(day,events.getOrDefault(day.workDate(),List.of()))).toList();
        return new Calendar(source.businessDate(),selected,days);
    }

    private Access personalViewer(String username) {
        var actor = auth.access(username);
        if (actor.employeeId() == null || actor.level() == ManagementLevel.CEO
                || !auth.canSelf(actor,"leave.view",actor.employeeId())) throw AuthorizationService.denied();
        return actor;
    }

    private CalendarDay calendarDay(DayPreview day, List<CalendarEvent> events) {
        DayKind kind;
        List<CalendarShift> shifts = List.of();
        if (day.calendar() != null) {
            kind = DayKind.valueOf(day.calendar().type());
        } else if ("SUNDAY_OFF".equals(day.patternContext())) {
            kind = DayKind.SUNDAY_OFF;
        } else if (day.contexts().stream().anyMatch(List.of("BEFORE_ACTUAL_JOIN","ACTUAL_JOIN_UNCONFIRMED",
                "ONBOARDING_CLOSED","TEMPORARILY_INACTIVE","RESIGNED","AFTER_APPROVED_LWD")::contains)) {
            kind = DayKind.OUTSIDE_EMPLOYMENT;
        } else if ("PATTERN_OFF".equals(day.patternContext())) {
            kind = DayKind.PATTERN_OFF;
        } else {
            boolean corrected = day.sourceCorrectionId() != null && day.pendingCorrectionIssueIds().isEmpty()
                    && day.diagnostics().stream().noneMatch(d -> "STALE_SOURCE_RECONCILIATION".equals(d.code()));
            shifts = day.candidates().stream().filter(c -> c.revision() != null
                            && (corrected || day.storedShifts().stream().anyMatch(s ->
                            s.slot() == c.slot() && Boolean.TRUE.equals(s.matchesPreviewSources()))))
                    .map(c -> new CalendarShift(c.slot().name(),c.revision().startTime(),c.revision().endTime())).toList();
            kind = !shifts.isEmpty() && shifts.size() == day.candidates().size() ? DayKind.WORKING : DayKind.UNCONFIRMED;
        }
        return new CalendarDay(day.workDate(),kind,shifts,events);
    }

    private List<CalendarEvent> events(long employee, LocalDate from, LocalDate to) {
        return jdbc.query("""
                with calendar_slots as (
                    select e.request_id,e.work_date,e.slot from leave_effective_slots e
                        where e.employee_id=? and e.work_date>=? and e.work_date<?
                    union all
                    select d.request_id,d.work_date,d.slot from leave_current_days d
                        join workflow_requests w on w.id=d.request_id
                        where d.employee_id=? and d.work_date>=? and d.work_date<? and w.status in ('DRAFT','PENDING')
                )
                select d.work_date,w.id,w.request_code,l.leave_type_code,
                    case when count(distinct d.slot)=2 then 'DAY' else min(d.slot) end unit,
                    case when w.status<>'PENDING' then w.status when t.step_code='HR' then 'PENDING_HR_APPROVAL'
                        when t.step_code='MANAGER' then 'PENDING_MANAGER_APPROVAL' else 'PENDING' end as state,
                    exists(select from leave_cancellation_requests c join workflow_requests v on v.id=c.request_id
                        where c.original_leave_request_id=w.id and v.status='PENDING') cancellation_pending
                from calendar_slots d join workflow_requests w on w.id=d.request_id join leave_requests l on l.request_id=w.id
                left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                group by d.work_date,w.id,l.leave_type_code,t.step_code
                order by d.work_date,case w.status when 'APPROVED' then 1 when 'PENDING' then 2 else 3 end,w.id
                """,(r,n) -> new CalendarEvent(r.getObject(1,LocalDate.class),r.getLong(2),r.getString(3),
                Type.valueOf(r.getString(4)),Unit.valueOf(r.getString(5)),r.getString(6),r.getBoolean(7)),
                employee,from,to,employee,from,to);
    }

    private Policy policy(long employee, LocalDate today) {
        return jdbc.query("""
                select a.id,p.name,p.monthly_accrual_days,p.max_carry_forward_days,a.effective_from,a.effective_to,
                    p.code,p.revision_no,p.annual_entitlement_days
                from leave_policy_assignments a join leave_policies p on p.id=a.policy_id
                where a.employee_id=? and a.effective_from<=? and (a.effective_to is null or a.effective_to>?)
                """,(r,n) -> new Policy(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getBigDecimal(4),
                r.getObject(5,LocalDate.class),r.getObject(6,LocalDate.class),checks.status(r.getLong(1)).status(),
                r.getString(7),r.getInt(8),r.getBigDecimal(9)),employee,today,today).stream().findFirst().orElse(null);
    }

    private Window window(LocalDate today) {
        return jdbc.queryForObject("""
                select max_advance_months,morning_cutoff,afternoon_cutoff,day_cutoff
                from organization_settings where effective_period @> ? and approved_at is not null
                """,(r,n) -> new Window(YearMonth.from(today).plusMonths(r.getInt(1)).atEndOfMonth(),
                r.getObject(2,LocalTime.class),r.getObject(3,LocalTime.class),r.getObject(4,LocalTime.class)),today);
    }

    private List<String> activeTypes() {
        return jdbc.queryForList("select code from leave_types where status='ACTIVE' order by code",String.class);
    }
}
