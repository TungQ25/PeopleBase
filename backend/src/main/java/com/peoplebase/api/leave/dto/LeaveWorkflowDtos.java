package com.peoplebase.api.leave.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public final class LeaveWorkflowDtos {
    private LeaveWorkflowDtos() {}

    public enum Operation { APPROVE, REJECT, WITHDRAW, REQUEST_CANCEL, REROUTE }

    public record Command(@NotNull UUID requestKey, @NotNull @PositiveOrZero Long expectedVersion,
                          @NotNull Operation operation, @Positive Long alternateAccountId,
                          @NotBlank @Size(max=2000) String reason) implements LeaveRequestDtos.Input {}

    public record Result(long workflowId, long originalRequestId, String status, long version,
                         String originalStatus, long originalVersion) {}
}
