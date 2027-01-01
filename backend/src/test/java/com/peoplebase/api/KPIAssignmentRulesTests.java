package com.peoplebase.api;
import com.peoplebase.api.performance.service.KPIAssignmentRules;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class KPIAssignmentRulesTests {
    @Test void exactTotalAllowsUnderweightAnd100WithoutNormalization(){
        assertThat(KPIAssignmentRules.aggregate(new BigDecimal("40.000000000000000001"),new BigDecimal("59.999999999999999999"))).isEqualByComparingTo("100");
        assertThat(KPIAssignmentRules.aggregate(BigDecimal.ZERO,new BigDecimal("20"))).isEqualByComparingTo("20");
        assertThatThrownBy(()->KPIAssignmentRules.aggregate(new BigDecimal("100"),new BigDecimal("0.0000000000001"))).hasMessageContaining("100");
    }
    @Test void targetAndWeightRulesRetainDecimalPrecision(){
        KPIAssignmentRules.terms(KPIScoringMethod.HIGHER_IS_BETTER,new BigDecimal("0.0000000000001"),new BigDecimal("100"));
        assertThatThrownBy(()->KPIAssignmentRules.terms(KPIScoringMethod.LOWER_IS_BETTER,BigDecimal.ZERO,BigDecimal.ONE)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->KPIAssignmentRules.terms(KPIScoringMethod.MANUAL,null,BigDecimal.ZERO)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->KPIAssignmentRules.terms(KPIScoringMethod.BINARY,new BigDecimal("-1"),BigDecimal.ONE)).isInstanceOf(RuntimeException.class);
    }
    @Test void chronologyUsesBusinessTimezoneAndInclusiveLastWorkingDay(){
        var day=LocalDate.of(2026,12,28);var observed=Instant.parse("2026-12-27T17:00:00Z");var recorded=observed.plusSeconds(1);
        KPIAssignmentRules.observed(observed,recorded,day,day,day,day,day,recorded);
        assertThatThrownBy(()->KPIAssignmentRules.observed(observed.minusSeconds(1),recorded,day,day,day,day,day,recorded)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->KPIAssignmentRules.observed(recorded.plusSeconds(1),recorded,day,day,day,day,day,recorded)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->KPIAssignmentRules.observed(observed,recorded,day,day,day,null,day,recorded)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->KPIAssignmentRules.observed(observed,recorded,day,day,day,day,day,observed)).isInstanceOf(RuntimeException.class);
    }
}
