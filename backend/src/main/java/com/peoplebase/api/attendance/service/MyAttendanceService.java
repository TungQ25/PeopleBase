package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.MyAttendanceDtos.Period;
import com.peoplebase.api.attendance.dto.MyAttendanceDtos;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class MyAttendanceService {
    private final AuthorizationService auth;
    private final EmployeeIdentityService business;
    private final ScheduledShiftPreviewService schedules;
    private final AttendanceReadService reader;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public Overview overview(LocalDate from, LocalDate to, String username) {
        var actor = auth.access(username);
        Long employee = actor.employeeId();
        if (employee == null || !auth.canEmployee(actor, AttendanceReadService.VIEW,
                AttendanceReadService.PROTECTED, employee, actor.date())) throw AuthorizationService.denied();
        var time = business.businessDateContext(clock);
        var periods = periods(employee, time.date().minusYears(1), time.date().plusMonths(3)).stream()
                .filter(p -> p.startDate().datesUntil(p.endDate().plusDays(1)).allMatch(d ->
                        auth.canEmployee(actor, AttendanceReadService.VIEW, AttendanceReadService.PROTECTED, employee, d))).toList();
        if ((from == null) != (to == null)) throw new BusinessRuleException("Cần cả ngày bắt đầu và ngày kết thúc.");
        if (from == null) {
            var current = periods.stream().filter(p -> !time.date().isBefore(p.startDate()) && !time.date().isAfter(p.endDate())).findFirst();
            from = current.map(Period::startDate).orElse(time.date().withDayOfMonth(1));
            to = current.map(p -> p.endDate().plusDays(1)).orElse(from.plusMonths(1));
        }
        var days = days(employee, from, to, username);
        var today = days.stream().filter(d -> d.workDate().equals(time.date())).findFirst()
                .orElseGet(() -> days(employee, time.date(), time.date().plusDays(1), username).getFirst());
        return new Overview(employee, time.date(), time.timezone(), clock.instant(), from, to, periods,
                MyAttendanceDtos.summarize(days), days, today);
    }

    private List<Day> days(long employee, LocalDate from, LocalDate to, String username) {
        var projected = schedules.project(employee, new PreviewRequest(from, to), username,
                AttendanceReadService.VIEW, AttendanceReadService.PROTECTED, false, false);
        var results = reader.currentInSnapshot(employee, from, to, username);
        return projected.days().stream().map(d -> {
            String name = d.scheduleId() == null ? null : jdbc.queryForObject("select name from work_schedules where id=?", String.class, d.scheduleId());
            LocalDate assigned = d.assignmentId() == null ? null : jdbc.queryForObject(
                    "select effective_from from employee_schedule_assignments where id=?", LocalDate.class, d.assignmentId());
            var shifts = d.candidates().stream().sorted(Comparator.comparingInt(c ->
                    c.slot() == com.peoplebase.api.attendance.enums.AttendanceSlot.MORNING_SHIFT ? 0 : 1)).map(c -> {
                var r = c.revision();
                Long stored = d.storedShifts().stream().filter(s -> s.slot() == c.slot()
                        && (d.sourceCorrectionId() != null || Boolean.TRUE.equals(s.matchesPreviewSources())))
                        .map(StoredShift::id).findFirst().orElse(null);
                return new Shift(c.slot().name(), stored, r == null ? null : r.id(),
                        r == null ? null : r.startTime(), r == null ? null : r.endTime());
            }).toList();
            return new Day(d.workDate(), name, assigned, d.sourceCorrectionId(), shifts, d.contexts(),
                    d.diagnostics().stream().map(Diagnostic::code).distinct().toList(),
                    results.days().stream().filter(r -> r.workDate().equals(d.workDate())).findFirst().orElse(null),
                    d.patternContext());
        }).toList();
    }

    private List<Period> periods(long employee, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select p.id,p.start_date,p.end_date,p.state from attendance_periods p
                where p.start_date<=? and p.end_date>=? and (
                  exists(select from employee_schedule_assignments a join attendance_cycle_schedules i on i.schedule_id=a.schedule_id
                    where a.employee_id=? and i.cycle_id=p.cycle_id and (a.effective_period * i.effective_period) && p.period_span)
                  or exists(select from current_schedule_source_corrections c join attendance_cycle_schedules i on i.id=c.cycle_inclusion_id
                    where c.employee_id=? and i.cycle_id=p.cycle_id and c.work_date between p.start_date and p.end_date)
                  or exists(select from attendance_finalized_days f where f.period_id=p.id and f.employee_id=?)
                  or exists(select from attendance_issues x where x.period_id=p.id and x.employee_id=?))
                order by p.start_date desc,p.id desc
                """, (rs,n) -> new Period(rs.getLong(1), rs.getObject(2,LocalDate.class),
                        rs.getObject(3,LocalDate.class),rs.getString(4)), to,from,employee,employee,employee,employee);
    }
}
