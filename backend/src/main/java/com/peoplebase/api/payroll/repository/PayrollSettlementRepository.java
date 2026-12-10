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

/** Exact V11 finance evidence and SQL-derived outstanding; no settlement writer or balance calculation. */
public interface PayrollSettlementRepository extends Repository<PayrollPaymentInstruction, Long> {
    Optional<PayrollPaymentInstruction> findById(Long id);
    Optional<PayrollPaymentInstruction> findByPayslipIdAndVersionNo(Long payslipId, Integer versionNo);
    List<PayrollPaymentInstruction> findByPayslipIdOrderByVersionNo(Long payslipId);

    @Query(value = """
            SELECT s.payslip_id AS "payslipId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.published_by_id AS "publishedById",
                s.published_at AS "publishedAt",
                s.artifact_asset_id AS "artifactAssetId"
            FROM payroll_payslip_publications s WHERE s.payslip_id=:slip
            """, nativeQuery = true)
    Optional<Publication> findPublication(@Param("slip") Long payslipId);

    @Query(value = """
            SELECT s.id AS "id",
                s.instruction_id AS "instructionId",
                s.payslip_id AS "payslipId",
                s.period_id AS "periodId",
                s.run_id AS "runId",
                s.employee_id AS "employeeId",
                s.net_amount AS "netAmount",
                s.amount AS "amount",
                s.method AS "method",
                s.status AS "status",
                s.payment_date AS "paymentDate",
                s.reference AS "reference",
                s.partial_reason AS "partialReason",
                s.recorded_by_id AS "recordedById",
                s.recorded_at AS "recordedAt",
                s.evidence_asset_id AS "evidenceAssetId",
                s.preceding_attempt_id AS "precedingAttemptId",
                s.original_success_id AS "originalSuccessId",
                s.original_payment_date AS "originalPaymentDate",
                s.required_success AS "requiredSuccess",
                s.required_pending AS "requiredPending",
                s.idempotency_key AS "idempotencyKey"
            FROM payroll_payment_records s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<Payment> findPayment(@Param("id") Long paymentId);

    @Query(value = """
            SELECT s.id AS "id",
                s.instruction_id AS "instructionId",
                s.payslip_id AS "payslipId",
                s.period_id AS "periodId",
                s.run_id AS "runId",
                s.employee_id AS "employeeId",
                s.net_amount AS "netAmount",
                s.amount AS "amount",
                s.method AS "method",
                s.status AS "status",
                s.payment_date AS "paymentDate",
                s.reference AS "reference",
                s.partial_reason AS "partialReason",
                s.recorded_by_id AS "recordedById",
                s.recorded_at AS "recordedAt",
                s.evidence_asset_id AS "evidenceAssetId",
                s.preceding_attempt_id AS "precedingAttemptId",
                s.original_success_id AS "originalSuccessId",
                s.original_payment_date AS "originalPaymentDate",
                s.required_success AS "requiredSuccess",
                s.required_pending AS "requiredPending",
                s.idempotency_key AS "idempotencyKey"
            FROM payroll_payment_records s WHERE s.payslip_id=:slip ORDER BY s.recorded_at,s.id
            """, nativeQuery = true)
    List<Payment> findPayments(@Param("slip") Long payslipId);

    @Query(value = """
            SELECT s.payment_id AS "paymentId",
                s.payslip_id AS "payslipId",
                s.status AS "status",
                s.net_amount AS "netAmount",
                s.amount AS "amount",
                s.entry_no AS "entryNo",
                s.previous_entry_no AS "previousEntryNo",
                s.balance_before AS "balanceBefore",
                s.balance_after AS "balanceAfter",
                s.original_success_id AS "originalSuccessId",
                s.original_entry_no AS "originalEntryNo",
                s.required_success AS "requiredSuccess",
                s.reconciled_by_id AS "reconciledById",
                s.reconciled_at AS "reconciledAt",
                s.evidence_asset_id AS "evidenceAssetId"
            FROM payroll_payment_reconciliations s WHERE s.payment_id=:payment
            """, nativeQuery = true)
    Optional<Reconciliation> findReconciliation(@Param("payment") Long paymentId);

    @Query(value = """
            SELECT s.payment_id AS "paymentId",
                s.payslip_id AS "payslipId",
                s.status AS "status",
                s.net_amount AS "netAmount",
                s.amount AS "amount",
                s.entry_no AS "entryNo",
                s.previous_entry_no AS "previousEntryNo",
                s.balance_before AS "balanceBefore",
                s.balance_after AS "balanceAfter",
                s.original_success_id AS "originalSuccessId",
                s.original_entry_no AS "originalEntryNo",
                s.required_success AS "requiredSuccess",
                s.reconciled_by_id AS "reconciledById",
                s.reconciled_at AS "reconciledAt",
                s.evidence_asset_id AS "evidenceAssetId"
            FROM payroll_payment_reconciliations s WHERE s.payslip_id=:slip ORDER BY s.entry_no
            """, nativeQuery = true)
    List<Reconciliation> findReconciliations(@Param("slip") Long payslipId);

    @Query(value = """
            SELECT s.id AS "id",
                s.payslip_id AS "payslipId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.version_no AS "versionNo",
                s.original_due_date AS "originalDueDate",
                s.supplementary_expected_date AS "supplementaryExpectedDate",
                s.outstanding_amount AS "outstandingAmount",
                s.responsible_by_id AS "responsibleById",
                s.reason AS "reason",
                s.evidence_asset_id AS "evidenceAssetId",
                s.made_by_id AS "madeById",
                s.made_at AS "madeAt",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt",
                s.approval_role_grant_id AS "approvalRoleGrantId",
                s.approval_role_id AS "approvalRoleId",
                s.approval_permission_id AS "approvalPermissionId"
            FROM payroll_close_exceptions s WHERE s.period_id=:period AND s.run_id=:run ORDER BY s.payslip_id,s.version_no
            """, nativeQuery = true)
    List<CloseException> findCloseExceptions(@Param("period") Long periodId, @Param("run") Long runId);

    @Query("select a from PayrollAdjustment a where a.id=:id")
    Optional<PayrollAdjustment> findAdjustment(@Param("id") Long id);

    @Query("select a from PayrollAdjustment a where a.originItemId=:item order by a.id")
    List<PayrollAdjustment> findAdjustmentsForOriginItem(@Param("item") Long itemId);

    @Query("select a from PayrollAdjustment a where a.targetPeriodId=:period and a.employeeId=:employee order by a.id")
    List<PayrollAdjustment> findAdjustmentsForTarget(@Param("period") Long periodId, @Param("employee") Long employeeId);

    @Query("select i from PayrollItem i, PayrollAdjustment a where a.id=:adjustment and i.id=a.originItemId")
    Optional<PayrollItem> findOriginItem(@Param("adjustment") Long adjustmentId);

    @Query(value = """
            SELECT s.payslip_id AS "payslipId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.original_due_date AS "originalDueDate",
                s.supplementary_expected_date AS "supplementaryExpectedDate",
                s.close_exception_id AS "closeExceptionId",
                s.responsible_by_id AS "responsibleById",
                s.outstanding_amount AS "outstandingAmount",
                s.settlement_status AS "settlementStatus"
            FROM payroll_outstanding_salaries s WHERE s.payslip_id=:slip
            """, nativeQuery = true)
    Optional<Outstanding> findOutstanding(@Param("slip") Long payslipId);

    @Query(value = """
            SELECT s.payslip_id AS "payslipId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.original_due_date AS "originalDueDate",
                s.supplementary_expected_date AS "supplementaryExpectedDate",
                s.close_exception_id AS "closeExceptionId",
                s.responsible_by_id AS "responsibleById",
                s.outstanding_amount AS "outstandingAmount",
                s.settlement_status AS "settlementStatus"
            FROM payroll_outstanding_salaries s WHERE s.period_id=:period AND s.run_id=:run ORDER BY s.employee_id,s.payslip_id
            """, nativeQuery = true)
    List<Outstanding> findOutstandingForRun(@Param("period") Long periodId, @Param("run") Long runId);

    interface Publication {
        Long getPayslipId();
        Long getRunId();
        Long getPeriodId();
        Long getEmployeeId();
        Long getPublishedById();
        Instant getPublishedAt();
        Long getArtifactAssetId();
    }

    interface Payment {
        Long getId();
        Long getInstructionId();
        Long getPayslipId();
        Long getPeriodId();
        Long getRunId();
        Long getEmployeeId();
        BigDecimal getNetAmount();
        BigDecimal getAmount();
        PayrollSettlementMethod getMethod();
        PayrollTransactionStatus getStatus();
        LocalDate getPaymentDate();
        String getReference();
        String getPartialReason();
        Long getRecordedById();
        Instant getRecordedAt();
        Long getEvidenceAssetId();
        Long getPrecedingAttemptId();
        Long getOriginalSuccessId();
        LocalDate getOriginalPaymentDate();
        String getRequiredSuccess();
        String getRequiredPending();
        String getIdempotencyKey();
    }

    interface Reconciliation {
        Long getPaymentId();
        Long getPayslipId();
        PayrollTransactionStatus getStatus();
        BigDecimal getNetAmount();
        BigDecimal getAmount();
        Integer getEntryNo();
        Integer getPreviousEntryNo();
        BigDecimal getBalanceBefore();
        BigDecimal getBalanceAfter();
        Long getOriginalSuccessId();
        Integer getOriginalEntryNo();
        String getRequiredSuccess();
        Long getReconciledById();
        Instant getReconciledAt();
        Long getEvidenceAssetId();
    }

    interface CloseException {
        Long getId();
        Long getPayslipId();
        Long getRunId();
        Long getPeriodId();
        Long getEmployeeId();
        Integer getVersionNo();
        LocalDate getOriginalDueDate();
        LocalDate getSupplementaryExpectedDate();
        BigDecimal getOutstandingAmount();
        Long getResponsibleById();
        String getReason();
        Long getEvidenceAssetId();
        Long getMadeById();
        Instant getMadeAt();
        Long getApprovedById();
        Instant getApprovedAt();
        Long getApprovalRoleGrantId();
        Long getApprovalRoleId();
        Long getApprovalPermissionId();
    }

    interface Outstanding {
        Long getPayslipId();
        Long getRunId();
        Long getPeriodId();
        Long getEmployeeId();
        LocalDate getOriginalDueDate();
        LocalDate getSupplementaryExpectedDate();
        Long getCloseExceptionId();
        Long getResponsibleById();
        BigDecimal getOutstandingAmount();
        String getSettlementStatus();
    }

}
