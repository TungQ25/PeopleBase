package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AttendanceCalculationDtos {
    private AttendanceCalculationDtos() {}

    public record CalculateRequest(
            @NotNull LocalDate workDate, @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Calculation(
            String sourceType,
            Long id,
            Long sourceCorrectionId,
            Long employeeId,
            LocalDate workDate,
            String status,
            int revisionNo,
            Long policyId,
            boolean current,
            List<Match> matches,
            List<Result> results,
            List<Long> blockingIssueIds,
            Instant evaluatedAt) {}
}
