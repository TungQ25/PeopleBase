package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.finance.PayrollFinanceSourceGateway.*;
import static com.peoplebase.api.payroll.finance.FinanceCloseRules.*;

@Tag("unit")
class FinanceCloseRulesTests {
    final String digest="a".repeat(64);final LocalDate due=LocalDate.of(2026,12,30);
    BigDecimal n(String v){return new BigDecimal(v);}
    Close context(){return new Close(1,2,3,List.of(4L),digest);}
    CloseProof proof(){return new CloseProof(context(),true,List.of(),"canonical:1",digest);}
    Obligation debt(String net,String balance,long unresolved,ExceptionProof e){return new Obligation(4,2,1,102,n(net),n(balance),due,unresolved,e);}
    ExceptionProof exception(long slip,long maker,long approver,boolean scope,String amount,LocalDate original){return new ExceptionProof(slip,2,1,102,original,due.plusDays(5),n(amount),maker,approver,103,scope,"signed-evidence:1",digest);}
    @Test void completeSettledAndZeroNetNeedNoFakePaymentButNeverReleaseCloseHold(){
        for(String net:List.of("0","100")){
            var ready=FinanceCloseRules.evaluate(context(),proof(),List.of(debt(net,"0",0,null)));
            assertThat(ready.businessReady()).isTrue();assertThat(ready.operationalReady()).isFalse();assertThat(ready.blockers()).isEmpty();
        }
    }
    @Test void outstandingRequiresExactIndependentlyApprovedExceptionWithoutResettingDueDate(){
        assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of(debt("100","40",0,null))).blockers()).contains("CLOSE_OUTSTANDING_EXCEPTION_REQUIRED");
        var signed=exception(4,101,103,true,"100",due);
        assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of(debt("100","40",0,signed))).businessReady()).isTrue();
        assertThat(signed.originalDueDate()).isEqualTo(due);assertThat(signed.supplementaryExpectedDate()).isEqualTo(due.plusDays(5));
    }
    @Test void wrongSlipSelfApprovalInsufficientAmountUnverifiedScopeOrChangedDueCannotCoverDebt(){
        for(var e:List.of(exception(5,101,103,true,"100",due),exception(4,101,101,true,"100",due),exception(4,101,103,true,"39",due),exception(4,101,103,true,"99.5",due),exception(4,101,103,false,"100",due),exception(4,101,103,true,"100",due.plusDays(1))))
            assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of(debt("100","40",0,e))).businessReady()).isFalse();
    }
    @Test void approvedDebtExceptionCannotWaiveMandatoryCalculationOrUnreconciledActualPayment(){
        var e=exception(4,101,103,true,"100",due);
        assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of(debt("100","40",1,e))).blockers()).contains("CLOSE_RECONCILIATION_INCOMPLETE");
        var blocked=new CloseProof(context(),true,List.of("CALCULATION_BLOCKER"),"canonical:1",digest);
        assertThat(FinanceCloseRules.evaluate(context(),blocked,List.of(debt("100","40",0,e))).blockers()).contains("CALCULATION_BLOCKER");
    }
    @Test void partialRosterWrongSelectedRunAndMissingProofNeverBecomeReady(){
        assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of()).blockers()).contains("CLOSE_ROSTER_INCOMPLETE");
        var wrong=new Obligation(4,99,1,102,n("100"),n("0"),due,0,null);
        assertThat(FinanceCloseRules.evaluate(context(),proof(),List.of(wrong)).businessReady()).isFalse();
        assertThat(FinanceCloseRules.evaluate(context(),null,List.of(debt("100","0",0,null))).businessReady()).isFalse();
    }
}
