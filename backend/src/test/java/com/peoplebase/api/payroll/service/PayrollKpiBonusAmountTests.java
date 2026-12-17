package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollKpiBonusAmountService.issues;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Amount;
import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollKpiBonusAmountTests {
    @Test
    void distinguishesZeroFromMissingAndChecksEqualityBeforeRounding() {
        assertThat(issues(new Amount(BigDecimal.ZERO, new BigDecimal("0.00"), "VND", true, true))).isEmpty();
        assertThat(issues(new Amount(null, BigDecimal.ZERO, "VND", true, true)))
                .containsExactly("KPI_INVALID_APPROVED_AMOUNT");
        assertThat(issues(new Amount(new BigDecimal("0.01"), BigDecimal.ZERO, "VND", true, true)))
                .containsExactly("KPI_INVALID_APPROVED_AMOUNT");
        assertThat(issues(new Amount(BigDecimal.ONE.negate(), BigDecimal.ONE.negate(), "VND", true, true)))
                .containsExactly("KPI_INVALID_APPROVED_AMOUNT");
    }

    @Test
    void reportsMissingSourceAndIndependentTraceComponentCurrencyFailures() {
        assertThat(issues(null)).containsExactly("KPI_SOURCE_MISMATCH");
        assertThat(issues(new Amount(BigDecimal.ONE, BigDecimal.ONE, "USD", false, false)))
                .containsExactly("KPI_INVALID_APPROVAL_TRACE", "KPI_INVALID_COMPONENT", "KPI_INVALID_CURRENCY");
    }
}
