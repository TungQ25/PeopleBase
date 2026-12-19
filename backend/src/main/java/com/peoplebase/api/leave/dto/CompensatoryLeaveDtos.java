package com.peoplebase.api.leave.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.AnnualEmployee;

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

    public record AccountRow(AnnualEmployee employee, Balance balance) {}
    public record Roster(List<AccountRow> items, int total, int page, int size) {}
    public record PolicyReference(long id, String code, int revisionNo) {}
    public record Policy(PolicyReference reference, String dayContext, LocalDate effectiveFrom,
                         LocalDate effectiveTo, BigDecimal rate, Instant approvedAt) {}
    public record Policies(LocalDate businessDate, List<Policy> items) {}
    public record Movement(BalanceEntry entry, BigDecimal availableBefore, long actorId,
                           Long confirmationId, Long leaveRequestId, PolicyReference policy) {}
    public record Workspace(AnnualEmployee employee, String timezone, Balance balance, List<Movement> history) {}
    public record OtSource(long confirmationId, int versionNo, LocalDate workDate, Instant confirmedAt,
                           PolicyReference policy, BigDecimal rate, BigDecimal confirmedSeconds,
                           String expectedSeconds, String netSeconds, String deltaSeconds,
                           boolean canCredit, boolean canReconcile) {}
}
