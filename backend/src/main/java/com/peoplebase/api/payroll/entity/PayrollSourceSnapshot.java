package com.peoplebase.api.payroll.entity;

import jakarta.persistence.*;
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
@Table(name = "payroll_source_snapshots")
public class PayrollSourceSnapshot {
    @Column(name = "content_revision", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long contentRevision;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Column(name = "work_credit_policy_id", nullable = false)
    private Long workCreditPolicyId;

    @Column(name = "overtime_basis_policy_id", nullable = false)
    private Long overtimeBasisPolicyId;

    @Column(name = "prepared_by_id", nullable = false)
    private Long preparedById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "prepared_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant preparedAt;

    @Column(name = "sealed_by_id")
    private Long sealedById;

    @Column(name = "sealed_at")
    private Instant sealedAt;

    @Column(name = "sealed", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean sealed;
}
