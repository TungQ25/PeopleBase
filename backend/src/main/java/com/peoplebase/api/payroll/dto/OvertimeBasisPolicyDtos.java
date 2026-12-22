package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class OvertimeBasisPolicyDtos {
    private OvertimeBasisPolicyDtos() {}

    public record Register(@NotNull @PositiveOrZero Integer expectedLastVersion,
                           @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                           @NotEmpty @Size(max = 5) List<@NotBlank @Size(max = 30) String> basisComponentCodes,
                           @NotNull @Positive Long decisionAssetId,
                           @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Policy(long id, int versionNo, LocalDate effectiveFrom, LocalDate effectiveTo,
                         List<String> basisComponentCodes,
                         long decisionAssetId, long approvedById, Instant approvedAt) {}
}
