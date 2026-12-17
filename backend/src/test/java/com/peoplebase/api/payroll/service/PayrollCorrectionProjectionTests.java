package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.peoplebase.api.payroll.service.PayrollCompensationCalculatorTests.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconcile;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Projection arithmetic only; PostgreSQL acceptance separately proves real calculation and approval. */
@Tag("legacy")
class PayrollCorrectionProjectionTests {
    final PayrollOfficialWorkCreditService work=mock(PayrollOfficialWorkCreditService.class);
    final PayrollOvertimeSourceStore overtime=mock(PayrollOvertimeSourceStore.class);
    final PayrollKpiBonusSourceStore bonuses=mock(PayrollKpiBonusSourceStore.class);
    final PayrollCorrectionProjection projection=new PayrollCorrectionProjection(work,new PayrollCompensationCalculator(),
            new PayrollEarningsCalculator(),new PayrollNetCalculator(),overtime,bonuses);
    PayrollKpiBonusSourceStore.Source source(long proposal,int version) {
        return new PayrollKpiBonusSourceStore.Source(20,1,proposal,version,1,1,1,1,1,1,1,Instant.EPOCH,true,false,true,true);
    }
    PayrollCalculationSnapshot snapshotWithBonus() {
        var base=snapshot(List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",5760000,START,null))),List.of());
        var decision=new Decision(1,Instant.EPOCH,true,1L,Instant.EPOCH);
        var deductions=new Deduction(1,null,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,"Verified",decision);
        var snapshot=new PayrollCalculationSnapshot(2,"FEB",base.start(),base.end(),base.policy(),base.employees(),
                List.of(new PayrollWorkCreditSnapshotService.Employee(7,5760,240,List.of())),List.of(new Current(1,7,deductions,List.of())),List.of(),
                List.of(new PayrollInputSnapshotService.Bonus(7,source(21,1),new BigDecimal("123456.50"),new BigDecimal("123457"))),List.of());
        when(work.calculate(any())).thenReturn(List.of(work(5760,credit(START,240,"14400","MORNING_SHIFT"))));
        when(overtime.read(anyLong(),any(),any())).thenReturn(List.of());
        return snapshot;
    }
    @ParameterizedTest @ValueSource(strings={"100000","123456.50","200000"})
    void revisedKpiUsesPublishedApprovedAmountAndPreservesOriginal(String amountText) {
        var snapshot=snapshotWithBonus();var current=source(22,2);var amount=new BigDecimal(amountText);
        when(bonuses.approved(7,"FEB")).thenReturn(List.of(current));
        when(bonuses.amount(7,"FEB",current)).thenReturn(Optional.of(new PayrollKpiBonusSourceStore.Amount(amount,amount,"VND",true,true)));
        var result=projection.compute(snapshot,new Reconcile(UUID.randomUUID(),7,1,2,0,List.of(),1,"Review published revision"),1,Instant.EPOCH);
        assertThat(result.corrected().net().subtract(result.original().net())).isEqualByComparingTo(amount.setScale(0,java.math.RoundingMode.HALF_UP).subtract(new BigDecimal("123457")));
        assertThat(result.candidate().bonuses().getFirst().source().proposalId()).isEqualTo(22);
        assertThat(snapshot.bonuses().getFirst().source().proposalId()).isEqualTo(21);
        assertThat(result.basis().sources()).singleElement().satisfies(v->{
            assertThat(v.kind()).isEqualTo("KPI_BONUS");assertThat(v.originalVersionId()).isEqualTo(21);
            assertThat(v.correctedVersionId()).isEqualTo(22);assertThat(v.correctedVersion()).isEqualTo(2);
        });
    }
    @Test void unpublishedKpiNeverBecomesAnImplicitZero() {
        var snapshot=snapshotWithBonus();when(bonuses.approved(7,"FEB")).thenReturn(List.of());
        assertThatThrownBy(()->projection.compute(snapshot,new Reconcile(UUID.randomUUID(),7,1,2,0,List.of(),1,"Missing approval"),1,Instant.EPOCH))
                .isInstanceOf(ConflictException.class);
    }

    @ParameterizedTest @ValueSource(strings={"UP","DOWN","SAME","COMP","NONE","UNCONFIRMED"})
    void changedOtRetainsExactVersionsAndNeverPaysCompensatoryRightsTwice(String mode) {
        var base=snapshotWithBonus();
        var old=otDetail(10,1,"PAID",5400);
        var basis=new PayrollOvertimeBasisService.Preview(7,new OvertimeBasisPolicyStore.PeriodBasis(1,"A",2,1,4,1,List.of("BASE_SALARY")),
                new BigDecimal("14400"),new BigDecimal("240000"),new BigDecimal("60000"),List.of());
        var originalOt=new PayrollInputSnapshotService.Overtime(7,basis,List.of(new PayrollInputSnapshotService.PaidDetail(old,1,3,new BigDecimal("1.5"))));
        var snapshot=new PayrollCalculationSnapshot(base.format(),base.periodCode(),base.start(),base.end(),base.policy(),base.employees(),base.work(),base.inputs(),List.of(originalOt),List.of(),base.mealSchedules());
        var current=otDetail(11,2,mode.equals("COMP")?"COMPENSATORY_LEAVE":mode.equals("NONE")?"NONE":"PAID",
                mode.equals("UP")?7200:mode.equals("DOWN")?3600:mode.equals("NONE")?0:5400);
        when(overtime.read(anyLong(),any(),any())).thenReturn(mode.equals("UNCONFIRMED")?List.of():List.of(current));
        var command=new Reconcile(UUID.randomUUID(),7,1,2,0,List.of(),1,"Reconcile authoritative OT");
        if(mode.equals("UNCONFIRMED")) {
            assertThatThrownBy(()->projection.compute(snapshot,command,1,Instant.EPOCH)).isInstanceOf(ConflictException.class);
            return;
        }
        var result=projection.compute(snapshot,command,1,Instant.EPOCH);
        String delta=switch(mode){case "UP"->"45000";case "DOWN"->"-45000";case "SAME"->"0";default->"-135000";};
        assertThat(result.corrected().net().subtract(result.original().net())).isEqualByComparingTo(delta);
        assertThat(result.basis().sources()).singleElement().satisfies(v->{
            assertThat(v.originalVersionId()).isEqualTo(10);assertThat(v.correctedVersionId()).isEqualTo(11);
        });
        if(mode.equals("COMP") || mode.equals("NONE"))assertThat(result.candidate().overtime()).isEmpty();
    }

    private PayrollOvertimeSourceStore.Detail otDetail(long confirmation,int version,String outcome,long seconds) {
        boolean paid=outcome.equals("PAID");
        var confirmed=new PayrollOvertimeSourceStore.Confirmation(confirmation,version,outcome.equals("NONE")?"CONFIRMED_NO_OVERTIME":"CONFIRMED",outcome,
                11,12,13L,Instant.EPOCH,Instant.EPOCH,Instant.EPOCH.plusSeconds(seconds),BigDecimal.valueOf(seconds),false,false,confirmation+100,null,paid);
        return new PayrollOvertimeSourceStore.Detail(5,6,7,START,1,8,"NORMAL","PAID","CONFIRMED",version,confirmed,"OFFICIAL",1,new BigDecimal("1.5"));
    }
}
