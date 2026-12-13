package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class PayrollPlanDtos {
    private PayrollPlanDtos() {}

    public record Assign(@NotNull @Positive Long employeeId, @NotNull @Positive Long sourcePolicyId,
                         @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                         @NotNull @Positive Long decisionAssetId, @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record End(@NotNull @Positive Long employeeId, @NotNull LocalDate expectedFrom,
                      @NotNull LocalDate effectiveTo, @NotNull @Positive Long decisionAssetId,
                      @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Assigned(long id) {}
}
