package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.InclusionResponse;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;

public final class CycleCoverageDtos {
    private CycleCoverageDtos() {}

    public record CoverageRequest(
            @NotNull @Positive Long scheduleId,
            @NotNull LocalDate from,
            @NotNull LocalDate to,
            @Positive Long cycleId,
            @Valid NewCycle newCycle,
            @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record CoveragePreview(
            Long scheduleId,
            LocalDate from,
            LocalDate to,
            Long cycleId,
            NewCycle newCycle,
            boolean createsCycle,
            List<AffectedAssignment> affectedAssignments,
            List<SourceSettings> sourceSettings) {}

    public record CoverageResponse(
            CoveragePreview configuration, Long cycleId, InclusionResponse inclusion) {}
}
