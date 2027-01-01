package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.entity.EmployeeHistory;
import com.peoplebase.api.employee.entity.EmployeeStatusPeriod;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import com.peoplebase.api.organization.service.LeadershipGuard;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import static com.peoplebase.api.auth.enums.DataScopeType.ORGANIZATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Employment decisions remain distinct from the lifecycle checklist and account activation. */
@Tag("unit")
class LifecycleEmploymentBoundaryTests {
    private static final long EMPLOYEE = 200L;
    private static final LocalDate DAY = LocalDate.of(2026, 12, 30);
    private static final Instant NOW = Instant.parse("2026-12-30T03:00:00Z");
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final EmployeeAssignmentService assignments = mock(EmployeeAssignmentService.class);
    private final EmployeeIdentityService calendar = mock(EmployeeIdentityService.class);
    private final EmployeeAccountProvisioning employeeAccounts = mock(EmployeeAccountProvisioning.class);
    private final AccountProvisioningService provisioning = mock(AccountProvisioningService.class);
    private final AccountService accounts = mock(AccountService.class);
    private final EntityManager em = mock(EntityManager.class);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final EmployeeService service = new EmployeeService(employees, assignments, calendar,
            employeeAccounts, provisioning, mock(PlatformTransactionManager.class), em,
            authorization, accounts, mock(EmployeeIdentityProtection.class), mock(EmployeeDirectory.class),
            mock(LeadershipGuard.class));
    private final Authentication actor = new UsernamePasswordAuthenticationToken("hr@example.test", "unused");

    private Employee pending(boolean protectedTarget, String... permissions) {
        var employee = new Employee();
        employee.setId(EMPLOYEE);
        employee.setHireDate(DAY);
        employee.setDateOfBirth(LocalDate.of(1995, 1, 1));
        ReflectionTestUtils.setField(employee, "version", 3L);
        var access = new Access(10L, 100L, false, DAY, ManagementLevel.EMPLOYEE,
                null, null, null, List.of(), java.util.Arrays.stream(permissions)
                .map(p -> new Grant(p, ORGANIZATION, "CUSTOM_HR")).toList());
        when(employees.findByIdForUpdate(EMPLOYEE)).thenReturn(Optional.of(employee));
        when(calendar.lockBusinessDate(any(Clock.class))).thenReturn(
                new EmployeeIdentityService.BusinessDateContext(5L, "Asia/Bangkok", DAY, NOW));
        when(authorization.access(actor.getName())).thenReturn(access);
        when(authorization.employeeAccess(access, EMPLOYEE, DAY)).thenReturn(
                new EmployeeAccess(access, EMPLOYEE, new Location(7L, 8L), protectedTarget));
        var assignment = new EmployeeAssignment();
        assignment.setManagementLevel(ManagementLevel.EMPLOYEE);
        when(assignments.effectiveAssignment(EMPLOYEE, DAY)).thenReturn(assignment);
        return employee;
    }

    @Test
    void actualJoinCreatesEmploymentWithoutActivatingOrProvisioningAnAccount() {
        var employee = pending(false, "employee.confirm_join");
        var result = service.confirmJoin(EMPLOYEE, DAY, null, null, 3L, actor);
        assertThat(employee.getActualJoinDate()).isEqualTo(DAY);
        assertThat(employee.getStatus()).isEqualTo(EmployeeStatus.ACTIVE);
        assertThat(employee.getTerminationDate()).isNull();
        assertThat(result.profileVisible()).isFalse();
        assertThat(result.accountVisible()).isFalse();
        verify(em).persist(isA(EmployeeStatusPeriod.class));
        verify(em).persist(isA(EmployeeHistory.class));
        verifyNoInteractions(accounts, employeeAccounts, provisioning);
    }

    @ParameterizedTest
    @EnumSource(value = EmployeeStatus.class, names = {"ACTIVE", "TEMPORARILY_INACTIVE", "RESIGNED"})
    void joinCannotReopenAnExistingOrEndedEmployment(EmployeeStatus status) {
        var employee = pending(false, "employee.confirm_join");
        employee.setStatus(status);
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY, null, null, 3L, actor))
                .isInstanceOf(ConflictException.class);
        assertThat(employee.getStatus()).isEqualTo(status);
        assertThat(employee.getActualJoinDate()).isNull();
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void aClosedPendingRecordCannotBeConfirmedEvenWithTheCurrentVersion() {
        var employee = pending(false, "employee.confirm_join");
        employee.setOnboardingClosedAt(NOW.minusSeconds(1));
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY, null, null, 3L, actor))
                .isInstanceOf(ConflictException.class);
        assertThat(employee.getStatus()).isEqualTo(EmployeeStatus.PENDING_ONBOARDING);
        assertThat(employee.getActualJoinDate()).isNull();
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void plannedDateCannotBeUsedToConfirmFutureAttendanceEligibility() {
        var employee = pending(false, "employee.confirm_join");
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY.plusDays(1), null, null, 3L, actor))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(employee.getActualJoinDate()).isNull();
        assertThat(employee.getStatus()).isEqualTo(EmployeeStatus.PENDING_ONBOARDING);
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void staleEmployeeVersionCannotCreateAnEmploymentPeriod() {
        var employee = pending(false, "employee.confirm_join");
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY, null, null, 2L, actor))
                .isInstanceOf(ConflictException.class);
        assertThat(employee.getActualJoinDate()).isNull();
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void protectedTargetNeedsTheIndependentProtectedGrant() {
        var employee = pending(true, "employee.confirm_join");
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY, null, null, 3L, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(employee.getActualJoinDate()).isNull();
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void businessDayChangeDuringTheLockCannotConfirmActualJoin() {
        var employee = pending(false, "employee.confirm_join");
        when(calendar.lockBusinessDate(any(Clock.class))).thenReturn(
                new EmployeeIdentityService.BusinessDateContext(6L, "Asia/Bangkok", DAY.plusDays(1), NOW));
        var access = authorization.access(actor.getName());
        when(authorization.employeeAccess(access, EMPLOYEE, DAY.plusDays(1))).thenReturn(
                new EmployeeAccess(access, EMPLOYEE, new Location(7L, 8L), false));
        assertThatThrownBy(() -> service.confirmJoin(EMPLOYEE, DAY, null, null, 3L, actor))
                .isInstanceOf(ConflictException.class);
        assertThat(employee.getActualJoinDate()).isNull();
        verifyNoInteractions(em, accounts, employeeAccounts, provisioning);
    }

    @Test
    void closingOnboardingDisablesTheExistingAccountAndPreservesPendingEmployment() {
        var employee = pending(false, "employee.cancel_onboarding");
        var evidence = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(evidence);
        when(evidence.setParameter(anyString(), any())).thenReturn(evidence);
        when(evidence.getResultList()).thenReturn(List.of(50L));
        service.cancelOnboarding(EMPLOYEE, "Verified no-show", 50L, 3L, actor);
        assertThat(employee.getOnboardingClosedAt()).isEqualTo(NOW);
        assertThat(employee.getStatus()).isEqualTo(EmployeeStatus.PENDING_ONBOARDING);
        assertThat(employee.getActualJoinDate()).isNull();
        assertThat(employee.getTerminationDate()).isNull();
        verify(employeeAccounts).disableForEmployee(EMPLOYEE, 10L, "Verified no-show");
        verify(em, never()).persist(isA(EmployeeStatusPeriod.class));
        verify(em).persist(isA(EmployeeHistory.class));
        verifyNoInteractions(accounts, provisioning);
    }
}
