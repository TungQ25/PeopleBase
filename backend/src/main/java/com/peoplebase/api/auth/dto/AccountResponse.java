package com.peoplebase.api.auth.dto;

import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.service.AccountService.LifecycleAction;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.organization.enums.ManagementLevel;

import java.time.LocalDateTime;
import java.util.List;

public record AccountResponse(Long accountId, String username, AccountType accountType, AccountStatus status,
        Long employeeId, String employeeCode, String fullName, LocalDateTime lastLoginAt,
        ManagementLevel managementLevel, List<String> roles, List<Grant> grants,
        List<LifecycleAction> lifecycleActions, boolean canResendActivation, NavigationContext navigationContext, Long version,
        boolean canResetPassword) {
    /** General navigation eligibility only; each future module must still enforce its own business eligibility. */
    public record NavigationContext(boolean linkedEmployee, boolean personalWorkflowsSupported) {}
}
