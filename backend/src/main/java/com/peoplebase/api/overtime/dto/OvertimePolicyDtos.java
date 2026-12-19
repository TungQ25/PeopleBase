package com.peoplebase.api.overtime.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.overtime.enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class OvertimePolicyDtos {
    private OvertimePolicyDtos() {}

    public interface Input {
        @JsonAnySetter
        default void unknown(String name, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + name);
        }
    }

    public record Limits(@NotNull @PositiveOrZero Integer normalDayMinutes,
                         @NotNull @PositiveOrZero Integer scheduledDayOffMinutes,
                         @NotNull @PositiveOrZero Integer holidayMinutes,
                         @NotNull @PositiveOrZero Integer weekMinutes,
                         @NotNull @PositiveOrZero Integer attendanceCycleMinutes,
                         @PositiveOrZero @Max(2400) Integer calendarMonthMinutes,
                         @PositiveOrZero @Max(18000) Integer yearMinutes,
                         @Positive Long evidenceAssetId) implements Input {}

    public record Window(@NotNull @Positive Long scheduleId, @NotNull OvertimeDayContext dayContext,
                         @NotNull OvertimeCompensationType compensationType,
                         @NotNull LocalTime startTime, @NotNull LocalTime endTime,
                         @Positive @Digits(integer=8,fraction=12) BigDecimal paidMultiplier) implements Input {}

    public record Conversion(@NotNull OvertimeDayContext dayContext,
                             @NotNull @Positive @Digits(integer=8,fraction=12) BigDecimal creditMinutesPerOtMinute,
                             @NotNull @Positive Long evidenceAssetId) implements Input {}

    public record Publish(@NotNull UUID requestKey, @Positive Long previousPolicyId,
                          @NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.-]{0,49}") String code,
                          @NotBlank @Size(max=150) String name, @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                          @NotNull @PositiveOrZero Integer backdateDays,
                          @NotNull @PositiveOrZero Integer confirmationDeadlineMinutes,
                          @NotNull @Positive Integer maxDetails, @Positive Integer minDetailMinutes,
                          @NotNull @Valid Limits limits, @NotEmpty List<@NotNull @Valid Window> windows,
                          @NotNull @Size(max=3) List<@NotNull @Valid Conversion> conversions,
                          @NotBlank @Size(max=2000) String reason) implements Input {}

    public record Close(@NotNull UUID requestKey, @NotNull LocalDate effectiveTo,
                        @NotBlank @Size(max=2000) String reason) implements Input {}

    public record WindowView(long id, Window window, Long compensatoryPolicyId, BigDecimal creditMinutesPerOtMinute,
                             String paidMultiplierText, String conversionRateText) {
        public WindowView {
            paidMultiplierText = decimalText(window.paidMultiplier());
            conversionRateText = decimalText(creditMinutesPerOtMinute);
        }

        private static String decimalText(BigDecimal value) {
            return value==null ? null : value.stripTrailingZeros().toPlainString();
        }
    }
    public record PolicySchedule(long id, String code, String name, int revision, LocalDate availableFrom) {}
    public record PolicyContext(LocalDate businessDate, List<PolicySchedule> schedules) {}
    public record Policy(long id, String code, int revision, String name, LocalDate effectiveFrom, LocalDate effectiveTo,
                         int backdateDays, int confirmationDeadlineMinutes, int maxDetails, Integer minDetailMinutes,
                         Limits limits, List<WindowView> windows, Instant approvedAt) {}
}
