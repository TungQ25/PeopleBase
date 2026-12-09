package com.peoplebase.api.performance.repository;

import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.performance.enums.*;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** V10 readers preserve exact source keys; no scoring or review workflow is implemented here. */
public interface PerformanceReviewRepository extends JpaRepository<PerformanceReview, Long> {
    Optional<PerformanceReview> findByCycleIdAndEmployeeId(Long cycleId, Long employeeId);

    @Query("select c from PerformanceCycle c where c.code=:code")
    Optional<PerformanceCycle> findCycle(@Param("code") String code);

    @Query(value = """
            SELECT s.id AS "id",
                s.review_id AS "reviewId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.scoring_policy_id AS "scoringPolicyId",
                s.rating_policy_id AS "ratingPolicyId",
                s.cycle_start AS "cycleStart",
                s.cycle_end AS "cycleEnd",
                s.status AS "status",
                s.locked AS "locked",
                s.outcome AS "outcome",
                s.final_kpi_score AS "finalKpiScore",
                s.rating AS "rating",
                CAST(s.rating_span AS text) AS "ratingSpan",
                s.original_reviewer_id AS "originalReviewerId",
                s.reviewer_id AS "reviewerId",
                s.reroute_reason AS "rerouteReason",
                s.reviewer_comment AS "reviewerComment",
                s.achievement AS "achievement",
                s.improvement_area AS "improvementArea",
                s.action_plan AS "actionPlan",
                s.self_comment AS "selfComment",
                s.cancellation_reason AS "cancellationReason",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.return_decision_id AS "returnDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.return_action AS "returnAction",
                s.locked_by_id AS "lockedById",
                s.locked_at AS "lockedAt",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.revision_reason AS "revisionReason",
                s.reroute_decision_id AS "rerouteDecisionId",
                s.reroute_action AS "rerouteAction"
            FROM performance_review_versions s WHERE s.review_id=:review AND s.version_no=:version
            """, nativeQuery = true)
    Optional<ReviewVersion> findVersion(@Param("review") Long reviewId, @Param("version") Integer versionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.review_id AS "reviewId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.scoring_policy_id AS "scoringPolicyId",
                s.rating_policy_id AS "ratingPolicyId",
                s.cycle_start AS "cycleStart",
                s.cycle_end AS "cycleEnd",
                s.status AS "status",
                s.locked AS "locked",
                s.outcome AS "outcome",
                s.final_kpi_score AS "finalKpiScore",
                s.rating AS "rating",
                CAST(s.rating_span AS text) AS "ratingSpan",
                s.original_reviewer_id AS "originalReviewerId",
                s.reviewer_id AS "reviewerId",
                s.reroute_reason AS "rerouteReason",
                s.reviewer_comment AS "reviewerComment",
                s.achievement AS "achievement",
                s.improvement_area AS "improvementArea",
                s.action_plan AS "actionPlan",
                s.self_comment AS "selfComment",
                s.cancellation_reason AS "cancellationReason",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.return_decision_id AS "returnDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.return_action AS "returnAction",
                s.locked_by_id AS "lockedById",
                s.locked_at AS "lockedAt",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.revision_reason AS "revisionReason",
                s.reroute_decision_id AS "rerouteDecisionId",
                s.reroute_action AS "rerouteAction"
            FROM performance_review_versions s JOIN performance_reviews r ON r.id=s.review_id AND r.current_version_no=s.version_no WHERE r.id=:review
            """, nativeQuery = true)
    Optional<ReviewVersion> findCurrentVersion(@Param("review") Long reviewId);

    @Query(value = """
            SELECT s.id AS "id",
                s.review_id AS "reviewId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.scoring_policy_id AS "scoringPolicyId",
                s.rating_policy_id AS "ratingPolicyId",
                s.cycle_start AS "cycleStart",
                s.cycle_end AS "cycleEnd",
                s.status AS "status",
                s.locked AS "locked",
                s.outcome AS "outcome",
                s.final_kpi_score AS "finalKpiScore",
                s.rating AS "rating",
                CAST(s.rating_span AS text) AS "ratingSpan",
                s.original_reviewer_id AS "originalReviewerId",
                s.reviewer_id AS "reviewerId",
                s.reroute_reason AS "rerouteReason",
                s.reviewer_comment AS "reviewerComment",
                s.achievement AS "achievement",
                s.improvement_area AS "improvementArea",
                s.action_plan AS "actionPlan",
                s.self_comment AS "selfComment",
                s.cancellation_reason AS "cancellationReason",
                s.submit_decision_id AS "submitDecisionId",
                s.approval_decision_id AS "approvalDecisionId",
                s.return_decision_id AS "returnDecisionId",
                s.submit_action AS "submitAction",
                s.approve_action AS "approveAction",
                s.return_action AS "returnAction",
                s.locked_by_id AS "lockedById",
                s.locked_at AS "lockedAt",
                s.created_by_id AS "createdById",
                s.created_at AS "createdAt",
                s.revision_reason AS "revisionReason",
                s.reroute_decision_id AS "rerouteDecisionId",
                s.reroute_action AS "rerouteAction"
            FROM performance_review_versions s WHERE s.id=:id AND s.locked
            """, nativeQuery = true)
    Optional<ReviewVersion> findLockedVersion(@Param("id") Long pinnedVersionId);

    @Query(value = """
            SELECT s.id AS "id", s.review_id AS "reviewId", s.version_no AS "versionNo",
                s.employee_id AS "employeeId", s.cycle_id AS "cycleId",
                s.version_status AS "versionStatus", s.effective_status AS "effectiveStatus", s.is_current AS "current"
            FROM performance_review_version_states s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<VersionState> findVersionState(@Param("id") Long versionId);

    @Query(value = """
            SELECT s.review_version_id AS "reviewVersionId",
                s.assignment_id AS "assignmentId",
                s.assignment_revision_no AS "assignmentRevisionNo",
                s.assessment_id AS "assessmentId",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId"
            FROM performance_review_results s WHERE s.review_version_id=:version ORDER BY s.assignment_id
            """, nativeQuery = true)
    List<Result> findResults(@Param("version") Long reviewVersionId);

    @Query(value = """
            SELECT s.review_version_id AS "reviewVersionId",
                s.assignment_id AS "assignmentId",
                s.assignment_revision_no AS "assignmentRevisionNo",
                s.employee_id AS "employeeId",
                s.evidence_id AS "evidenceId"
            FROM performance_review_evidence s WHERE s.review_version_id=:version ORDER BY s.evidence_id
            """, nativeQuery = true)
    List<ReviewEvidence> findEvidence(@Param("version") Long reviewVersionId);

    @Query(value = """
            SELECT s.id AS "id",
                s.review_version_id AS "reviewVersionId",
                s.employee_id AS "employeeId",
                s.reviewer_id AS "reviewerId",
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
            FROM performance_review_decisions s WHERE s.review_version_id=:version ORDER BY s.decided_at,s.id
            """, nativeQuery = true)
    List<Decision> findDecisions(@Param("version") Long reviewVersionId);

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
            FROM performance_issues s WHERE s.cycle_id=:cycle AND s.employee_id=:employee AND s.proposal_id IS NULL ORDER BY s.id
            """, nativeQuery = true)
    List<Issue> findIssues(@Param("cycle") Long cycleId, @Param("employee") Long employeeId);

    interface ReviewVersion {
        Long getId();
        Long getReviewId();
        Integer getVersionNo();
        Integer getPreviousVersionNo();
        Long getEmployeeId();
        Long getCycleId();
        Long getScoringPolicyId();
        Long getRatingPolicyId();
        LocalDate getCycleStart();
        LocalDate getCycleEnd();
        PerformanceReviewStatus getStatus();
        Boolean getLocked();
        String getOutcome();
        BigDecimal getFinalKpiScore();
        String getRating();
        String getRatingSpan();
        Long getOriginalReviewerId();
        Long getReviewerId();
        String getRerouteReason();
        String getReviewerComment();
        String getAchievement();
        String getImprovementArea();
        String getActionPlan();
        String getSelfComment();
        String getCancellationReason();
        Long getSubmitDecisionId();
        Long getApprovalDecisionId();
        Long getReturnDecisionId();
        String getSubmitAction();
        String getApproveAction();
        String getReturnAction();
        Long getLockedById();
        Instant getLockedAt();
        Long getCreatedById();
        Instant getCreatedAt();
        String getRevisionReason();
        Long getRerouteDecisionId();
        String getRerouteAction();
    }

    interface Result {
        Long getReviewVersionId();
        Long getAssignmentId();
        Integer getAssignmentRevisionNo();
        Long getAssessmentId();
        Long getEmployeeId();
        Long getCycleId();
    }

    interface ReviewEvidence {
        Long getReviewVersionId();
        Long getAssignmentId();
        Integer getAssignmentRevisionNo();
        Long getEmployeeId();
        Long getEvidenceId();
    }

    interface Decision {
        Long getId();
        Long getReviewVersionId();
        Long getEmployeeId();
        Long getReviewerId();
        String getAction();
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

    interface Issue {
        Long getId();
        Long getCycleId();
        Long getEmployeeId();
        Long getReviewVersionId();
        Long getProposalId();
        String getCode();
        Boolean getBlocking();
        String getDetail();
        Long getCreatedById();
        Instant getCreatedAt();
        Long getResolvedById();
        Instant getResolvedAt();
        String getResolutionReason();
    }

    interface VersionState {
        Long getId();
        Long getReviewId();
        Integer getVersionNo();
        Long getEmployeeId();
        Long getCycleId();
        PerformanceReviewStatus getVersionStatus();
        String getEffectiveStatus();
        Boolean getCurrent();
    }
}
