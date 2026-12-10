package com.peoplebase.api.auth.dto;

import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.enums.ManagementLevel;
import java.util.List;

public record AccountDetailResponse(AccountResponse account, LinkedEmployee employee,
                                    List<Grant> effectivePermissions, boolean canViewEmployee) {
    public record LinkedEmployee(Long employeeId, String employeeCode, String fullName,
                                 EmployeeStatus employeeStatus, String workEmail,
                                 AccountDirectoryResponse.DepartmentOption department, ManagementLevel managementLevel) {}
}
