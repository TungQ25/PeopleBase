package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;

public final class WorkCreditPolicyDtos {
    private WorkCreditPolicyDtos() {}

    public record Register(@NotNull @PositiveOrZero Integer expectedLastVersion,
                           @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                           @NotNull @Positive Long decisionAssetId,
                           @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Policy(long id, int versionNo, LocalDate effectiveFrom, LocalDate effectiveTo,
                         long decisionAssetId, long approvedById, Instant approvedAt) {}
}
