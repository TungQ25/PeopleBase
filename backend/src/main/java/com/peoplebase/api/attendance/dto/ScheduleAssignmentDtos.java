package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ScheduleAssignmentDtos {
    private ScheduleAssignmentDtos() {}

    public record AssignmentCreateRequest(@NotNull @Positive Long scheduleId, @NotNull LocalDate effectiveFrom,
                                          @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record ConfigurationIssueResponse(Long id, Long periodId, String state, Boolean blocking,
                                              String details, Long createdById, Instant createdAt,
                                              String resolution, Long resolvedById, Instant resolvedAt) {}

    public record AssignmentResponse(Long id, Long employeeId, Long scheduleId, LocalDate effectiveFrom,
                                     LocalDate effectiveTo, String reason, Long createdById, Instant createdAt,
                                     List<ConfigurationIssueResponse> configurationIssues) {}

    public record RosterEntry(Long employeeId, String employeeCode, String fullName,
                              Long scheduleId, LocalDate effectiveFrom, LocalDate effectiveTo) {}

    public record RosterPage(List<RosterEntry> items, int total, int page, int size,
                             LocalDate businessDate, LocalDate effectiveOn) {}
}
