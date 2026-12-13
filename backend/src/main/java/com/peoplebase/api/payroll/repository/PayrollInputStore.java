package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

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

    // The employee lock serializes recovery across periods, including pending entries and re-uploaded evidence.
    public boolean advanceRecorded(long employee, long evidence) {
        return advanceRecorded(employee, evidence, null);
    }

    public boolean advanceRecorded(long employee, long evidence, Long excludeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_manual_inputs m
                    join document_assets original on original.id=m.evidence_asset_id
                    join document_assets incoming on incoming.id=? and lower(incoming.sha256)=lower(original.sha256)
                    where m.employee_id=? and m.component_code='ADVANCE_RECOVERY' and m.id is distinct from ?::bigint)
                """, Boolean.class, evidence, employee, excludeId));
    }

    public long insertManual(long period, long employee, String component, BigDecimal amount, String note,
                             Long evidence, String sourceKey, long actor, Instant at) {
        return jdbc.queryForList("""
                insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,
                    evidence_asset_id,idempotency_key,entered_by_id,entered_at)
                values (?,?,?,?,?,?,?,?,?) on conflict (idempotency_key) do nothing returning id
                """, Long.class, period, employee, component, amount, note, evidence, sourceKey, actor,
                Timestamp.from(at)).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Khóa nguồn nhập tay đã được sử dụng."));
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
