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
@Table(name = "payroll_items")
public class PayrollItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "payslip_id", nullable = false)
    private Long payslipId;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "component_code", nullable = false, length = 30)
    private String componentCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 10)
    private PayComponentType direction;

    @Type(PayrollMoneyType.class)
    @Column(name = "amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal amount;

    @Column(name = "source_reference_id", nullable = false)
    private Long sourceReferenceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_kind", nullable = false, length = 15)
    private PayrollSourceKind sourceKind;

    @Column(name = "basis_quantity", columnDefinition = "numeric")
    private BigDecimal basisQuantity;

    @Column(name = "basis_rate", columnDefinition = "numeric")
    private BigDecimal basisRate;

    @Column(name = "ot_multiplier", columnDefinition = "numeric")
    private BigDecimal otMultiplier;

    @Column(name = "calculation_note", length = 2000)
    private String calculationNote;

    @Column(name = "expected_source_component", length = 30, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private String expectedSourceComponent;

    @Column(name = "expected_bonus_basis", columnDefinition = "numeric", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BigDecimal expectedBonusBasis;
}
