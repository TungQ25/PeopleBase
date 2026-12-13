package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.peoplebase.api.common.exception.ResourceNotFoundException;

@Repository
@RequiredArgsConstructor
public class PayrollInputStore {
    private final JdbcTemplate jdbc;

    public record Period(long id, LocalDate start, LocalDate end) {}

    public Period period(long id) {
        return jdbc.query("select start_date,end_date from payroll_periods where id=?",
                (rs, n) -> new Period(id, rs.getObject(1, LocalDate.class), rs.getObject(2, LocalDate.class)), id)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }

    public boolean hasSnapshot(long period) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from payroll_source_snapshots where period_id=?)", Boolean.class, period));
    }

    public boolean matchesManual(long period, long employee, long id, long actor, boolean confirmation) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_manual_inputs where period_id=? and employee_id=? and id=?
                    and confirmed=? and (case when confirmed then confirmed_by_id else entered_by_id end)=?)
                """, Boolean.class, period, employee, id, confirmation, actor));
    }

    public boolean matchesDeduction(long period, long employee, int version, long actor,
                                    boolean confirmation, Long batch) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_deduction_inputs where period_id=? and employee_id=? and version_no=?
                    and confirmed=? and (case when confirmed then confirmed_by_id else entered_by_id end)=?
                    and import_batch_id is not distinct from ?::bigint)
                """, Boolean.class, period, employee, version, confirmation, actor, batch));
    }
}
