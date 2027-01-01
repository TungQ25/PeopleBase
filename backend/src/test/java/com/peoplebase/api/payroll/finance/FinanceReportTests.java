package com.peoplebase.api.payroll.finance;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class FinanceReportTests {
    private FinanceReport.Row row(String incoming,String reversal,FinanceReport.Money outstanding) {
        return row("1",incoming,reversal,outstanding);
    }
    private FinanceReport.Row row(String id,String incoming,String reversal,FinanceReport.Money outstanding) {
        return new FinanceReport.Row(id,"2","E2","Synthetic subject","3","1","4","1","native-fingerprint",2,
                Map.of("PENDING",1L,"SUCCESS",2L),Map.of("SUCCESS",1L,"REVERSED",1L),incoming,reversal,1,
                Map.of("PROPOSED",1L),Map.of("PREPARED",1L),outstanding);
    }
    @Test void preservesExactMoneyAboveJavascriptSafeIntegerAndKeepsReversalsSeparate() {
        var r=row("9007199254740993","3",FinanceReport.Money.available(new BigDecimal("9007199254740995")));
        var result=FinanceReport.summarize(List.of(r,row("2","9007199254740993","3",FinanceReport.Money.available(new BigDecimal("9007199254740995")))),true);
        assertThat(result.reconciledIncoming()).isEqualTo("18014398509481986");
        assertThat(result.reconciledReversals()).isEqualTo("6");
        assertThat(result.outstanding().amount()).isEqualTo("18014398509481990");
        assertThat(result.attempts()).containsEntry("SUCCESS",4L).containsEntry("PENDING",2L);
        assertThat(result.reconciliations()).containsEntry("SUCCESS",2L).containsEntry("REVERSED",2L);
        assertThat(result.instructionRevisions()).isEqualTo(4);
    }
    @Test void unreconciledSuccessIsNotIncludedInReconciledMoneyOrDeliveryReceipts() {
        var result=FinanceReport.summarize(List.of(row("0","0",FinanceReport.Money.available(new BigDecimal("100")))),true);
        assertThat(result.unreconciledSuccesses()).isEqualTo(1);
        assertThat(result.reconciledIncoming()).isEqualTo("0");
        assertThat(result.outstanding().amount()).isEqualTo("100");
        assertThat(result.deliveryEvents()).containsOnlyKeys("PREPARED");
    }
    @Test void partialCanonicalCoverageNeverReturnsAPartialDebtTotal() {
        var result=FinanceReport.summarize(List.of(row("30","0",FinanceReport.Money.available(new BigDecimal("70"))),
                row("0","0",FinanceReport.Money.unavailable())),true);
        assertThat(result.outstanding().state()).isEqualTo("UNAVAILABLE");
        assertThat(result.outstanding().amount()).isNull();
        assertThat(result.reconciledIncoming()).isEqualTo("30");
    }
    @Test void missingCanonicalSourceIsNotZeroEvenWithNoNativeRows() {
        var result=FinanceReport.summarize(List.of(),false);
        assertThat(result.payslips()).isZero();
        assertThat(result.outstanding().state()).isEqualTo("UNAVAILABLE");
        assertThat(result.outstanding().amount()).isNull();
    }
    @Test void completeAuthorizedEmptyPopulationHasNoInventedEvents() {
        var result=FinanceReport.summarize(List.of(),true);
        assertThat(result.attempts()).isEmpty();assertThat(result.reconciliations()).isEmpty();
        assertThat(result.closeExceptionVersions()).isEmpty();assertThat(result.deliveryEvents()).isEmpty();
        assertThat(result.outstanding().amount()).isEqualTo("0");
    }
}
