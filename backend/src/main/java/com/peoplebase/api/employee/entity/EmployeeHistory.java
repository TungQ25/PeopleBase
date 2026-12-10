package com.peoplebase.api.employee.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

@Entity
@Immutable
@Table(name = "employee_history")
public class EmployeeHistory {

    public enum Action { CREATED, PROFILE_UPDATED, JOIN_CONFIRMED, ONBOARDING_CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Action action;

    @Column(name = "actor_username", nullable = false, length = 100)
    private String actorUsername;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "changed_fields", length = 500)
    private String changedFields;

    @Column(length = 2000)
    private String reason;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    protected EmployeeHistory() {
    }

    public EmployeeHistory(Employee employee, Action action, String actorUsername, Instant occurredAt,
                           String changedFields, String reason, Long evidenceAssetId) {
        this.employee = employee;
        this.action = action;
        this.actorUsername = actorUsername;
        this.occurredAt = occurredAt;
        this.changedFields = changedFields;
        this.reason = reason;
        this.evidenceAssetId = evidenceAssetId;
    }
}
