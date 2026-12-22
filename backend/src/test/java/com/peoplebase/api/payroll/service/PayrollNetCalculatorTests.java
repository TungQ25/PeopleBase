package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.service.PayrollCompensationCalculatorTests.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollNetCalculatorTests {
    final PayrollNetCalculator calculator=new PayrollNetCalculator();
    static final Decision CONFIRMED=new Decision(1,Instant.EPOCH,true,1L,Instant.EPOCH);

    private PayrollCalculationSnapshot source(Deduction deduction,ManualItem... manual) {
        var base=snapshot(List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",5760000,START,null))),List.of());
        return new PayrollCalculationSnapshot(2,base.periodCode(),base.start(),base.end(),base.policy(),base.employees(),
                List.of(new PayrollWorkCreditSnapshotService.Employee(7,5760,240,List.of())),
                List.of(new Current(1,7,deduction,List.of(manual))),List.of(),List.of(),List.of());
    }
    private Deduction mandatory(long bhxh,long bhyt,long bhtn,long pit) {
        return new Deduction(2,null,BigDecimal.valueOf(bhxh),BigDecimal.valueOf(bhyt),BigDecimal.valueOf(bhtn),BigDecimal.valueOf(pit),"Statement",CONFIRMED);
    }
    private PayrollCalculationLine salary(long amount) {
        return new PayrollCalculationLine(7,"BASE_SALARY","EARNING",BigDecimal.valueOf(amount),
                new PayrollCalculationLine.Source("COMPENSATION",1,START,START.plusDays(1)),BigDecimal.valueOf(240),
                BigDecimal.valueOf(5760000),null,"salary",5760,240);
    }

    @Test
    void reconcilesGrossMandatoryDeductionsAdvanceAndAuthorizedCorrectionWithoutUnpaidDoubleDeduction() {
        var source=source(mandatory(80,15,10,50),new ManualItem(3,"ADVANCE_RECOVERY",BigDecimal.valueOf(100),"Disbursed",1L,CONFIRMED),
                new ManualItem(4,"OTHER_DEDUCTIONS",BigDecimal.valueOf(20),"Approved correction",2L,CONFIRMED));
        var result=calculator.calculate(source,List.of(salary(1000)));
        assertThat(result.gross()).isEqualByComparingTo("1000");
        assertThat(result.deductions()).isEqualByComparingTo("275");
        assertThat(result.net()).isEqualByComparingTo("725");
        assertThat(result.employees().getFirst().items()).hasSize(5);
        assertThat(result.employees().getFirst().reviewIssues()).isEmpty();
    }

    @Test
    void zeroRequiresReviewAndNegativeNetRemainsDraftApprovalBlocker() {
        var zero=calculator.calculate(source(mandatory(0,0,0,1000)),List.of(salary(1000)));
        assertThat(zero.net()).isZero();
        assertThat(zero.employees().getFirst().reviewIssues()).containsExactly("ZERO_NET_REVIEW_REQUIRED");
        var negative=calculator.calculate(source(mandatory(0,0,0,1001)),List.of(salary(1000)));
        assertThat(negative.net()).isEqualByComparingTo("-1");
        assertThat(negative.employees().getFirst().reviewIssues()).containsExactly("NEGATIVE_NET");
    }

    @Test
    void missingBlankUnconfirmedOrFractionalMandatoryAmountsNeverBecomeZero() {
        assertThatThrownBy(()->calculator.calculate(source(null),List.of(salary(1000)))).isInstanceOf(ConflictException.class);
        var missing=new Deduction(1,null,null,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,"Missing",CONFIRMED);
        assertThatThrownBy(()->calculator.calculate(source(missing),List.of(salary(1000)))).isInstanceOf(ConflictException.class);
        var unconfirmed=new Deduction(1,null,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,"Pending",
                new Decision(1,Instant.EPOCH,false,null,null));
        assertThatThrownBy(()->calculator.calculate(source(unconfirmed),List.of(salary(1000)))).isInstanceOf(ConflictException.class);
        var fractional=new Deduction(1,null,new BigDecimal("0.5"),BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,"Invalid",CONFIRMED);
        assertThatThrownBy(()->calculator.calculate(source(fractional),List.of(salary(1000)))).isInstanceOf(ConflictException.class);
    }

    @Test
    void rejectsUnsupportedUnpaidDeductionDuplicateSourceAndAdvanceWithoutEvidence() {
        var invalid=new ManualItem(3,"UNPAID_LEAVE",BigDecimal.ONE,"Already prorated",null,CONFIRMED);
        assertThatThrownBy(()->calculator.calculate(source(mandatory(0,0,0,0),invalid),List.of(salary(1000))))
                .isInstanceOf(ConflictException.class);
        var advance=new ManualItem(3,"ADVANCE_RECOVERY",BigDecimal.ONE,"Advance",null,CONFIRMED);
        assertThatThrownBy(()->calculator.calculate(source(mandatory(0,0,0,0),advance),List.of(salary(1000))))
                .isInstanceOf(ConflictException.class);
        var salary=salary(1000);
        assertThatThrownBy(()->calculator.calculate(source(mandatory(0,0,0,0)),List.of(salary,salary)))
                .isInstanceOf(ConflictException.class);
    }
}
