package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("unit")
class PayrollPolicyDecisionTests {
    private final LocalDate today = LocalDate.of(2028, 2, 29);
    private final Instant now = Instant.parse("2028-02-28T17:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final BusinessDateContext business = new BusinessDateContext(1L, "Asia/Ho_Chi_Minh", today, now);
    private final EmployeeIdentityService calendar = mock(EmployeeIdentityService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PayrollPolicyDecision decision = new PayrollPolicyDecision(jdbc, calendar, clock);

    @ParameterizedTest
    @CsvSource({"14399.999999,false", "14400,false", "14400.000001,true"})
    void mealRequiresStrictlyMoreThanFourHours(BigDecimal seconds, boolean eligible) {
        assertThat(PayrollCompensationCalculator.meetsMealThreshold(seconds)).isEqualTo(eligible);
    }

    @Test
    void businessDateAllowsTodayButNotBackdatingOrEmptyIntervals() {
        when(calendar.lockBusinessDate(clock)).thenReturn(business);
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(7L), eq(2L), eq(Timestamp.from(now))))
                .thenReturn(List.of(7L));
        assertThat(decision.validate(2, 7, today, today.plusDays(1), 3, () -> 3)).isEqualTo(business);
        assertThatThrownBy(() -> decision.validate(2, 7, today.minusDays(1), null, 3, () -> 3))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> decision.validate(2, 7, today, today, 3, () -> 3))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void staleVersionOrMissingDecisionDocumentPreventsPublication() {
        when(calendar.lockBusinessDate(clock)).thenReturn(business);
        assertThatThrownBy(() -> decision.validate(2, 7, today, null, 3, () -> 4))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(jdbc);
        assertThatThrownBy(() -> decision.validate(2, 7, today, null, 3, () -> 3))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("Chứng từ");
    }
}
