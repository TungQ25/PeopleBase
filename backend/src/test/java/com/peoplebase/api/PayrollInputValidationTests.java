package com.peoplebase.api;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.service.PayrollInputValidation;
import com.peoplebase.api.payroll.service.PayrollInputValidation.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static java.math.BigDecimal.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class PayrollInputValidationTests {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void eachDeductionDistinguishesExplicitZeroFromMissingAmount(int index) {
        var amounts = new BigDecimal[]{ONE, ONE, ONE, ONE};
        amounts[index] = new BigDecimal("0.00");
        assertThat(new Deductions(amounts[0], amounts[1], amounts[2], amounts[3]).hasZero()).isTrue();

        amounts[index] = null;
        assertThatThrownBy(() -> new Deductions(amounts[0], amounts[1], amounts[2], amounts[3]))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void amountsRequireAllFourValuesAndRetainExplicitZeroForConfirmation() {
        var values = new Deductions(ONE, TEN, new BigDecimal("20.00"), ZERO);
        assertThat(values.hasZero()).isTrue();
        assertThat(values.bhtn()).isEqualTo(new BigDecimal("20"));
        assertThat(new Deductions(ONE, TEN, ONE, TEN).hasZero()).isFalse();
        assertThatThrownBy(() -> new Deductions(ONE, ONE.negate(), ONE, ONE)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new Deductions(ONE, ONE, new BigDecimal("1.01"), ONE))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new Deductions(ONE, ONE, ONE, new BigDecimal("1E+200000")))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void manualInputsRequireSourceAndBoundedKeyAndEvidenceWhereApplicable() {
        for (var code : ManualComponent.values()) {
            var input = new Manual(code, ONE, " Decision ", 1L, " key ");
            assertThat(input.sourceNote()).isEqualTo("Decision");
            assertThat(input.idempotencyKey()).isEqualTo("key");
            assertThatThrownBy(() -> new Manual(code, ONE, " ", 1L, "key")).isInstanceOf(BusinessRuleException.class);
            assertThatThrownBy(() -> new Manual(code, ONE, "Note", 1L, "x".repeat(256)))
                    .isInstanceOf(BusinessRuleException.class);
        }
        assertThatThrownBy(() -> PayrollInputValidation.source("a".repeat(2001)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new Manual(ManualComponent.ADVANCE_RECOVERY, ONE, "Note", null, "key"))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new Manual(ManualComponent.OTHER_EARNINGS, ONE, "Note", null, "key"))
                .isInstanceOf(BusinessRuleException.class);
    }
}
