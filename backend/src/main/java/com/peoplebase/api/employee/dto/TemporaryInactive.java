package com.peoplebase.api.employee.dto;

import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.peoplebase.api.employee.dto.PersonnelChange.*;

public final class TemporaryInactive {
    private TemporaryInactive() {}

    public record Draft(@NotNull @Positive Long employeeId, @NotNull LocalDate startDate,
                        @NotNull LocalDate endDate, @NotBlank @Size(max=2000) String reason,
                        @PositiveOrZero Long version) implements StrictInput {}

    public record Filter(String search, WorkflowRequestStatus status, String phase,
                         LocalDate from, LocalDate to, int page, int size,
                         String department, EmployeeStatus employeeStatus) {}

    public record Person(long employeeId, String employeeCode, String fullName, EmployeeStatus employeeStatus,
                         String department, String team) {}
    public record Entry(long id, String code, Person employee, WorkflowRequestStatus status, String step,
                        LocalDate startDate, LocalDate endDate, LocalDate actualEndDate, LocalDate returnDate,
                        String phase, boolean blocked, long version) {}
    public record Counts(long total, long pending, long upcoming, long active, long returned, long blocked) {}
    public record Directory(List<Entry> items, Counts counts, int page, int size, LocalDate businessDate) {}
    public record Period(long requestId, LocalDate startDate, LocalDate endDate, LocalDate actualEndDate,
                         LocalDate returnDate, Instant appliedAt, Instant endedAt, String phase) {}
    public record AssignmentEvent(int step, Long originalActor, Long assignedActor, Long routedBy,
                                  String reason, Instant at) {}
    public record History(List<Step> approvals, List<AssignmentEvent> routing, List<Issue> issues,
                          Instant createdAt, Instant submittedAt, Instant cancelledAt, String cancellationReason,
                          Instant appliedAt, Long appliedBy, Instant endedAt, Long endedBy, String endReason) {}
    public record Detail(Entry entry, String reason, Long requesterId, LocalDate businessDate,
                         LocalDate lastWorkingDate, History history, List<Period> periods) {}
    public record Command(@NotNull @PositiveOrZero Long version, @NotNull @AssertTrue Boolean confirmed,
                          @NotBlank @Size(max=2000) String reason, @Positive Long taskId,
                          @PositiveOrZero Long taskVersion) implements StrictInput {}
    public record Availability(long version, Long taskId, Long taskVersion, List<String> actions,
                               String problem, boolean evidenceComplete) {}
    public record CandidatePage(List<Person> items, LocalDate businessDate) {}
    public record Inbox(List<Entry> items,long total,int page,int size) {}
}
