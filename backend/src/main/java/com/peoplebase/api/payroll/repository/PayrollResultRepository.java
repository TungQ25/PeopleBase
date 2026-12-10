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
public interface PayrollResultRepository extends Repository<Payslip, Long> {
    Optional<Payslip> findByRunIdAndEmployeeId(Long runId, Long employeeId);

    @Query("select i from PayrollItem i where i.payslipId=:slip order by i.id")
    List<PayrollItem> findItems(@Param("slip") Long payslipId);

    @Query(value = """
            SELECT s.id AS "id",
                s.item_id AS "itemId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.base_component_code AS "baseComponentCode",
                s.source_reference_id AS "sourceReferenceId",
                s.compensation_id AS "compensationId",
                CAST(s.segment_span AS text) AS "segmentSpan",
                s.standard_period_minutes AS "standardPeriodMinutes",
                s.payable_segment_minutes AS "payableSegmentMinutes",
                s.amount AS "amount"
            FROM payroll_salary_segments s WHERE s.run_id=:run AND s.employee_id=:employee ORDER BY lower(s.segment_span),s.id
            """, nativeQuery = true)
    List<SalarySegment> findSalarySegments(@Param("run") Long runId, @Param("employee") Long employeeId);

    @Query(value = """
            SELECT s.item_id AS "itemId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.snapshot_id AS "snapshotId",
                s.source_reference_id AS "sourceReferenceId",
                s.bonus_award_id AS "bonusAwardId",
                s.ot_detail_id AS "otDetailId",
                s.required_run_status AS "requiredRunStatus",
                s.required_source_kind AS "requiredSourceKind"
            FROM payroll_earning_claims s WHERE s.item_id=:item
            """, nativeQuery = true)
    Optional<EarningClaim> findClaimForItem(@Param("item") Long itemId);

    @Query(value = """
            SELECT s.item_id AS "itemId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.snapshot_id AS "snapshotId",
                s.source_reference_id AS "sourceReferenceId",
                s.bonus_award_id AS "bonusAwardId",
                s.ot_detail_id AS "otDetailId",
                s.required_run_status AS "requiredRunStatus",
                s.required_source_kind AS "requiredSourceKind"
            FROM payroll_earning_claims s WHERE s.bonus_award_id=:award
            """, nativeQuery = true)
    Optional<EarningClaim> findClaimForBonusAward(@Param("award") Long bonusAwardId);

    @Query(value = """
            SELECT s.item_id AS "itemId",
                s.run_id AS "runId",
                s.period_id AS "periodId",
                s.employee_id AS "employeeId",
                s.snapshot_id AS "snapshotId",
                s.source_reference_id AS "sourceReferenceId",
                s.bonus_award_id AS "bonusAwardId",
                s.ot_detail_id AS "otDetailId",
                s.required_run_status AS "requiredRunStatus",
                s.required_source_kind AS "requiredSourceKind"
            FROM payroll_earning_claims s WHERE s.ot_detail_id=:detail
            """, nativeQuery = true)
    Optional<EarningClaim> findClaimForOvertimeDetail(@Param("detail") Long detailId);

    @Query(value = """
            SELECT s.id AS "id",
                s.period_id AS "periodId",
                s.run_id AS "runId",
                s.employee_id AS "employeeId",
                s.code AS "code",
                s.blocking AS "blocking",
                s.details AS "details",
                s.recorded_by_id AS "recordedById",
                s.recorded_at AS "recordedAt",
                s.resolved_by_id AS "resolvedById",
                s.resolved_at AS "resolvedAt",
                s.resolution_note AS "resolutionNote",
                s.evidence_asset_id AS "evidenceAssetId"
            FROM payroll_issues s WHERE s.period_id=:period AND s.run_id IS NOT DISTINCT FROM CAST(:run AS bigint) ORDER BY s.id
            """, nativeQuery = true)
    List<Issue> findIssues(@Param("period") Long periodId, @Param("run") Long runId);

    interface SalarySegment {
        Long getId();
        Long getItemId();
        Long getRunId();
        Long getPeriodId();
        Long getEmployeeId();
        String getBaseComponentCode();
        Long getSourceReferenceId();
        Long getCompensationId();
        String getSegmentSpan();
        Integer getStandardPeriodMinutes();
        Integer getPayableSegmentMinutes();
        BigDecimal getAmount();
    }

    interface EarningClaim {
        Long getItemId();
        Long getRunId();
        Long getPeriodId();
        Long getEmployeeId();
        Long getSnapshotId();
        Long getSourceReferenceId();
        Long getBonusAwardId();
        Long getOtDetailId();
        String getRequiredRunStatus();
        String getRequiredSourceKind();
    }

    interface Issue {
        Long getId();
        Long getPeriodId();
        Long getRunId();
        Long getEmployeeId();
        String getCode();
        Boolean getBlocking();
        String getDetails();
        Long getRecordedById();
        Instant getRecordedAt();
        Long getResolvedById();
        Instant getResolvedAt();
        String getResolutionNote();
        Long getEvidenceAssetId();
    }

}
