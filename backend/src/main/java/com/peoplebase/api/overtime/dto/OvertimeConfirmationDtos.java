package com.peoplebase.api.overtime.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class OvertimeConfirmationDtos {
    private OvertimeConfirmationDtos() {}

    public enum Operation { CONFIRM, CONFIRM_NO_OVERTIME, UNCONFIRM }

    public record Command(@NotNull UUID requestKey, @NotNull Operation operation,
                          @NotNull @PositiveOrZero Integer expectedVersion, @NotNull @Positive Long calculationId,
                          Instant start, Instant end, @Positive Long evidenceAssetId,
                          @NotBlank @Size(max=2000) String reason) implements OvertimePolicyDtos.Input {}

    public record Result(long detailId, int version, String status, boolean overdue, Long limitIssueId) {}
}
