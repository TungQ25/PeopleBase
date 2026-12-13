package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class PayrollInputLockStore {
    private final JdbcTemplate jdbc;

    public record Period(long id, String code, String planCode, LocalDate start, LocalDate end,
                         long policyId, PayrollPeriodStatus status, Long snapshotId,
                         Instant firstLockedAt, boolean historyUnknown) {}

    // Read the row after waiting, independently of any cached JPA period.
    @Transactional(propagation = Propagation.MANDATORY)
    public Period lockPeriod(long id) {
        return jdbc.query("""
                select id, code, plan_code, start_date, end_date, policy_id, status,
                       input_snapshot_id, first_input_locked_at, input_lock_history_unknown
                from payroll_periods where id = ? for update
                """, (rs, i) -> {
                    var first = rs.getObject("first_input_locked_at", OffsetDateTime.class);
                    return new Period(rs.getLong("id"), rs.getString("code"), rs.getString("plan_code"),
                            rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
                            rs.getLong("policy_id"), PayrollPeriodStatus.valueOf(rs.getString("status")),
                            rs.getObject("input_snapshot_id", Long.class),
                            first == null ? null : first.toInstant(), rs.getBoolean("input_lock_history_unknown"));
                }, id).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }
}
