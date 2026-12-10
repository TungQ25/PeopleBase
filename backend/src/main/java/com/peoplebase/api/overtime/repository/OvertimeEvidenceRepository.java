package com.peoplebase.api.overtime.repository;

import com.peoplebase.api.overtime.entity.*;
import com.peoplebase.api.overtime.enums.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Exact persisted evidence only. No latest-version inference or business orchestration. */
public interface OvertimeEvidenceRepository extends Repository<OvertimeRequest, Long> {
    @Query(value = """
            SELECT a.request_id AS "requestId",
                a.employee_id AS "employeeId",
                a.decision_id AS "decisionId",
                a.approved_at AS "approvedAt",
                a.required_decision AS "requiredDecision"
            FROM overtime_approvals a WHERE a.request_id=:request
            """, nativeQuery = true)
    Optional<Approval> findApproval(@Param("request") Long requestId);

    @Query(value = """
            SELECT d.id AS "id",
                CAST(d.requested_span AS text) AS "requestedSpan",
                CAST(d.approved_span AS text) AS "approvedSpan",
                CAST(d.active_window AS text) AS "activeWindow",
                CAST(d.current_actual_period AS text) AS "currentActualPeriod",
                d.source_revision AS "sourceRevision",
                d.last_confirmation_no AS "lastConfirmationNo",
                d.current_confirmation_no AS "currentConfirmationNo",
                d.confirmation_status AS "confirmationStatus"
            FROM overtime_request_details d WHERE d.id=:detail
            """, nativeQuery = true)
    Optional<DetailPeriods> findDetailPeriods(@Param("detail") Long detailId);

    @Query(value = """
            SELECT c.id AS "id",
                c.detail_id AS "detailId",
                c.version_no AS "versionNo",
                c.employee_id AS "employeeId",
                c.work_date AS "workDate",
                c.schedule_id AS "scheduleId",
                c.window_id AS "windowId",
                c.compensation_outcome AS "compensationOutcome",
                c.day_context AS "dayContext",
                CAST(c.approved_period AS text) AS "approvedPeriod",
                c.period_id AS "periodId",
                c.cycle_id AS "cycleId",
                c.cycle_schedule_id AS "cycleScheduleId",
                c.outcome_status AS "outcomeStatus",
                c.effective_in_match_id AS "effectiveInMatchId",
                c.effective_out_match_id AS "effectiveOutMatchId",
                c.check_in_type AS "checkInType",
                c.check_out_type AS "checkOutType",
                CAST(c.calculated_period AS text) AS "calculatedPeriod",
                c.confirmed_start AS "confirmedStart",
                c.confirmed_end AS "confirmedEnd",
                CAST(c.confirmed_period AS text) AS "confirmedPeriod",
                c.confirmed_seconds AS "confirmedSeconds",
                c.confirmed_by_id AS "confirmedById",
                c.confirmed_at AS "confirmedAt",
                c.reason AS "reason",
                c.adjustment_asset_id AS "adjustmentAssetId"
            FROM overtime_confirmation_versions c WHERE c.detail_id=:detail AND c.version_no=:version
            """, nativeQuery = true)
    Optional<Confirmation> findConfirmation(@Param("detail") Long detailId, @Param("version") Integer versionNo);

    @Query(value = """
            SELECT u.detail_id AS "detailId",
                u.confirmation_no AS "confirmationNo",
                u.actor_id AS "actorId",
                u.occurred_at AS "occurredAt",
                u.reason AS "reason"
            FROM overtime_unconfirmation_events u WHERE u.detail_id=:detail ORDER BY u.confirmation_no
            """, nativeQuery = true)
    List<Unconfirmation> findUnconfirmations(@Param("detail") Long detailId);

    @Query(value = """
            SELECT i.id AS "id",
                i.detail_id AS "detailId",
                i.employee_id AS "employeeId",
                i.code AS "code",
                i.blocking AS "blocking",
                i.log_id AS "logId",
                i.leave_request_id AS "leaveRequestId",
                i.leave_shift_id AS "leaveShiftId",
                i.leave_request_type AS "leaveRequestType",
                i.evidence_asset_id AS "evidenceAssetId",
                i.details AS "details",
                i.created_by_id AS "createdById",
                i.created_at AS "createdAt",
                i.resolved_by_id AS "resolvedById",
                i.resolved_at AS "resolvedAt",
                i.resolution_reason AS "resolutionReason"
            FROM overtime_issues i WHERE i.detail_id=:detail ORDER BY i.id
            """, nativeQuery = true)
    List<Issue> findIssues(@Param("detail") Long detailId);

    @Query(value = """
            SELECT p.id AS "id",
                p.confirmation_id AS "confirmationId",
                p.detail_id AS "detailId",
                p.employee_id AS "employeeId",
                p.window_id AS "windowId",
                p.compensation_type AS "compensationType",
                p.confirmed_seconds AS "confirmedSeconds",
                p.posting_kind AS "postingKind",
                p.reverses_posting_id AS "reversesPostingId",
                p.required_original_kind AS "requiredOriginalKind",
                p.actor_id AS "actorId",
                p.posted_at AS "postedAt",
                p.reason AS "reason",
                p.evidence_asset_id AS "evidenceAssetId",
                p.idempotency_key AS "idempotencyKey",
                p.comp_ledger_posting_id AS "compLedgerPostingId"
            FROM overtime_postings p WHERE p.confirmation_id=:confirmation ORDER BY p.id
            """, nativeQuery = true)
    List<Posting> findPostings(@Param("confirmation") Long confirmationId);

    /** Current means the explicit pointer, while findConfirmation preserves historical/pinned versions. */
    @Query(value = """
            SELECT c.id AS "id",
                c.detail_id AS "detailId",
                c.version_no AS "versionNo",
                c.employee_id AS "employeeId",
                c.work_date AS "workDate",
                c.schedule_id AS "scheduleId",
                c.window_id AS "windowId",
                c.compensation_outcome AS "compensationOutcome",
                c.day_context AS "dayContext",
                CAST(c.approved_period AS text) AS "approvedPeriod",
                c.period_id AS "periodId",
                c.cycle_id AS "cycleId",
                c.cycle_schedule_id AS "cycleScheduleId",
                c.outcome_status AS "outcomeStatus",
                c.effective_in_match_id AS "effectiveInMatchId",
                c.effective_out_match_id AS "effectiveOutMatchId",
                c.check_in_type AS "checkInType",
                c.check_out_type AS "checkOutType",
                CAST(c.calculated_period AS text) AS "calculatedPeriod",
                c.confirmed_start AS "confirmedStart",
                c.confirmed_end AS "confirmedEnd",
                CAST(c.confirmed_period AS text) AS "confirmedPeriod",
                c.confirmed_seconds AS "confirmedSeconds",
                c.confirmed_by_id AS "confirmedById",
                c.confirmed_at AS "confirmedAt",
                c.reason AS "reason",
                c.adjustment_asset_id AS "adjustmentAssetId"
            FROM overtime_confirmation_versions c JOIN overtime_request_details d ON d.id=c.detail_id AND d.current_confirmation_no=c.version_no WHERE d.id=:detail
            """, nativeQuery = true)
    Optional<Confirmation> findCurrentConfirmation(@Param("detail") Long detailId);

    interface Approval {
        Long getRequestId();
        Long getEmployeeId();
        Long getDecisionId();
        Instant getApprovedAt();
        String getRequiredDecision();
    }

    interface DetailPeriods {
        Long getId();
        String getRequestedSpan();
        String getApprovedSpan();
        String getActiveWindow();
        String getCurrentActualPeriod();
        Long getSourceRevision();
        Integer getLastConfirmationNo();
        Integer getCurrentConfirmationNo();
        String getConfirmationStatus();
    }

    interface Confirmation {
        Long getId();
        Long getDetailId();
        Integer getVersionNo();
        Long getEmployeeId();
        LocalDate getWorkDate();
        Long getScheduleId();
        Long getWindowId();
        String getCompensationOutcome();
        String getDayContext();
        String getApprovedPeriod();
        Long getPeriodId();
        Long getCycleId();
        Long getCycleScheduleId();
        String getOutcomeStatus();
        Long getEffectiveInMatchId();
        Long getEffectiveOutMatchId();
        String getCheckInType();
        String getCheckOutType();
        String getCalculatedPeriod();
        Instant getConfirmedStart();
        Instant getConfirmedEnd();
        String getConfirmedPeriod();
        BigDecimal getConfirmedSeconds();
        Long getConfirmedById();
        Instant getConfirmedAt();
        String getReason();
        Long getAdjustmentAssetId();
    }

    interface Unconfirmation {
        Long getDetailId();
        Integer getConfirmationNo();
        Long getActorId();
        Instant getOccurredAt();
        String getReason();
    }

    interface Issue {
        Long getId();
        Long getDetailId();
        Long getEmployeeId();
        String getCode();
        Boolean getBlocking();
        Long getLogId();
        Long getLeaveRequestId();
        Long getLeaveShiftId();
        String getLeaveRequestType();
        Long getEvidenceAssetId();
        String getDetails();
        Long getCreatedById();
        Instant getCreatedAt();
        Long getResolvedById();
        Instant getResolvedAt();
        String getResolutionReason();
    }

    interface Posting {
        Long getId();
        Long getConfirmationId();
        Long getDetailId();
        Long getEmployeeId();
        Long getWindowId();
        String getCompensationType();
        BigDecimal getConfirmedSeconds();
        String getPostingKind();
        Long getReversesPostingId();
        String getRequiredOriginalKind();
        Long getActorId();
        Instant getPostedAt();
        String getReason();
        Long getEvidenceAssetId();
        String getIdempotencyKey();
        Long getCompLedgerPostingId();
    }

}
