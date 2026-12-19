package com.peoplebase.api.overtime.dto;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.EmployeeLabel;
import com.peoplebase.api.overtime.enums.OvertimeCompensationType;
import jakarta.validation.constraints.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.List;

public final class OvertimeOutcomeDtos {
    private OvertimeOutcomeDtos() {}

    public enum Status { PENDING, BLOCKED, ZERO, PAID_READY, PAID_PREPARED, PAID_REVERSED, LEAVE_REVIEW }
    public record Filter(YearMonth month, @Size(max=150) String search, OvertimeCompensationType type, Status status,
                         @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record Row(long detailId, long requestId, String requestCode, EmployeeLabel employee, LocalDate workDate,
                      String type, Long confirmationId, Integer version, BigDecimal confirmedSeconds, Status status) {}
    public record Page(YearMonth month, List<Row> items, Long nextBeforeId) {}
    public record Version(long id, int version, String type, BigDecimal seconds, long actorId, Instant at, String reason,
                          Instant reopenedAt, String reopenReason, boolean adjustedEvidence) {}
    public record PayrollLink(long periodId, String code, String periodState, Long referenceId, boolean claimed,
                              BigDecimal sourceSeconds, BigDecimal currentSeconds, BigDecimal deltaSeconds,
                              Long grantId, Long reversalId, String sourceAction) {}
    public record LeaveLink(long confirmationId, String netSeconds, String expectedSeconds, String deltaSeconds,
                             boolean canCredit, boolean canReconcile) {}
    public record ApprovalSource(LocalTime start, LocalTime end, String originalType, long decisionId, int policyRevision) {}
    public record SourceEvent(String module, long id, Long relatedId, long confirmationId, String operation,
                              String amountSeconds, long actorId, Instant at, String reason) {}
    public record Outcome(Row row, ApprovalSource approval, List<Version> versions, List<PayrollLink> payroll, LeaveLink leave,
                          List<SourceEvent> sourceHistory,
                          List<Long> correctionConfirmationIds, String correctionTarget) {}
}
