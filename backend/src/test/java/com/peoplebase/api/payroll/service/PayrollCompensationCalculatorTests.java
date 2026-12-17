package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.Policy;
import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.*;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.Attendance;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollCompensationCalculatorTests {
    static final LocalDate START=LocalDate.of(2032,2,1);
    final PayrollCompensationCalculator calculator=new PayrollCompensationCalculator();

    static Rate rate(long id,String component,long amount,LocalDate from,LocalDate to) {
        return new Rate(id,component,BigDecimal.valueOf(amount),3L,from,to,1,1,Instant.EPOCH);
    }
    static PayrollEmployeeSnapshotService.Day day(LocalDate date,String type,Rate... rates) {
        return new PayrollEmployeeSnapshotService.Day(7,date,1,
                new Placement(1,1L,1L,1,"STAFF","E7",type,START),1,1,
                new Contract(3,1,"FIXED_TERM","ACTIVE",START,null,null),List.of(rates));
    }
    static PayrollOfficialWorkCreditService.Credit credit(LocalDate date,int payable,String seconds,String slot) {
        var source=new Slot(slot,1,1L,1,LocalTime.of(8,0),LocalTime.of(12,0),1L);
        var attendance=new Attendance(1,slot,1,1L,"ATTENDED","COMPLETE",null,
                Instant.EPOCH,Instant.EPOCH.plusSeconds(14400),new BigDecimal(seconds),
                BigDecimal.ZERO,BigDecimal.ZERO,false,false,null);
        var evidence=new WorkCreditSourceService.Shift(slot,attendance,null,0,null);
        var schedule=new WorkCreditScheduleResolver.Day(date,1L,1L,1L,1L,"Asia/Ho_Chi_Minh",null,null,0,
                null,0,WorkCreditScheduleResolver.Pattern.SCHEDULED,List.of(source),List.of());
        var allocation=new PayrollWorkCreditSnapshotService.Allocation(source,240,payable,"ATTENDED",evidence);
        var workDay=new PayrollWorkCreditSnapshotService.Day(schedule,null,PayrollWorkCreditSnapshotService.Origin.BASE,List.of(allocation));
        return new PayrollOfficialWorkCreditService.Credit(7,date,workDay,allocation,1L);
    }
    static PayrollCalculationSnapshot snapshot(List<PayrollEmployeeSnapshotService.Day> days,List<Policy> meal) {
        return new PayrollCalculationSnapshot(2,"FEB",START,START.withDayOfMonth(29),
                new PayrollEmployeeSnapshotService.Policy(1,"A",2,1,3,1,4,1),days,List.of(),List.of(),List.of(),List.of(),meal);
    }
    static PayrollOfficialWorkCreditService.Employee work(int standard,PayrollOfficialWorkCreditService.Credit... credits) {
        return new PayrollOfficialWorkCreditService.Employee(7,standard,
                Arrays.stream(credits).mapToInt(c->c.allocation().payableMinutes()).sum(),List.of(credits));
    }
    static BigDecimal total(List<PayrollCalculationLine> lines,String code) {
        return lines.stream().filter(l->l.component().equals(code)).map(PayrollCalculationLine::amount)
                .reduce(BigDecimal.ZERO,BigDecimal::add);
    }

    @Test
    void salaryChangesUseOneWholeMonthDenominatorAndPreserveSources() {
        var cut=START.plusDays(1);
        var source=snapshot(List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",5760000,START,cut)),
                day(cut,"PROBATION",rate(2,"BASE_SALARY",11520000,cut,null))),List.of());
        var lines=calculator.calculate(source,List.of(work(5760,credit(START,240,"14400","MORNING_SHIFT"),
                credit(cut,120,"7200","MORNING_SHIFT"))));
        assertThat(total(lines,"BASE_SALARY")).isEqualByComparingTo("480000");
        assertThat(lines).extracting(l->l.source().id()).containsExactly(1L,2L);
        assertThat(lines).allSatisfy(l->assertThat(l.standardPeriodMinutes()).isEqualTo(5760));
    }

    @Test
    void phoneUsesEligibleCalendarDaysIncludingOffDaysInLeapMonth() {
        var salary=rate(1,"BASE_SALARY",1000,START,null);
        var phone=rate(2,"PHONE_ALLOWANCE",2900,START,null);
        var days=START.plusDays(9).datesUntil(START.plusDays(20)).map(d->day(d,"INTERN",salary,phone)).toList();
        var lines=calculator.calculate(snapshot(days,List.of()),List.of(work(5760)));
        assertThat(total(lines,"PHONE_ALLOWANCE")).isEqualByComparingTo("1100");
        assertThat(total(lines,"BASE_SALARY")).isZero();
    }

    @Test
    void mealUsesActualSecondsAbove240MinutesAndOneTransportPerDayAcrossSlots() {
        var salary=rate(1,"BASE_SALARY",5760,START,null);
        var meal=rate(2,"MEAL_ALLOWANCE",50,START,null);
        var transport=rate(3,"TRANSPORT_ALLOWANCE",20,START,null);
        var dates=List.of(START,START.plusDays(1),START.plusDays(2));
        var days=dates.stream().map(d->day(d,"OFFICIAL",salary,meal,transport)).toList();
        var evidence=new ArrayList<PayrollOfficialWorkCreditService.Credit>();
        for(int i=0;i<3;i++) {
            evidence.add(credit(dates.get(i),120,"7200","MORNING_SHIFT"));
            evidence.add(credit(dates.get(i),120,Integer.toString(7199+i),"AFTERNOON_SHIFT"));
        }
        var fullTime=List.of(new Policy(1,3,1,true,1,1,Instant.EPOCH));
        var work=new PayrollOfficialWorkCreditService.Employee(7,5760,720,evidence);
        var lines=calculator.calculate(snapshot(days,fullTime),List.of(work));
        assertThat(total(lines,"MEAL_ALLOWANCE")).isEqualByComparingTo("50");
        assertThat(total(lines,"TRANSPORT_ALLOWANCE")).isEqualByComparingTo("60");
        assertThatThrownBy(()->calculator.calculate(snapshot(days,List.of()),List.of(work)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("MEAL_FULL_TIME_CONFIGURATION_REQUIRED");
        var excluded=List.of(new Policy(1,3,1,false,1,1,Instant.EPOCH));
        assertThat(total(calculator.calculate(snapshot(days,excluded),List.of(work)),"MEAL_ALLOWANCE")).isZero();
    }

    @Test
    void roundsAtComponentAfterSummingSalarySegments() {
        var cut=START.plusDays(1);
        var days=List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",1,START,cut)),
                day(cut,"OFFICIAL",rate(2,"BASE_SALARY",1,cut,null)));
        var lines=calculator.calculate(snapshot(days,List.of()),List.of(work(3,
                credit(START,1,"60","MORNING_SHIFT"),credit(cut,1,"60","MORNING_SHIFT"))));
        assertThat(lines).extracting(PayrollCalculationLine::amount).containsExactly(BigDecimal.ZERO,BigDecimal.ONE);
        assertThat(total(lines,"BASE_SALARY")).isEqualByComparingTo("1");
    }

    @Test
    void rejectsZeroDenominatorOverlappingRatesAndPartTimeMeal() {
        var salary=rate(1,"BASE_SALARY",1000,START,null);
        var source=snapshot(List.of(day(START,"OFFICIAL",salary,salary)),List.of());
        assertThatThrownBy(()->calculator.calculate(source,List.of(work(0)))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->calculator.calculate(source,List.of(work(5760)))).isInstanceOf(ConflictException.class);
        var partTime=snapshot(List.of(day(START,"PART_TIME",salary,rate(2,"MEAL_ALLOWANCE",10,START,null))),List.of());
        assertThatThrownBy(()->calculator.calculate(partTime,List.of(work(5760))))
                .isInstanceOf(ConflictException.class).hasMessageContaining("PART_TIME_MEAL_EXCLUDED");
    }
}
