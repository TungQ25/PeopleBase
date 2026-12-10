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
@Table(name = "payroll_periods")
public class PayrollPeriod {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "plan_code", nullable = false, length = 50)
    private String planCode;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "payout_target_date", nullable = false)
    private LocalDate payoutTargetDate;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private PayrollPeriodStatus status;

    @Column(name = "input_snapshot_id")
    private Long inputSnapshotId;

    @Column(name = "selected_run_id")
    private Long selectedRunId;

    @Column(name = "required_sealed", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean requiredSealed;

    @Enumerated(EnumType.STRING)
    @Column(name = "required_run_status", length = 12, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private PayrollRunStatus requiredRunStatus;

    @Column(name = "closed_by_id")
    private Long closedById;

    @Column(name = "closed_at")
    private Instant closedAt;

    /** Exact SQL range text; no range normalization or policy writer is supplied by this mapping. */
    @Formula("cast(period_span as text)")
    @Setter(AccessLevel.NONE)
    private String periodSpan;
}
