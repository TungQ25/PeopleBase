package com.peoplebase.api.leave.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.UUID;
import java.util.List;

public final class LeaveBalanceDtos {
    private LeaveBalanceDtos() {}

    public interface Command {
        UUID requestKey();
        String reason();

        @JsonAnySetter
        default void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Open(@NotNull UUID requestKey, @NotBlank @Size(max=2000) String reason) implements Command {}

    /** Counts are HR-verified half-day units for the full normal month and eligible work respectively. */
    public record Accrue(@NotNull UUID requestKey, @NotNull LocalDate month,
            @Positive @DecimalMax("31") BigDecimal scheduledDays,
            @PositiveOrZero @DecimalMax("31") BigDecimal qualifyingDays,
            @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record Adjust(@NotNull UUID requestKey, @NotNull LocalDate businessDate,
            @NotNull @Digits(integer=8, fraction=2) BigDecimal days, @NotNull @Positive Long evidenceAssetId,
            @NotBlank @Size(max=2000) String reason) implements Command {}

    public record Reverse(@NotNull UUID requestKey, @NotNull @Positive Long entryNo,
            @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record Carry(@NotNull UUID requestKey, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record Decision(UUID requestKey, long entitlementId, LocalDate basisDate, String outcome,
                           Long entryNo, BigDecimal available) {}
    public record Issue(String operation, LocalDate basisDate, String code) {}
    public record Balance(long entitlementId, LocalDate yearStart, LocalDate nextYearStart,
            BigDecimal entitled, BigDecimal carryForward, BigDecimal adjustment, BigDecimal pending,
            BigDecimal priorYearPendingReserve, BigDecimal used, BigDecimal available,
            boolean closed, List<Issue> issues) {}

    public record AnnualEmployee(long id, String code, String name) {}
    public record AnnualRow(AnnualEmployee employee, Balance balance) {}
    public record AnnualRoster(List<AnnualRow> items, int total, int page, int size, LocalDate businessDate) {}
    public record AnnualPolicy(String code, String name, int revisionNo, LocalDate basisDate) {}
    public record AnnualEntry(long entryNo, String kind, LocalDate businessDate, Instant recordedAt,
            BigDecimal amount, BigDecimal availableBefore, BigDecimal availableAfter, Long reversedEntry,
            boolean correction, long actorId, String reason) {}
    public record AnnualOpening(long actorId, Instant recordedAt, String reason) {}
    public record AnnualWorkspace(AnnualEmployee employee, LocalDate businessDate, String timezone, LocalDate yearStart,
            LocalDate nextYearStart, AnnualPolicy policy, String initializationBlocker, boolean canAdjust,
            Balance balance, List<AnnualEntry> entries, AnnualOpening opening) {}
}
