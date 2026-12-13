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

    public record Cutoff(Instant firstLockedAt, boolean historyUnknown) {}

    public Cutoff cutoff(long period) {
        return jdbc.queryForObject("""
                select first_input_locked_at,input_lock_history_unknown from payroll_periods where id=?
                """, (rs, n) -> {
            var first = rs.getTimestamp("first_input_locked_at");
            return new Cutoff(first == null ? null : first.toInstant(), rs.getBoolean("input_lock_history_unknown"));
        }, period);
    }

    public record Source(long awardId, long cycleId, long proposalId, int proposalVersion,
                         long reviewId, long reviewVersionId, int reviewVersion, long bonusPolicyId,
                         int bonusPolicyRevision, long tierId, long approvalDecisionId, Instant approvedAt,
                         boolean regular, boolean resigned, boolean policyValid, boolean tierValid) {}

    // V10 selects the published approval and current locked review, not the newest proposal.
    public List<Source> approved(long employee, String payoutPeriodCode) {
        return jdbc.query("""
                select p.award_id,s.cycle_id,s.proposal_id,s.proposal_version_no,s.review_id,
                       s.review_version_id,s.review_version_no,s.bonus_policy_id,s.bonus_policy_revision_no,
                       s.tier_id,s.approval_decision_id,s.approved_at,
                       et.code='REGULAR' regular_employee,
                       e.status='RESIGNED' or coalesce(e.termination_date<pp.payout_target_date,false)
                           or exists(select from employee_status_periods h where h.employee_id=e.id
                               and h.status='RESIGNED' and h.effective_from<=pp.payout_target_date)
                           or exists(select from resignation_requests x join workflow_requests h on h.id=x.request_id
                               where x.target_employee_id=e.id and h.status in ('APPROVED','COMPLETED')
                                 and x.approved_last_working_date<pp.payout_target_date) resigned,
                       b.effective_period @> p.cycle_end and b.approved_at<=p.created_at
                           and b.rating_policy_id=p.rating_policy_id and b.revision_no=s.bonus_policy_revision_no policy_valid,
                       t.policy_id=b.id and t.rating_policy_id=b.rating_policy_id and t.rating=p.rating
                           and t.score_span @> p.final_kpi_score tier_valid
                from kpi_approved_bonus_sources s
                join kpi_bonus_proposals p on p.id=s.proposal_id
                join payroll_periods pp on pp.code=s.payout_period_code
                join employees e on e.id=s.employee_id
                join employee_types et on et.id=e.employee_type_id
                join kpi_bonus_policies b on b.id=s.bonus_policy_id
                left join kpi_bonus_tiers t on t.id=s.tier_id
                where s.employee_id=? and s.payout_period_code=?
                order by s.cycle_id,s.proposal_id
                """, (rs, n) -> new Source(rs.getLong("award_id"), rs.getLong("cycle_id"),
                rs.getLong("proposal_id"), rs.getInt("proposal_version_no"), rs.getLong("review_id"),
                rs.getLong("review_version_id"), rs.getInt("review_version_no"), rs.getLong("bonus_policy_id"),
                rs.getInt("bonus_policy_revision_no"), rs.getLong("tier_id"), rs.getLong("approval_decision_id"),
                rs.getTimestamp("approved_at").toInstant(), rs.getBoolean("regular_employee"),
                rs.getBoolean("resigned"), rs.getBoolean("policy_valid"), rs.getBoolean("tier_valid")),
                employee, payoutPeriodCode);
    }
}
