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
    public record Reconciliation(long id,long originPeriodId,long originRunId,long employeeId,long targetPeriodId,int revision,
                                 String currency,String sourceFingerprint,BigDecimal originalNet,BigDecimal correctedNet,
                                 BigDecimal signedNetDelta,List<Delta> items,List<String> blockers) {}
}
