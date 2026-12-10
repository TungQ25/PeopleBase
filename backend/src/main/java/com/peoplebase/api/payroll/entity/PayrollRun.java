package com.peoplebase.api.payroll.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Type;
import com.peoplebase.api.payroll.mapping.PayrollMoneyType;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.peoplebase.api.payroll.enums.*;

/** V11 core persistence. SQL owns generated values, domain checks and composite source integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "payroll_runs")
public class PayrollRun {
    @Column(name = "content_revision", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long contentRevision;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private PayrollRunStatus status;

    @Column(name = "required_sealed", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean requiredSealed;

    @Column(name = "calculated_by_id", nullable = false)
    private Long calculatedById;

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;

    @Column(name = "calculation_version", nullable = false, length = 100)
    private String calculationVersion;

    @Column(name = "reviewed_by_id")
    private Long reviewedById;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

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

    @Column(name = "approval_scope", length = 20)
    private String approvalScope;

    @Column(name = "approval_evidence_asset_id")
    private Long approvalEvidenceAssetId;

    @Column(name = "duty_override_permission_id")
    private Long dutyOverridePermissionId;

    @Column(name = "duty_override_reason", length = 2000)
    private String dutyOverrideReason;

    @Type(PayrollMoneyType.class)
    @Column(name = "gross_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal grossAmount;

    @Type(PayrollMoneyType.class)
    @Column(name = "deduction_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal deductionAmount;

    @Type(PayrollMoneyType.class)
    @Column(name = "net_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal netAmount;
}
