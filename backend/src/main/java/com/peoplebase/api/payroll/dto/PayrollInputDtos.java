package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public final class PayrollInputDtos {
    private PayrollInputDtos() {}

    public record EnterDeductions(@NotNull @Positive Long employeeId,
                                  @NotNull @PositiveOrZero Integer expectedLastVersion,
                                  @NotNull @PositiveOrZero BigDecimal bhxhAmount,
                                  @NotNull @PositiveOrZero BigDecimal bhytAmount,
                                  @NotNull @PositiveOrZero BigDecimal bhtnAmount,
                                  @NotNull @PositiveOrZero BigDecimal pitAmount,
                                  @NotBlank @Size(max = 2000) String sourceNote) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record DeductionReceipt(long periodId, long employeeId, int versionNo, boolean confirmed) {}
}
