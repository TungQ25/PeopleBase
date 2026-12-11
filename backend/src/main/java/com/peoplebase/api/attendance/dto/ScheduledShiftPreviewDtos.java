package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.util.List;

public final class ScheduledShiftPreviewDtos {
    private ScheduledShiftPreviewDtos() {}

    public record PreviewRequest(@NotNull LocalDate from, @NotNull LocalDate to) {
        @JsonAnySetter public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }
    public record Diagnostic(String code, AttendanceSlot slot, Long sourceId) {}
    public record SettingsSource(Long id, String timezone) {}
    public record CalendarSource(Long id, String type) {}
    public record CycleSource(Long cycleId, Long inclusionId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
    public record IssueSource(Long id, Long periodId, String state, boolean blocking, String resolution) {}
    public record EmploymentSource(LocalDate actualJoinDate, Long joinHistoryId, Long statusPeriodId,
                                   String status, Long statusRequestId, Long resignationRequestId, LocalDate approvedLastWorkingDate) {}
    public record RevisionSource(Long id, Integer revisionNo, LocalDate effectiveFrom, LocalDate effectiveTo,
                                 LocalTime startTime, LocalTime endTime, LocalTime checkinFrom, LocalTime checkinTo,
                                 LocalTime checkoutFrom, LocalTime checkoutTo, Short lateGraceMinutes, Short earlyGraceMinutes) {}
    public record Candidate(AttendanceSlot slot, Long shiftId, RevisionSource revision) {}
    public record StoredShift(Long id, AttendanceSlot slot, Integer revisionNo, Long assignmentId, Long scheduleId,
                              Long shiftId, Long shiftRevisionId, Long settingsId, String timezone, Long calendarId,
                              Boolean matchesPreviewSources) {}
    public record DayPreview(LocalDate workDate, String patternContext, Long assignmentId, Long scheduleId,
                             SettingsSource settings, CalendarSource calendar, EmploymentSource employment,
                             List<String> contexts, CycleSource cycle, List<IssueSource> configurationIssues,
                             List<Candidate> candidates, List<StoredShift> storedShifts, List<Diagnostic> diagnostics,
                             Long sourceCorrectionId, int sourceRevisionNo, List<Long> pendingCorrectionIssueIds) {}
    public record SchedulePreview(String mode, Long employeeId, LocalDate from, LocalDate to, Instant checkedAt,
                                  LocalDate businessDate, Long clockSettingsId, String clockTimezone, List<DayPreview> days) {}
}
