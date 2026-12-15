package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.Team;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import com.peoplebase.api.organization.repository.ManagerAssignmentRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;

import static com.peoplebase.api.auth.enums.DataScopeType.ORGANIZATION;
import static com.peoplebase.api.auth.enums.DataScopeType.TEAM;
import static com.peoplebase.api.organization.enums.ManagementLevel.TEAM_MANAGER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
class AuthorizationServiceTests {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 14);
    private static final long TARGET = 200L;
    private static final String VIEW = "employee.view";
    private static final String PROTECTED_VIEW = "employee.view_protected";

    private final EmployeeAssignmentRepository assignments = mock(EmployeeAssignmentRepository.class);
    private final ManagerAssignmentRepository appointments = mock(ManagerAssignmentRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final AuthorizationService authorization = new AuthorizationService(
            mock(UserAccountRepository.class), assignments, appointments, mock(EmployeeIdentityService.class), em);

    private Access teamManager(Grant... grants) {
        return new Access(1L, 100L, false, DATE, TEAM_MANAGER, 17L, null, 3L,
                List.of("SUPPLEMENTAL"), List.of(grants));
    }

    @ParameterizedTest(name = "[{index}] team {0}, protected {1}, extra grant {2} -> allowed {3}")
    @CsvSource({
            "17, false, false, true",
            "18, false, false, false",
            "  , false, false, false",
            "17, true,  false, false",
            "17, true,  true,  true",
            "18, true,  true,  false"
    })
    void canEmployeeRequiresMatchingTeamAndAdditionalPermissionForProtectedTargets(
            Long targetTeam, boolean protectedTarget, boolean hasProtectedGrant, boolean expected) {
        // Even a protected-view grant cannot expand the team scope of employee.view.
        var actor = teamManager(new Grant(VIEW, TEAM, "TEAM_MANAGER"),
                new Grant(hasProtectedGrant ? PROTECTED_VIEW : "organization.view", ORGANIZATION, "SUPPLEMENTAL"));
        var assignment = new EmployeeAssignment();
        if (targetTeam != null) {
            var team = new Team();
            team.setId(targetTeam);
            assignment.setTeam(team);
        }
        when(assignments.findEffective(TARGET, DATE)).thenReturn(Optional.of(assignment));
        when(appointments.findEffectiveHrHeads(DATE)).thenReturn(protectedTarget ? List.of(TARGET) : List.of());

        boolean allowed = authorization.canEmployee(actor, VIEW, PROTECTED_VIEW, TARGET, DATE);

        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void requireEmployeeWithoutViewPermissionDeniesBeforeLookingUpTheTarget() {
        var actor = teamManager(new Grant("organization.view", ORGANIZATION, "SUPPLEMENTAL"));
        var employee = new Employee();
        employee.setId(TARGET);

        assertThatThrownBy(() -> authorization.requireEmployee(actor, VIEW, PROTECTED_VIEW, employee))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(assignments, appointments, em);
    }
}
