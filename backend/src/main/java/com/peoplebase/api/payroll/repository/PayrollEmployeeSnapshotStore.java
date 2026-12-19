package com.peoplebase.api.payroll.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class PayrollEmployeeSnapshotStore {
    private final JdbcTemplate jdbc;

    public record Placement(long id, Long departmentId, Long teamId, long positionId, String level,
                            String employeeCode, String employeeType, LocalDate joined) {}
    public record Rate(long id, String component, BigDecimal amount, Long contractId, LocalDate from,
                       LocalDate toExclusive, long decisionAssetId, long decidedBy, Instant decidedAt) {}
    public record Row(LocalDate date, Placement placement, Rate rate, boolean verifiedDecision) {}

    // One bounded month per authorized employee. Only the eligibility resolver selects payable dates.
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Row> rows(long period, long employee) {
        return rows(period, employee, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Row> baseSalaryRows(long period, long employee) {
        return rows(period, employee, "BASE_SALARY");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Row> rows(long period, long employee, String component) {
        return jdbc.query("""
                select d.work_date, a.id placement, a.department_id, a.team_id, a.position_id,
                       a.management_level, e.employee_code, t.code employee_type, e.actual_join_date,
                       c.id, c.component_code, c.rate, c.contract_id, c.effective_from, c.effective_to,
                       c.decision_asset_id, c.decided_by_id, c.decided_at,
                       exists(select from document_assets d where d.id=c.decision_asset_id
                           and d.classification='PAYROLL_DECISION' and d.byte_size>0
                           and d.uploaded_by_id=c.decided_by_id and d.uploaded_at<=c.decided_at) verified_decision
                from payroll_periods p
                cross join lateral generate_series(0,p.end_date-p.start_date) n
                cross join lateral (select p.start_date+n work_date) d
                join employees e on e.id=?
                join employee_types t on t.id=e.employee_type_id
                join employee_assignments a on a.employee_id=e.id and a.effective_period @> d.work_date
                join compensation_assignments c on c.employee_id=e.id and c.effective_period @> d.work_date
                where p.id=? and (?::varchar is null or c.component_code=?)
                order by d.work_date,c.component_code,c.id
                """, (rs, i) -> new Row(rs.getObject("work_date", LocalDate.class),
                new Placement(rs.getLong("placement"), rs.getObject("department_id", Long.class),
                        rs.getObject("team_id", Long.class), rs.getLong("position_id"),
                        rs.getString("management_level"), rs.getString("employee_code"), rs.getString("employee_type"),
                        rs.getObject("actual_join_date", LocalDate.class)),
                new Rate(rs.getLong("id"), rs.getString("component_code"), rs.getBigDecimal("rate"),
                        rs.getObject("contract_id", Long.class), rs.getObject("effective_from", LocalDate.class),
                        rs.getObject("effective_to", LocalDate.class), rs.getLong("decision_asset_id"),
                        rs.getLong("decided_by_id"), rs.getObject("decided_at", OffsetDateTime.class).toInstant()),
                rs.getBoolean("verified_decision")),
                employee, period, component, component);
    }
}
