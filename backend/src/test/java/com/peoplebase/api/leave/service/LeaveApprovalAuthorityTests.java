package com.peoplebase.api.leave.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.ObjectMapper;

@Tag("unit")
class LeaveApprovalAuthorityTests {
    @ParameterizedTest
    @CsvSource({
        "201, 302, false, false",
        "201, 302, true, true",
        "202, 301, false, true",
        "202, 301, true, false"
    })
    void requesterAndLeaveBeneficiaryCannotDecideEvenAsAlternate(
            long requesterAccount, long beneficiary, boolean reject, boolean alternate) {
        var auth = mock(AuthorizationService.class);
        var organization = mock(EmployeeAssignmentService.class);
        var accounts = mock(UserAccountRepository.class);
        var authority = new LeaveApprovalAuthority(auth, organization, accounts,
                mock(JdbcTemplate.class), mock(ObjectMapper.class));
        var day = LocalDate.of(2028, 3, 1);
        var actor = new Access(201L, 301L, false, day, null, null, null, null, List.of(), List.of());
        var task = new LeaveApprovalAuthority.Task(1L, 1, "MANAGER", 2L, "leave.approve_manager",
                actor.accountId(), alternate);

        assertThatThrownBy(() -> authority.qualify(actor, task, requesterAccount, beneficiary,
                List.of(day), reject, alternate)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(auth, organization, accounts);
    }
}
