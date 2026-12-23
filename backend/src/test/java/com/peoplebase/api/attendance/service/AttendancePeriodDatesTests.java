package com.peoplebase.api.attendance.service;

import static org.assertj.core.api.Assertions.*;

import com.peoplebase.api.attendance.entity.AttendanceCycle;
import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.LocalDate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class AttendancePeriodDatesTests {
    private final AttendanceCycle cycle = new AttendanceCycle();
    private final LocalDate start = LocalDate.of(2032, 1, 26);

    AttendancePeriodDatesTests() {
        cycle.setEffectiveFrom(start);
        cycle.setStartDay((short) 26);
        cycle.setEndMonthOffset((short) 1);
    }

    @Test
    void explicitDayIsNeverClampedToLeapMonthEnd() {
        assertThat(AttendancePeriodService.endDate(cycle, start)).isEqualTo("2032-02-29");
        cycle.setEndDay((short) 30);
        assertThatThrownBy(() -> AttendancePeriodService.endDate(cycle, start))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void yearEndPeriodRequiresTheConfiguredStartWithinCycleValidity() {
        cycle.setEndDay((short) 25);
        LocalDate december = LocalDate.of(2032, 12, 26);
        cycle.setEffectiveFrom(december);
        assertThat(AttendancePeriodService.endDate(cycle, december)).isEqualTo("2033-01-25");
        assertThatThrownBy(() -> AttendancePeriodService.endDate(cycle, december.minusMonths(1)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> AttendancePeriodService.endDate(cycle, december.plusDays(1)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void exclusiveCycleBoundaryMustCoverTheLastDay() {
        cycle.setEndDay((short) 25);
        cycle.setEffectiveTo(LocalDate.of(2032, 2, 26));
        assertThat(AttendancePeriodService.endDate(cycle, start)).isEqualTo("2032-02-25");
        cycle.setEffectiveTo(LocalDate.of(2032, 2, 25));
        assertThatThrownBy(() -> AttendancePeriodService.endDate(cycle, start))
                .isInstanceOf(BusinessRuleException.class);
    }
}
