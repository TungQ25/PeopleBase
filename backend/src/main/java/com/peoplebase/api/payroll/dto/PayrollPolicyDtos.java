package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;

public final class PayrollPolicyDtos {
    private PayrollPolicyDtos() {}

    public record EffectiveSummary(LocalDate businessDate, int count) {}

    public record Register(@NotBlank @Size(max = 50) String planCode,
                           @NotNull @PositiveOrZero Integer expectedLastVersion,
                           @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                           @NotNull @Positive Long workCreditPolicyId,
                           @NotNull @Positive Long overtimeBasisPolicyId,
                           @NotNull @Positive Long decisionAssetId,
                           @NotBlank @Size(max = 2000) String reason) {
        public Register {
            if (planCode != null) planCode = planCode.strip();
        }

        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Policy(long id, String planCode, int versionNo, LocalDate effectiveFrom, LocalDate effectiveTo,
                         String currency, String roundingRule, long workCreditPolicyId, long overtimeBasisPolicyId,
                         long decisionAssetId, long approvedById, Instant approvedAt) {}
}
