package com.peoplebase.api.payroll.finance;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Strict Finance command contracts. Net, balances, approval actor and calculated delta are server-owned. */
public final class FinanceRequests {
    private FinanceRequests() {}
    public interface Strict {
        @JsonAnySetter default void unknown(String name,Object ignored){throw new IllegalArgumentException("Unsupported Finance field: "+name);}
    }
    public record Instruction(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotBlank @Pattern(regexp="BANK_TRANSFER|CASH") String method,@Positive Long destinationAssetId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Payment(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,@Positive long instructionId,
        @NotBlank @Pattern(regexp="PENDING|SUCCESS|FAILED") String status,@NotNull BigDecimal amount,
        @NotNull LocalDate paymentDate,@NotBlank @Size(max=255) String reference,@Positive Long evidenceAssetId,
        @Size(max=2000) String partialReason,@Positive Long precedingAttemptId,@Positive Long retryOfFailedId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Reversal(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotNull LocalDate paymentDate,@NotBlank @Size(max=255) String reference,@Positive long evidenceAssetId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Reconciliation(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,@Positive long evidenceAssetId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record AdjustmentDraft(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,@Positive long handoverId,
        @NotBlank @Pattern(regexp="[a-f0-9]{64}") String quoteVersion,@Positive long evidenceAssetId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Decision(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotBlank @Pattern(regexp="SUBMIT|APPROVE|REJECT") String action,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record CloseException(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotNull LocalDate supplementaryExpectedDate,@Positive long responsibleAccountId,@Positive long evidenceAssetId,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Close(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotBlank @Size(max=2000) String reason,@NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record Delivery(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,@Positive int documentRevision,
        @NotBlank @Size(max=255) String recipientReference,@NotBlank @Size(max=2000) String reason,
        @NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
    public record DeliveryReceipt(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
        @NotBlank @Size(max=255) String receiptReference,@NotBlank @Size(max=2000) String reason,
        @NotBlank @Size(max=100) String idempotencyKey) implements Strict {}
}
