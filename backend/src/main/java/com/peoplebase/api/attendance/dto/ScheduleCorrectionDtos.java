package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.Candidate;

public final class ScheduleCorrectionDtos {
    private ScheduleCorrectionDtos() {}

    public record CorrectSourceRequest(
            @NotNull LocalDate workDate,
            @NotNull @Min(0) Integer expectedRevisionNo,
            @NotEmpty List<@NotNull @Positive Long> expectedStoredShiftIds,
            @NotNull @Positive Long replacementScheduleId,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record SourceCorrectionResponse(
            Long id,
            Long employeeId,
            LocalDate workDate,
            int revisionNo,
            Long anchorShiftId,
            Long scheduleId,
            Long settingsId,
            Long calendarId,
            Long cycleInclusionId,
            List<Candidate> slots,
            List<Long> pendingCorrectionIssueIds) {}

    public record CorrectCalendarRequest(
            @NotNull LocalDate workDate,
            @NotNull @Min(-1) Integer expectedRevisionNo,
            @NotNull Boolean active,
            @NotNull com.peoplebase.api.attendance.enums.CalendarDayType dayType,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record CalendarCorrectionResponse(
            Long calendarId, int revisionNo, List<SourceCorrectionResponse> corrections) {}

    public record InvalidationReference(
            Long id,
            Long resultId,
            Long matchId,
            Long reconciliationRunId,
            Long issueId,
            String issueState,
            boolean blocking) {}

    public record CorrectionHistory(
            Long id,
            LocalDate workDate,
            int revisionNo,
            Integer previousRevisionNo,
            Long anchorShiftId,
            Long scheduleId,
            Long settingsId,
            String timezone,
            Long calendarId,
            String calendarType,
            int calendarRevisionNo,
            Long cycleInclusionId,
            List<Candidate> slots,
            String reason,
            Long createdById,
            Instant createdAt,
            List<InvalidationReference> invalidations) {}
}
