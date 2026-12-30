package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.FinanceSoD;
import com.peoplebase.api.payroll.finance.FinanceSoD.Actor;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceSoDTests {
    @Test void realActiveMemberMayOperateOnlyForAnotherEmployee(){
        var actor=new Actor(101,102L,"MEMBER","ACTIVE");
        FinanceSoD.operational(actor,103);
        assertThatThrownBy(()->FinanceSoD.operational(actor,102)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void ownerMissingEmploymentInactiveOrInvalidIdentityCannotBecomeOperationalActor(){
        for(var actor:List.of(new Actor(1,null,"SYSTEM_OWNER","ACTIVE"),new Actor(1,102L,"SYSTEM_OWNER","ACTIVE"),
                new Actor(101,null,"MEMBER","ACTIVE"),new Actor(101,102L,"MEMBER","LOCKED"),
                new Actor(101,102L,"MEMBER","DISABLED"),new Actor(0,102L,"MEMBER","ACTIVE")))
            assertThatThrownBy(()->FinanceSoD.operational(actor,103)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->FinanceSoD.operational(null,103)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void independentApprovalReconciliationAndReversalNeverReuseOriginalRecorderOrMaker(){
        FinanceSoD.distinctAccount(103,101);
        for(long original:List.of(103L,0L,-1L))
            assertThatThrownBy(()->FinanceSoD.distinctAccount(103,original)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->FinanceSoD.distinctAccount(0,101)).isInstanceOf(AccessDeniedException.class);
    }
}
