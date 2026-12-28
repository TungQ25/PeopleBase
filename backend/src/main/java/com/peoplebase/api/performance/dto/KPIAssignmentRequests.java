package com.peoplebase.api.performance.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import com.peoplebase.api.performance.enums.KPIAssignmentStatus;
import com.fasterxml.jackson.annotation.JsonAnySetter;

public final class KPIAssignmentRequests {
    private KPIAssignmentRequests() {}
    public record Draft(@NotNull @Positive Long employeeId,@NotNull @Positive Long cycleId,
            @NotNull @Positive Long definitionId,@DecimalMin("0") BigDecimal targetValue,
            @NotNull @DecimalMin(value="0",inclusive=false) @DecimalMax("100") BigDecimal weightPct,
            @NotNull LocalDate effectiveDate,@NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported Assignment field: "+name);}
    }
    public record Revision(@Min(0) int expectedRevision,@NotBlank @Size(max=64) String version,
            @NotNull @Positive Long definitionId,@DecimalMin("0") BigDecimal targetValue,
            @NotNull @DecimalMin(value="0",inclusive=false) @DecimalMax("100") BigDecimal weightPct,
            @NotNull LocalDate effectiveDate,@NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported revision field: "+name);}
    }
    public record Transition(@NotNull KPIAssignmentStatus status,@NotBlank @Size(max=64) String version,
            @NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported transition field: "+name);}
    }
    public record Progress(@Positive int assignmentRevision,@NotBlank @Size(max=64) String version,
            @NotNull @DecimalMin("0") BigDecimal reportedActual,@NotNull Instant observedAt,
            @Size(max=2000) String note,@NotBlank @Size(max=255) String idempotencyKey,
            @Size(max=20) List<@Positive Long> evidenceIds) {
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported Progress field: "+name);}
    }
}
