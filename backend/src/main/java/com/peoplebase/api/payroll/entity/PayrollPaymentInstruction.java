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
@Immutable
@Table(name = "payroll_payment_instructions")
public class PayrollPaymentInstruction {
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

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 15)
    private PayrollSettlementMethod method;

    @Column(name = "destination_asset_id")
    private Long destinationAssetId;

    @Column(name = "recorded_by_id", nullable = false)
    private Long recordedById;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;
}
