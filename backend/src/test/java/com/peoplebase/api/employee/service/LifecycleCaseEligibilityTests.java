package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class LifecycleCaseEligibilityTests {
    @ParameterizedTest
    @CsvSource({
            "PENDING_ONBOARDING, false, false, true",
            "PENDING_ONBOARDING, false, true, false",
            "ACTIVE, true, false, true",
            "ACTIVE, false, false, false",
            "ACTIVE, true, true, false",
            "TEMPORARILY_INACTIVE, true, false, false",
            "RESIGNED, true, false, false"
    })
    void onboardingUsesActualEmploymentAndNeverReopensAClosedRecord(
            EmployeeStatus status, boolean actualJoin, boolean closed, boolean expected) {
        assertThat(LifecycleCaseEligibility.onboarding(status,
                actualJoin ? LocalDate.of(2026, 12, 30) : null,
                closed ? Instant.parse("2026-12-30T03:00:00Z") : null)).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(WorkflowRequestStatus.class)
    void offboardingRequiresTheApprovedOrCompletedRequestForTheSameEmployee(WorkflowRequestStatus status) {
        assertThat(LifecycleCaseEligibility.offboarding(200, 200, status))
                .isEqualTo(status == WorkflowRequestStatus.APPROVED || status == WorkflowRequestStatus.COMPLETED);
        assertThat(LifecycleCaseEligibility.offboarding(200, 201, status)).isFalse();
        assertThat(LifecycleCaseEligibility.offboarding(0, 0, status)).isFalse();
    }
}
