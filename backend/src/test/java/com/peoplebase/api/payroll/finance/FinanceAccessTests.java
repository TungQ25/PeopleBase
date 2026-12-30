package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceAccessTests {
    final FinanceAccess access=new FinanceAccess(null,null,null,null,null,null);
    Grant grant(String permission,DataScopeType scope,String source){return new Grant(permission,scope,source);}
    Access actor(List<String> roles,Grant...grants){return new Access(101L,101L,false,LocalDate.of(2026,12,30),ManagementLevel.TEAM_MANAGER,101L,101L,101L,roles,List.of(grants));}
    @Test void explicitRoleGrantSurvivesButManagementLevelCannotSupplyFinancePermission(){
        var role=grant(FinanceAccess.VIEW,DataScopeType.TEAM,"CUSTOM_FINANCE");
        assertThat(access.require(actor(List.of("CUSTOM_FINANCE"),role),FinanceAccess.VIEW).grants()).containsExactly(role);
        assertThatThrownBy(()->access.require(actor(List.of("CUSTOM_FINANCE"),grant(FinanceAccess.VIEW,DataScopeType.TEAM,"TEAM_MANAGER")),FinanceAccess.VIEW))
            .isInstanceOf(AccessDeniedException.class);
    }
    @Test void selfNeverOpensFinanceAndCloseRequiresOrganizationWithinItsOwnGrant(){
        assertThatThrownBy(()->access.require(actor(List.of("F"),grant(FinanceAccess.VIEW,DataScopeType.SELF,"F")),FinanceAccess.VIEW)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->access.require(actor(List.of("F"),grant(FinanceAccess.CLOSE,DataScopeType.TEAM,"F"),grant("organization.view",DataScopeType.ORGANIZATION,"F")),FinanceAccess.CLOSE)).isInstanceOf(AccessDeniedException.class);
        assertThat(access.require(actor(List.of("F"),grant(FinanceAccess.CLOSE,DataScopeType.ORGANIZATION,"F")),FinanceAccess.CLOSE).has(FinanceAccess.CLOSE)).isTrue();
    }
    @Test void organizationCloseDoesNotDiscardSeparatelyCoveringProtectedDepartmentGrant(){
        var protectedGrant=grant("payroll.view_protected",DataScopeType.DEPARTMENT,"PROTECTED_DEPARTMENT");
        var a=actor(List.of("CLOSER","PROTECTED_DEPARTMENT"),grant(FinanceAccess.CLOSE,DataScopeType.ORGANIZATION,"CLOSER"),protectedGrant);
        assertThat(access.require(a,FinanceAccess.CLOSE).grants()).contains(protectedGrant);
    }
    @Test void virtualOwnerReadIsDistinctFromOperationalSoD(){
        var owner=new Access(1L,null,true,LocalDate.of(2026,12,30),null,null,null,null,List.of(),List.of(grant(FinanceAccess.VIEW,DataScopeType.ORGANIZATION,"SYSTEM_OWNER")));
        assertThat(access.require(owner,FinanceAccess.VIEW).owner()).isTrue();
        assertThatThrownBy(()->FinanceSoD.operational(new FinanceSoD.Actor(1,null,"SYSTEM_OWNER","ACTIVE"),102)).isInstanceOf(AccessDeniedException.class);
    }
}
