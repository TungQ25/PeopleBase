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
@Table(name = "compensation_assignments")
public class CompensationAssignment {
    @Column(name = "requires_rate", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean requiresRate;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "component_code", nullable = false, length = 30)
    private String componentCode;

    @Column(name = "contract_id")
    private Long contractId;

    @Type(PayrollMoneyType.class)
    @Column(name = "rate", nullable = false, columnDefinition = "numeric")
    private BigDecimal rate;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "decision_asset_id", nullable = false)
    private Long decisionAssetId;

    @Column(name = "decided_by_id", nullable = false)
    private Long decidedById;

    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt;

    /** Exact SQL range text; no range normalization or policy writer is supplied by this mapping. */
    @Formula("cast(effective_period as text)")
    @Setter(AccessLevel.NONE)
    private String effectivePeriod;
}
