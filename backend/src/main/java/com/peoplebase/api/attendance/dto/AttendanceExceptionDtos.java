package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class AttendanceExceptionDtos {
    private AttendanceExceptionDtos() {}

    public enum ReviewAction { ACKNOWLEDGED_NO_ACTION, ACCEPT_AS_INCOMPLETE, ATTENDANCE_CORRECTION, MATCHED_TO_OVERTIME }

    public record ReviewRequest(@NotNull ReviewAction resolution, @NotBlank @Size(max = 2000) String reason) {}

    public record ReviewReceipt(long issueId, long periodId, Code code, ReviewAction resolution,
                                long resolvedById, Instant resolvedAt) {}
}
