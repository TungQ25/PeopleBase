package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import java.time.Instant;
import java.time.LocalDate;

/** Owner-approved manual case eligibility; does not confer access or change employment. */
final class LifecycleCaseEligibility {
    private LifecycleCaseEligibility() {}

    static boolean onboarding(EmployeeStatus status, LocalDate actualJoin, Instant closedAt) {
        return closedAt == null && (status == EmployeeStatus.PENDING_ONBOARDING
                || status == EmployeeStatus.ACTIVE && actualJoin != null);
    }

    static boolean offboarding(long employee, long resignationEmployee, WorkflowRequestStatus status) {
        return employee > 0 && employee == resignationEmployee
                && (status == WorkflowRequestStatus.APPROVED || status == WorkflowRequestStatus.COMPLETED);
    }
}
