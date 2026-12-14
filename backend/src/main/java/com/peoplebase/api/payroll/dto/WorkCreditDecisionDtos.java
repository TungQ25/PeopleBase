package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class WorkCreditDecisionDtos {
    private WorkCreditDecisionDtos() {}

    public enum Source { BASE, CORRECTED }

    public record Resolve(@NotNull LocalDate workDate,
                          @NotNull @Pattern(regexp = "MORNING_SHIFT|AFTERNOON_SHIFT") String slot,
                          @NotNull Source sourceType,
                          @NotNull @Positive Long attendanceVersionId,
                          @NotNull @Positive Long attendanceResultId,
                          @NotNull @Positive Long acceptedIssueId,
                          @NotNull @PositiveOrZero @Max(2147483646) Integer expectedRevision,
                          @NotNull @PositiveOrZero @Max(1440) Integer payableMinutes,
                          @NotNull @Positive Long evidenceAssetId,
                          @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Recorded(long id, int revision) {}
}
