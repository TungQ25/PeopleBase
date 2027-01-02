package com.peoplebase.api.performance.dto;

import com.peoplebase.api.performance.enums.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public final class KPIFoundationRequests {
    private KPIFoundationRequests() {}

    public record Cycle(@NotBlank @Size(max=50) String code,
            @Min(1) @Max(9998) int year, @Min(1) @Max(12) int month,
            Instant assignmentDeadline, Instant progressCutoff, Instant reviewDeadline,
            @NotNull @Positive Long scoringPolicyId, @NotNull @Positive Long ratingPolicyId,
            @Size(max=64) String version, @NotBlank @Size(max=2000) String reason) {}

    public record Transition(@NotNull PerformanceCycleStatus status, @NotBlank @Size(max=64) String version,
            @NotBlank @Size(max=2000) String reason) {}

    public record Definition(@NotBlank @Size(max=50) String code, @NotBlank @Size(max=150) String name,
            @Size(max=2000) String description, @NotNull KPIMeasurementUnit measurementUnit,
            @NotNull KPIScoringMethod scoringMethod, @NotNull KPIAggregationMethod aggregationMethod,
            @NotNull KPISystemSource systemSource, @DecimalMin(value="0",inclusive=false) @DecimalMax("100") BigDecimal defaultWeightPct,
            @NotNull KPIDefinitionStatus status, @Min(0) int expectedRevision,
            @NotBlank @Size(max=2000) String reason,
            @Size(max=40) String systemMetric,@Size(max=48) String observationRule) {}

    public record PolicyRevision(@Positive int expectedRevision, @NotBlank @Size(max=2000) String reason) {}
    public record Preview(@NotNull KPIScoringMethod method, BigDecimal target, BigDecimal actual,
            Boolean achieved, BigDecimal manualScore) {}
}
