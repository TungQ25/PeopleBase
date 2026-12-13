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

    public Optional<Source> lockSource(long id, long employee) {
        return jdbc.query("""
                select plan_code, source_policy_version, effective_from, effective_to, created_by_id
                from payroll_plan_assignments where id=? and employee_id=? for update
                """, (rs, n) -> new Source(rs.getString(1), rs.getInt(2), rs.getObject(3, LocalDate.class),
                rs.getObject(4, LocalDate.class), rs.getLong(5)), id, employee).stream().findFirst();
    }
}
