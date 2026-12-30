package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.time.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class FinanceBusinessTimeTests {
    FinanceBusinessTime.Context context(String at,int revision,long version,String zone){
        var instant=Instant.parse(at);
        return new FinanceBusinessTime.Context(1,revision,version,zone,instant.atZone(ZoneId.of(zone)).toLocalDate(),instant);
    }
    @Test void midnightUsesApprovedZoneAndRejectsNativeTransactionDayBeforeBoundary(){
        var before=context("2026-12-30T16:59:59Z",1,0,"Asia/Ho_Chi_Minh");
        var after=context("2026-12-30T17:00:00Z",1,0,"Asia/Ho_Chi_Minh");
        FinanceBusinessTime.consistent(before,before.timezone(),LocalDate.of(2026,12,30));
        FinanceBusinessTime.consistent(after,after.timezone(),LocalDate.of(2026,12,31));
        assertThatThrownBy(()->FinanceBusinessTime.consistent(after,after.timezone(),before.date())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->FinanceBusinessTime.same(before,after)).isInstanceOf(ConflictException.class);
    }
    @Test void sameDayStillRejectsRevisionVersionOrTimezoneDrift(){
        var before=context("2026-12-30T08:00:00Z",1,0,"UTC");
        FinanceBusinessTime.same(before,context("2026-12-30T08:00:01Z",1,0,"UTC"));
        for(var other:new FinanceBusinessTime.Context[]{context("2026-12-30T08:00:00Z",2,0,"UTC"),
                context("2026-12-30T08:00:00Z",1,1,"UTC"),context("2026-12-30T08:00:00Z",1,0,"Asia/Ho_Chi_Minh")})
            assertThatThrownBy(()->FinanceBusinessTime.same(before,other)).isInstanceOf(ConflictException.class);
        assertThat(before.lineage()).isEqualTo("1:1:0");
    }
    @Test void sessionZoneMismatchCannotBeHiddenBySameCalendarDate(){
        var context=context("2026-12-30T08:00:00Z",1,0,"Asia/Ho_Chi_Minh");
        assertThatThrownBy(()->FinanceBusinessTime.consistent(context,"UTC",context.date())).isInstanceOf(ConflictException.class);
    }
    @Test void missingApprovedSettingsNeverFallsBackToClockZoneOrTouchesSession(){
        var identity=mock(EmployeeIdentityService.class);var jdbc=mock(JdbcTemplate.class);
        var clock=Clock.fixed(Instant.parse("2026-12-30T08:00:00Z"),ZoneId.of("Pacific/Honolulu"));
        when(identity.lockBusinessDate(clock)).thenThrow(new BusinessRuleException("No approved settings"));
        assertThatThrownBy(()->new FinanceBusinessTime(identity,jdbc,clock).begin()).isInstanceOf(BusinessRuleException.class);
        verify(identity).lockBusinessDate(clock);verifyNoInteractions(jdbc);
    }
}
