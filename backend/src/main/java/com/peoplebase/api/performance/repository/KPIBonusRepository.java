package com.peoplebase.api.performance.repository;

import com.peoplebase.api.performance.entity.KPIBonusAward;
import com.peoplebase.api.performance.enums.KPIBonusDecisionAction;
import com.peoplebase.api.performance.enums.KPIBonusProposalStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Exact V10 bonus sources. Historical proposals and currently eligible payroll sources are distinct reads. */
public interface KPIBonusRepository extends Repository<KPIBonusAward, Long> {
    Optional<KPIBonusAward> findById(Long id);

    Optional<KPIBonusAward> findByEmployeeIdAndCycleId(Long employeeId, Long cycleId);

    @Query(value = """
            SELECT s.id AS "id",
                s.code AS "code",
                s.revision_no AS "revisionNo",
                s.rating_policy_id AS "ratingPolicyId",
                s.base_bonus_amount AS "baseBonusAmount",
                s.currency AS "currency",
                s.allow_draft_cancellation AS "allowDraftCancellation",
                s.effective_from AS "effectiveFrom",
                s.effective_to AS "effectiveTo",
                CAST(s.effective_period AS text) AS "effectivePeriod",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt",
                s.reason AS "reason"
            FROM kpi_bonus_policies s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<Policy> findPolicy(@Param("id") Long policyId);

    @Query(value = """
            SELECT s.id AS "id",
                s.code AS "code",
                s.revision_no AS "revisionNo",
                s.rating_policy_id AS "ratingPolicyId",
                s.base_bonus_amount AS "baseBonusAmount",
                s.currency AS "currency",
                s.allow_draft_cancellation AS "allowDraftCancellation",
                s.effective_from AS "effectiveFrom",
                s.effective_to AS "effectiveTo",
                CAST(s.effective_period AS text) AS "effectivePeriod",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt",
                s.reason AS "reason"
            FROM kpi_bonus_policies s WHERE s.effective_period @> CAST(:date AS date)
            """, nativeQuery = true)
    Optional<Policy> findEffectivePolicy(@Param("date") LocalDate date);

    @Query(value = """
            SELECT s.id AS "id",
                s.policy_id AS "policyId",
                s.rating_policy_id AS "ratingPolicyId",
                s.rating AS "rating",
                CAST(s.score_span AS text) AS "scoreSpan",
                s.coefficient AS "coefficient"
            FROM kpi_bonus_tiers s WHERE s.policy_id=:policy ORDER BY lower(s.score_span),s.id
            """, nativeQuery = true)
    List<Tier> findTiers(@Param("policy") Long policyId);

    @Query(value = """
            SELECT s.id AS "id",
                s.award_id AS "awardId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.review_version_id AS "reviewVersionId",
                s.requires_locked_review AS "requiresLockedReview",
                s.rating_policy_id AS "ratingPolicyId",
                s.rating AS "rating",
                s.final_kpi_score AS "finalKpiScore",
                s.cycle_end AS "cycleEnd",
                CAST(s.policy_day AS text) AS "policyDay",
                s.bonus_policy_id AS "bonusPolicyId",
                s.tier_id AS "tierId",
                s.currency AS "currency",
                s.calculated_amount AS "calculatedAmount",
                s.proposed_amount AS "proposedAmount",
                s.approved_amount AS "approvedAmount",
                s.payout_period_code AS "payoutPeriodCode",
                s.eligibility_note AS "eligibilityNote",
                s.eligibility_asset_id AS "eligibilityAssetId",
                s.adjustment_reason AS "adjustmentReason",
                s.status AS "status",
                s.revision_reason AS "revisionReason",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.response_decision_id AS "responseDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.response_action AS "responseAction",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_bonus_proposals s WHERE s.award_id=:award AND s.version_no=:version
            """, nativeQuery = true)
    Optional<Proposal> findProposal(@Param("award") Long awardId, @Param("version") Integer versionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.award_id AS "awardId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.review_version_id AS "reviewVersionId",
                s.requires_locked_review AS "requiresLockedReview",
                s.rating_policy_id AS "ratingPolicyId",
                s.rating AS "rating",
                s.final_kpi_score AS "finalKpiScore",
                s.cycle_end AS "cycleEnd",
                CAST(s.policy_day AS text) AS "policyDay",
                s.bonus_policy_id AS "bonusPolicyId",
                s.tier_id AS "tierId",
                s.currency AS "currency",
                s.calculated_amount AS "calculatedAmount",
                s.proposed_amount AS "proposedAmount",
                s.approved_amount AS "approvedAmount",
                s.payout_period_code AS "payoutPeriodCode",
                s.eligibility_note AS "eligibilityNote",
                s.eligibility_asset_id AS "eligibilityAssetId",
                s.adjustment_reason AS "adjustmentReason",
                s.status AS "status",
                s.revision_reason AS "revisionReason",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.response_decision_id AS "responseDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.response_action AS "responseAction",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_bonus_proposals s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<Proposal> findProposalById(@Param("id") Long proposalId);

    @Query(value = """
            SELECT s.id AS "id",
                s.award_id AS "awardId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.review_version_id AS "reviewVersionId",
                s.requires_locked_review AS "requiresLockedReview",
                s.rating_policy_id AS "ratingPolicyId",
                s.rating AS "rating",
                s.final_kpi_score AS "finalKpiScore",
                s.cycle_end AS "cycleEnd",
                CAST(s.policy_day AS text) AS "policyDay",
                s.bonus_policy_id AS "bonusPolicyId",
                s.tier_id AS "tierId",
                s.currency AS "currency",
                s.calculated_amount AS "calculatedAmount",
                s.proposed_amount AS "proposedAmount",
                s.approved_amount AS "approvedAmount",
                s.payout_period_code AS "payoutPeriodCode",
                s.eligibility_note AS "eligibilityNote",
                s.eligibility_asset_id AS "eligibilityAssetId",
                s.adjustment_reason AS "adjustmentReason",
                s.status AS "status",
                s.revision_reason AS "revisionReason",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.response_decision_id AS "responseDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.response_action AS "responseAction",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_bonus_proposals s JOIN kpi_bonus_awards a ON a.id=s.award_id AND a.current_approved_version_no=s.version_no WHERE a.id=:award AND s.status='APPROVED'
            """, nativeQuery = true)
    Optional<Proposal> findCurrentApprovedProposal(@Param("award") Long awardId);

    @Query(value = """
            SELECT s.id AS "id",
                s.proposal_id AS "proposalId",
                s.employee_id AS "employeeId",
                s.proposer_id AS "proposerId",
                s.action AS "action",
                s.actor_id AS "actorId",
                s.actor_employee_id AS "actorEmployeeId",
                s.permission_id AS "permissionId",
                s.protected_permission_id AS "protectedPermissionId",
                s.authority_source AS "authoritySource",
                s.authority_scope AS "authorityScope",
                s.role_grant_id AS "roleGrantId",
                s.role_id AS "roleId",
                s.level_assignment_id AS "levelAssignmentId",
                s.management_level AS "managementLevel",
                CAST(s.authorization_snapshot AS text) AS "authorizationSnapshot",
                s.decided_at AS "decidedAt",
                s.reason AS "reason",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_bonus_decisions s WHERE s.proposal_id=:proposal ORDER BY s.decided_at,s.id
            """, nativeQuery = true)
    List<Decision> findDecisions(@Param("proposal") Long proposalId);

    @Query(value = """
            SELECT s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.component_code AS "componentCode",
                s.proposal_id AS "proposalId",
                s.proposal_version_no AS "proposalVersionNo",
                s.review_id AS "reviewId",
                s.review_version_id AS "reviewVersionId",
                s.review_version_no AS "reviewVersionNo",
                s.bonus_policy_id AS "bonusPolicyId",
                s.bonus_policy_revision_no AS "bonusPolicyRevisionNo",
                s.tier_id AS "tierId",
                s.approved_amount AS "approvedAmount",
                s.currency AS "currency",
                s.payout_period_code AS "payoutPeriodCode",
                s.approval_decision_id AS "approvalDecisionId",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_approved_bonus_sources s WHERE s.proposal_id=:proposal
            """, nativeQuery = true)
    Optional<ApprovedSource> findApprovedSourceForProposal(@Param("proposal") Long proposalId);

    @Query(value = """
            SELECT s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.component_code AS "componentCode",
                s.proposal_id AS "proposalId",
                s.proposal_version_no AS "proposalVersionNo",
                s.review_id AS "reviewId",
                s.review_version_id AS "reviewVersionId",
                s.review_version_no AS "reviewVersionNo",
                s.bonus_policy_id AS "bonusPolicyId",
                s.bonus_policy_revision_no AS "bonusPolicyRevisionNo",
                s.tier_id AS "tierId",
                s.approved_amount AS "approvedAmount",
                s.currency AS "currency",
                s.payout_period_code AS "payoutPeriodCode",
                s.approval_decision_id AS "approvalDecisionId",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_approved_bonus_sources s WHERE s.employee_id=:employee AND s.cycle_id=:cycle
            """, nativeQuery = true)
    Optional<ApprovedSource> findApprovedSource(@Param("employee") Long employeeId, @Param("cycle") Long cycleId);

    @Query(value = """
            SELECT s.id AS "id",
                s.cycle_id AS "cycleId",
                s.employee_id AS "employeeId",
                s.review_version_id AS "reviewVersionId",
                s.proposal_id AS "proposalId",
                s.code AS "code",
                s.blocking AS "blocking",
                s.detail AS "detail",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.resolved_by_id AS "resolvedById",
                s.resolved_at AS "resolvedAt",
                s.resolution_reason AS "resolutionReason"
            FROM performance_issues s WHERE s.cycle_id=:cycle AND s.employee_id=:employee AND s.proposal_id IS NOT NULL ORDER BY s.id
            """, nativeQuery = true)
    List<PerformanceReviewRepository.Issue> findBonusIssues(@Param("cycle") Long cycleId, @Param("employee") Long employeeId);

    interface Policy {
        Long getId();
        String getCode();
        Integer getRevisionNo();
        Long getRatingPolicyId();
        BigDecimal getBaseBonusAmount();
        String getCurrency();
        Boolean getAllowDraftCancellation();
        LocalDate getEffectiveFrom();
        LocalDate getEffectiveTo();
        String getEffectivePeriod();
        Long getApprovedById();
        Instant getApprovedAt();
        String getReason();
    }

    interface Tier {
        Long getId();
        Long getPolicyId();
        Long getRatingPolicyId();
        String getRating();
        String getScoreSpan();
        BigDecimal getCoefficient();
    }

    interface Proposal {
        Long getId();
        Long getAwardId();
        Integer getVersionNo();
        Integer getPreviousVersionNo();
        Long getEmployeeId();
        Long getCycleId();
        Long getReviewVersionId();
        Boolean getRequiresLockedReview();
        Long getRatingPolicyId();
        String getRating();
        BigDecimal getFinalKpiScore();
        LocalDate getCycleEnd();
        String getPolicyDay();
        Long getBonusPolicyId();
        Long getTierId();
        String getCurrency();
        BigDecimal getCalculatedAmount();
        BigDecimal getProposedAmount();
        BigDecimal getApprovedAmount();
        String getPayoutPeriodCode();
        String getEligibilityNote();
        Long getEligibilityAssetId();
        String getAdjustmentReason();
        KPIBonusProposalStatus getStatus();
        String getRevisionReason();
        Long getCreatedById();
        Instant getCreatedAt();
        Long getSubmitDecisionId();
        Long getApprovalDecisionId();
        Long getResponseDecisionId();
        String getSubmitAction();
        String getApproveAction();
        String getResponseAction();
        String getIdempotencyKey();
    }

    interface Decision {
        Long getId();
        Long getProposalId();
        Long getEmployeeId();
        Long getProposerId();
        KPIBonusDecisionAction getAction();
        Long getActorId();
        Long getActorEmployeeId();
        Long getPermissionId();
        Long getProtectedPermissionId();
        String getAuthoritySource();
        String getAuthorityScope();
        Long getRoleGrantId();
        Long getRoleId();
        Long getLevelAssignmentId();
        String getManagementLevel();
        String getAuthorizationSnapshot();
        Instant getDecidedAt();
        String getReason();
        String getIdempotencyKey();
    }

    interface ApprovedSource {
        Long getEmployeeId();
        Long getCycleId();
        String getComponentCode();
        Long getProposalId();
        Integer getProposalVersionNo();
        Long getReviewId();
        Long getReviewVersionId();
        Integer getReviewVersionNo();
        Long getBonusPolicyId();
        Integer getBonusPolicyRevisionNo();
        Long getTierId();
        BigDecimal getApprovedAmount();
        String getCurrency();
        String getPayoutPeriodCode();
        Long getApprovalDecisionId();
        Long getApprovedById();
        Instant getApprovedAt();
        String getIdempotencyKey();
    }

}
