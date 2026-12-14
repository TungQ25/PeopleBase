package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.InclusionResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CycleConfigurationRepairDtos {
    private CycleConfigurationRepairDtos() {}

    public record NewCycle(@NotBlank @Size(max = 50) String code,
                           @NotNull @Min(1) @Max(31) Short startDay,
                           @Min(1) @Max(31) Short endDay,
                           @NotNull @Min(0) @Max(1) Short endMonthOffset) {
        @JsonAnySetter public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    /** Reason is required by the command; the read-only preview can omit it. */
    public record RepairRequest(@NotNull @Positive Long issueId, @NotNull LocalDate effectiveTo,
                                @Positive Long cycleId, @Valid NewCycle newCycle,
                                @Size(max = 2000) String reason) {
        @JsonAnySetter public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record AffectedAssignment(Long assignmentId, Long employeeId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
    public record SourceSettings(LocalDate effectiveFrom, LocalDate effectiveTo, Long settingsId, String timezone) {}
    public record RepairPreview(Long issueId, Long assignmentId, Long employeeId, Long scheduleId,
                                LocalDate effectiveFrom, LocalDate effectiveTo, Long cycleId, NewCycle newCycle,
                                InclusionResponse existingInclusion, boolean createsCycle, boolean createsInclusion,
                                List<AffectedAssignment> affectedAssignments, List<SourceSettings> sourceSettings) {}
    public record RepairResponse(RepairPreview configuration, Long cycleId, InclusionResponse inclusion,
                                 String state, String resolution, String resolutionReason,
                                 Long resolvedById, Instant resolvedAt) {}
}
