package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.entity.*;
import com.peoplebase.api.payroll.enums.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Exact V11 Core readers; no capture/calculation/approval or settlement writer. */
public interface PayrollCoreRepository extends Repository<PayrollPeriod, Long> {
    Optional<PayrollPeriod> findById(Long id);
    Optional<PayrollPeriod> findByCode(String code);

    @Query(value = """
            select exists(select from payroll_periods
                where plan_code=:plan and period_span && daterange(:firstDay,:lastDay,'[]'))
            """, nativeQuery = true)
    boolean overlaps(@Param("plan") String plan, @Param("firstDay") LocalDate firstDay,
                     @Param("lastDay") LocalDate lastDay);

    @Query("select s from PayrollSourceSnapshot s where s.periodId=:period order by s.versionNo")
    List<PayrollSourceSnapshot> findSnapshots(@Param("period") Long periodId);

    @Query("select s from PayrollSourceSnapshot s where s.id=:id")
    Optional<PayrollSourceSnapshot> findSnapshot(@Param("id") Long id);

    @Query("select r from PayrollRun r where r.id=:id")
    Optional<PayrollRun> findRun(@Param("id") Long id);

    @Query("select r from PayrollRun r where r.periodId=:period and r.versionNo=:version")
    Optional<PayrollRun> findRunVersion(@Param("period") Long periodId, @Param("version") Integer versionNo);

    @Query("select r from PayrollRun r, PayrollPeriod p where p.id=:period and r.id=p.selectedRunId")
    Optional<PayrollRun> findSelectedRun(@Param("period") Long periodId);

    @Query(value = """
            SELECT s.id AS "id",
                s.snapshot_id AS "snapshotId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.source_kind AS "sourceKind",
                s.assignment_id AS "assignmentId",
                s.contract_id AS "contractId",
                s.compensation_id AS "compensationId",
                s.work_date AS "workDate",
                CAST(s.work_day AS text) AS "workDay",
                s.slot AS "slot",
                s.scheduled_shift_id AS "scheduledShiftId",
                s.attendance_version_id AS "attendanceVersionId",
                s.attendance_result_id AS "attendanceResultId",
                s.leave_request_id AS "leaveRequestId",
                s.leave_type_code AS "leaveTypeCode",
                s.ot_detail_id AS "otDetailId",
                s.ot_confirmation_id AS "otConfirmationId",
                s.ot_posting_id AS "otPostingId",
                s.ot_window_id AS "otWindowId",
                s.ot_confirmed_seconds AS "otConfirmedSeconds",
                s.bonus_proposal_id AS "bonusProposalId",
                s.bonus_version_no AS "bonusVersionNo",
                s.bonus_award_id AS "bonusAwardId",
                s.payout_period_code AS "payoutPeriodCode",
                s.manual_input_id AS "manualInputId",
                s.manual_component_code AS "manualComponentCode",
                s.deduction_version_no AS "deductionVersionNo",
                s.adjustment_id AS "adjustmentId",
                s.must_be_true AS "mustBeTrue",
                s.required_leave_request AS "requiredLeaveRequest",
                s.required_ot_type AS "requiredOtType",
                s.required_ot_posting AS "requiredOtPosting",
                s.required_approval AS "requiredApproval",
                s.compensation_component_code AS "compensationComponentCode",
                CAST(s.compensation_span AS text) AS "compensationSpan",
                s.source_component_code AS "sourceComponentCode",
                s.source_identity AS "sourceIdentity",
                s.bonus_approved_amount AS "bonusApprovedAmount",
                s.ot_multiplier AS "otMultiplier"
            FROM payroll_source_references s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<SourceReference> findSource(@Param("id") Long id);

    @Query(value = """
            SELECT s.id AS "id",
                s.snapshot_id AS "snapshotId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.source_kind AS "sourceKind",
                s.assignment_id AS "assignmentId",
                s.contract_id AS "contractId",
                s.compensation_id AS "compensationId",
                s.work_date AS "workDate",
                CAST(s.work_day AS text) AS "workDay",
                s.slot AS "slot",
                s.scheduled_shift_id AS "scheduledShiftId",
                s.attendance_version_id AS "attendanceVersionId",
                s.attendance_result_id AS "attendanceResultId",
                s.leave_request_id AS "leaveRequestId",
                s.leave_type_code AS "leaveTypeCode",
                s.ot_detail_id AS "otDetailId",
                s.ot_confirmation_id AS "otConfirmationId",
                s.ot_posting_id AS "otPostingId",
                s.ot_window_id AS "otWindowId",
                s.ot_confirmed_seconds AS "otConfirmedSeconds",
                s.bonus_proposal_id AS "bonusProposalId",
                s.bonus_version_no AS "bonusVersionNo",
                s.bonus_award_id AS "bonusAwardId",
                s.payout_period_code AS "payoutPeriodCode",
                s.manual_input_id AS "manualInputId",
                s.manual_component_code AS "manualComponentCode",
                s.deduction_version_no AS "deductionVersionNo",
                s.adjustment_id AS "adjustmentId",
                s.must_be_true AS "mustBeTrue",
                s.required_leave_request AS "requiredLeaveRequest",
                s.required_ot_type AS "requiredOtType",
                s.required_ot_posting AS "requiredOtPosting",
                s.required_approval AS "requiredApproval",
                s.compensation_component_code AS "compensationComponentCode",
                CAST(s.compensation_span AS text) AS "compensationSpan",
                s.source_component_code AS "sourceComponentCode",
                s.source_identity AS "sourceIdentity",
                s.bonus_approved_amount AS "bonusApprovedAmount",
                s.ot_multiplier AS "otMultiplier"
            FROM payroll_source_references s WHERE s.snapshot_id=:snapshot AND s.employee_id=:employee ORDER BY s.id
            """, nativeQuery = true)
    List<SourceReference> findSources(@Param("snapshot") Long snapshotId, @Param("employee") Long employeeId);

    @Query(value = """
            SELECT s.snapshot_id AS "snapshotId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.work_date AS "workDate",
                CAST(s.work_day AS text) AS "workDay",
                s.weekday AS "weekday",
                s.slot AS "slot",
                s.schedule_id AS "scheduleId",
                s.shift_id AS "shiftId",
                s.shift_revision_id AS "shiftRevisionId",
                s.scheduled_shift_id AS "scheduledShiftId",
                s.calendar_day_id AS "calendarDayId",
                s.work_credit_policy_id AS "workCreditPolicyId",
                s.standard_minutes AS "standardMinutes",
                s.payable_normal_minutes AS "payableNormalMinutes",
                s.reason_code AS "reasonCode",
                s.source_reference_id AS "sourceReferenceId",
                s.source_kind AS "sourceKind",
                s.leave_type_code AS "leaveTypeCode",
                s.attendance_result_id AS "attendanceResultId",
                s.accepted_issue_id AS "acceptedIssueId",
                s.required_issue_state AS "requiredIssueState",
                s.required_issue_resolution AS "requiredIssueResolution",
                s.decision_by_id AS "decisionById",
                s.decision_at AS "decisionAt",
                s.decision_reason AS "decisionReason",
                s.active_status_period_id AS "activeStatusPeriodId",
                s.required_active_status AS "requiredActiveStatus"
            FROM payroll_work_credit_results s WHERE s.snapshot_id=:snapshot AND s.employee_id=:employee ORDER BY s.work_date,s.slot
            """, nativeQuery = true)
    List<WorkCreditResult> findWorkCredits(@Param("snapshot") Long snapshotId, @Param("employee") Long employeeId);

    @Query(value = """
            SELECT s.id AS "id",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.component_code AS "componentCode",
                s.amount AS "amount",
                s.source_note AS "sourceNote",
                s.evidence_asset_id AS "evidenceAssetId",
                s.entered_by_id AS "enteredById",
                s.entered_at AS "enteredAt",
                s.confirmed_by_id AS "confirmedById",
                s.confirmed_at AS "confirmedAt",
                s.confirmed AS "confirmed",
                s.idempotency_key AS "idempotencyKey"
            FROM payroll_manual_inputs s WHERE s.period_id=:period AND s.employee_id=:employee ORDER BY s.id
            """, nativeQuery = true)
    List<ManualInput> findManualInputs(@Param("period") Long periodId, @Param("employee") Long employeeId);

    @Query(value = """
            SELECT s.id AS "id",
                s.period_id AS "periodId",
                s.file_asset_id AS "fileAssetId",
                s.imported_by_id AS "importedById",
                s.imported_at AS "importedAt",
                s.source_note AS "sourceNote",
                s.idempotency_key AS "idempotencyKey"
            FROM payroll_deduction_import_batches s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<DeductionBatch> findDeductionBatch(@Param("id") Long id);

    @Query(value = """
            SELECT s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.version_no AS "versionNo",
                s.previous_version_no AS "previousVersionNo",
                s.import_batch_id AS "importBatchId",
                s.bhxh_amount AS "bhxhAmount",
                s.bhyt_amount AS "bhytAmount",
                s.bhtn_amount AS "bhtnAmount",
                s.pit_amount AS "pitAmount",
                s.source_note AS "sourceNote",
                s.entered_by_id AS "enteredById",
                s.entered_at AS "enteredAt",
                s.confirmed_by_id AS "confirmedById",
                s.confirmed_at AS "confirmedAt",
                s.confirmed AS "confirmed"
            FROM payroll_deduction_inputs s WHERE s.period_id=:period AND s.employee_id=:employee AND s.version_no=:version
            """, nativeQuery = true)
    Optional<DeductionInput> findDeductionInput(@Param("period") Long periodId, @Param("employee") Long employeeId, @Param("version") Integer versionNo);

    interface SourceReference {
        Long getId();
        Long getSnapshotId();
        Long getPeriodId();
        Long getEmployeeId();
        String getSourceKind();
        Long getAssignmentId();
        Long getContractId();
        Long getCompensationId();
        LocalDate getWorkDate();
        String getWorkDay();
        String getSlot();
        Long getScheduledShiftId();
        Long getAttendanceVersionId();
        Long getAttendanceResultId();
        Long getLeaveRequestId();
        String getLeaveTypeCode();
        Long getOtDetailId();
        Long getOtConfirmationId();
        Long getOtPostingId();
        Long getOtWindowId();
        BigDecimal getOtConfirmedSeconds();
        Long getBonusProposalId();
        Integer getBonusVersionNo();
        Long getBonusAwardId();
        String getPayoutPeriodCode();
        Long getManualInputId();
        String getManualComponentCode();
        Integer getDeductionVersionNo();
        Long getAdjustmentId();
        Boolean getMustBeTrue();
        String getRequiredLeaveRequest();
        String getRequiredOtType();
        String getRequiredOtPosting();
        String getRequiredApproval();
        String getCompensationComponentCode();
        String getCompensationSpan();
        String getSourceComponentCode();
        String getSourceIdentity();
        BigDecimal getBonusApprovedAmount();
        BigDecimal getOtMultiplier();
    }

    interface WorkCreditResult {
        Long getSnapshotId();
        Long getPeriodId();
        Long getEmployeeId();
        LocalDate getWorkDate();
        String getWorkDay();
        Short getWeekday();
        String getSlot();
        Long getScheduleId();
        Long getShiftId();
        Long getShiftRevisionId();
        Long getScheduledShiftId();
        Long getCalendarDayId();
        Long getWorkCreditPolicyId();
        Short getStandardMinutes();
        Short getPayableNormalMinutes();
        String getReasonCode();
        Long getSourceReferenceId();
        String getSourceKind();
        String getLeaveTypeCode();
        Long getAttendanceResultId();
        Long getAcceptedIssueId();
        String getRequiredIssueState();
        String getRequiredIssueResolution();
        Long getDecisionById();
        Instant getDecisionAt();
        String getDecisionReason();
        Long getActiveStatusPeriodId();
        String getRequiredActiveStatus();
    }

    interface ManualInput {
        Long getId();
        Long getPeriodId();
        Long getEmployeeId();
        String getComponentCode();
        BigDecimal getAmount();
        String getSourceNote();
        Long getEvidenceAssetId();
        Long getEnteredById();
        Instant getEnteredAt();
        Long getConfirmedById();
        Instant getConfirmedAt();
        Boolean getConfirmed();
        String getIdempotencyKey();
    }

    interface DeductionBatch {
        Long getId();
        Long getPeriodId();
        Long getFileAssetId();
        Long getImportedById();
        Instant getImportedAt();
        String getSourceNote();
        String getIdempotencyKey();
    }

    interface DeductionInput {
        Long getPeriodId();
        Long getEmployeeId();
        Integer getVersionNo();
        Integer getPreviousVersionNo();
        Long getImportBatchId();
        BigDecimal getBhxhAmount();
        BigDecimal getBhytAmount();
        BigDecimal getBhtnAmount();
        BigDecimal getPitAmount();
        String getSourceNote();
        Long getEnteredById();
        Instant getEnteredAt();
        Long getConfirmedById();
        Instant getConfirmedAt();
        Boolean getConfirmed();
    }

}
