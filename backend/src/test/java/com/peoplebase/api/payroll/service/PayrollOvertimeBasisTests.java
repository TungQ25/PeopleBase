package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollOvertimeBasisService.calculate;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.Rate;
import com.peoplebase.api.payroll.service.PayrollOvertimeBasisService.Day;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollOvertimeBasisTests {
    private static final LocalDate START = LocalDate.of(2032, 2, 1);

    private PeriodBasis policy(String... codes) {
        return new PeriodBasis(1, "A", 2, 1, 3, 1, List.of(codes));
    }

    @Test
    void separatesCalendarDaysFromAttendanceAndSalarySegments() {
        var cut = START.plusDays(1);
        var days = List.of(new Day(START, 240, BigDecimal.valueOf(14400)), new Day(cut, 240, BigDecimal.ZERO));
        var rates = List.of(new Rate(1, "BASE_SALARY", BigDecimal.valueOf(12000000), START, cut),
                new Rate(2, "BASE_SALARY", BigDecimal.valueOf(15000000), cut, null),
                new Rate(3, "PHONE_ALLOWANCE", BigDecimal.valueOf(290000), START, null),
                new Rate(4, "TRANSPORT_ALLOWANCE", BigDecimal.valueOf(20000), START, null));
        assertThat(PayrollOvertimeBasisService.earned("BASE_SALARY", rates, days, 5760)).isEqualByComparingTo("1125000");
        assertThat(PayrollOvertimeBasisService.earned("PHONE_ALLOWANCE", rates, days, 5760)).isEqualByComparingTo("20000");
        assertThat(PayrollOvertimeBasisService.earned("TRANSPORT_ALLOWANCE", rates, days, 5760)).isEqualByComparingTo("20000");
    }

    @Test
    void requiresFullTimeProofOnlyAboveFourHoursWithActiveMealRate() {
        var basis = policy("POSITION_ALLOWANCE", "MEAL_ALLOWANCE");
        var rates = List.of(new Rate(1, "POSITION_ALLOWANCE", BigDecimal.valueOf(48000), START, null),
                new Rate(2, "MEAL_ALLOWANCE", BigDecimal.TEN, START, START.plusDays(1)));
        var exact = new Day(START, 240, BigDecimal.valueOf(14400));
        assertThat(calculate(1, basis, 480, List.of(exact), rates).hourlyRate()).isEqualByComparingTo("6000");
        var above = new Day(START, 240, new BigDecimal("14400.1"));
        assertThat(calculate(1, basis, 480, List.of(above), rates).blockers())
                .containsExactly("OT_MEAL_FULL_TIME_UNVERIFIED");
        assertThat(calculate(1,basis,480,List.of(above),rates,java.util.Map.of(START,true)).earnedAmount())
                .isEqualByComparingTo("24010");
        assertThat(calculate(1,basis,480,List.of(above),rates,java.util.Map.of(START,false)).earnedAmount())
                .isEqualByComparingTo("24000");
        var expired = new Day(START.plusDays(1), 240, above.actualSeconds());
        assertThat(calculate(1, basis, 480, List.of(expired), rates).blockers()).isEmpty();
        assertThat(calculate(1, policy("BASE_SALARY"), 480, List.of(exact), rates).blockers())
                .containsExactly("OT_BASIS_COMPONENT_MISSING");
    }

    @Test
    void paidLeaveCannotReplaceActualHours() {
        var result = calculate(1, policy("BASE_SALARY"), 480, List.of(new Day(START, 480, BigDecimal.ZERO)),
                List.of(new Rate(1, "BASE_SALARY", BigDecimal.TEN, START, null)));
        assertThat(result.blockers()).containsExactly("OT_ACTUAL_HOURS_ZERO");
        assertThat(result.hourlyRate()).isNull();
    }
}
