package com.peoplebase.api.employee.dto;

import com.peoplebase.api.employee.dto.PersonnelChange.StrictInput;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class LifecycleTasks {
    private LifecycleTasks() {}
    public enum Kind { ONBOARDING, OFFBOARDING }
    public enum State { TODO, IN_PROGRESS, DONE, VERIFIED, WAIVED, CANCELLED }
    public record CreateCase(@NotNull @Positive Long employeeId, @NotNull Kind kind,
                             @Positive Long resignationId, @NotBlank @Size(max=2000) String reason) implements StrictInput {}
    public record SaveTask(@NotBlank @Size(max=150) String title, @Size(max=2000) String description,
                           @NotNull @Positive Long assigneeId, LocalDate dueDate, @NotNull Boolean mandatory,
                           @NotNull @PositiveOrZero Long version,
                           @NotBlank @Size(max=2000) String reason) implements StrictInput {}
    public record Command(@NotNull @PositiveOrZero Long version, @NotNull @AssertTrue Boolean confirmed,
                          @NotBlank @Size(max=2000) String reason, @Size(max=2000) String result,
                          @Positive Long assigneeId) implements StrictInput {}
    public record Receipt(String id, String caseId, long version, Long caseVersion, String status) {}
    public record CaseView(String id, String employeeId, String employeeCode, String employeeName,
                           Kind kind, String resignationId, LocalDate resourceDate, String status,
                           long version, List<String> actions, List<TaskView> tasks) {}
    public record TaskView(String id, String caseId, String employeeId, String employeeCode, String employeeName,
                           Kind kind, String resignationId, String title, String description, String assigneeId, String assigneeName,
                           LocalDate dueDate, boolean mandatory, State status, long version, Long caseVersion,
                           String result, Instant completedAt, Instant verifiedAt, Instant waivedAt,
                           Instant cancelledAt, boolean overdue, boolean selfProjection, List<String> actions) {}
    public record EventView(String id, String action, Instant occurredAt, String actorId, String reason,
                            String result, Long taskVersion, Long caseVersion, String previousStatus, String status,
                            String previousAssigneeId, String assigneeId) {}
    public record TaskDetail(TaskView task, List<EventView> history) {}
    public record Page(List<TaskView> items, long total, long pending, long overdue, long completed,
                       int page, int size, LocalDate businessDate) {}
    public record CaseOptions(boolean canCreate, List<CaseView> items) {}
    public record Assignee(String accountId, String employeeId, String name, String code) {}
}
