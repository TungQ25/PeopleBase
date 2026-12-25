package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.service.PayrollCompensationCalculatorTests.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.*;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("unit")
class PayrollEarningsCalculatorTests {
    final PayrollEarningsCalculator calculator=new PayrollEarningsCalculator();

    private PayrollCalculationSnapshot source(List<PayrollInputSnapshotService.Overtime> ot,List<PayrollInputSnapshotService.Bonus> bonus,
            List<Current> input) {
        var base=snapshot(List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",5760000,START,null))),List.of());
        return new PayrollCalculationSnapshot(2,"FEB",base.start(),base.end(),base.policy(),base.employees(),
                List.of(new PayrollWorkCreditSnapshotService.Employee(7,5760,240,List.of())),input,ot,bonus,List.of());
    }
    private PayrollInputSnapshotService.Overtime overtime(String outcome,boolean live,BigDecimal hourly) {
        var confirmed=new Confirmation(10,1,"CONFIRMED",outcome,11,12,13L,Instant.EPOCH,
                Instant.EPOCH,Instant.EPOCH.plusSeconds(5400),BigDecimal.valueOf(5400),false,false,14L,null,live);
        var detail=new Detail(5,6,7,START,1,8,"NORMAL","PAID","CONFIRMED",1,confirmed,"OFFICIAL",1,new BigDecimal("1.5"));
        var basis=new PayrollOvertimeBasisService.Preview(7,new PeriodBasis(1,"A",2,1,4,1,List.of("BASE_SALARY")),
                BigDecimal.valueOf(14400),BigDecimal.valueOf(240000),hourly,List.of());
        return new PayrollInputSnapshotService.Overtime(7,basis,List.of(new PayrollInputSnapshotService.PaidDetail(detail,1,3,new BigDecimal("1.5"))));
    }
    private List<PayrollOfficialWorkCreditService.Employee> work() {
        return List.of(PayrollCompensationCalculatorTests.work(5760,credit(START,240,"14400","MORNING_SHIFT")));
    }
    private List<PayrollCalculationLine> compensation(PayrollCalculationSnapshot source) {
        return new PayrollCompensationCalculator().calculate(source,work());
    }

    @ParameterizedTest
    @CsvSource({"123456.49, 123456, 498456, 468456", "123456.50, 123457, 498457, 468457"})
    void roundedKpiAndPaidOvertimeFlowIntoNetOnce(BigDecimal approved, BigDecimal rounded,
                                                    BigDecimal gross, BigDecimal net) {
        var award = new PayrollKpiBonusSourceStore.Source(20,1,21,2,1,1,1,1,1,1,1,Instant.EPOCH,true,false,true,true);
        var bonus = new PayrollInputSnapshotService.Bonus(7, award, approved, rounded);
        var confirmed = new Decision(1, Instant.EPOCH, true, 1L, Instant.EPOCH);
        var deduction = new Deduction(2, null, BigDecimal.valueOf(16000), BigDecimal.valueOf(3000),
                BigDecimal.valueOf(2000), BigDecimal.valueOf(9000), "Statement", confirmed);
        var snapshot = source(List.of(overtime("PAID", true, BigDecimal.valueOf(60000))),
                List.of(bonus), List.of(new Current(1, 7, deduction, List.of())));
        var lines = new ArrayList<>(compensation(snapshot));
        assertThat(total(lines, "BASE_SALARY")).isEqualByComparingTo("240000");
        lines.addAll(calculator.calculate(snapshot, work(), lines));
        assertThat(total(lines, "KPI_BONUS")).isEqualByComparingTo(rounded);
        var result = new PayrollNetCalculator().calculate(snapshot, lines);
        assertThat(result.gross()).isEqualByComparingTo(gross);
        assertThat(result.deductions()).isEqualByComparingTo("30000");
        assertThat(result.net()).isEqualByComparingTo(net);
        assertThat(result.employees()).singleElement().satisfies(e -> assertThat(e.net()).isEqualByComparingTo(net));
    }

    @Test
    void otUsesMonthEarnedAndActualHoursSeparatelyFromSwm() {
        var source=source(List.of(overtime("PAID",true,BigDecimal.valueOf(60000))),List.of(),List.of());
        var lines=calculator.calculate(source,work(),compensation(source));
        assertThat(lines).singleElement().satisfies(l->{
            assertThat(l.amount()).isEqualByComparingTo("135000");
            assertThat(l.quantity()).isEqualByComparingTo("5400");
            assertThat(l.rate()).isEqualByComparingTo("60000");
        });
        var wrong=source(List.of(overtime("PAID",true,BigDecimal.valueOf(1000))),List.of(),List.of());
        assertThatThrownBy(()->calculator.calculate(wrong,work(),compensation(wrong)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("OT_BASIS_DIFFERS");
    }

    @Test
    void rejectsCompensatoryReversedAndDuplicateOt() {
        for(var ot:List.of(overtime("COMPENSATORY_LEAVE",false,BigDecimal.valueOf(60000)),
                overtime("PAID",false,BigDecimal.valueOf(60000)))) {
            var source=source(List.of(ot),List.of(),List.of());
            assertThatThrownBy(()->calculator.calculate(source,work(),compensation(source))).isInstanceOf(ConflictException.class);
        }
        var ot=overtime("PAID",true,BigDecimal.valueOf(60000));
        var duplicate=new PayrollInputSnapshotService.Overtime(7,ot.basis(),List.of(ot.details().getFirst(),ot.details().getFirst()));
        var source=source(List.of(duplicate),List.of(),List.of());
        assertThatThrownBy(()->calculator.calculate(source,work(),compensation(source))).isInstanceOf(ConflictException.class);
    }

    @Test
    void approvedKpiAndManualEarningsAreNotProratedAndCannotRepeat() {
        var award=new PayrollKpiBonusSourceStore.Source(20,1,21,2,1,1,1,1,1,1,1,Instant.EPOCH,true,false,true,true);
        var bonus=new PayrollInputSnapshotService.Bonus(7,award,new BigDecimal("123456.50"),BigDecimal.valueOf(123457));
        var decision=new Decision(1,Instant.EPOCH,true,1L,Instant.EPOCH);
        var manual=new ManualItem(50,"OTHER_EARNINGS",BigDecimal.valueOf(1000),"Approved",1L,decision);
        var input=new Current(1,7,null,List.of(manual));
        var source=source(List.of(),List.of(bonus),List.of(input));
        var result=calculator.calculate(source,work(),compensation(source));
        assertThat(total(result,"KPI_BONUS")).isEqualByComparingTo("123457");
        assertThat(total(result,"OTHER_EARNINGS")).isEqualByComparingTo("1000");
        var duplicate=source(List.of(),List.of(bonus,bonus),List.of(input));
        assertThatThrownBy(()->calculator.calculate(duplicate,work(),compensation(duplicate))).isInstanceOf(ConflictException.class);
        var unconfirmed=new Current(1,7,null,List.of(new ManualItem(50,"OTHER_EARNINGS",BigDecimal.ONE,"Pending",1L,
                new Decision(1,Instant.EPOCH,false,null,null))));
        var pending=source(List.of(),List.of(),List.of(unconfirmed));
        assertThatThrownBy(()->calculator.calculate(pending,work(),compensation(pending))).isInstanceOf(ConflictException.class);
    }
}
