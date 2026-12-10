package com.peoplebase.api.employee.entity;

import com.peoplebase.api.common.entity.VersionedEntity;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.enums.Gender;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "employees")
public class Employee extends VersionedEntity {

    @Column(name = "employee_code", nullable = false, length = 30, updatable = false, unique = true)
    private String employeeCode;

    @Email
    @Column(name = "company_email", nullable = false, length = 150, updatable = false, unique = true)
    private String companyEmail;

    @Column(name = "first_name", nullable = false, length = 75)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 75)
    private String lastName;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Gender gender;

    @Email
    @Column(name = "personal_email", nullable = false, length = 150)
    private String personalEmail;

    @Column(nullable = false, length = 20)
    private String phone;

    @Column(nullable = false, length = 500)
    private String address;

    @Column(name = "cccd_ciphertext", nullable = false, length = 148)
    private byte[] cccdCiphertext;

    @Column(name = "cccd_fingerprint", nullable = false, length = 64, unique = true)
    private String cccdFingerprint;

    @Column(name = "avatar_asset_id")
    private Long avatarAssetId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_type_id", nullable = false)
    private EmployeeType employeeType;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Column(name = "actual_join_date")
    private LocalDate actualJoinDate;

    @Column(name = "termination_date")
    private LocalDate terminationDate;

    @Column(name = "onboarding_closed_at")
    private Instant onboardingClosedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EmployeeStatus status = EmployeeStatus.PENDING_ONBOARDING;

    public String getFullName() {
        return firstName + " " + lastName;
    }

    public boolean canHaveAccount() {
        return status != EmployeeStatus.RESIGNED && onboardingClosedAt == null;
    }
}
