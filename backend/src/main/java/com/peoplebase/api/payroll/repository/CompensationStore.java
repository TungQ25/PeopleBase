package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.CompensationDtos.Assign;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CompensationStore {
    private final JdbcTemplate jdbc;

    // Compensation is shared across plans. Protect historical snapshots even without a V41 assignment.
    public boolean lockWritableRange(LocalDate from, LocalDate to) {
        var statuses = jdbc.queryForList("""
                select status from payroll_periods where period_span && daterange(?,?,'[)')
                order by id for update
                """, String.class, from, to);
        if (statuses.isEmpty()) return true;
        if (statuses.stream().anyMatch(status -> !"OPEN".equals(status))) return false;
        // Fresh READ COMMITTED snapshot after waiting for a concurrent snapshot creator.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select not exists(select from payroll_source_snapshots s join payroll_periods p on p.id=s.period_id
                                  where p.period_span && daterange(?,?,'[)'))
                """, Boolean.class, from, to));
    }

    public LocalDate lockedThrough(LocalDate from) {
        return jdbc.queryForObject("""
                select max(p.end_date)
                from payroll_periods p
                where p.period_span && daterange(?,null,'[)')
                    and (p.status<>'OPEN' or exists(select from payroll_source_snapshots s where s.period_id=p.id))
                """, LocalDate.class, from);
    }

    // V11 permits exactly one transition from open to bounded. Never rewrite the original decision.
    public Optional<String> endOpen(long id, long employee, LocalDate expectedFrom, LocalDate end) {
        return jdbc.queryForList("""
                update compensation_assignments set effective_to=?
                where id=? and employee_id=? and effective_from=? and effective_to is null
                returning component_code
                """, String.class, end, id, employee, expectedFrom).stream().findFirst();
    }

    public long insert(Assign input, String component, long contract, long actor, Instant decidedAt) {
        return jdbc.queryForObject("""
                insert into compensation_assignments(employee_id,component_code,contract_id,rate,
                    effective_from,effective_to,decision_asset_id,decided_by_id,decided_at)
                values (?,?,?,?,?,?,?,?,?) returning id
                """, Long.class, input.employeeId(), component, contract, input.rate(), input.effectiveFrom(),
                input.effectiveTo(), input.decisionAssetId(), actor, Timestamp.from(decidedAt));
    }
}
