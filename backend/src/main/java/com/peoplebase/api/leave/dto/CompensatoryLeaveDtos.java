package com.peoplebase.api.leave.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;

public final class CompensatoryLeaveDtos {
    private CompensatoryLeaveDtos() {}

    public record Credit(@NotNull UUID requestKey, @NotNull @Positive Long confirmationId,
                         @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason)
            implements LeaveRequestDtos.Input {}

    public record Receipt(long postingId, long confirmationId, long entryNo,
                          BigDecimal creditedSeconds, BigDecimal availableSeconds) {}

    public record Balance(long employeeId, BigDecimal availableSeconds, BigDecimal pendingSeconds,
                          BigDecimal usedSeconds) {}
}
