package com.peoplebase.api.leave.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;

public final class CompensatoryLeaveDtos {
    private CompensatoryLeaveDtos() {}

    public record Adjustment(@NotNull UUID requestKey, @NotNull @Positive Long sourceEntry,
                             @NotNull @Digits(integer=18,fraction=12) BigDecimal deltaSeconds,
                             @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason)
            implements LeaveRequestDtos.Input {}

    public record AdjustmentReceipt(long entryNo, long sourceEntry, BigDecimal deltaSeconds,
                                    BigDecimal availableSeconds) {}

    public record Credit(@NotNull UUID requestKey, @NotNull @Positive Long confirmationId,
                         @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason)
            implements LeaveRequestDtos.Input {}

    public record Receipt(long postingId, long confirmationId, long entryNo,
                          BigDecimal creditedSeconds, BigDecimal availableSeconds) {}

    public record Balance(long employeeId, BigDecimal availableSeconds, BigDecimal pendingSeconds,
                          BigDecimal usedSeconds) {}

    public record Reconcile(@NotNull UUID requestKey, @NotNull @Positive Long confirmationId,
                            @NotNull @DecimalMin("0") @Digits(integer=18,fraction=12) BigDecimal expectedNetSeconds,
                            @NotNull @Digits(integer=18,fraction=12) BigDecimal deltaSeconds,
                            @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason)
            implements LeaveRequestDtos.Input {}
    public record Reconciliation(java.util.UUID requestKey, long confirmationId, Long entryNo,
                                 BigDecimal deltaSeconds, BigDecimal availableSeconds) {}
    public record ReconciliationSource(long confirmationId, BigDecimal expectedSeconds, BigDecimal netSeconds,
                                       BigDecimal deltaSeconds, BigDecimal availableSeconds, BigDecimal usedSeconds) {}
}
