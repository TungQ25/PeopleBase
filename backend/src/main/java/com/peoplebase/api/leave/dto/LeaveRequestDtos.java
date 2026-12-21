package com.peoplebase.api.leave.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public final class LeaveRequestDtos {
    private LeaveRequestDtos() {}

    public enum Type { ANNUAL_LEAVE, UNPAID_LEAVE, COMPENSATORY_LEAVE }
    public enum Unit { MORNING_SHIFT, AFTERNOON_SHIFT, DAY }

    public interface Input {
        @JsonAnySetter
        default void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Detail(@NotNull LocalDate date, @NotNull Unit unit) implements Input {}
    public record Correction(@NotNull UUID requestKey, @NotNull @PositiveOrZero Long expectedRevision,
                             @NotNull @Positive Long sourceShiftId, @NotNull @Valid Detail replacement,
                             @NotNull @Positive Long evidenceAssetId, @NotBlank @Size(max=2000) String reason)
            implements Input {}
    public record Revision(long revision, long beforeShiftId, long afterShiftId, Detail before, Detail after,
                           java.time.Instant recordedAt, String reason) {}
    public record Draft(@NotNull UUID requestKey, @PositiveOrZero Long expectedVersion,
            @NotNull Type leaveType, @NotBlank @Size(max=2000) String reason,
            @NotEmpty @Size(max=124) List<@NotNull @Valid Detail> details) implements Input {}
    public record Submit(@NotNull UUID requestKey, @NotNull @PositiveOrZero Long expectedVersion) implements Input {}

    public record RequestView(long id, String requestCode, long employeeId, Type leaveType, String reason,
            String status, long version, List<Detail> details, BigDecimal requestedDays, List<String> warnings) {}
}
