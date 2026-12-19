package com.peoplebase.api.leave.dto;

import com.peoplebase.api.leave.dto.LeaveRequestDtos.Type;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

public final class LeaveQueryDtos {
    private LeaveQueryDtos() {}

    public enum State { DRAFT, PENDING, APPROVED, REJECTED, CANCELLED }
    public record Filter(LocalDate from, LocalDate to, Type leaveType, State status,
                         @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record Summary(long id, String requestCode, Type leaveType, String status, long version,
                          LocalDate firstDate, LocalDate lastDate, BigDecimal requestedDays) {}
    public record Page(List<Summary> items, Long nextBeforeId) {}
    public enum PersonalStatus { DRAFT, PENDING, PENDING_MANAGER_APPROVAL, PENDING_HR_APPROVAL,
        APPROVED, REJECTED, CANCELLED, PENDING_CANCELLATION_APPROVAL }
    public record PersonalFilter(LocalDate from, LocalDate to, Type leaveType, PersonalStatus status,
                                 @Size(max=150) String search, @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record PersonalRequest(long id, String requestCode, Type leaveType, String status, LocalDate firstDate,
                                  LocalDate lastDate, BigDecimal requestedDays, String reason, Instant createdAt,
                                  List<Unit> units, String cancellationStatus) {}
    public record PersonalPage(List<PersonalRequest> items, Long nextBeforeId, String timezone) {}
    public record Shift(LocalDate date, Unit unit, long scheduledShiftId) {}
    public record Event(long workflowId, String operation, String status, long version, Instant recordedAt) {}
    public record Cancellation(long id, String status, long version, String requestCode, String reason,
                               Instant submittedAt) {}
    public record Withdrawal(String reason, Instant withdrawnAt) {}
    public record PersonalActions(boolean canWithdraw, boolean canRequestCancellation, String cancellationBlocked) {}
    public record RequestBalance(LocalDate yearStart, LocalDate nextYearStart, BigDecimal earned, BigDecimal used,
                                 BigDecimal available, BigDecimal pending) {}
    public record History(Summary request, String reason, List<Shift> shifts,
                          List<Cancellation> cancellations, List<Event> events,
                          List<LeaveRequestDtos.Revision> corrections, List<Shift> effectiveShifts, boolean createdByMe,
                          List<Step> steps, List<Decision> decisions, Instant createdAt, String timezone,
                          BigDecimal pendingDays, BigDecimal pendingSeconds, Withdrawal withdrawal,
                          PersonalActions personalActions, List<RequestBalance> requestBalances) {}
    public record Step(long workflowId, String code, Long assigned, boolean mine, boolean blocked, String reason) {}
    public record Decision(long workflowId, String decision, String reason, Instant decidedAt, String stepCode) {}
    public record Department(long id, String name) {}
    public record EmployeeLabel(long id, String code, String name, Department department) {}
    public record ManagementFilter(LocalDate from, LocalDate to, Type leaveType, PersonalStatus status,
                                   @Positive Long departmentId, @Size(max=150) String search,
                                   @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record ManagementRow(EmployeeLabel employee, Summary request, List<Unit> units, String cancellationStatus) {}
    public record ManagementCounts(long visible, long pendingManager, long pendingHr, long approved, long rejectedOrCancelled) {}
    public record ManagementPage(List<ManagementRow> items, Long nextBeforeId, ManagementCounts counts,
                                 List<Department> departments) {}
    public enum QueueStage { MANAGER, HR }
    public enum QueueMode { MINE, BLOCKED }
    public record QueueRow(long employeeId, Summary request, Step step, EmployeeLabel employee, List<Unit> units) {}
    public record QueuePage(List<QueueRow> items, Long nextBeforeId) {}
    public record Reconciliation(long requestId, String employeeStatus, LocalDate actualJoinDate,
                                 LocalDate terminationDate, List<ReconciliationSlot> slots) {}
    public record ReconciliationSlot(long scheduledShiftId, LocalDate date, Unit unit,
                                     long revision, Long correctionId, List<String> blockers) {}
}
