package com.peoplebase.api.workflow.entity;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.common.snapshot.Snapshots.RoutingSnapshot;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.type.SqlTypes;

/** Workflow envelope; its owning module supplies the typed payload in the same transaction. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "workflow_requests")
public class WorkflowRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "request_code", nullable = false, length = 50, unique = true)
    private String requestCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 40)
    private WorkflowRequestType requestType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_employee_id", nullable = false)
    private Employee targetEmployee;

    /** Requesting account; it can act on behalf of a different target employee. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requester_id", nullable = false)
    private UserAccount requester;

    @Column(name = "submitted_at", nullable = true)
    private Instant submittedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private WorkflowRequestStatus status = WorkflowRequestStatus.DRAFT;

    @Column(name = "current_step_no", nullable = true)
    private Integer currentStepNo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "routing_snapshot", nullable = true, columnDefinition = "jsonb")
    private RoutingSnapshot routingSnapshot;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "cancelled_at", nullable = true)
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", nullable = true, length = 2000)
    private String cancellationReason;

    @Column(name = "effective_date")
    private LocalDate effectiveDate;

    @Column(name = "application_key", length = 150)
    private String applicationKey;

    @Column(name = "reason", length = 2000)
    private String reason;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    @Setter(AccessLevel.NONE)
    private Instant updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by_id")
    private UserAccount updatedBy;

    @Version
    @Column(name = "version", nullable = false)
    @Setter(AccessLevel.NONE)
    private Long version;
}
