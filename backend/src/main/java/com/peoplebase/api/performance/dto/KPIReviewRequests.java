package com.peoplebase.api.performance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.util.List;
import java.math.BigDecimal;

public final class KPIReviewRequests {
    private KPIReviewRequests() {}
    public record Draft(@NotNull @Positive Long employeeId,@NotNull @Positive Long cycleId,@NotBlank @Size(max=2000) String reason){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported Review field: "+name);}
    }
    public record Narrative(@NotBlank @Size(max=64) String version,@Size(max=4000) String reviewerComment,
            @Size(max=4000) String achievement,@Size(max=4000) String improvementArea,@Size(max=4000) String actionPlan,
            @NotBlank @Size(max=2000) String reason){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported narrative field: "+name);}
    }
    public record Results(@NotBlank @Size(max=64) String version,@NotEmpty @Size(max=100) List<@Positive Long> assessmentIds,
            @NotBlank @Size(max=2000) String reason){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported results field: "+name);}
    }
    public record Action(@NotBlank @Size(max=64) String version,@NotBlank @Size(max=24) String action,
            @Size(max=2000) String reason,@NotBlank @Size(max=255) String idempotencyKey,@Positive Long reviewerId){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported Review action field: "+name);}
    }
    public record Assessment(@NotBlank @Size(max=64) String version,@Positive long assignmentId,@Positive int assignmentRevision,
            @Positive long evidenceId,@DecimalMin("0") BigDecimal verifiedActual,Boolean achieved,
            @DecimalMin("0") @DecimalMax("150") BigDecimal manualScore,@DecimalMin("0") @DecimalMax("150") BigDecimal overrideScore,
            @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=255) String idempotencyKey){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported assessment field: "+name);}
    }
    public record SystemEvidence(@NotBlank @Size(max=64) String version,@Positive long assignmentId,@Positive int assignmentRevision,
            @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=255) String idempotencyKey){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported system evidence field: "+name);}
    }
}
