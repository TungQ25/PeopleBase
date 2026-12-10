package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.enums.AccountStatus;

public record EmployeeAccountSummary(Long accountId, String username, AccountStatus status) {
}
