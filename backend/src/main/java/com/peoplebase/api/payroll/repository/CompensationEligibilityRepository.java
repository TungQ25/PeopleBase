package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CompensationEligibilityRepository {
    private final JdbcTemplate jdbc;

    // Called under the employee lock. Aggregate consecutive spans without expanding open ranges.
    public Optional<Long> lockContract(long employee, LocalDate from, LocalDate to, String component) {
        return jdbc.queryForList("""
                with requested as (select daterange(?,?,'[)') span)
                select c.id from requested r, employees e
                join employee_types t on t.id=e.employee_type_id
                join contracts c on c.employee_id=e.id
                where e.id=? and e.actual_join_date<=lower(r.span)
                  and (e.termination_date is null or r.span <@ daterange(null,e.termination_date,'(]'))
                  and not exists (
                      select from resignation_requests x join workflow_requests w on w.id=x.request_id
                      where x.target_employee_id=e.id and w.status in ('APPROVED','COMPLETED')
                        and (x.approved_last_working_date is null
                             or not (r.span <@ daterange(null,x.approved_last_working_date,'(]'))))
                  and (select range_agg(daterange(h.effective_from,h.effective_to,'[)'))
                       from employee_status_periods h where h.employee_id=e.id and h.status='ACTIVE') @> r.span
                  and (select range_agg(a.effective_period) from employee_assignments a
                       where a.employee_id=e.id and a.management_level<>'CEO') @> r.span
                  and (? <> 'MEAL_ALLOWANCE' or t.code <> 'PART_TIME')
                  and c.status in ('ACTIVE','EXPIRED','TERMINATED') and c.effective_period @> r.span
                for share of c
                """, Long.class, from, to, employee, component).stream().findFirst();
    }

    public boolean overlaps(long employee, LocalDate from, LocalDate to, String component) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from compensation_assignments where employee_id=? and component_code=?
                              and effective_period && daterange(?,?,'[)'))
                """, Boolean.class, employee, component, from, to));
    }
}
