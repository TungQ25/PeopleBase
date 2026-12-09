package com.peoplebase.api.auth.entity;

import com.peoplebase.api.common.entity.VersionedEntity;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "account_roles")
@Getter
@Setter
public class AccountRole extends VersionedEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private UserAccount account;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false, updatable = false)
    private Role role;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hr_appointment_id", updatable = false)
    private ManagerAssignment hrAppointment;
    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;
    @Column(name = "valid_to")
    private Instant validTo;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "granted_by_id", nullable = false, updatable = false)
    private UserAccount grantedBy;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "revoked_by_id")
    private UserAccount revokedBy;
    @Column(nullable = false, length = 2000, updatable = false)
    private String reason;
}
