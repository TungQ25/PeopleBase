package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.entity.AttendancePeriod.State;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AttendancePeriodDtos {
    private AttendancePeriodDtos() {}

    public record PeriodSummary(long id, long cycleId, LocalDate startDate, LocalDate endDate, State state,
                                long version, Integer currentFinalizedVersionNo, long createdById, Instant createdAt) {}
    public record CycleOption(long id, String code, int revisionNo) {}
    public record PeriodItem(PeriodSummary period, CycleOption cycle, long openPeriodIssues,
                             boolean canReview, boolean canReconcile, boolean canFinalize,
                             boolean canReopen, String reopenBlocker) {}
    public record PeriodWorkspace(LocalDate businessDate, String timezone, List<CycleOption> cycles,
                                  AttendanceReadDtos.Page<PeriodItem> periods) {}
    public record ScheduleRef(long id, String name) {}
    public record ReconciliationPreview(long periodId, long version, LocalDate from, LocalDate to,
                                        int employeeCount, int employeeDayCount, List<ScheduleRef> schedules) {}
    public record ReconciliationProgress(UUID requestKey, Instant queuedAt, LocalDate from, LocalDate to,
                                         int employeeCount, int taskCount, int ready, int running, int waiting, int done) {}
    public record ReconciliationRequest(@NotNull java.util.UUID requestKey,@NotNull @PositiveOrZero Long expectedVersion,
            @NotNull LocalDate from,@NotNull LocalDate to,@NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String field,Object value){throw new IllegalArgumentException("Trường không được hỗ trợ: "+field);}
    }
    public record ReconciliationQueued(long periodId,long periodVersion,int employeeCount,int taskCount,LocalDate from,LocalDate to,String status) {}
    public record PeriodRevision(long periodVersionId, int versionNo, boolean sealed, Long reviewedById,
                                 Instant reviewedAt, Long finalizedById, Instant finalizedAt) {}
    public record ReopenEvent(int versionNo, long reopenedById, Instant reopenedAt, String reason) {}
    public record PeriodEvent(String action, long actorId, Instant occurredAt, String reason, Long periodVersionId,
                              String previousState, String state, String previousVersion, String version) {}
    public record PeriodHistory(PeriodSummary period, List<PeriodRevision> versions, List<ReopenEvent> reopens,
                                List<PeriodEvent> events) {}

    public record PublishedSummary(long employeeCount, Long employeeDayCount, long resultCount) {}
    public record PublishedOutcome(String requirement, String completion, String presence, String coveringReason,
                                   Instant checkIn, Instant checkOut, BigDecimal workingSeconds,
                                   BigDecimal lateSeconds, BigDecimal earlyLeaveSeconds, boolean late, boolean early,
                                   String timezone) {}
    public record PublishedSource(String type, Long runId, Long correctionId, long scheduleId, long revisionId,
                                  Long scheduledShiftId, long resultId) {}
    public record PublishedResult(long employeeId, String employeeCode, String employeeName, LocalDate workDate,
                                  String slot, PublishedOutcome outcome, PublishedSource source) {}
    public record PublishedResults(long periodId, PeriodRevision version, PublishedSummary summary,
                                   AttendanceReadDtos.Page<PublishedResult> results) {}
    public enum PublicationChange { ADDED, REMOVED, RESULT_CHANGED, SOURCE_CHANGED }
    public record PublishedChange(long employeeId, String employeeCode, String employeeName, LocalDate workDate,
                                  String slot, PublicationChange change, PublishedResult before, PublishedResult after) {}
    public record PublicationComparison(long periodId, PeriodRevision before, PeriodRevision after,
                                        PublishedSummary beforeSummary, PublishedSummary afterSummary,
                                        long added, long removed, long resultChanged, long sourceOnly, long affectedEmployees,
                                        long changedSourceDays, AttendanceReadDtos.Page<PublishedChange> changes) {}

    public record CreateRequest(@NotNull @Positive Long cycleId, @NotNull LocalDate startDate,
                                @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Created(long id, long cycleId, LocalDate startDate, LocalDate endDate,
                          State state, long version, int employeeCount, int employeeDayCount) {}

    public record StartReview(@NotNull @PositiveOrZero Long expectedVersion,
                              @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Reviewed(long id, State state, long version, int reviewVersionNo,
                           Integer currentFinalizedVersionNo, long reviewedById, Instant reviewedAt) {}

    public record FinalizeRequest(@NotNull @PositiveOrZero Long expectedVersion,
                                  @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Finalized(long id, State state, long version, long periodVersionId,
                            int currentFinalizedVersionNo, long finalizedById, Instant finalizedAt,
                            int employeeCount, int employeeDayCount) {}

    public record ReopenRequest(@NotNull @PositiveOrZero Long expectedVersion,
                                @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Reopened(long id, State state, long version, long periodVersionId,
                           int currentFinalizedVersionNo, long reopenedById, Instant reopenedAt) {}

    public record EmployeeBlockers(long employeeId, List<AttendanceExceptionDtos.DayBlockers> days) {}

    public record Readiness(long periodId, State state, long version, LocalDate startDate, LocalDate endDate,
                            Instant observedAt, boolean ready, int employeeCount, List<String> reasons,
                            List<EmployeeBlockers> blockedEmployees, Map<String,Long> blockingIssuesByCode) {}
}
