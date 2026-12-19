package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CompensationDtos {
    public record SalarySegment(long assignmentId, LocalDate effectiveFrom, LocalDate effectiveTo,
                                String monthlyRate, int payableMinutes, String amount) {}

    public record SalarySegmentPreview(long employeeId, long periodId, LocalDate startDate, LocalDate endDate,
                                       long workCreditPolicyId, int workCreditPolicyVersion, Integer standardMinutes,
                                       Integer payableMinutes, String amount, List<SalarySegment> segments,
                                       List<String> blockers) {}

    private CompensationDtos() {}

    public enum AllowanceCode {
        MEAL_ALLOWANCE, TRANSPORT_ALLOWANCE, PHONE_ALLOWANCE, POSITION_ALLOWANCE
    }

    public record AllowancePreviewRow(long assignmentId, LocalDate effectiveFrom, LocalDate effectiveTo,
                                      long decisionAssetId, String rate, int units, String amount) {}

    public record AllowancePreview(long employeeId, long periodId, AllowanceCode componentCode,
                                   LocalDate startDate, LocalDate endDate, long workCreditPolicyId,
                                   int workCreditPolicyVersion, Integer divisor, Integer units, String amount,
                                   List<AllowancePreviewRow> assignments, List<String> blockers) {}

    public record Assign(@NotNull @Positive Long employeeId, @Positive Long contractId,
                         @NotNull @PositiveOrZero BigDecimal rate,
                         @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                         @NotNull @Positive Long decisionAssetId,
                         @NotBlank @Size(max = 2000) String reason) {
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

    public record Revise(@NotNull LocalDate expectedFrom, @Valid @NotNull Assign replacement) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Assigned(long id) {}

    public record Assignment(long id, long employeeId, String componentCode, Long contractId, BigDecimal rate,
                             LocalDate effectiveFrom, LocalDate effectiveTo, long decisionAssetId,
                             long decidedById, Instant decidedAt) {}

    public record Event(String action, Long actorId, Instant occurredAt, String reason,
                        LocalDate effectiveTo, Long decisionAssetId, Long successorId) {}

    public record History(Assignment assignment, List<Event> events) {}

    public record WorkspaceFilter(@Positive Long employeeId, @Size(max=150) String search,
                                  String componentCode, LocalDate effectiveOn, @Positive Long beforeId,
                                  @Min(1) @Max(100) Integer limit) {}
    public record EmployeeLabel(long id, String code, String name) {}
    public record WorkspaceRow(Assignment assignment, String rateText, EmployeeLabel employee) {}
    public record Workspace(LocalDate businessDate, long active, long future, List<WorkspaceRow> items, Long nextBeforeId) {}
    public record AssignmentDetail(WorkspaceRow row, List<Event> events, Long predecessorId, boolean canChange,
                                   LocalDate lockedThrough) {}
}
