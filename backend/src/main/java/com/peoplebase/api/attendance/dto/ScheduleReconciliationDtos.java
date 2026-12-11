package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ScheduleReconciliationDtos {
    private ScheduleReconciliationDtos() {}

    public record ReconcileRequest(
            @NotNull @Positive Long expectedCorrectionId,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Match(
            Long logId,
            Long logRevisionId,
            String eventType,
            Instant eventAt,
            String status,
            String slot) {}

    public record Result(
            String slot,
            Long shiftRevisionId,
            String requirement,
            String completion,
            String presence,
            String coveringReason,
            Long inLogId,
            Long outLogId,
            Instant effectiveCheckIn,
            Instant effectiveCheckOut,
            BigDecimal lateSeconds,
            BigDecimal earlyLeaveSeconds,
            boolean lateViolation,
            boolean earlyLeaveViolation,
            BigDecimal normalWorkingSeconds) {}

    public record Reconciliation(
            Long id,
            Long correctionId,
            Long employeeId,
            LocalDate workDate,
            int revisionNo,
            Long policyId,
            boolean current,
            List<Match> matches,
            List<Result> results,
            List<Long> resolvedSourceIssueIds,
            List<Long> blockingIssueIds,
            String reason,
            Long actorId,
            Instant calculatedAt) {}
}
