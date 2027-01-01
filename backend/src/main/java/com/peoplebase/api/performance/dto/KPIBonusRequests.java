package com.peoplebase.api.performance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class KPIBonusRequests {
    private KPIBonusRequests() {}
    public record Tier(@NotBlank @Pattern(regexp="[EDCBAS]") String rating,@NotBlank @Size(max=100) String scoreSpan,@NotNull BigDecimal coefficient){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported tier field: "+name);}
    }
    public record PolicyDraft(@Size(max=64) String version,@Positive Long predecessorPolicyId,@Size(max=64) String predecessorVersion,
            @NotBlank @Size(max=50) String code,@Positive long ratingPolicyId,@NotNull BigDecimal baseBonusAmount,
            @NotBlank @Pattern(regexp="VND") String currency,@NotNull Boolean allowDraftCancellation,
            @NotNull LocalDate effectiveFrom,LocalDate effectiveTo,@NotNull @Size(min=6,max=6) List<@NotNull @Valid Tier> tiers,
            @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=255) String idempotencyKey){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported bonus policy field: "+name);}
    }
    public record Action(@NotBlank @Size(max=64) String version,@NotBlank @Size(max=24) String action,
            @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=255) String idempotencyKey){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported bonus action field: "+name);}
    }
    public record Preview(@Positive long reviewVersionId,@NotBlank @Size(max=50) String payoutPeriodCode){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported bonus preview field: "+name);}
    }
    public record Proposal(@Size(max=64) String version,@NotBlank @Size(max=64) String sourceVersion,@Positive long reviewVersionId,@Positive long bonusPolicyId,
            @Positive long tierId,@NotNull BigDecimal proposedAmount,@Size(max=2000) String adjustmentReason,
            @NotBlank @Size(max=50) String payoutPeriodCode,@NotBlank @Size(max=2000) String reason,
            @NotBlank @Size(max=255) String idempotencyKey){
        @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported bonus proposal field: "+name);}
    }
}
