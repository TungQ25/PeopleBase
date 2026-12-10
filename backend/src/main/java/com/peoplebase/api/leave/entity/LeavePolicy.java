package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_policies")
public class LeavePolicy {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "monthly_accrual_days", nullable = false, columnDefinition = "numeric")
    private BigDecimal monthlyAccrualDays;

    @Column(name = "annual_entitlement_days", precision = 4, scale = 1, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BigDecimal annualEntitlementDays;

    @Column(name = "max_carry_forward_days", nullable = false, columnDefinition = "numeric")
    private BigDecimal maxCarryForwardDays;

    @Column(name = "approved_by_id", nullable = false)
    private Long approvedById;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;
}
