package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;

public final class PayrollPeriodDtos {
    private PayrollPeriodDtos() {}

    public record Summary(long id, String code, String planCode, long policyId, int policyVersionNo,
                          LocalDate startDate, LocalDate endDate, LocalDate payoutTargetDate,
                          PayrollPeriodStatus status, long revision, String displayName) {}

    public record Detail(Summary period, Metadata metadata, PayrollPolicyDtos.Policy policy,
                         WorkCreditPolicyDtos.Policy workCreditPolicy,
                         OvertimeBasisPolicyDtos.Policy overtimeBasisPolicy, boolean metadataEditable) {}

    public record Event(String action, Long actorId, Instant occurredAt, String reason, Long revision) {}

    public record History(Summary period, List<Metadata> revisions, List<Event> events) {}

    public record UpdateMetadata(@NotNull @PositiveOrZero Long expectedRevision,
                                 @NotBlank @Size(max = 150) String displayName,
                                 @Size(max = 1000) String note,
                                 @NotBlank @Size(max = 2000) String reason) {
        public UpdateMetadata {
            if (displayName != null) displayName = displayName.strip();
            if (note != null) note = note.isBlank() ? null : note.strip();
        }

        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Metadata(long periodId, long revision, String displayName, String note,
                           Long changedById, Instant changedAt) {}

    public record Create(@NotBlank @Size(max = 50) String code,
                         @NotNull @Pattern(regexp = "(?!0000)[0-9]{4}-(0[1-9]|1[0-2])") String month,
                         @NotNull @Positive Long policyId,
                         @NotNull LocalDate payoutTargetDate,
                         @NotBlank @Size(max = 2000) String reason) {
        public Create {
            if (code != null) code = code.strip();
        }

        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Created(long id, String code, String planCode, long policyId, int policyVersionNo,
                          LocalDate startDate, LocalDate endDate, LocalDate payoutTargetDate,
                          PayrollPeriodStatus status) {}
}
