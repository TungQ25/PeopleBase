package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.SourceType;
import com.peoplebase.api.attendance.dto.AttendanceOverviewDtos.EmployeeRef;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Resolution;
import com.peoplebase.api.attendance.entity.AttendanceIssue.State;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AttendanceExceptionDtos {
    private AttendanceExceptionDtos() {}

    public record ExceptionSummary(long issueId, LocalDate workDate, Code code, State state,
                                   boolean blocking, SourceType sourceType, Long runId, Long resultId,
                                   Long logId, Long shiftId, Instant createdAt, Resolution resolution,
                                   Instant resolvedAt) {}

    public record ExceptionSearch(long employeeId, LocalDate from, LocalDate to, Instant observedAt,
                                  Page<ExceptionSummary> issues) {}

    public record DailyException(EmployeeRef employee, ExceptionSummary issue, String slot) {}
    public record DailyExceptions(LocalDate workDate, String timezone, Page<DailyException> issues) {}

    public record ExceptionHistory(long employeeId, ExceptionSummary issue, long createdById,
                                   Long resolvedById, String resolutionReason, Long periodId,
                                   Long assignmentId, Long missingRequestId, Long leaveRequestId,
                                   Long leaveRevision, Long overtimeMatchId, SourceType resolvingSource,
                                   Long resolvingRunId) {}

    public record DayBlockers(LocalDate workDate, List<Long> issueIds, List<String> reasons) {}

    public record FinalizationReadiness(long employeeId, long periodId, String periodState,
                                        LocalDate startDate, LocalDate endDate, Instant observedAt,
                                        boolean employeeReady, List<String> reasons, List<DayBlockers> days) {}

    public enum ReviewAction { ACKNOWLEDGED_NO_ACTION, ACCEPT_AS_INCOMPLETE, ATTENDANCE_CORRECTION, MATCHED_TO_OVERTIME }

    public record ReviewOption(ReviewAction action, boolean allowed, String blocker) {}
    public record ReviewContext(ExceptionHistory history, String timezone, Long periodId, String periodState,
                                Long verifiedOvertimeMatchId, List<ReviewOption> options) {}
    public record ReviewRequest(@NotNull ReviewAction resolution, @NotBlank @Size(max = 2000) String reason) {}

    public record ReviewReceipt(long issueId, long periodId, Code code, ReviewAction resolution,
                                long resolvedById, Instant resolvedAt) {}
}
