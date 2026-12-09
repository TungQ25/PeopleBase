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
@Immutable
@Table(name = "payroll_policies")
public class PayrollPolicy {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "plan_code", nullable = false, length = 50)
    private String planCode;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "rounding_rule", nullable = false, length = 10)
    private PayrollRoundingRule roundingRule;

    @Column(name = "work_credit_policy_id", nullable = false)
    private Long workCreditPolicyId;

    @Column(name = "overtime_basis_policy_id", nullable = false)
    private Long overtimeBasisPolicyId;

    @Column(name = "decision_asset_id", nullable = false)
    private Long decisionAssetId;

    @Column(name = "approved_by_id", nullable = false)
    private Long approvedById;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    /** Exact SQL range text; no range normalization or policy writer is supplied by this mapping. */
    @Formula("cast(effective_period as text)")
    @Setter(AccessLevel.NONE)
    private String effectivePeriod;
}
