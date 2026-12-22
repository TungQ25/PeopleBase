package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollConfirmationStore {
    private final JdbcTemplate jdbc;

    public record Deduction(BigDecimal bhxh, BigDecimal bhyt, BigDecimal bhtn, BigDecimal pit,
                            String note, Long batch, Long asset, long enteredBy, Instant enteredAt,
                            String employeeCode) {}

    public record ManualRow(String component, BigDecimal amount, String note, Long asset,
                            String key, long enteredBy, Instant enteredAt) {}

    public Deduction pendingDeduction(long period, long employee, int version) {
        return jdbc.query("""
                select d.bhxh_amount,d.bhyt_amount,d.bhtn_amount,d.pit_amount,
                       case when d.import_batch_id is null then d.source_note else b.source_note end,
                       d.import_batch_id,b.file_asset_id,d.entered_by_id,d.entered_at,e.employee_code
                from payroll_deduction_inputs d join employees e on e.id=d.employee_id
                left join payroll_deduction_import_batches b on b.id=d.import_batch_id and b.period_id=d.period_id
                    and b.imported_by_id=d.entered_by_id and b.imported_at<=d.entered_at
                where d.period_id=? and d.employee_id=? and d.version_no=? and not d.confirmed
                  and not exists(select from payroll_deduction_inputs newer where newer.period_id=d.period_id
                      and newer.employee_id=d.employee_id and newer.version_no>d.version_no)
                for update of d
                """, (rs,n) -> new Deduction(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                rs.getBigDecimal(4), rs.getString(5), rs.getObject(6, Long.class), rs.getObject(7, Long.class),
                rs.getLong(8), rs.getTimestamp(9).toInstant(), rs.getString(10)), period, employee, version)
                .stream().findFirst().orElseThrow(PayrollConfirmationStore::stale);
    }

    public ManualRow pendingManual(long period, long employee, long id) {
        return jdbc.query("""
                select component_code,amount,source_note,evidence_asset_id,idempotency_key,entered_by_id,entered_at
                from payroll_manual_inputs where period_id=? and employee_id=? and id=? and not confirmed for update
                """, (rs,n) -> new ManualRow(rs.getString(1), rs.getBigDecimal(2), rs.getString(3),
                rs.getObject(4, Long.class), rs.getString(5), rs.getLong(6), rs.getTimestamp(7).toInstant()),
                period, employee, id).stream().findFirst().orElseThrow(PayrollConfirmationStore::stale);
    }

    public void confirmDeduction(long period, long employee, int version, long actor, Instant now) {
        if (jdbc.update("""
                update payroll_deduction_inputs d set confirmed_by_id=?,confirmed_at=?
                where period_id=? and employee_id=? and version_no=? and not confirmed and entered_at<=?
                  and not exists(select from payroll_deduction_inputs newer where newer.period_id=d.period_id
                      and newer.employee_id=d.employee_id and newer.version_no>d.version_no)
                """, actor, Timestamp.from(now), period, employee, version, Timestamp.from(now)) != 1) throw stale();
    }

    public void confirmManual(long period, long employee, long id, long actor, Instant now) {
        if (jdbc.update("""
                update payroll_manual_inputs set confirmed_by_id=?,confirmed_at=?
                where period_id=? and employee_id=? and id=? and not confirmed and entered_at<=?
                """, actor, Timestamp.from(now), period, employee, id, Timestamp.from(now)) != 1) throw stale();
    }

    private static ConflictException stale() {
        return new ConflictException("Dòng không khớp, đã xác nhận hoặc không còn là phiên bản hiện hành.");
    }
}
