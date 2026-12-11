package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;

public final class ScheduleChangeDtos {
    private ScheduleChangeDtos() {}

    public record ShiftChangeRequest(
            @NotNull @Positive Long expectedRevisionId,
            @NotNull @Valid ShiftCreateRequest definition) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record ScheduleRevisionRequest(
            @NotNull LocalDate effectiveFrom,
            @NotBlank @Size(max = 150) String name,
            @NotNull @Size(max = 12) List<@NotNull @Valid WorkScheduleDayRequest> days,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record AssignmentChangeRequest(
            @NotNull @Positive Long expectedAssignmentId,
            @NotNull @Positive Long scheduleId,
            @NotNull LocalDate effectiveFrom,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }
}
