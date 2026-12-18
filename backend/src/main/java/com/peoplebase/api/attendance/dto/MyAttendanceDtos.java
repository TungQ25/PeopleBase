package com.peoplebase.api.attendance.dto;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Result;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.DayResult;

public final class MyAttendanceDtos {
    private MyAttendanceDtos() {}
    public record Period(long id, LocalDate startDate, LocalDate endDate, String state) {}
    public record Shift(String slot, Long scheduledShiftId, Long shiftRevisionId,
                        LocalTime startTime, LocalTime endTime) {}
    public record Day(LocalDate workDate, String scheduleName, LocalDate assignedFrom,
                      Long sourceCorrectionId, List<Shift> shifts, List<String> contexts,
                      List<String> diagnostics, DayResult attendance, String patternContext) {}
    /** Metrics describe current calculated shifts only, never payable work credit. */
    public record Summary(long calculatedDays, long unavailableDays, Long attendedShifts,
                          BigDecimal normalWorkingSeconds, Long violationShifts, Long incompleteShifts) {}
    public record Overview(long employeeId, LocalDate businessDate, String timezone, Instant observedAt,
                           LocalDate from, LocalDate to, List<Period> periods, Summary summary,
                           List<Day> days, Day today) {}
    public record CheckinReadiness(boolean ready, List<String> blockers, Long activeDeviceId) {}
    public record MissingEvent(String eventType, boolean available, String reason) {}
    public record MissingShift(long scheduledShiftId, String slot, LocalTime startTime, LocalTime endTime,
                               LocalTime checkinFrom, LocalTime checkinTo, LocalTime checkoutFrom, LocalTime checkoutTo,
                               List<MissingEvent> events) {}
    public record MissingOptions(LocalDate workDate, String timezone, String utcOffset, LocalDate cutoffDate,
                                 Long sourceCorrectionId, List<String> blockers, List<MissingShift> shifts) {}

    public static Summary summarize(List<Day> days) {
        var calculated = days.stream().filter(d -> d.attendance() != null
                && "CALCULATED".equals(d.attendance().status()) && d.attendance().calculation() != null).toList();
        var results = calculated.stream().flatMap(d -> d.attendance().calculation().results().stream()).toList();
        boolean available = !calculated.isEmpty();
        BigDecimal seconds = results.stream().map(Result::normalWorkingSeconds).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // Unknown working duration must not be silently replaced by zero.
        boolean durationKnown = results.stream().allMatch(r -> r.normalWorkingSeconds() != null);
        return new Summary(calculated.size(), days.size() - calculated.size(),
                available ? results.stream().filter(r -> "ATTENDED".equals(r.presence())).count() : null,
                available && durationKnown ? seconds : null,
                available ? results.stream().filter(r -> r.lateViolation() || r.earlyLeaveViolation()).count() : null,
                available ? results.stream().filter(r -> "INCOMPLETE".equals(r.completion())).count() : null);
    }
}
