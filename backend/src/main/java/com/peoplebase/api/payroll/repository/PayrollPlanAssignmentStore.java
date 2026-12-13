package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollPlanAssignmentStore {
    private final JdbcTemplate jdbc;

    public record Source(String plan, int version, LocalDate from, LocalDate to, long creator) {}

    public record Policy(String plan, int version) {}

    public Optional<Policy> policyAt(long id, LocalDate start) {
        return jdbc.query("""
                select plan_code, version_no from payroll_policies
                where id=? and effective_period @> cast(? as date) for share
                """, (rs, n) -> new Policy(rs.getString(1), rs.getInt(2)), id, start).stream().findFirst();
    }

    public boolean writable(String plan, LocalDate from, LocalDate to) {
        var states = jdbc.queryForList("""
                select status from payroll_periods where plan_code=? and period_span && daterange(?,?,'[)')
                order by id for update
                """, String.class, plan, from, to);
        if (states.stream().anyMatch(status -> !"OPEN".equals(status))) return false;
        // Read snapshots in a fresh statement after waiting for the period locks.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select not exists(select from payroll_source_snapshots s join payroll_periods p on p.id=s.period_id
                    where p.plan_code=? and p.period_span && daterange(?,?,'[)'))
                """, Boolean.class, plan, from, to));
    }

    public long insert(long employee, Policy policy, LocalDate from, LocalDate to, long actor) {
        return jdbc.queryForObject("""
                insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,
                    effective_from,effective_to,created_by_id) values (?,?,?,?,?,?) returning id
                """, Long.class, employee, policy.plan(), policy.version(), from, to, actor);
    }

    public boolean close(long id, long employee, LocalDate expectedFrom, LocalDate to) {
        return jdbc.update("""
                update payroll_plan_assignments set effective_to=?
                where id=? and employee_id=? and effective_from=? and effective_to is null
                """, to, id, employee, expectedFrom) == 1;
    }

    public Optional<Source> lockSource(long id, long employee) {
        return jdbc.query("""
                select plan_code, source_policy_version, effective_from, effective_to, created_by_id
                from payroll_plan_assignments where id=? and employee_id=? for update
                """, (rs, n) -> new Source(rs.getString(1), rs.getInt(2), rs.getObject(3, LocalDate.class),
                rs.getObject(4, LocalDate.class), rs.getLong(5)), id, employee).stream().findFirst();
    }
}
