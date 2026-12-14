package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import com.peoplebase.api.leave.enums.LeaveBalanceTransactionType;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_balance_transactions")
public class LeaveBalanceTransaction {
    @EmbeddedId
    private LeaveBalanceTransactionId id;

    @Column(name="correction_key", insertable=false, updatable=false)
    @Setter(AccessLevel.NONE)
    private java.util.UUID correctionKey;

    @Column(name = "previous_entry_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long previousEntryNo;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_kind", nullable = false, length = 30)
    private LeaveBalanceTransactionType transactionKind;

    @Column(name = "days", nullable = false, columnDefinition = "numeric")
    private BigDecimal days;

    @Column(name = "available_before", nullable = false, columnDefinition = "numeric")
    private BigDecimal availableBefore;

    @Column(name = "available_after", columnDefinition = "numeric", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BigDecimal availableAfter;

    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;

    @Column(name = "policy_assignment_id")
    private Long policyAssignmentId;

    @Column(name = "policy_id")
    private Long policyId;

    @Column(name = "accrual_month")
    private LocalDate accrualMonth;

    @Column(name = "scheduled_days", columnDefinition = "numeric")
    private BigDecimal scheduledDays;

    @Column(name = "qualifying_days", columnDefinition = "numeric")
    private BigDecimal qualifyingDays;

    @Column(name = "related_leave_request_id")
    private Long relatedLeaveRequestId;

    @Column(name = "carry_source_id")
    private Long carrySourceId;

    @Column(name = "reverses_entry_no")
    private Long reversesEntryNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "reverses_kind", length = 30)
    private LeaveBalanceTransactionType reversesKind;

    @Column(name = "reverses_days", columnDefinition = "numeric", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BigDecimal reversesDays;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "posted_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant postedAt;

    @Column(name = "idempotency_key", nullable = false, length = 255)
    private String idempotencyKey;
}
