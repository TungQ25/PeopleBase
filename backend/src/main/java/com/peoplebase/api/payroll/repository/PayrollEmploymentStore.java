package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollEmploymentStore {
    private final JdbcTemplate jdbc;

    public record Evidence(LocalDate date, LocalDate planned, LocalDate joined, boolean cancelled,
                           LocalDate terminated, LocalDate lastWorkingDay, boolean ambiguousExit,
                           LocalDate resignedFrom, Long statusId, String status, LocalDate statusFrom,
                           Long placementId, String level) {}

    // Keep every calendar date, including missing history and days outside employment.
    public List<Evidence> days(long period, long employee) {
        return jdbc.query("""
                with days as (
                    select p.start_date + n as d from payroll_periods p
                    cross join lateral generate_series(0,p.end_date-p.start_date) n where p.id=?
                ), exits as (
                    select min(r.approved_last_working_date) lwd,
                           count(*) <> count(r.approved_last_working_date)
                           or count(distinct r.approved_last_working_date)>1 ambiguous
                    from resignation_requests r join workflow_requests w on w.id=r.request_id
                    where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                ), history as (
                    select min(effective_from) resigned_from from employee_status_periods
                    where employee_id=? and status='RESIGNED'
                )
                select x.d,e.hire_date,e.actual_join_date,e.onboarding_closed_at is not null,
                       e.termination_date,r.lwd,r.ambiguous,h.resigned_from,
                       s.id,s.status,s.effective_from,a.id,a.management_level
                from days x cross join exits r cross join history h join employees e on e.id=?
                left join employee_status_periods s on s.employee_id=e.id and s.effective_from<=x.d
                    and (s.effective_to is null or x.d<s.effective_to)
                left join employee_assignments a on a.employee_id=e.id and a.effective_period @> x.d
                order by x.d
                """, (rs, n) -> new Evidence(rs.getObject(1, LocalDate.class), rs.getObject(2, LocalDate.class),
                rs.getObject(3, LocalDate.class), rs.getBoolean(4), rs.getObject(5, LocalDate.class),
                rs.getObject(6, LocalDate.class), rs.getBoolean(7), rs.getObject(8, LocalDate.class),
                rs.getObject(9, Long.class), rs.getString(10), rs.getObject(11, LocalDate.class),
                rs.getObject(12, Long.class), rs.getString(13)), period, employee, employee, employee);
    }
}
