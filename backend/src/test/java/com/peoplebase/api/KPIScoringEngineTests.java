package com.peoplebase.api;
import com.peoplebase.api.performance.service.KPIScoringEngine;
import com.peoplebase.api.performance.service.KPIScoringEngine.*;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class KPIScoringEngineTests {
    static BigDecimal n(String v){return new BigDecimal(v);}
    static Policy policy(){return new Policy(1,2,n("150"));}
    static Metric metric(long id,String target,String actual,String weight){return new Metric(id,1,1,2,KPIScoringMethod.HIGHER_IS_BETTER,n(target),actual==null?null:n(actual),null,null,null,n(weight));}
    @Test void weightedExampleAndFinalRatingReuseV1(){
        var r=KPIScoringEngine.calculate(policy(),List.of(metric(1,"100","110","60"),metric(2,"100","75","40")));
        assertThat(r.finalScore()).isEqualByComparingTo("96.00");assertThat(r.rating()).isEqualTo("C");
    }
    @Test void exactAggregateDoesNotRoundRepeatingIntermediateValues(){
        var r=KPIScoringEngine.calculate(policy(),List.of(metric(1,"3","1","50"),metric(2,"3","2","50")));
        assertThat(r.finalScore()).isEqualByComparingTo("50.00");
        var boundary=KPIScoringEngine.calculate(policy(),List.of(metric(1,"100","99.994999999999999999999999999999999999999999","100")));
        assertThat(boundary.finalScore()).isEqualByComparingTo("99.99");assertThat(boundary.rating()).isEqualTo("C");
    }
    @Test void finalHalfUpPrecedesRatingAndPolicyCapIsPinned(){
        assertThat(KPIScoringEngine.calculate(policy(),List.of(metric(1,"100","99.995","100"))).rating()).isEqualTo("B");
        assertThat(KPIScoringEngine.calculate(policy(),List.of(metric(1,"1","1000","100"))).finalScore()).isEqualByComparingTo("150.00");
        assertThatThrownBy(()->KPIScoringEngine.calculate(new Policy(1,2,n("100")),List.of(metric(1,"1","1","100")))).isInstanceOf(RuntimeException.class);
    }
    @Test void missingActualInvalidTargetAndNumericOverflowCannotBecomeZero(){
        for(Metric m:List.of(metric(1,"1",null,"100"),metric(1,"0","1","100"),metric(1,"1","-1","100"),metric(1,"1e2147483647","1","100")))
            assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of(m))).isInstanceOf(RuntimeException.class);
    }
    @Test void weightsMustBeExactly100WithUniqueAssignmentsAndSamePolicies(){
        assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of(metric(1,"1","1","99.999999999999999999999999")))).hasMessageContaining("100");
        assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of(metric(1,"1","1","50"),metric(1,"1","1","50")))).isInstanceOf(RuntimeException.class);
        var wrong=new Metric(1,1,1,3,KPIScoringMethod.HIGHER_IS_BETTER,n("1"),n("1"),null,null,null,n("100"));
        assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of(wrong))).hasMessageContaining("policy");
        assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of())).isInstanceOf(RuntimeException.class);
    }
    @Test void lowerZeroActualAndBinaryFalseAreExplicitVerifiedOutcomes(){
        var lower=new Metric(1,1,1,2,KPIScoringMethod.LOWER_IS_BETTER,n("1"),n("0"),null,null,null,n("100"));
        assertThat(KPIScoringEngine.calculate(policy(),List.of(lower)).finalScore()).isEqualByComparingTo("150");
        var binary=new Metric(1,1,1,2,KPIScoringMethod.BINARY,null,n("0"),false,null,null,n("100"));
        assertThat(KPIScoringEngine.calculate(policy(),List.of(binary)).finalScore()).isEqualByComparingTo("0");
    }
    @Test void manualAndOverrideRetainTheirOwnValuesAndRejectOutOfRange(){
        var manual=new Metric(1,1,1,2,KPIScoringMethod.MANUAL,null,null,null,n("115"),null,n("100"));var r=KPIScoringEngine.calculate(policy(),List.of(manual));
        assertThat(r.metrics().getFirst().computedScore()).isNull();assertThat(r.metrics().getFirst().reviewedScore()).isEqualByComparingTo("115");assertThat(r.rating()).isEqualTo("A");
        var override=new Metric(1,1,1,2,KPIScoringMethod.HIGHER_IS_BETTER,n("100"),n("90"),null,null,n("120"),n("100"));
        assertThat(KPIScoringEngine.calculate(policy(),List.of(override)).rating()).isEqualTo("S");
        var invalid=new Metric(1,1,1,2,KPIScoringMethod.MANUAL,null,null,null,n("151"),null,n("100"));assertThatThrownBy(()->KPIScoringEngine.calculate(policy(),List.of(invalid))).isInstanceOf(RuntimeException.class);
    }
}
