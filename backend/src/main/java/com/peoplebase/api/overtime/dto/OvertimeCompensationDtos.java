package com.peoplebase.api.overtime.dto;

import com.peoplebase.api.overtime.enums.OvertimeCompensationType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;

public final class OvertimeCompensationDtos {
    private OvertimeCompensationDtos() {}

    public enum Operation { POST_PAID, REVERSE_PAID, ACKNOWLEDGE_LIMIT, CORRECT_TYPE }

    public record Command(@NotNull UUID requestKey, @NotNull Operation operation,
                          @NotEmpty List<@NotNull @Positive Long> confirmationIds,
                          OvertimeCompensationType targetType, @Positive Long issueId,
                          @NotBlank @Size(max=2000) String reason) implements OvertimePolicyDtos.Input {}
    public record Benefit(long detailId, long confirmationId, int version, OvertimeCompensationType type,
                          BigDecimal confirmedSeconds, long windowId, BigDecimal paidMultiplier,
                          Long conversionPolicyId, BigDecimal creditSeconds, BigDecimal creditDeltaSeconds,
                          Long postingId, Long reversalId, boolean blocked) {}
    public record Result(long requestId, List<Benefit> benefits) {}
}
