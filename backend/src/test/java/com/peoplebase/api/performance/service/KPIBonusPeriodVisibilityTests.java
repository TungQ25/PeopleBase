package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("unit")
class KPIBonusPeriodVisibilityTests {
    final KPIBonusSupport b=mock(KPIBonusSupport.class);
    final KPIBonusPeriodVisibility visibility=new KPIBonusPeriodVisibility(b);
    final Access actor=mock(Access.class);
    final KPIBonusPayoutGateway.Period period=new KPIBonusPayoutGateway.Period(1,"P",LocalDate.of(2031,1,1),LocalDate.of(2031,1,31),LocalDate.of(2031,2,5),"OPEN");
    @Test void existingGrantMustCoverTheWholeMonthAndPayoutDate(){
        assertThat(visibility.visible(actor,10,period)).isTrue();
        var dates=new TreeSet<>(period.start().datesUntil(period.end().plusDays(1)).toList());dates.add(period.payoutTarget());
        verify(b).authority(actor,"kpi.bonus_view",10,List.copyOf(dates),false);
    }
    @Test void protectedOrRevokedScopeDenialDoesNotExposeAnEligiblePeriod(){
        doThrow(new org.springframework.security.access.AccessDeniedException("No matching protected/date grant")).when(b).authority(eq(actor),eq("kpi.bonus_view"),eq(10L),anyList(),eq(false));
        assertThat(visibility.visible(actor,10,period)).isFalse();
    }
    @Test void selfAndMalformedCalendarNeverReachEligibility(){
        when(actor.employeeId()).thenReturn(10L);assertThat(visibility.visible(actor,10,period)).isFalse();
        var invalid=new KPIBonusPayoutGateway.Period(2,"BAD",period.start(),period.end().plusYears(1000),period.payoutTarget(),"OPEN");
        assertThat(visibility.visible(actor,11,invalid)).isFalse();verifyNoInteractions(b);
    }
}
