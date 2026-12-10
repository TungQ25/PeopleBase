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
@Table(name = "payroll_payslips")
public class Payslip {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "period_id", nullable = false)
    private Long periodId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Type(PayrollMoneyType.class)
    @Column(name = "gross_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal grossAmount;

    @Type(PayrollMoneyType.class)
    @Column(name = "deduction_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal deductionAmount;

    @Type(PayrollMoneyType.class)
    @Column(name = "net_amount", nullable = false, columnDefinition = "numeric")
    private BigDecimal netAmount;

    @Column(name = "original_due_date", nullable = false)
    private LocalDate originalDueDate;
}
