package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import jakarta.validation.constraints.*;
import java.time.Instant;

public final class PayrollInputLockDtos {
    private PayrollInputLockDtos() {}

    public record Change(@NotNull @PositiveOrZero Integer expectedVersion,
                         @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ.");
        }
    }

    public record Receipt(long periodId, PayrollPeriodStatus status, long snapshotId, int version,
                          Instant firstLockedAt) {}
}
