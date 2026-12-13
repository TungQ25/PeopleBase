package com.peoplebase.api.payroll.repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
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

    // Read the latest version across both entry channels after the period lock has been acquired.
    public boolean appendManualDeduction(long period, long employee, int version, BigDecimal bhxh,
                                         BigDecimal bhyt, BigDecimal bhtn, BigDecimal pit, String note,
                                         long actor, Instant at) {
        return jdbc.update("""
                with latest as (
                    select version_no,bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,source_note,import_batch_id
                    from payroll_deduction_inputs where period_id=? and employee_id=?
                    order by version_no desc limit 1
                )
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at)
                select ?,?,?,?,?,?,?,?,?,?
                where coalesce((select version_no from latest),0)=?
                  and not exists(select from latest where import_batch_id is null
                      and (bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,source_note)=(?,?,?,?,?))
                """, period, employee, period, employee, version, bhxh, bhyt, bhtn, pit, note, actor,
                Timestamp.from(at), version - 1, bhxh, bhyt, bhtn, pit, note) == 1;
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
