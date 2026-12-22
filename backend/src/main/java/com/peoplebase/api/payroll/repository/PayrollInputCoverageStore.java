package com.peoplebase.api.payroll.repository;

import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollInputCoverageStore {
    private final JdbcTemplate jdbc;

    public record Deduction(long employee, boolean confirmed, boolean valid, Long batch,
                            String key, long size, String digest, String code,
                            BigDecimal bhxh, BigDecimal bhyt, BigDecimal bhtn, BigDecimal pit) {}

    public record Manual(long employee, boolean pending, boolean invalid) {}

    public List<Deduction> deductions(long period) {
        return jdbc.query("""
                with latest as (
                    select distinct on (employee_id) * from payroll_deduction_inputs
                    where period_id=? order by employee_id,version_no desc
                )
                select d.employee_id,d.confirmed,
                    (case when d.import_batch_id is null then btrim(d.source_note)<>''
                       else a.id is not null and b.imported_by_id=d.entered_by_id and b.imported_at<=d.entered_at
                           and a.uploaded_by_id=b.imported_by_id and a.uploaded_at<=b.imported_at
                           and a.classification='PAYROLL_INPUT'
                           and a.content_type='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
                     end) and (least(d.bhxh_amount,d.bhyt_amount,d.bhtn_amount,d.pit_amount)>0 or exists(
                        select from audit_logs l where l.entity_type='PayrollDeductionInput'
                        and l.entity_id=d.period_id and l.action='PAYROLL_INPUT_CONFIRM' and l.actor_id=d.confirmed_by_id
                        and l.after_data->'values'->>'employeeId'=d.employee_id::text
                        and l.after_data->'values'->>'versionNo'=d.version_no::text
                        and l.after_data->'values'->>'acknowledgeZero'='true')),
                    d.import_batch_id,a.storage_key,a.byte_size,a.sha256,e.employee_code,
                    d.bhxh_amount,d.bhyt_amount,d.bhtn_amount,d.pit_amount
                from latest d join employees e on e.id=d.employee_id
                left join payroll_deduction_import_batches b on b.id=d.import_batch_id and b.period_id=d.period_id
                left join document_assets a on a.id=b.file_asset_id
                order by d.import_batch_id,d.employee_id
                """, (rs,n) -> new Deduction(rs.getLong(1), rs.getBoolean(2), rs.getBoolean(3),
                rs.getObject(4, Long.class), rs.getString(5), rs.getLong(6), rs.getString(7), rs.getString(8),
                rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12)), period);
    }

    public List<Manual> manual(long period) {
        return jdbc.query("""
                select m.employee_id,bool_or(not m.confirmed),bool_or(
                    (m.confirmed and m.amount=0 and not exists(
                        select from audit_logs l where l.entity_type='PayrollManualInput' and l.entity_id=m.id
                        and l.action='PAYROLL_INPUT_CONFIRM' and l.actor_id=m.confirmed_by_id
                        and l.after_data->'values'->>'acknowledgeZero'='true'))
                    or
                    (m.evidence_asset_id is null and m.component_code in ('ADVANCE_RECOVERY','OTHER_EARNINGS'))
                    or (m.evidence_asset_id is not null and (a.classification<>'PAYROLL_DECISION'
                        or a.byte_size<=0 or a.uploaded_by_id<>m.entered_by_id or a.uploaded_at>m.entered_at))
                    or (m.component_code='ADVANCE_RECOVERY' and exists(
                        select from payroll_manual_inputs other join document_assets doc on doc.id=other.evidence_asset_id
                        where other.employee_id=m.employee_id and other.component_code=m.component_code
                          and other.id<>m.id and lower(doc.sha256)=lower(a.sha256))))
                from payroll_manual_inputs m left join document_assets a on a.id=m.evidence_asset_id
                where m.period_id=? group by m.employee_id
                """, (rs,n) -> new Manual(rs.getLong(1), rs.getBoolean(2), rs.getBoolean(3)), period);
    }
}
