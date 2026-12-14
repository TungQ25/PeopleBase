package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.entity.AttendancePeriod.State;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AttendancePeriodDtos {
    private AttendancePeriodDtos() {}

    public record PeriodSummary(long id, long cycleId, LocalDate startDate, LocalDate endDate, State state,
                                long version, Integer currentFinalizedVersionNo, long createdById, Instant createdAt) {}
    public record ReconciliationRequest(@NotNull java.util.UUID requestKey,@NotNull @PositiveOrZero Long expectedVersion,
            @NotNull LocalDate from,@NotNull LocalDate to,@NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String field,Object value){throw new IllegalArgumentException("Trường không được hỗ trợ: "+field);}
    }
    public record ReconciliationQueued(long periodId,long periodVersion,int employeeCount,int taskCount,LocalDate from,LocalDate to,String status) {}
    public record PeriodRevision(long periodVersionId, int versionNo, boolean sealed, Long reviewedById,
                                 Instant reviewedAt, Long finalizedById, Instant finalizedAt) {}
    public record ReopenEvent(int versionNo, long reopenedById, Instant reopenedAt, String reason) {}
    public record PeriodEvent(String action, long actorId, Instant occurredAt, String reason, Long periodVersionId) {}
    public record PeriodHistory(PeriodSummary period, List<PeriodRevision> versions, List<ReopenEvent> reopens,
                                List<PeriodEvent> events) {}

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
                            List<EmployeeBlockers> blockedEmployees) {}
}
