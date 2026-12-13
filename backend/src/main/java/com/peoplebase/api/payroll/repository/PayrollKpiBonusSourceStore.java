package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.PayrollKpiBonusDtos.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollKpiBonusSourceStore {
    private final JdbcTemplate jdbc;

    // History stays in the original payout period even when a later approval moves to another period.
    public List<Version> history(long period, long employee, Long cycle, Long before, int limit) {
        return jdbc.query("""
                select p.id,p.version_no,p.award_id,p.cycle_id,v.review_id,v.id review_version_id,
                       v.version_no review_version,p.bonus_policy_id,b.revision_no,p.tier_id,
                       d.id decision_id,d.decided_at,a.current_approved_version_no=p.version_no published,
                       v.locked and r.current_version_no=v.version_no current_review,s.id is not null claimed
                from payroll_periods q
                join kpi_bonus_proposals p on p.payout_period_code=q.code and p.status='APPROVED'
                join kpi_bonus_awards a on a.id=p.award_id
                join performance_review_versions v on v.id=p.review_version_id
                join performance_reviews r on r.id=v.review_id
                join kpi_bonus_policies b on b.id=p.bonus_policy_id
                join kpi_bonus_decisions d on d.id=p.approval_decision_id
                left join payroll_earning_claims c on c.bonus_award_id=a.id and c.period_id=q.id
                left join payroll_source_references s on s.id=c.source_reference_id and s.bonus_proposal_id=p.id
                    and s.employee_id=p.employee_id and s.bonus_version_no=p.version_no
                where q.id=? and p.employee_id=? and (?::bigint is null or p.cycle_id=?)
                    and (?::bigint is null or p.id<?)
                order by p.id desc limit ?
                """, (rs, n) -> new Version(rs.getLong("id"), rs.getInt("version_no"), rs.getLong("award_id"),
                rs.getLong("cycle_id"), rs.getLong("review_id"), rs.getLong("review_version_id"),
                rs.getInt("review_version"), rs.getLong("bonus_policy_id"), rs.getInt("revision_no"),
                rs.getLong("tier_id"), rs.getLong("decision_id"), rs.getTimestamp("decided_at").toInstant(),
                rs.getBoolean("published"), rs.getBoolean("current_review"), rs.getBoolean("claimed")),
                period, employee, cycle, cycle, before, before, limit);
    }

    // Include stale reviews and prior claims even if the current approved-source view is empty.
    public List<Long> employees(long period) {
        return jdbc.queryForList("""
                select a.employee_id
                from payroll_periods q
                join kpi_bonus_proposals p on p.payout_period_code=q.code and p.status='APPROVED'
                join kpi_bonus_awards a on a.id=p.award_id and a.current_approved_version_no=p.version_no
                where q.id=?
                union
                select employee_id from payroll_earning_claims where period_id=? and bonus_award_id is not null
                order by employee_id
                """, Long.class, period, period);
    }

    public record Evidence(long awardId, long proposalId, int version, boolean publishedHere,
                           boolean blockingIssue, boolean claimed, boolean sameClaim) {}

    // Keep the old period visible after a correction, without disclosing the other period's proposal.
    public List<Evidence> evidence(long period, long employee) {
        return jdbc.query("""
                select a.id award_id,coalesce(p.id,r.bonus_proposal_id) proposal_id,
                       coalesce(p.version_no,r.bonus_version_no) version_no,p.id is not null published_here,
                       exists(select from performance_issues i
                              where i.cycle_id=a.cycle_id and i.blocking and i.resolved_at is null
                                and (i.employee_id is null or i.employee_id=a.employee_id)
                                and (i.review_version_id is null or i.review_version_id=p.review_version_id)
                                and (i.proposal_id is null or i.proposal_id=p.id)) blocking_issue,
                       c.item_id is not null claimed,
                       c.period_id=q.id and r.bonus_proposal_id=p.id and r.bonus_version_no=p.version_no same_claim
                from payroll_periods q
                join kpi_bonus_awards a on a.employee_id=?
                left join kpi_bonus_proposals p on p.award_id=a.id and p.version_no=a.current_approved_version_no
                    and p.status='APPROVED' and p.payout_period_code=q.code
                left join payroll_earning_claims c on c.bonus_award_id=a.id and c.employee_id=a.employee_id
                left join payroll_source_references r on r.id=c.source_reference_id and r.employee_id=a.employee_id
                where q.id=? and (p.id is not null or c.period_id=q.id)
                order by a.cycle_id,a.id
                """, (rs, n) -> new Evidence(rs.getLong("award_id"), rs.getLong("proposal_id"),
                rs.getInt("version_no"), rs.getBoolean("published_here"), rs.getBoolean("blocking_issue"),
                rs.getBoolean("claimed"), rs.getBoolean("same_claim")), employee, period);
    }

    public record Amount(BigDecimal approved, BigDecimal proposed, String currency, boolean componentValid,
                         boolean traceValid) {}

    // Recheck the exact published version. A replacement award must never supply money for an older source.
    public Optional<Amount> amount(long employee, String periodCode, Source source) {
        return jdbc.query("""
                select s.approved_amount,p.proposed_amount,s.currency,
                       c.code='KPI_BONUS' and c.direction='EARNING'
                           and c.calculation_method='APPROVED_ONE_TIME' and not c.rate_based component_valid,
                       v.locked_at<=p.created_at and p.created_at<=submitted.decided_at
                           and submitted.decided_at<=s.approved_at and submitted.actor_id<>s.approved_by_id trace_valid
                from kpi_approved_bonus_sources s
                join kpi_bonus_proposals p on p.id=s.proposal_id
                join performance_review_versions v on v.id=s.review_version_id
                join kpi_bonus_decisions submitted on submitted.id=p.submit_decision_id
                    and submitted.proposal_id=p.id and submitted.action='SUBMIT'
                left join pay_components c on c.code=s.component_code
                where s.employee_id=? and s.payout_period_code=? and p.award_id=? and s.cycle_id=?
                    and s.proposal_id=? and s.proposal_version_no=? and s.review_id=?
                    and s.review_version_id=? and s.review_version_no=? and s.bonus_policy_id=?
                    and s.bonus_policy_revision_no=? and s.tier_id=? and s.approval_decision_id=? and s.approved_at=?
                """, (rs, n) -> new Amount(rs.getBigDecimal("approved_amount"), rs.getBigDecimal("proposed_amount"),
                rs.getString("currency"), rs.getBoolean("component_valid"), rs.getBoolean("trace_valid")),
                employee, periodCode, source.awardId(), source.cycleId(), source.proposalId(), source.proposalVersion(),
                source.reviewId(), source.reviewVersionId(), source.reviewVersion(), source.bonusPolicyId(),
                source.bonusPolicyRevision(), source.tierId(), source.approvalDecisionId(),
                java.sql.Timestamp.from(source.approvedAt())).stream().findFirst();
    }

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
