package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.Balance;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Shift;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit;
import com.peoplebase.api.leave.repository.CompensatoryJournal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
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

    public record Policy(long assignmentId, String name, BigDecimal monthly, BigDecimal carry, LocalDate start,
                         LocalDate end, String verification) {}
    public record Window(LocalDate last, LocalTime morning, LocalTime afternoon, LocalTime day) {}
    public record Year(LocalDate yearStart, LocalDate nextYearStart) {}
    public record Overview(LocalDate today, Window window, List<String> types, List<Shift> calendar,
                           Policy policy, Balance annual, BigDecimal compensatorySeconds, List<Year> years,
                           CompensatoryLeaveDtos.Balance compensatory) {}

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Overview read(String username, YearMonth month, LocalDate yearStart) {
        var actor = auth.access(username);
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor, "leave.view", employee)) throw AuthorizationService.denied();
        var today = actor.date();
        var first = (month == null ? YearMonth.from(today) : month).atDay(1);
        var window = jdbc.queryForObject("""
                select max_advance_months,morning_cutoff,afternoon_cutoff,day_cutoff
                from organization_settings where effective_period @> ? and approved_at is not null
                """,(r,n) -> new Window(YearMonth.from(today).plusMonths(r.getInt(1)).atEndOfMonth(),
                r.getObject(2,LocalTime.class),r.getObject(3,LocalTime.class),r.getObject(4,LocalTime.class)),today);
        var policy = jdbc.query("""
                select a.id,p.name,p.monthly_accrual_days,p.max_carry_forward_days,a.effective_from,a.effective_to
                from leave_policy_assignments a join leave_policies p on p.id=a.policy_id
                where a.employee_id=? and a.effective_from<=? and (a.effective_to is null or a.effective_to>?)
                """,(r,n) -> new Policy(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getBigDecimal(4),
                r.getObject(5,LocalDate.class),r.getObject(6,LocalDate.class),checks.status(r.getLong(1)).status()),
                employee,today,today).stream().findFirst().orElse(null);
        var shifts = jdbc.query("""
                select distinct on (s.work_date,s.slot) s.work_date,s.slot,s.id
                from scheduled_shifts s where s.employee_id=? and s.work_date>=? and s.work_date<?
                and not s.is_holiday and not exists(select from work_calendar_days c where c.calendar_date=s.work_date)
                order by s.work_date,s.slot,s.revision_no desc
                """,(r,n) -> new Shift(r.getObject(1,LocalDate.class),Unit.valueOf(r.getString(2)),r.getLong(3)),
                employee,first,first.plusMonths(1));
        var types = jdbc.queryForList("select code from leave_types where status='ACTIVE' order by code",String.class);
        var years = jdbc.query("""
                select year_start,next_year_start from leave_entitlements where employee_id=? order by year_start desc
                """,(r,n) -> new Year(r.getObject(1,LocalDate.class),r.getObject(2,LocalDate.class)),employee).stream()
                .filter(year -> auth.canEmployee(actor,"leave.view","leave.view_protected",employee,year.yearStart())).toList();
        var comp = compensatory.hasAccount(employee) ? compensatory.balance(employee) : null;
        return new Overview(today,window,types,shifts,policy,balances.personal(actor,yearStart),
                comp == null ? BigDecimal.ZERO : comp.availableSeconds(),years,comp);
    }
}
