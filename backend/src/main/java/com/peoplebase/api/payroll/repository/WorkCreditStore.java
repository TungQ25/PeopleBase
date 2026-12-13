package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkCreditStore {
    private final JdbcTemplate jdbc;

    public record Policy(long periodId, String planCode, long policyId, int policyVersion,
                         long workCreditPolicyId, int workCreditVersion) {}

    // V11 pins the exact policy chain. Evidence metadata does not supply treatment parameters.
    public Policy policy(long period) {
        return jdbc.query("""
                select p.id,p.plan_code,v.id,v.version_no,w.id,w.version_no
                from payroll_periods p join payroll_policies v on v.id=p.policy_id and v.plan_code=p.plan_code
                join work_credit_policies w on w.id=v.work_credit_policy_id
                join document_assets a on a.id=v.decision_asset_id
                join document_assets b on b.id=w.decision_asset_id
                where p.id=? and v.effective_period @> p.period_span and w.effective_period @> p.period_span
                  and a.classification='PAYROLL_DECISION' and a.byte_size>0
                  and a.uploaded_by_id=v.approved_by_id and a.uploaded_at<=v.approved_at
                  and b.classification='PAYROLL_DECISION' and b.byte_size>0
                  and b.uploaded_by_id=w.approved_by_id and b.uploaded_at<=w.approved_at
                """, (rs, n) -> new Policy(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getInt(4), rs.getLong(5), rs.getInt(6)), period).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu chính sách hoặc chứng từ quy đổi công hợp lệ."));
    }

    public record Decision(LocalDate date, long versionId, long resultId, long issueId, long assetId,
                           int revision, String reason, String sourceType) {}

    public Optional<Decision> decision(long id, long period, long employee, long actor) {
        return jdbc.query("""
                select work_date,attendance_version_id,attendance_result_id,accepted_issue_id,
                       evidence_asset_id,revision_no,reason,source_type
                from payroll_work_credit_decisions
                where id=? and period_id=? and employee_id=? and decided_by_id=?
                """, (rs, n) -> new Decision(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getInt(6), rs.getString(7), rs.getString(8)), id, period, employee, actor)
                .stream().findFirst();
    }
}
