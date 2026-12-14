package com.peoplebase.api.leave.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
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
}
