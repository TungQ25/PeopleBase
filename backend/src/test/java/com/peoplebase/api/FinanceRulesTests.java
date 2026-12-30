package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.FinanceRules;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceRulesTests {
    BigDecimal n(String v){return new BigDecimal(v);}
    @Test void exactWholeVndPreservesLargeAmountsAndSignedAdjustment(){
        assertThat(FinanceRules.vnd(n("9007199254740993"),false)).isEqualByComparingTo("9007199254740993");
        assertThat(FinanceRules.delta(n("9007199254740993"),n("9007199254740992"))).isEqualByComparingTo("-1");
        assertThat(FinanceRules.delta(n("-10"),n("-15"))).isEqualByComparingTo("-5");
        assertThat(FinanceRules.vnd(n("0"),false)).isZero();assertThatThrownBy(()->FinanceRules.vnd(null,false)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.vnd(n("1.5"),false)).isInstanceOf(RuntimeException.class);assertThatThrownBy(()->FinanceRules.vnd(n("-1"),false)).isInstanceOf(RuntimeException.class);
    }
    @Test void paymentCannotFakeZeroOrExceedApprovedNetAndPartialNeedsReason(){
        for(String net:new String[]{"0","-1"})assertThatThrownBy(()->FinanceRules.payment(n(net),n("1"),"reason")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.payment(n("100"),n("101"),"reason")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.payment(n("100"),n("60"),null)).isInstanceOf(RuntimeException.class);
        assertThat(FinanceRules.payment(n("100"),n("60"),"partial transfer")).isEqualByComparingTo("60");
    }
    @Test void pendingAndUnreconciledSuccessReserveCapacityWithoutReducingDebt(){
        assertThat(FinanceRules.capacity(n("100"),n("30"),n("20"),n("0"))).isEqualByComparingTo("50");
        assertThat(FinanceRules.capacity(n("100"),n("30"),n("20"),n("20"))).isEqualByComparingTo("70");
        assertThatThrownBy(()->FinanceRules.reserve(n("51"),n("50"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.capacity(n("10"),n("11"),n("0"),n("0"))).isInstanceOf(RuntimeException.class);
    }
    @Test void onlyReconciledSuccessReducesDebtAndReversalRestoresIt(){
        assertThat(FinanceRules.reconcile("SUCCESS",n("100"),n("60"))).isEqualByComparingTo("40");
        assertThat(FinanceRules.reconcile("REVERSED",n("40"),n("60"))).isEqualByComparingTo("100");
        for(String status:new String[]{"PENDING","FAILED"})assertThatThrownBy(()->FinanceRules.reconcile(status,n("100"),n("60"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.reconcile("SUCCESS",n("40"),n("60"))).isInstanceOf(RuntimeException.class);
    }
    @Test void appendOnlyAttemptResolutionDoesNotReopenFailedOrResolveTwice(){
        FinanceRules.attempt("SUCCESS","PENDING",false,false);FinanceRules.attempt("REVERSED",null,false,true);
        assertThatThrownBy(()->FinanceRules.attempt("SUCCESS","FAILED",false,false)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.attempt("FAILED","PENDING",true,false)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.attempt("REVERSED",null,false,false)).isInstanceOf(RuntimeException.class);
    }
    @Test void actualDateAndEvidenceCannotPrecedeApprovalOrOriginalSuccessOrLieInFuture(){
        var day=LocalDate.of(2026,12,30);FinanceRules.chronology(day,day.minusDays(1),day,null);
        assertThatThrownBy(()->FinanceRules.chronology(day.minusDays(2),day.minusDays(1),day,null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.chronology(day.plusDays(1),day,day,null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.chronology(day.minusDays(1),day.minusDays(2),day,day)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->FinanceRules.evidenceTime(Instant.parse("2026-12-30T01:00:01Z"),Instant.parse("2026-12-30T01:00:00Z"))).isInstanceOf(RuntimeException.class);
    }
    @Test void debtAgeKeepsOriginalDueDateAndUsesExplicitBusinessDate(){
        var due=LocalDate.of(2026,12,20);assertThat(FinanceRules.settlement(n("100"),n("100"),due,null,due)).isEqualTo("OUTSTANDING");
        assertThat(FinanceRules.settlement(n("100"),n("40"),due,null,due.plusDays(1))).isEqualTo("OVERDUE");
        assertThat(FinanceRules.settlement(n("100"),n("40"),due,due.plusDays(10),due.plusDays(5))).isEqualTo("OUTSTANDING");
        assertThat(FinanceRules.settlement(n("0"),n("0"),due,null,due.plusYears(1))).isEqualTo("ZERO_BALANCE_SETTLED");
        assertThat(FinanceRules.settlement(n("100"),n("0"),due,null,due.plusYears(1))).isEqualTo("SETTLED");
    }
    @Test void submittedAndFinalAdjustmentsAreImmutableAndCloseNeverRewritesDueDate(){
        FinanceRules.adjustmentStep("DRAFT","SUBMIT");FinanceRules.adjustmentStep("PENDING_APPROVAL","APPROVE");
        for(String action:new String[]{"EDIT","SUBMIT","POST","REVERSE"})assertThatThrownBy(()->FinanceRules.adjustmentStep("APPROVED",action)).isInstanceOf(RuntimeException.class);
        var due=LocalDate.of(2026,12,20);FinanceRules.supplementary(due,due.plusDays(1),n("1"));
        assertThatThrownBy(()->FinanceRules.supplementary(due,due,n("1"))).isInstanceOf(RuntimeException.class);
    }
    @Test void independentlyRejectedDraftDoesNotOpenApprovalPostingOrFinalHistory(){
        FinanceRules.adjustmentStep("DRAFT","REJECT");
        FinanceRules.adjustmentStep("PENDING_APPROVAL","REJECT");
        assertThatThrownBy(()->FinanceRules.adjustmentStep("DRAFT","APPROVE")).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
        for(String status:new String[]{"APPROVED","POSTED","REJECTED"})
            assertThatThrownBy(()->FinanceRules.adjustmentStep(status,"REJECT")).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
    }
}
