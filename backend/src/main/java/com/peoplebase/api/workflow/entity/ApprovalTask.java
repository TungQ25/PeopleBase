package com.peoplebase.api.workflow.entity;

import com.peoplebase.api.auth.entity.Permission;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.workflow.enums.ApprovalTaskStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.SourceType;

/** Một bước phê duyệt của một request, có thể định tuyến lại khi người duyệt vắng. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "approval_tasks")
public class ApprovalTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private WorkflowRequest request;

    @Column(name = "step_no", nullable = false)
    private Integer stepNo;

    @Column(name = "step_code", nullable = false, length = 50)
    private String stepCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "required_permission_id", nullable = false)
    private Permission requiredPermission;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_approver_id")
    private UserAccount originalApprover;

    @Column(name = "routing_business_date", nullable = false)
    private LocalDate routingBusinessDate;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "assigned_to_id", nullable = true)
    private UserAccount assignedTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApprovalTaskStatus status = ApprovalTaskStatus.WAITING;

    @Column(name = "assigned_at", nullable = true)
    private Instant assignedAt;

    @Column(name = "due_at", nullable = true)
    private Instant dueAt;

    @Column(name = "completed_at", nullable = true)
    private Instant completedAt;

    // Authority source/scope and routing reasons belong to decisions/routing events in V4.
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
