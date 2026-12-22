package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;

public final class ScheduleGenerationDtos {
    private ScheduleGenerationDtos() {}

    public record GenerateRequest(
            @NotNull LocalDate from,
            @NotNull LocalDate to,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record GeneratedShift(
            Long id,
            LocalDate workDate,
            AttendanceSlot slot,
            Long assignmentId,
            Long shiftRevisionId,
            Long settingsId,
            Long calendarId,
            Long cycleInclusionId,
            boolean created) {}

    public record GenerationResponse(
            Long employeeId, LocalDate from, LocalDate to, List<GeneratedShift> shifts) {}
}
