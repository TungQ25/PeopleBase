package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollParticipationStore {
    private final JdbcTemplate jdbc;

    public record Membership(LocalDate date, String planCode, long policyId, Long assignmentId,
                             Integer sourcePolicyVersion, boolean otherPlanOnly) {}

    public List<Membership> days(long period, long employee) {
        // V11 excludes overlapping periods per plan. V41 excludes overlapping employee assignments
        // within that plan. A different plan must never multiply a day or supply its source.
        return jdbc.query("""
                with days as (
                    select p.start_date+n d, p.plan_code, p.policy_id
                    from payroll_periods p cross join lateral generate_series(0,p.end_date-p.start_date) n
                    where p.id=?
                )
                select x.d,x.plan_code,x.policy_id,a.id,a.source_policy_version,
                       a.id is null and exists (
                           select from payroll_plan_assignments b
                           where b.employee_id=? and b.plan_code<>x.plan_code and b.effective_period @> x.d
                       )
                from days x left join payroll_plan_assignments a
                    on a.employee_id=? and a.plan_code=x.plan_code and a.effective_period @> x.d
                order by x.d
                """, (rs, n) -> new Membership(rs.getObject(1, LocalDate.class), rs.getString(2), rs.getLong(3),
                rs.getObject(4, Long.class), rs.getObject(5, Integer.class), rs.getBoolean(6)),
                period, employee, employee);
    }
}
