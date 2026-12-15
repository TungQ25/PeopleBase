package com.peoplebase.api.employee.dto;

import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.enums.ReportingProfile;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record EmployeeResponse(
        Long id,
        String employeeCode,
        String firstName,
        String lastName,
        String fullName,
        LocalDate dateOfBirth,
        Gender gender,
        String phone,
        String personalEmail,
        String companyEmail,
        String address,
        LocalDate hireDate,
        LocalDate actualJoinDate,
        LocalDate terminationDate,
        Instant onboardingClosedAt,
        EmployeeStatus status,
        String employeeTypeCode,
        Long avatarAssetId,
        Long departmentId,
        String departmentCode,
        String departmentName,
        Long teamId,
        String teamName,
        Long positionId,
        String positionCode,
        String positionName,
        ManagementLevel managementLevel,
        ReportingProfile reportingProfile,
        Long managerId,
        String managerEmployeeCode,
        String managerFullName,
        ReportingManager m2,
        ReportingManager m3,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Long version,
        Long accountId,
        AccountStatus accountStatus,
        String accountUsername,
        boolean accountVisible,
        boolean canViewDepartment,
        boolean canViewTeam,
        String employeeTypeName,
        LocalDate assignmentFrom,
        LocalDate assignmentTo,
        boolean profileVisible,
        LocalDate businessDate,
        boolean personalEmailEditable,
        List<Action> actions
) {
    /** A command grant alone does not authorize reading an existing employee profile. */
    public static EmployeeResponse receipt(Employee e, boolean created) {
        return new EmployeeResponse(e.getId(), created ? e.getEmployeeCode() : null,
                null, null, null, null, null, null, null, created ? e.getCompanyEmail() : null,
                null, null, e.getActualJoinDate(), null, e.getOnboardingClosedAt(), e.getStatus(),
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, e.getVersion(), null, null, null,
                false, false, false, null, null, null, false, null, false, List.of());
    }

    public enum Action { EDIT_PROFILE, CONFIRM_JOIN, CANCEL_ONBOARDING, PROVISION_ACCOUNT, RESEND_ACTIVATION }

    public record ReportingManager(Long id, String employeeCode, String fullName) {
    }
}
