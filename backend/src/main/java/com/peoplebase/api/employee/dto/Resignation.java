package com.peoplebase.api.employee.dto;

import com.peoplebase.api.employee.dto.PersonnelChange.Issue;
import com.peoplebase.api.employee.dto.PersonnelChange.Step;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;

import com.peoplebase.api.employee.dto.PersonnelChange.StrictInput;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class Resignation {
    private Resignation() {}

    public record Draft(@NotNull @Positive Long employeeId, @NotNull LocalDate proposedLwd,
                        @NotBlank @Size(max=2000) String reason, @PositiveOrZero Long version) implements StrictInput {}
    public record Command(@NotNull @PositiveOrZero Long version, @NotNull @AssertTrue Boolean confirmed,
                          @NotBlank @Size(max=2000) String reason, @Positive Long taskId,
                          @PositiveOrZero Long taskVersion, boolean confirmHrManagerEnd) implements StrictInput {}
    public record Availability(long version, Long taskId, Long taskVersion, List<String> actions,
                               String problem, boolean evidenceComplete, boolean endsHrHead) {}
    public record CandidatePage(List<Person> items, LocalDate businessDate) {}
    public record Inbox(List<Entry> items,long total,int page,int size) {}
    public record Sources(boolean contractResolved, long leaveRequests, long overtimeRequests) {
        public boolean clear() { return contractResolved && leaveRequests==0 && overtimeRequests==0; }
    }

    public record Filter(String search, WorkflowRequestStatus status, String phase, LocalDate from, LocalDate to,
                         int page, int size, String department, EmployeeStatus employeeStatus) {}
    public record Person(long employeeId, String employeeCode, String fullName, EmployeeStatus employeeStatus,
                         String department, String team, String position) {}
    public record Entry(long id, String code, Person employee, WorkflowRequestStatus status, LocalDate proposedLwd,
                        LocalDate approvedLwd, LocalDate effectiveDate, String phase, boolean blocked, long version) {}
    public record Counts(long total, long pending, long scheduled, long reconciling, long completed, long blocked) {}
    public record Directory(List<Entry> items, Counts counts, int page, int size, LocalDate businessDate, Entry current) {}
    public record History(Instant createdAt, Instant submittedAt, Instant decidedAt, Instant cancelledAt,
                          String cancellationReason, List<Step> approvals, List<Issue> issues) {}
    public record Completion(String phase, Instant appliedAt, Instant reconciledAt, String accountStatus,
                             boolean blocked) {}
    public record Detail(Entry entry, String reason, Long requesterId, LocalDate businessDate, History history,
                         Completion completion) {}
}
