package com.peoplebase.api.overtime.dto;

import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.RequestView;
import com.peoplebase.api.overtime.enums.OvertimeCompensationType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

public final class OvertimeQueryDtos {
    private OvertimeQueryDtos() {}

    public enum Status { DRAFT, PENDING_APPROVAL, APPROVED, REJECTED, CANCELLED, COMPLETED }
    public record Summary(long id, String requestCode, String status, long version, LocalDate firstDate,
                          LocalDate lastDate, int details, int confirmed, int overdue, BigDecimal confirmedSeconds,
                          BigDecimal requestedSeconds, BigDecimal approvedSeconds, boolean canCancel) {}
    public record Page(List<Summary> items, Long nextBeforeId) {}
    public record Totals(BigDecimal requestedSeconds, BigDecimal approvedSeconds, BigDecimal confirmedSeconds,
                         int pendingConfirmation) {}
    public record LimitPolicy(String code, int revision, int monthMinutes, int yearMinutes, int normalDayMinutes,
                              int dayOffMinutes, int holidayMinutes, int weekMinutes, int cycleMinutes) {}
    public record LimitUsage(BigDecimal confirmedSeconds, BigDecimal committedSeconds) {}
    public record PersonalOverview(LocalDate businessDate, String timezone, YearMonth month, Totals totals,
                                   LimitPolicy policy, LimitUsage currentMonth, LimitUsage currentYear,
                                   int confirmedIntervals) {}
    public record ManagementLimitUsage(LocalDate effectiveOn, LimitPolicy policy, LimitUsage month, LimitUsage year) {}
    public enum ConfirmationFilter { PENDING_CONFIRMATION, OVERDUE_CONFIRMATION, CONFIRMATION_EXCEPTION, CONFIRMED, CONFIRMED_NO_OVERTIME }
    public record ManagementFilter(YearMonth month, @Size(max=150) String search, @Positive Long departmentId,
                                   Status status, ConfirmationFilter confirmation, OvertimeCompensationType compensation,
                                   @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record Department(long id, String name) {}
    public record EmployeeLabel(long id, String code, String name, Department department) {}
    public record ManagementRow(EmployeeLabel employee, Summary request, boolean canReview) {}
    public record ManagementPage(YearMonth month, Totals totals, List<Department> departments,
                                 boolean approvalQueueAvailable, List<ManagementRow> items, Long nextBeforeId,
                                 int matchingRequests) {}
    public record Detail(long id, int detailNo, LocalDate workDate, String timezone, long scheduleId,
                         String dayContext, long windowId, LocalTime windowStart, LocalTime windowEnd,
                         LocalTime requestedStart, LocalTime requestedEnd, LocalTime approvedStart, LocalTime approvedEnd,
                         String confirmationStatus, Instant deadline, int lastVersion, Integer currentVersion,
                         Long calculationId, Instant calculatedStart, Instant calculatedEnd, String calculationException,
                         boolean stale, boolean resignationConflict, Long confirmationId, Instant confirmedStart, Instant confirmedEnd,
                         BigDecimal confirmedSeconds, String effectiveType, Long effectiveWindowId,
                         BigDecimal requestedSeconds, BigDecimal approvedSeconds, BigDecimal calculatedSeconds,
                         boolean evidenceMatched, String compensationState) {}
    public record Issue(String source, long id, Long detailId, String code, boolean blocking, String reason,
                        Instant createdAt, Long resolvedBy, Instant resolvedAt, String resolutionReason) {}
    public enum IssueSource { OVERTIME, WORKFLOW, DEADLINE }
    public enum IssueState { BLOCKING, OPEN, RESOLVED }
    public record IssueFilter(@Size(max=150) String search, IssueSource source, IssueState state,
                              IssueSource beforeSource, @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record IssueCursor(IssueSource source, long id) {}
    public record ManagementIssue(EmployeeLabel employee, long requestId, String requestCode, LocalDate workDate,
                                  Issue issue, Long acknowledgementConfirmationId) {}
    public record ManagementIssues(List<ManagementIssue> items, IssueCursor next) {}
    public record Request(long id, long employeeId, String requestCode, long requesterId, String reason,
                          String status, long version, Instant submittedAt, Long decisionId, Long decidedBy,
                          Instant decidedAt, String decision, String decisionReason, long policyId, int policyVersion,
                          String originalType, List<Detail> details, List<Issue> issues, boolean canCancel, boolean canReview) {}
    public record Event(String operation, long actorId, Instant at, Long detailId, String reason,
                        String status, Long issueId, Long decisionId, RequestView snapshot) {}
    public record Calculation(long id, long detailId, long attendanceRunId, Long inMatchId, Long outMatchId,
                              Instant start, Instant end, String exceptionCode, Long issueId, long actorId, Instant at) {}
    public record Confirmation(long id, long detailId, int version, Long calculationId, long periodId,
                               String status, Instant calculatedStart, Instant calculatedEnd, Instant confirmedStart,
                               Instant confirmedEnd, BigDecimal seconds, long actorId, Instant at, String reason,
                               Long adjustmentAssetId, String type, long windowId, BigDecimal paidMultiplier,
                               Long conversionPolicyId, BigDecimal conversionRate, Long reopenedBy,
                               Instant reopenedAt, String reopenReason) {}
    public record Posting(long id, long detailId, long confirmationId, String kind, Long reversesPostingId,
                          String type, BigDecimal seconds, long actorId, Instant at, String reason) {}
    public record History(long requestId, List<Event> events, List<Calculation> calculations,
                          List<Confirmation> confirmations, List<Posting> postings, List<Issue> issues) {}
}
