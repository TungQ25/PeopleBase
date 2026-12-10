package com.peoplebase.api.auth.entity;

import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.common.entity.VersionedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "user_accounts")
@Getter
@Setter
public class UserAccount extends VersionedEntity {
    @Column(nullable = false, unique = true, length = 100, updatable = false)
    private String username;
    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20, updatable = false)
    private AccountType accountType = AccountType.MEMBER;
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", unique = true, updatable = false)
    private Employee employee;
    @Column(name = "password_hash", length = 255)
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status = AccountStatus.PENDING_ACTIVATION;
    @Column(name = "token_version", nullable = false)
    private long tokenVersion;
    @Column(name = "activated_at")
    private LocalDateTime activatedAt;
    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;
    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    public void setStatus(AccountStatus status) {
        if (this.status != status) {
            this.status = status;
            revokeSessions();
        }
    }

    public void changePassword(String hash, LocalDateTime now) {
        passwordHash = hash;
        passwordChangedAt = now;
        revokeSessions();
    }

    public void revokeSessions() {
        tokenVersion++;
    }
}
