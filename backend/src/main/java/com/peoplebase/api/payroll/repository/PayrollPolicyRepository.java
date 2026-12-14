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
public interface PayrollPolicyRepository extends Repository<PayComponent, String> {
    Optional<PayComponent> findById(String code);

    List<PayComponent> findAllByOrderByCodeAsc();

    List<PayComponent> findByDirectionOrderByCode(PayComponentType direction);

    @Query("select p from PayrollPolicy p where p.id=:id")
    Optional<PayrollPolicy> findPolicy(@Param("id") Long id);

    @Query("select p from PayrollPolicy p where p.planCode=:plan and p.versionNo=:version")
    Optional<PayrollPolicy> findPolicyVersion(@Param("plan") String planCode, @Param("version") Integer versionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.version_no AS "versionNo",
                CAST(s.effective_period AS text) AS "effectivePeriod",
                s.decision_asset_id AS "decisionAssetId",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt"
            FROM work_credit_policies s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<WorkCreditPolicy> findWorkCreditPolicy(@Param("id") Long id);

    @Query(value = """
            SELECT s.id AS "id",
                s.version_no AS "versionNo",
                CAST(s.effective_period AS text) AS "effectivePeriod",
                CAST(s.basis_component_codes AS text) AS "basisComponentCodes",
                s.decision_asset_id AS "decisionAssetId",
                s.approved_by_id AS "approvedById",
                s.approved_at AS "approvedAt"
            FROM overtime_basis_policies s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<OvertimeBasisPolicy> findOvertimeBasisPolicy(@Param("id") Long id);

    interface WorkCreditPolicy {
        Long getId();
        Integer getVersionNo();
        String getEffectivePeriod();
        Long getDecisionAssetId();
        Long getApprovedById();
        Instant getApprovedAt();
    }

    interface OvertimeBasisPolicy {
        Long getId();
        Integer getVersionNo();
        String getEffectivePeriod();
        String getBasisComponentCodes();
        Long getDecisionAssetId();
        Long getApprovedById();
        Instant getApprovedAt();
    }

}
