package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.WorkCreditStore.Latest;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.*;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Day;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class WorkCreditSourceTests {
    private static final LocalDate DATE = LocalDate.of(2031, 2, 3);
    private static final Slot AM = new Slot("MORNING_SHIFT", 1, 2L, 1, LocalTime.of(8, 0), LocalTime.NOON, 3L);
    private static final Day DAY = new Day(DATE, 1L, 1L, 1L, 1L, "Asia/Ho_Chi_Minh", null, null, 0,
            null, 0, Pattern.SCHEDULED, List.of(AM), List.of());
    private static final AttendancePayrollSource.Day PIN = new AttendancePayrollSource.Day(
            1, DATE, 1, 2, 1, 1, 5L, null, BigDecimal.ZERO);

    private WorkCreditSourceService.Sources match(String presence, Leave... leaves) {
        var schedule = StandardWorkMinutesService.summarize(DATE, DATE.plusDays(1), List.of(DAY)).days().getFirst();
        var attendance = new Attendance(7, AM.slot(), 2, 3L, presence,
                "ABSENT".equals(presence) ? "NO_ATTENDANCE" : "COMPLETE", null, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, false, null);
        var row = new Row(DATE, 2, 1L, null, 1, 1, attendance);
        return WorkCreditSourceService.match(schedule, List.of(PIN), List.of(row), List.of(leaves), java.util.Map.of());
    }

    @Test
    void requiresEffectiveLeaveOnExactShiftWithoutAttendanceOverlap() {
        var annual = new Leave(DATE, AM.slot(), 4, "ANNUAL_LEAVE", 1, 3, 2, 9L, null, null);
        assertThat(match("ABSENT", annual).blockers()).isEmpty();
        assertThat(match("ABSENT", annual).shifts().getFirst().leave()).isEqualTo(annual);
        var stale = new Leave(DATE, AM.slot(), 4, "ANNUAL_LEAVE", 1, 8, 1, 9L, null, null);
        var ineffective = new Leave(DATE, AM.slot(), 4, "ANNUAL_LEAVE", 1, 3, 2, null, null, null);
        for (var day : List.of(match("ABSENT", stale), match("ABSENT", ineffective),
                match("ATTENDED", annual), match("ABSENT", annual, annual)))
            assertThat(day.blockers()).contains("LEAVE_CONFLICT_OR_HISTORY");
    }

    @Test
    void snapshotKeepsOneAllocationWithBothLeaveAndAttendanceEvidence() {
        for (String type : List.of("ANNUAL_LEAVE", "UNPAID_LEAVE", "COMPENSATORY_LEAVE")) {
            var leave = new Leave(DATE, AM.slot(), 4, type, 3, 3, 2, 9L, 5L, 6L);
            var source = match("ABSENT", leave);
            var credit = PayableWorkMinutesService.credit(source.shifts().getFirst(), 240, false);
            var day = new PayableWorkMinutesService.Day(source, List.of(credit), credit.minutes(), List.of());
            assertThat(PayrollWorkCreditSnapshotService.allocations(day)).singleElement().satisfies(a -> {
                assertThat(a.reason()).isEqualTo(type);
                assertThat(a.payableMinutes()).isEqualTo("UNPAID_LEAVE".equals(type) ? 0 : 240);
                assertThat(a.evidence().leave()).isEqualTo(leave);
                assertThat(a.evidence().attendance().resultId()).isEqualTo(7);
            });
            var captured=new PayrollWorkCreditSnapshotService.Day(DAY,PIN,PayrollWorkCreditSnapshotService.Origin.BASE,
                    PayrollWorkCreditSnapshotService.allocations(day));
            var official=new PayrollOfficialWorkCreditService().calculate(officialSnapshot(captured,credit.minutes()));
            assertThat(official.getFirst().payableMinutes()).isEqualTo("UNPAID_LEAVE".equals(type) ? 0 : 240);
            assertThat(official.getFirst().credits()).singleElement().satisfies(c->assertThat(c.allocation().evidence().leave()).isEqualTo(leave));
        }
    }

    @Test
    void snapshotPinsCorrectedRunAndAcceptedDecisionWithoutInventingScheduledShift() {
        var corrected = new Slot(AM.slot(), 1, 2L, 1, AM.start(), AM.end(), null);
        var pattern = new Day(DATE, 1L, 1L, 1L, 1L, DAY.timezone(), null, null, 0,
                8L, 1, Pattern.SCHEDULED, List.of(corrected), List.of());
        var schedule = StandardWorkMinutesService.summarize(DATE, DATE.plusDays(1), List.of(pattern)).days().getFirst();
        var pin = new AttendancePayrollSource.Day(1, DATE, 1, 2, 1, 1, null, 5L, BigDecimal.ZERO);
        var attendance = new Attendance(7, AM.slot(), 2, null, "INCOMPLETE", "INCOMPLETE", null, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, false, 11L);
        var decision = new Latest(9, DATE, AM.slot(), 2, 2, "CORRECTED", 7, 11, 90, true);
        var source = WorkCreditSourceService.match(schedule, List.of(pin),
                List.of(new Row(DATE, 2, 1L, 8L, 1, 1, attendance)), List.of(), Map.of(AM.slot(), decision));
        var credit = PayableWorkMinutesService.credit(source.shifts().getFirst(), 240, false);
        var day = new PayableWorkMinutesService.Day(source, List.of(credit), 90, List.of());
        var result = new WorkCreditSourceService.Result(1, null, 240, List.of(source), Map.of(), List.of());
        var preview = new PayableWorkMinutesService.Preview(result, List.of(day), 90, List.of());
        var work = PayrollWorkCreditSnapshotService.capture(1, DATE, DATE, Set.of(DATE), preview);
        var captured = work.days().getFirst();
        assertThat(captured.origin()).isEqualTo(PayrollWorkCreditSnapshotService.Origin.CORRECTED);
        assertThat(captured.finalized().correctedRunId()).isEqualTo(5);
        var allocation = captured.allocations().getFirst();
        assertThat(allocation.slot().scheduledShiftId()).isNull();
        assertThat(allocation.evidence().decision().id()).isEqualTo(9);
        assertThat(allocation.evidence().lastRevision()).isEqualTo(2);
        assertThat(allocation.payableMinutes()).isEqualTo(90);
        var official=new PayrollOfficialWorkCreditService().calculate(officialSnapshot(captured,90));
        assertThat(official.getFirst().credits()).singleElement().satisfies(c->{
            assertThat(c.day().origin()).isEqualTo(PayrollWorkCreditSnapshotService.Origin.CORRECTED);
            assertThat(c.allocation().evidence().decision().id()).isEqualTo(9);
        });
        assertThatThrownBy(()->new PayrollOfficialWorkCreditService().calculate(officialSnapshot(captured,91)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> PayrollWorkCreditSnapshotService.capture(1, DATE, DATE, Set.of(), preview))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> PayrollWorkCreditSnapshotService.capture(1, DATE, DATE.plusDays(1), Set.of(DATE), preview))
                .isInstanceOf(ConflictException.class);
    }

    private PayrollCalculationSnapshot officialSnapshot(PayrollWorkCreditSnapshotService.Day source,int payable) {
        var start=DATE.withDayOfMonth(1);
        var end=start.plusMonths(1);
        var days=start.datesUntil(end).map(date->{
            if(date.equals(DATE)) return source;
            var off=new Day(date,1L,1L,1L,1L,"Asia/Ho_Chi_Minh",null,null,0,null,0,Pattern.OFF,List.of(),List.of());
            return new PayrollWorkCreditSnapshotService.Day(off,null,null,List.of());
        }).toList();
        var person=new PayrollEmployeeSnapshotService.Day(1,DATE,1,
                new com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Placement(1,1L,1L,1,"STAFF","E1","REGULAR",start),
                1,1,new com.peoplebase.api.payroll.repository.PayrollContractStore.Contract(1,1,"FIXED_TERM","ACTIVE",start,null,null),List.of());
        return new PayrollCalculationSnapshot(2,"FEB",start,end.minusDays(1),
                new PayrollEmployeeSnapshotService.Policy(1,"A",1,1,1,1,1,1),List.of(person),
                List.of(new PayrollWorkCreditSnapshotService.Employee(1,240,payable,days)),List.of(),List.of(),List.of(),List.of());
    }

    @Test
    void requiresCompensatoryConsumptionAfterReservation() {
        var valid = new Leave(DATE, AM.slot(), 4, "COMPENSATORY_LEAVE", 3, 3, 0, 9L, 5L, 6L);
        var missing = new Leave(DATE, AM.slot(), 4, "COMPENSATORY_LEAVE", 3, 3, 0, 9L, 5L, null);
        assertThat(match("ABSENT", valid).blockers()).isEmpty();
        assertThat(match("ABSENT", missing).blockers()).containsExactly("COMPENSATORY_LEDGER_MISSING");
    }
}
