package com.peoplebase.api.payroll.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public final class PayrollCorrectionDtos {
    private PayrollCorrectionDtos() {}
    public record Detect(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedRevision,
                         @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record SourceChange(String kind,Long employeeId,Long referenceId,String code) {}
    public record Detection(UUID requestKey,long periodId,long revision,Long snapshotId,Long runId,
                            String stage,String fingerprint,List<SourceChange> changes) {}
    public record Open(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedRevision,
                       @NotNull @Positive Integer expectedSnapshotVersion,@Positive Integer expectedRunVersion,
                       @NotBlank @Pattern(regexp="[a-f0-9]{64}") String expectedFingerprint,
                       @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Opening(UUID requestKey,long periodId,long oldSnapshotId,Long oldRunId,long revision) {}
    public record RateChange(@Positive long compensationId,@NotNull LocalDate from,@NotNull LocalDate toExclusive,
                             @NotNull @DecimalMin("0") @Digits(integer=18,fraction=0) BigDecimal rate) implements PayrollRunDtos.Input {}
    public record Reconcile(@NotNull UUID requestKey,@Positive long employeeId,@Positive int originRunVersion,
                            @Positive long targetPeriodId,@PositiveOrZero int expectedPreviousRevision,
                            @NotNull @Size(max=100) List<@NotNull @Valid RateChange> rates,
                            @Positive long evidenceAssetId,@NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Delta(int number,String component,String direction,List<Long> originalItemIds,
                        BigDecimal originalAmount,BigDecimal correctedAmount,BigDecimal signedDelta) {}
    public record SourceVersion(String kind,long sourceId,long originalVersionId,int originalVersion,
                                long correctedVersionId,int correctedVersion,Long originalPostingId,
                                Long correctedPostingId,String outcome) {}
    public record CorrectionBasis(long evidenceAssetId,List<RateChange> rates,List<SourceVersion> sources) {}
    public record Reconciliation(long id,long originPeriodId,long originRunId,long employeeId,long targetPeriodId,int revision,
                                 String currency,String sourceFingerprint,BigDecimal originalNet,BigDecimal correctedNet,
                                 BigDecimal signedNetDelta,List<Delta> items,CorrectionBasis basis,List<String> blockers) {}
    public record Handover(@NotNull UUID requestKey,@Positive long reconciliationId,
                           @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record HandoverCandidate(long reconciliationId,int revision,long originPeriodId,long originRunId,long originSnapshotId,
                                    long employeeId,long targetPeriodId,String sourceFingerprint,BigDecimal signedNetDelta,
                                    List<String> requiredReviews,Long existingPacketId) {}
    public record HandoverLine(int number,String component,String direction,List<Long> originalItemIds,
                               BigDecimal cumulativeDelta,BigDecimal recognizedDelta,BigDecimal remainingDelta) {}
    public record Packet(long id,long reconciliationId,int revision,long originPeriodId,long originRunId,long originSnapshotId,
                         long payslipId,long employeeId,long targetPeriodId,String currency,String sourceFingerprint,
                         BigDecimal originalNet,BigDecimal correctedNet,BigDecimal remainingNetDelta,
                         List<HandoverLine> items,CorrectionBasis basis,List<String> requiredReviews) {}
    public record FinanceReceipt(@NotNull UUID requestKey,@NotBlank @Pattern(regexp="[a-f0-9]{64}") String sourceFingerprint,
                                 @NotNull @Size(max=100) List<@NotNull @Positive Long> adjustmentIds,
                                 @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Adjustment(long id,String status,BigDecimal signedAmount,long originItemId,Long postedRunId,Long postedItemId) {}
    public record FinanceState(boolean received,String status,BigDecimal outstanding,String settlementStatus,List<Adjustment> adjustments) {}
    public record Delivery(Packet packet,FinanceState finance) {}
}
