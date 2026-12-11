package com.peoplebase.api.attendance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AttendanceCycleDtos {
    private AttendanceCycleDtos() {}

    public record InclusionCreateRequest(@NotNull @Positive Long scheduleId,
                                         @NotNull LocalDate effectiveFrom, LocalDate effectiveTo) {}

    public record CycleCreateRequest(
            @NotBlank @Size(max = 50) String code,
            @NotNull @Min(1) @Max(31) Short startDay,
            @Min(1) @Max(31) Short endDay,
            @NotNull @Min(0) @Max(1) Short endMonthOffset,
            @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
            @NotEmpty List<@NotNull @Valid InclusionCreateRequest> inclusions,
            @NotBlank @Size(max = 2000) String reason) {}

    public record InclusionResponse(Long id, Long scheduleId, LocalDate effectiveFrom, LocalDate effectiveTo) {}

    public record CycleResponse(Long id, String code, Integer revisionNo, Short startDay, Short endDay,
                                Short endMonthOffset, LocalDate effectiveFrom, LocalDate effectiveTo,
                                Long organizationSettingsId, String businessTimezone, Long createdById,
                                Instant createdAt, List<InclusionResponse> inclusions) {}
}
