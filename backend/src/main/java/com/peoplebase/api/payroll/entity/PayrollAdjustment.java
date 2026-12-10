package com.peoplebase.api.payroll.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Type;
import com.peoplebase.api.payroll.enums.*;
import com.peoplebase.api.payroll.mapping.PayrollMoneyType;

/** V11 settlement persistence. SQL owns source integrity, immutable evidence and operational HOLD. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "payroll_adjustments")
public class PayrollAdjustment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "origin_period_id", nullable = false)
    private Long originPeriodId;

    @Column(name = "origin_run_id", nullable = false)
    private Long originRunId;

    @Column(name = "origin_item_id", nullable = false)
    private Long originItemId;

    @Column(name = "origin_snapshot_id", nullable = false)
    private Long originSnapshotId;

    @Column(name = "target_period_id", nullable = false)
    private Long targetPeriodId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_kind", nullable = false, length = 15)
    private PayrollSourceKind sourceKind;

    @Column(name = "old_source_id", nullable = false)
    private Long oldSourceId;

    @Column(name = "old_source_identity", nullable = false, columnDefinition = "text")
    private String oldSourceIdentity;

    @Column(name = "new_source_id", nullable = false)
    private Long newSourceId;

    @Column(name = "new_source_identity", nullable = false, columnDefinition = "text")
    private String newSourceIdentity;

    @Type(PayrollMoneyType.class)
    @Column(name = "signed_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal signedAmount;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @Column(name = "evidence_asset_id", nullable = false)
    private Long evidenceAssetId;

    @Column(name = "made_by_id", nullable = false)
    private Long madeById;

    @Column(name = "made_at", nullable = false)
    private Instant madeAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 18)
    private PayrollAdjustmentStatus status;

    @Column(name = "approved_by_id")
    private Long approvedById;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "approval_role_grant_id")
    private Long approvalRoleGrantId;

    @Column(name = "approval_role_id")
    private Long approvalRoleId;

    @Column(name = "approval_permission_id")
    private Long approvalPermissionId;

    @Column(name = "reverses_adjustment_id")
    private Long reversesAdjustmentId;

    @Type(PayrollMoneyType.class)
    @Column(name = "required_reversed_amount", columnDefinition = "numeric", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BigDecimal requiredReversedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "required_posted", length = 18, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private PayrollAdjustmentStatus requiredPosted;

    @Column(name = "posted_item_id")
    private Long postedItemId;

    @Column(name = "posted_run_id")
    private Long postedRunId;

    @Column(name = "posting_reference_id")
    private Long postingReferenceId;

    @Column(name = "posted_snapshot_id")
    private Long postedSnapshotId;

    @Column(name = "idempotency_key", nullable = false, length = 255)
    private String idempotencyKey;
}
