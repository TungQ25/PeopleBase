package com.peoplebase.api;

import com.peoplebase.api.performance.service.KPIReviewRules;
import com.peoplebase.api.common.exception.ConflictException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class KPIReviewRulesTests {
    @Test void noEmptyOrUnderweightReviewAndNoImplicitNormalization(){
        KPIReviewRules.fullWeight(List.of(new BigDecimal("33.333333333333333333"),new BigDecimal("66.666666666666666667")));
        for(var weights:List.of(List.<BigDecimal>of(),List.of(new BigDecimal("99.999999999999999999")),List.of(new BigDecimal("100.000000000000000001")),List.of(new BigDecimal("101"),new BigDecimal("-1"))))
            assertThatThrownBy(()->KPIReviewRules.fullWeight(weights)).isInstanceOf(ConflictException.class);
    }
    @Test void reviewWindowDoesNotOpenByStatusAlone(){
        var now=Instant.parse("2026-12-28T12:00:00Z");KPIReviewRules.evaluating("EVALUATING",now,now,now);
        assertThatThrownBy(()->KPIReviewRules.evaluating("OPEN",now,now,now)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIReviewRules.evaluating("EVALUATING",now.plusNanos(1),now.plusSeconds(5),now)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIReviewRules.evaluating("EVALUATING",now.minusSeconds(5),now.minusNanos(1),now)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIReviewRules.evaluating("EVALUATING",null,now,now)).isInstanceOf(ConflictException.class);
    }
    @Test void immutableOrReturnedVersionsCannotBeReopened(){
        KPIReviewRules.transition("UNDER_MANAGER_REVIEW","SUBMIT");KPIReviewRules.transition("PENDING_APPROVAL","APPROVE");KPIReviewRules.transition("APPROVED","LOCK");
        for(String state:List.of("LOCKED","CANCELLED","RETURNED_FOR_REVISION"))for(String action:List.of("START","SUBMIT","APPROVE","RETURN_FOR_REVISION","LOCK"))
            assertThatThrownBy(()->KPIReviewRules.transition(state,action)).isInstanceOf(ConflictException.class);
    }
    @Test void accountSeparationNeverSubstitutesEmployeeIndependence(){
        KPIReviewRules.independent(3L,1,2L,true);
        assertThatThrownBy(()->KPIReviewRules.independent(null,1,2L,false)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIReviewRules.independent(1L,1,2L,false)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIReviewRules.independent(2L,1,2L,true)).isInstanceOf(ConflictException.class);
    }
}
