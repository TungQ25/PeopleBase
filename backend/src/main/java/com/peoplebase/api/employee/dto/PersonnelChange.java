package com.peoplebase.api.employee.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class PersonnelChange {
    private PersonnelChange() {}

    public interface StrictInput {
        @JsonAnySetter
        default void reject(String field, Object value) {
            throw new IllegalArgumentException("Trường đề xuất không hợp lệ.");
        }
    }

    public record Action(@NotNull PersonnelChangeActionType type, @Positive Long departmentId,
                         @Positive Long teamId, ManagementLevel level) implements StrictInput {}

    public record Draft(@NotNull @Positive Long employeeId, @NotNull @Positive Long fromAssignmentId,
                        @NotNull LocalDate proposedEffectiveDate, @NotBlank @Size(max = 2000) String reason,
                        @NotNull @Size(min = 1, max = 2) List<@NotNull @Valid Action> actions,
                        @PositiveOrZero Long version) implements StrictInput {}

    public record Filter(String search, String kind, WorkflowRequestStatus status,
                         LocalDate from, LocalDate to, int page, int size) {}

    public record Person(long employeeId, String employeeCode, String fullName) {}
    public record Unit(long departmentId, String department, long teamId, String team) {}
    public record Assignment(long id, Long departmentId, String department, Long teamId, String team,
                             String position, ManagementLevel level, LocalDate from, LocalDate to) {}
    public record Appointment(String department, String team, LocalDate from, LocalDate to) {}
    public record History(Person employee, LocalDate businessDate, List<Assignment> assignments,
                          List<Appointment> appointments) {}
    public record Candidate(Person employee, Assignment source) {}
    public record Options(LocalDate businessDate, List<Candidate> candidates, List<Unit> destinations,
                          boolean more) {}

    public record Summary(long total, long pending, long approved, long applied, long draft) {}
    public record Entry(long id, String code, Person employee, String kind, WorkflowRequestStatus status,
                        LocalDate proposedEffectiveDate, LocalDate effectiveDate, Integer currentStep,
                        Instant appliedAt, boolean blocked) {}
    public record Directory(List<Entry> items, Summary counts, int page, int size, LocalDate businessDate,
                            boolean canCreate) {}
    public record Step(int number, String code, String status, String decision, Long actorId, Instant decidedAt) {}
    public record Issue(String code, String state, boolean blocking, Instant createdAt, Instant resolvedAt) {}
    public record Proposal(Long departmentId, String department, Long teamId, String team,
                           String position, ManagementLevel level) {}
    public record Detail(Entry entry, long version, long requesterId, Instant createdAt, Instant updatedAt,
                         String reason, Assignment source, Assignment current, Proposal proposed,
                         List<Action> actions, List<Step> steps, List<Issue> issues, boolean canEdit) {}
}
