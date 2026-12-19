package com.peoplebase.api.leave.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.leave.entity.LeaveType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class LeavePolicyDtos {
    private LeavePolicyDtos() {}

    private interface Command {
        @JsonAnySetter
        default void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record TypeChange(@NotBlank @Size(max=150) String name, @Size(max=2000) String description,
            @NotNull LeaveType.Status status, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record TypeView(String code, String name, String description, boolean balanceTracking,
            LeaveType.BalanceUnit balanceUnit, LeaveType.Status status) {}

    public record PolicyCreate(@NotBlank @Size(max=50) String code, @NotBlank @Size(max=150) String name,
            @NotNull LocalDate effectiveFrom, @NotNull BigDecimal monthlyAccrualDays,
            @NotNull @PositiveOrZero BigDecimal maxCarryForwardDays, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record PolicyView(long id, String code, int revisionNo, String name, String leaveTypeCode,
            LocalDate effectiveFrom, LocalDate effectiveTo, BigDecimal monthlyAccrualDays,
            BigDecimal annualEntitlementDays, BigDecimal maxCarryForwardDays) {}

    public record PolicyWorkspace(LocalDate businessDate, boolean annualLeaveActive, List<PolicyView> policies) {}

    public record Assign(@NotNull @Positive Long policyId, @Positive Long replacesAssignmentId,
            @NotNull LocalDate effectiveFrom, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record Close(@NotNull LocalDate effectiveTo, @NotBlank @Size(max=2000) String reason) implements Command {}

    public record AssignmentView(long id, long employeeId, long policyId, LocalDate effectiveFrom,
            LocalDate effectiveTo, String checkStatus, String blockingIssue) {}

    public enum AssignmentStatus { EFFECTIVE, SCHEDULED, PENDING, BLOCKED, UNASSIGNED }

    public record AssignmentEmployee(long id, String code, String name) {}
    public record AssignmentPolicy(long id, String code, String name, int revisionNo, LocalDate effectiveFrom) {}
    public record AssignmentRosterRow(AssignmentEmployee employee, AssignmentPolicy policy, LocalDate effectiveFrom,
            AssignmentStatus status) {}
    public record AssignmentRoster(List<AssignmentRosterRow> items, int total, int page, int size,
            LocalDate businessDate, LocalDate effectiveOn) {}
    public record AssignmentHistoryRow(AssignmentView assignment, AssignmentPolicy policy, Instant assignedAt, String reason) {}
    public record AssignmentEvent(long assignmentId, String action, Long actorId, Instant occurredAt, String reason) {}
    public record AssignmentWorkspace(AssignmentEmployee employee, LocalDate businessDate, boolean annualLeaveActive,
            String eligibilityIssue, List<AssignmentPolicy> candidates, List<AssignmentHistoryRow> timeline,
            List<AssignmentEvent> events) {}
    public record AssignmentCloseReview(String blockingReason) {}
}
