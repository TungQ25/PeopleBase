package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.*;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Day;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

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
    void requiresCompensatoryConsumptionAfterReservation() {
        var valid = new Leave(DATE, AM.slot(), 4, "COMPENSATORY_LEAVE", 3, 3, 0, 9L, 5L, 6L);
        var missing = new Leave(DATE, AM.slot(), 4, "COMPENSATORY_LEAVE", 3, 3, 0, 9L, 5L, null);
        assertThat(match("ABSENT", valid).blockers()).isEmpty();
        assertThat(match("ABSENT", missing).blockers()).containsExactly("COMPENSATORY_LEDGER_MISSING");
    }
}
