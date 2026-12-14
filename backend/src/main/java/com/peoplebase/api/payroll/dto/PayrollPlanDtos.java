package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;

public final class PayrollPlanDtos {
    private PayrollPlanDtos() {}

    public record Assign(@NotNull @Positive Long employeeId, @NotNull @Positive Long sourcePolicyId,
                         @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                         @NotNull @Positive Long decisionAssetId, @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record End(@NotNull @Positive Long employeeId, @NotNull LocalDate expectedFrom,
                      @NotNull LocalDate effectiveTo, @NotNull @Positive Long decisionAssetId,
                      @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Assigned(long id) {}

    public record Assignment(long id, long employeeId, String planCode, long sourcePolicyId,
                             int sourcePolicyVersion, LocalDate effectiveFrom, LocalDate effectiveTo,
                             long createdById, Instant createdAt) {}

    public record Event(String action, Long actorId, Instant occurredAt, String reason,
                        LocalDate effectiveTo, Long decisionAssetId) {}

    public record History(Assignment assignment, List<Event> events) {}

    public record EligibilityDay(LocalDate workDate, Long assignmentId, String participation,
                                 String outcome, List<String> blockers) {}

    public record Eligibility(long periodId, long employeeId, String planCode, long policyId, String outcome,
                              int eligibleDays, List<String> blockers, List<EligibilityDay> days) {}
}
