package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.dto.TemporaryInactive.Draft;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static com.peoplebase.api.employee.enums.EmployeeStatus.*;
import static com.peoplebase.api.employee.service.TemporaryInactivePeriod.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class TemporaryInactivePeriodTests {
    private static final LocalDate FIRST=LocalDate.of(2028,2,29);
    private static final LocalDate JOINED=FIRST.minusYears(1);

    @Test void oneInclusiveDayIsValidAndReturnStartsNextDay() {
        validate(new Draft(1L,FIRST,FIRST,"Nghỉ điều trị",null),FIRST);
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,null,FIRST,FIRST,FIRST)).isFalse();
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,null,FIRST,FIRST,FIRST.plusDays(1))).isTrue();
    }

    @Test void rejectsInvalidPeriodsAndBlankReason() {
        for (var draft:new Draft[]{
                new Draft(1L,FIRST,null,"Lý do",null),
                new Draft(1L,FIRST,FIRST.minusDays(1),"Lý do",null),
                new Draft(1L,FIRST.minusDays(1),FIRST,"Lý do",null),
                new Draft(1L,FIRST,FIRST," ",null)})
            assertThatThrownBy(()->validate(draft,FIRST)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void actualEndMayPrecedePlannedEndButCannotExtendIt() {
        var end=FIRST.plusDays(20);
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,null,FIRST,end,FIRST.plusDays(1))).isTrue();
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,null,FIRST,end,end.plusDays(2))).isFalse();
    }

    @Test void noReturnAfterLastWorkingDayOrResignation() {
        var day=FIRST.plusDays(3);
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,day,FIRST,day,day)).isTrue();
        assertThat(canResume(TEMPORARILY_INACTIVE,JOINED,day,FIRST,day,day.plusDays(1))).isFalse();
        assertThat(canResume(RESIGNED,JOINED,null,FIRST,day,day)).isFalse();
        assertThat(canResume(ACTIVE,JOINED,null,FIRST,day,day)).isFalse();
        assertThat(canResume(TEMPORARILY_INACTIVE,null,null,FIRST,day,day)).isFalse();
    }
}
