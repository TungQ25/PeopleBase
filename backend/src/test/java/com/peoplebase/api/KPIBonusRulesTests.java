package com.peoplebase.api;

import com.peoplebase.api.performance.service.KPIBonusRules;
import com.peoplebase.api.common.exception.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class KPIBonusRulesTests {
    BigDecimal n(String value){return new BigDecimal(value);}
    @Test void sixRatingBoundariesAndCapUseBaseTimesExactCoefficient(){
        var scores=List.of("0","79.99","80","89.99","90","99.99","100","109.99","110","119.99","120","150");
        var ratings=List.of("E","E","D","D","C","C","B","B","A","A","S","S");
        var coefficients=Map.of("E","0","D","0.5","C","0.8","B","1","A","1.2","S","1.5");
        for(int i=0;i<scores.size();i++)assertThat(KPIBonusRules.calculated(n("1000"),"VND",n(scores.get(i)),ratings.get(i),n(coefficients.get(ratings.get(i)))))
            .isEqualByComparingTo(n("1000").multiply(n(coefficients.get(ratings.get(i)))));
    }
    @Test void vndRoundsHalfUpOnlyAfterMultiplicationWithoutAttendanceProration(){
        assertThat(KPIBonusRules.calculated(n("101"),"VND",n("80"),"D",n("0.5"))).isEqualByComparingTo("51");
        assertThat(KPIBonusRules.calculated(n("9007199254740993"),"VND",n("120"),"S",n("1.5"))).isEqualByComparingTo("13510798882111490");
    }
    @Test void explicitZeroIsValidButMissingPolicyValuesNeverBecomeZero(){
        assertThat(KPIBonusRules.calculated(n("100"),"VND",n("0"),"E",n("0"))).isEqualByComparingTo("0");
        assertThat(KPIBonusRules.calculated(n("0"),"VND",n("120"),"S",n("1.5"))).isEqualByComparingTo("0");
        assertThatThrownBy(()->KPIBonusRules.calculated(null,"VND",n("120"),"S",n("1.5"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"VND",n("120"),"S",null)).isInstanceOf(ConflictException.class);
    }
    @Test void noCurrencyRatingCoefficientOrScoreFallback(){
        assertThatThrownBy(()->KPIBonusRules.tier("E","[0,70)",n("0"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.tier("S","[120,150)",n("1.5"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"USD",n("100"),"B",n("1"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"VND",n("100"),"A",n("1.2"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"VND",n("100"),"B",n("1.0001"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"VND",n("100.001"),"B",n("1"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.calculated(n("100"),"VND",n("150.01"),"S",n("1.5"))).isInstanceOf(BusinessRuleException.class);
    }
    @Test void proposedAmountIsSeparateAndHasNoInventedAdjustmentCap(){
        assertThat(KPIBonusRules.proposed(n("0"),n("999999999999999999999999999"),"Approved business explanation"))
            .isEqualByComparingTo("999999999999999999999999999");
        assertThat(KPIBonusRules.proposed(n("100"),n("0"),"No bonus proposed" )).isZero();
        assertThat(KPIBonusRules.proposed(n("100"),n("100"),null)).isEqualByComparingTo("100");
        assertThatThrownBy(()->KPIBonusRules.proposed(n("100"),n("101")," ")).isInstanceOf(BusinessRuleException.class);
    }
    @Test void moneyRejectsFractionNegativeAndStorageOverflowWithoutBusinessCeiling(){
        for(String value:List.of("-1","1.1","1E+131072"))assertThatThrownBy(()->KPIBonusRules.money(n(value))).isInstanceOf(BusinessRuleException.class);
        assertThat(KPIBonusRules.money(n("1000.00"))).isEqualByComparingTo("1000");
    }
    @Test void lifecycleKeepsDecisionsImmutableAndDoesNotOpenApprovedCorrection(){
        KPIBonusRules.transition("DRAFT","SUBMIT");KPIBonusRules.transition("PENDING_APPROVAL","REQUEST_REVISION");KPIBonusRules.transition("NEEDS_REVISION","REVISE");
        for(String action:List.of("SUBMIT","APPROVE","REQUEST_REVISION","REJECT","REVISE","CANCEL"))
            assertThatThrownBy(()->KPIBonusRules.transition("APPROVED",action)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.transition("PENDING_APPROVAL","CANCEL")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.transition("REJECTED","APPROVE")).isInstanceOf(ConflictException.class);
    }
    @Test void firstInputLockRemainsCutoffEvenIfPeriodIsReopened(){
        KPIBonusRules.payout("OPEN",null,false);
        assertThatThrownBy(()->KPIBonusRules.payout("OPEN",Instant.now().minusSeconds(1),false)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->KPIBonusRules.payout("OPEN",null,true)).isInstanceOf(ConflictException.class);
        for(String state:List.of("INPUT_LOCKED","APPROVED","PAID","CLOSED"))assertThatThrownBy(()->KPIBonusRules.payout(state,null,false)).isInstanceOf(ConflictException.class);
    }
}
