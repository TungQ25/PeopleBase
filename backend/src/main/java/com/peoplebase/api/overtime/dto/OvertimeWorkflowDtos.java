package com.peoplebase.api.overtime.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public final class OvertimeWorkflowDtos {
    private OvertimeWorkflowDtos() {}

    public enum Operation { APPROVE, REJECT, WITHDRAW, CANCEL }

    public record Command(@NotNull UUID requestKey, @NotNull @PositiveOrZero Long expectedVersion,
                          @NotNull Operation operation, @NotBlank @Size(max=2000) String reason)
            implements OvertimePolicyDtos.Input {}

    public record Result(long requestId, long version, String status, Long decisionId, Long issueId) {}
}
