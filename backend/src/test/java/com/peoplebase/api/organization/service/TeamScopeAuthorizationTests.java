package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.organization.dto.OrganizationCommands.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Pre-resolved Access boundaries only; no additional Role/Level grants are inserted for testing. */
@Tag("unit")
class TeamScopeAuthorizationTests {
    AuthorizationService authorization=mock(AuthorizationService.class);
    EntityManager em=mock(EntityManager.class);
    OrganizationMutationSupport mutations=mock(OrganizationMutationSupport.class);
    AuthorizationService.Access access(List<AuthorizationService.Grant> grants) {
        return new AuthorizationService.Access(1L,2L,false,LocalDate.of(2026,12,12),ManagementLevel.TEAM_MANAGER,
            11L,null,10L,List.of(),grants);
    }
    @Test void teamUpdateCannotBorrowOrganizationReadScope() {
        when(authorization.access("scoped")).thenReturn(access(List.of(
            new AuthorizationService.Grant("team.update",DataScopeType.TEAM,"Team writer"),
            new AuthorizationService.Grant("organization.view",DataScopeType.ORGANIZATION,"Catalog reader"))));
        var service=new TeamService(em,authorization,mutations);
        assertThatThrownBy(()->service.update(10L,12L,new TeamUpdate(null,null,"Denied",null),"scoped","\""+"a".repeat(64)+"\""))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(em,mutations);
    }
    @Test void createCannotBorrowAnotherCapabilityDepartmentScope() {
        var access=new AuthorizationService.Access(1L,2L,false,LocalDate.of(2026,12,12),ManagementLevel.DEPARTMENT_MANAGER,
            null,10L,null,List.of(),List.of(new AuthorizationService.Grant("team.create",DataScopeType.DEPARTMENT,"Unit writer"),
            new AuthorizationService.Grant("department.create",DataScopeType.ORGANIZATION,"Different capability")));
        when(authorization.access("scoped")).thenReturn(access);
        assertThatThrownBy(()->new TeamService(em,authorization,mutations).create(99L,new TeamCreate("DENIED","Denied",null),"scoped","\""+"a".repeat(64)+"\""))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(em,mutations);
    }
    @Test void lifecyclePreflightCannotBorrowOrganizationPositionAuthority() {
        when(authorization.access("scoped")).thenReturn(access(List.of(
            new AuthorizationService.Grant("team.update",DataScopeType.TEAM,"Team writer"),
            new AuthorizationService.Grant("position.update",DataScopeType.ORGANIZATION,"Position writer"))));
        assertThatThrownBy(()->new OrganizationLifecycleService(em,authorization,mutations).check(Kind.TEAM,12L,10L,"scoped"))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(em,mutations);
    }
}
