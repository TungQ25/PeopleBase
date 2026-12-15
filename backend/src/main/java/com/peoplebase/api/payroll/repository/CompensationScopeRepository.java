package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CompensationScopeRepository {
    private final JdbcTemplate jdbc;

    // Check every point where employee location or protected status can change, including
    // the first day after an assignment ends. No day-by-day expansion for open intervals.
    public List<LocalDate> boundaries(long employee, LocalDate from, LocalDate to) {
        return jdbc.queryForList("""
                with changes(d) as (
                    select unnest(array[effective_from,effective_to]) from employee_assignments where employee_id=?
                    union all
                    select unnest(array[effective_from,effective_to]) from manager_assignments where manager_id=?
                    union all
                    select unnest(array[actual_join_date,termination_date+1]) from employees where id=?
                )
                select distinct d from changes where daterange(?,?,'[)') @> d order by d
                """, LocalDate.class, employee, employee, employee, from, to);
    }
}
