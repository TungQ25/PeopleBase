package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.WorkCreditDecisionDtos.Resolve;
import com.peoplebase.api.payroll.dto.WorkCreditQueryDtos.Revision;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
        return findPolicy(period)
                .orElseThrow(() -> new ConflictException("Thiếu chính sách hoặc chứng từ quy đổi công hợp lệ."));
    }

    public Optional<Policy> findPolicy(long period) {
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
                rs.getInt(4), rs.getLong(5), rs.getInt(6)), period).stream().findFirst();
    }

    public record Latest(long id, LocalDate date, String slot, int revision, long versionId, String sourceType,
                         long resultId, long issueId, int minutes, boolean verified) {}

    public List<Revision> history(long period, long employee, LocalDate date, Long before, int limit) {
        return jdbc.query("""
                select id,work_date,slot,revision_no,source_type,attendance_version_id,attendance_result_id,
                       accepted_issue_id,payable_minutes,evidence_asset_id,reason,decided_by_id,decided_at
                from payroll_work_credit_decisions
                where period_id=? and employee_id=? and (?::date is null or work_date=?)
                  and (?::bigint is null or id<?)
                order by id desc limit ?
                """, (rs, n) -> new Revision(rs.getLong(1), rs.getObject(2, LocalDate.class), rs.getString(3),
                rs.getInt(4), rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getInt(9),
                rs.getLong(10), rs.getString(11), rs.getLong(12), rs.getTimestamp(13).toInstant()),
                period, employee, date, date, before, before, limit);
    }

    // Select the newest revision before validating its source. Never fall back to an older decision.
    public List<Latest> latest(long period, long employee) {
        return jdbc.query("""
                select distinct on (d.work_date,d.slot) d.id,d.work_date,d.slot,d.revision_no,
                       d.attendance_version_id,d.source_type,d.attendance_result_id,d.accepted_issue_id,
                       d.payable_minutes,a.classification='PAYROLL_DECISION' and a.byte_size>0
                         and a.uploaded_by_id=d.decided_by_id and a.uploaded_at<=d.decided_at
                from payroll_work_credit_decisions d join document_assets a on a.id=d.evidence_asset_id
                where d.period_id=? and d.employee_id=?
                order by d.work_date,d.slot,d.revision_no desc
                """, (rs, n) -> new Latest(rs.getLong(1), rs.getObject(2, LocalDate.class), rs.getString(3),
                rs.getInt(4), rs.getLong(5), rs.getString(6), rs.getLong(7), rs.getLong(8), rs.getInt(9),
                rs.getBoolean(10)), period, employee);
    }

    public long append(Policy policy, long employee, Resolve input, long actor, Instant at) {
        return jdbc.queryForObject("""
                insert into payroll_work_credit_decisions(period_id,policy_id,employee_id,work_date,slot,
                    source_type,attendance_version_id,attendance_result_id,accepted_issue_id,revision_no,
                    payable_minutes,evidence_asset_id,reason,decided_by_id,decided_at)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """, Long.class, policy.periodId(), policy.policyId(), employee, input.workDate(), input.slot(),
                input.sourceType().name(), input.attendanceVersionId(), input.attendanceResultId(),
                input.acceptedIssueId(), input.expectedRevision() + 1, input.payableMinutes(),
                input.evidenceAssetId(), input.reason().strip(), actor, Timestamp.from(at));
    }

    public record Decision(LocalDate date, long versionId, long resultId, long issueId, long assetId,
                           int revision, String reason, String sourceType, String slot, int minutes) {}

    public Optional<Decision> decision(long id, long period, long employee, long actor) {
        return jdbc.query("""
                select work_date,attendance_version_id,attendance_result_id,accepted_issue_id,
                       evidence_asset_id,revision_no,reason,source_type,slot,payable_minutes
                from payroll_work_credit_decisions
                where id=? and period_id=? and employee_id=? and decided_by_id=?
                """, (rs, n) -> new Decision(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getInt(6), rs.getString(7), rs.getString(8), rs.getString(9),
                rs.getInt(10)), id, period, employee, actor)
                .stream().findFirst();
    }
}
