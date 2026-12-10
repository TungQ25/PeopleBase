package com.peoplebase.api.workflow.entity;

import com.peoplebase.api.auth.entity.Permission;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.workflow.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SourceType;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

/** Append-only decision; composite SQL FKs pin its complete request, task and authority context. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Immutable
@Table(name = "approval_decisions")
public class ApprovalDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false, unique = true, updatable = false)
    private ApprovalTask task;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false, updatable = false)
    private WorkflowRequest request;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requester_id", nullable = false, updatable = false)
    private UserAccount requester;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 40, updatable = false)
    private WorkflowRequestType requestType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_employee_id", nullable = false, updatable = false)
    private Employee targetEmployee;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false, updatable = false)
    private UserAccount actor;

    /** The database trigger captures employee identity from the locked actor account. */
    @Generated(event = EventType.INSERT)
    @Column(name = "actor_employee_id", insertable = false, updatable = false)
    private Long actorEmployeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 10, updatable = false)
    private ApprovalDecisionType decision;

    @Generated(event = EventType.INSERT)
    @Enumerated(EnumType.STRING)
    @Column(name = "task_outcome", length = 20, insertable = false, updatable = false)
    private ApprovalTaskStatus taskOutcome;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    @Column(name = "business_date", nullable = false, updatable = false)
    private LocalDate businessDate;

    @Column(name = "reason", length = 2000, updatable = false)
    private String reason;

    @Column(name = "evidence_asset_id", updatable = false)
    private Long evidenceAssetId;

    @Column(name = "idempotency_key", nullable = false, length = 255, unique = true, updatable = false)
    private String idempotencyKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "permission_id", nullable = false, updatable = false)
    private Permission permission;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "protected_permission_id", updatable = false)
    private Permission protectedPermission;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_source", nullable = false, length = 20, updatable = false)
    private ApprovalAuthoritySource authoritySource;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_scope", nullable = false, length = 20, updatable = false)
    private DataScopeType authorityScope;

    // Preserve every component of the composite ROLE and MANAGEMENT_LEVEL source FKs.
    @Column(name = "role_grant_id", updatable = false)
    private Long roleGrantId;

    @Column(name = "role_id", updatable = false)
    private Long roleId;

    @Column(name = "level_assignment_id", updatable = false)
    private Long levelAssignmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "management_level", length = 30, updatable = false)
    private ManagementLevel managementLevel;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "authorization_snapshot", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> authorizationSnapshot;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    public ApprovalDecision(ApprovalTask task, WorkflowRequest request, UserAccount requester,
                            WorkflowRequestType requestType, Employee targetEmployee, UserAccount actor,
                            ApprovalDecisionType decision, Instant decidedAt, LocalDate businessDate,
                            String reason, Long evidenceAssetId, String idempotencyKey, Permission permission,
                            Permission protectedPermission, ApprovalAuthoritySource authoritySource,
                            DataScopeType authorityScope, Long roleGrantId, Long roleId,
                            Long levelAssignmentId, ManagementLevel managementLevel,
                            Map<String, Object> authorizationSnapshot) {
        this.task = task;
        this.request = request;
        this.requester = requester;
        this.requestType = requestType;
        this.targetEmployee = targetEmployee;
        this.actor = actor;
        this.decision = decision;
        this.decidedAt = decidedAt;
        this.businessDate = businessDate;
        this.reason = reason;
        this.evidenceAssetId = evidenceAssetId;
        this.idempotencyKey = idempotencyKey;
        this.permission = permission;
        this.protectedPermission = protectedPermission;
        this.authoritySource = authoritySource;
        this.authorityScope = authorityScope;
        this.roleGrantId = roleGrantId;
        this.roleId = roleId;
        this.levelAssignmentId = levelAssignmentId;
        this.managementLevel = managementLevel;
        this.authorizationSnapshot = authorizationSnapshot;
    }

    @PreUpdate
    @PreRemove
    private void rejectMutation() {
        throw new IllegalStateException("Approval decisions are append-only");
    }
}
