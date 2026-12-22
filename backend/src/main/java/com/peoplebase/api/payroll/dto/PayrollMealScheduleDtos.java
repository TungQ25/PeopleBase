package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;

public final class PayrollMealScheduleDtos {
    private PayrollMealScheduleDtos() {}

    public record Register(@NotNull @Positive Long scheduleId, @NotNull Boolean fullTime,
                           @NotNull @Positive Long decisionAssetId,
                           @NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }
    public record Policy(long id, long workCreditPolicyId, long scheduleId, boolean fullTime,
                         long decisionAssetId, long approvedById, Instant approvedAt) {}
}
