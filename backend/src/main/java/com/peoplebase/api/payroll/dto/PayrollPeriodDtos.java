package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class PayrollPeriodDtos {
    private PayrollPeriodDtos() {}

    public record Create(@NotBlank @Size(max = 50) String code,
                         @NotNull @Pattern(regexp = "(?!0000)[0-9]{4}-(0[1-9]|1[0-2])") String month,
                         @NotNull @Positive Long policyId,
                         @NotNull LocalDate payoutTargetDate,
                         @NotBlank @Size(max = 2000) String reason) {
        public Create {
            if (code != null) code = code.strip();
        }

        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Created(long id, String code, String planCode, long policyId, int policyVersionNo,
                          LocalDate startDate, LocalDate endDate, LocalDate payoutTargetDate,
                          PayrollPeriodStatus status) {}
}
