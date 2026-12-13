package com.peoplebase.api.payroll.repository;

import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollKpiBonusSourceStore {
    private final JdbcTemplate jdbc;

    public record Source(long awardId, long cycleId, long proposalId, int proposalVersion,
                         long reviewId, long reviewVersionId, int reviewVersion, long bonusPolicyId,
                         int bonusPolicyRevision, long tierId, long approvalDecisionId, Instant approvedAt) {}

    // V10 selects the published approval and current locked review, not the newest proposal.
    public List<Source> approved(long employee, String payoutPeriodCode) {
        return jdbc.query("""
                select p.award_id,s.cycle_id,s.proposal_id,s.proposal_version_no,s.review_id,
                       s.review_version_id,s.review_version_no,s.bonus_policy_id,s.bonus_policy_revision_no,
                       s.tier_id,s.approval_decision_id,s.approved_at
                from kpi_approved_bonus_sources s
                join kpi_bonus_proposals p on p.id=s.proposal_id
                where s.employee_id=? and s.payout_period_code=?
                order by s.cycle_id,s.proposal_id
                """, (rs, n) -> new Source(rs.getLong("award_id"), rs.getLong("cycle_id"),
                rs.getLong("proposal_id"), rs.getInt("proposal_version_no"), rs.getLong("review_id"),
                rs.getLong("review_version_id"), rs.getInt("review_version_no"), rs.getLong("bonus_policy_id"),
                rs.getInt("bonus_policy_revision_no"), rs.getLong("tier_id"), rs.getLong("approval_decision_id"),
                rs.getTimestamp("approved_at").toInstant()), employee, payoutPeriodCode);
    }
}
