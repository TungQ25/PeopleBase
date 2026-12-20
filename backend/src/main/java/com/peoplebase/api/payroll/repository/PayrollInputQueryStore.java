package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollInputQueryStore {
    private final JdbcTemplate jdbc;

    private static Decision decision(ResultSet rs) throws SQLException {
        var at = rs.getTimestamp("confirmed_at");
        return new Decision(rs.getLong("entered_by_id"), rs.getTimestamp("entered_at").toInstant(),
                rs.getBoolean("confirmed"), rs.getObject("confirmed_by_id", Long.class),
                at == null ? null : at.toInstant());
    }

    // Only row-level notes belong to the employee. Batch notes and file metadata can cover other employees.
    public List<Deduction> deductions(long period, long employee, boolean latestOnly) {
        return jdbc.query("""
                select version_no,import_batch_id,bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,source_note,
                       entered_by_id,entered_at,confirmed,confirmed_by_id,confirmed_at
                from payroll_deduction_inputs where period_id=? and employee_id=?
                order by version_no desc
                """ + (latestOnly ? " limit 1" : ""), (rs, n) -> deduction(rs), period, employee);
    }

    private static Deduction deduction(ResultSet rs) throws SQLException {
        return new Deduction(rs.getInt("version_no"), rs.getObject("import_batch_id", Long.class),
                rs.getBigDecimal("bhxh_amount"), rs.getBigDecimal("bhyt_amount"),
                rs.getBigDecimal("bhtn_amount"), rs.getBigDecimal("pit_amount"), rs.getString("source_note"),
                decision(rs));
    }

    public List<Long> deductionEmployees(long period) {
        return jdbc.queryForList("""
                select distinct employee_id from payroll_deduction_inputs where period_id=?
                """, Long.class, period);
    }

    public List<DeductionRow> latest(long period, List<Long> visible) {
        if (visible.isEmpty()) return List.of();
        return jdbc.query("""
                select distinct on (employee_id) employee_id,version_no,import_batch_id,
                       bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,source_note,
                       entered_by_id,entered_at,confirmed,confirmed_by_id,confirmed_at
                from payroll_deduction_inputs where period_id=? and employee_id=any(?)
                order by employee_id,version_no desc
                """, (rs, n) -> new DeductionRow(rs.getLong("employee_id"), deduction(rs)),
                period, new SqlArrayValue("int8", visible.toArray()));
    }

    // No file metadata or batch note here. Their scope can extend beyond the accepted rows.
    public List<Batch> batches(long period, List<Long> visible, Long before, int limit) {
        if (visible.isEmpty()) return List.of();
        return jdbc.query("""
                select b.id,b.imported_by_id,b.imported_at,count(*) from payroll_deduction_import_batches b
                join payroll_deduction_inputs d on d.import_batch_id=b.id and d.period_id=b.period_id
                where b.period_id=? and d.employee_id=any(?) and (?::bigint is null or b.id<?)
                group by b.id order by b.id desc limit ?
                """, (rs, n) -> new Batch(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant(),
                rs.getLong(4)), period, new SqlArrayValue("int8", visible.toArray()), before, before, limit);
    }

    public List<ManualItem> manual(long period, long employee) {
        return jdbc.query("""
                select id,component_code,amount,source_note,evidence_asset_id,
                       entered_by_id,entered_at,confirmed,confirmed_by_id,confirmed_at
                from payroll_manual_inputs where period_id=? and employee_id=? order by id desc
                """, (rs, n) -> new ManualItem(rs.getLong("id"), rs.getString("component_code"),
                rs.getBigDecimal("amount"), rs.getString("source_note"),
                rs.getObject("evidence_asset_id", Long.class), decision(rs)), period, employee);
    }

    public List<InputEvent> events(long period, long employee) {
        return jdbc.query("""
                with events as (
                    select id,action,actor_id,occurred_at,entity_type,entity_id,after_data->'values' refs
                    from audit_logs where entity_type in ('PayrollDeductionInput','PayrollManualInput')
                      and action in ('PAYROLL_INPUT_ENTER','PAYROLL_INPUT_IMPORT','PAYROLL_INPUT_CONFIRM')
                      and after_data->'values'->>'periodId'=? and after_data->'values'->>'employeeId'=?
                )
                select e.action,e.actor_id,e.occurred_at,d.version_no,m.id,d.import_batch_id,
                       e.refs->>'sourceVerified',e.refs->>'acknowledgeZero'
                from events e
                left join payroll_deduction_inputs d on e.entity_type='PayrollDeductionInput'
                    and d.period_id=e.entity_id and d.period_id=? and d.employee_id=?
                    and d.version_no::text=e.refs->>'versionNo'
                    and d.import_batch_id::text is not distinct from (e.refs->>'importBatchId')
                left join payroll_manual_inputs m on e.entity_type='PayrollManualInput'
                    and m.id=e.entity_id and m.period_id=? and m.employee_id=?
                where d.version_no is not null or m.id is not null order by e.id
                """, (rs, n) -> new InputEvent(rs.getString(1), rs.getObject(2, Long.class),
                rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getObject(4, Integer.class),
                rs.getObject(5, Long.class), rs.getObject(6, Long.class),
                flag(rs.getString(7)), flag(rs.getString(8))),
                Long.toString(period), Long.toString(employee), period, employee, period, employee);
    }

    private static Boolean flag(String value) {
        return value == null ? null : Boolean.valueOf(value);
    }
}
