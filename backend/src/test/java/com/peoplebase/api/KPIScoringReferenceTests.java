package com.peoplebase.api;

import com.peoplebase.api.performance.service.KPIScoringReference;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import com.peoplebase.api.common.exception.BusinessRuleException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class KPIScoringReferenceTests {
    private BigDecimal n(String value){return new BigDecimal(value);}
    @Test void higherRatioCapsWithoutRoundingIntermediate(){
        assertThat(KPIScoringReference.completion(KPIScoringMethod.HIGHER_IS_BETTER,n("3"),n("1"),null,null)).isGreaterThan(n("33.333333333"));
        assertThat(KPIScoringReference.completion(KPIScoringMethod.HIGHER_IS_BETTER,n("3"),n("9"),null,null)).isEqualByComparingTo("150");
    }
    @Test void lowerRatioZeroAndPositiveActual(){
        assertThat(KPIScoringReference.completion(KPIScoringMethod.LOWER_IS_BETTER,n("3"),n("0"),null,null)).isEqualByComparingTo("150");
        assertThat(KPIScoringReference.completion(KPIScoringMethod.LOWER_IS_BETTER,n("3"),n("6"),null,null)).isEqualByComparingTo("50");
    }
    @Test void invalidRatioInputsAreRejected(){
        for(var method:new KPIScoringMethod[]{KPIScoringMethod.HIGHER_IS_BETTER,KPIScoringMethod.LOWER_IS_BETTER}){
            assertThatThrownBy(()->KPIScoringReference.completion(method,n("0"),n("1"),null,null)).isInstanceOf(BusinessRuleException.class);
            assertThatThrownBy(()->KPIScoringReference.completion(method,n("1"),n("-1"),null,null)).isInstanceOf(BusinessRuleException.class);
        }
    }
    @Test void missingBinaryProofIsNotFailure(){
        assertThatThrownBy(()->KPIScoringReference.completion(KPIScoringMethod.BINARY,null,null,null,null)).isInstanceOf(BusinessRuleException.class);
        assertThat(KPIScoringReference.completion(KPIScoringMethod.BINARY,null,null,false,null)).isEqualByComparingTo("0");
        assertThat(KPIScoringReference.completion(KPIScoringMethod.BINARY,null,null,true,null)).isEqualByComparingTo("100");
    }
    @Test void manualIsBoundedAndRequired(){
        for(var value:new BigDecimal[]{null,n("-1"),n("150.01")})assertThatThrownBy(()->KPIScoringReference.completion(KPIScoringMethod.MANUAL,null,null,null,value)).isInstanceOf(BusinessRuleException.class);
        assertThat(KPIScoringReference.completion(KPIScoringMethod.MANUAL,null,null,null,n("150"))).isEqualByComparingTo("150");
    }
    @Test void ratingUsesFinalHalfUpAtEveryBoundary(){
        String[] expected={"D","C","B","A","S"};int[] edges={80,90,100,110,120};
        for(int i=0;i<edges.length;i++)assertThat(KPIScoringReference.rating(BigDecimal.valueOf(edges[i]).subtract(n("0.005")))).isEqualTo(expected[i]);
        assertThat(KPIScoringReference.rating(n("79.994"))).isEqualTo("E");
        assertThatThrownBy(()->KPIScoringReference.rating(n("150.001"))).isInstanceOf(BusinessRuleException.class);
    }
}
