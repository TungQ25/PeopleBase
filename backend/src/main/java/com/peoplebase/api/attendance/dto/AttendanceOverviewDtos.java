package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AttendanceOverviewDtos {
    private AttendanceOverviewDtos() {}

    public enum Completion { COMPLETE, INCOMPLETE, NO_ATTENDANCE, UNAVAILABLE }
    public enum Presence { ATTENDED, ABSENT, EXCUSED_LEAVE, NOT_REQUIRED, UNAVAILABLE }
    public enum IssueStatus { BLOCKING, OPEN, RESOLVED, NONE }
    public enum ResultSource { CURRENT, FINALIZED, UNAVAILABLE }

    public record Department(long id, String name) {}
    public record EmployeeRef(long id, String code, String name, Long departmentId, String departmentName) {}
    public record ShiftRow(EmployeeRef employee, AttendanceSlot slot, String timezone, Instant effectiveCheckIn,
                           Instant effectiveCheckOut, Completion completion, Presence presence, IssueStatus issueStatus,
                           boolean late, boolean earlyLeave, ResultSource resultSource) {}
    public record Summary(long scheduledShifts, long calculatedShifts, Long attended, Long incomplete,
                          Long excusedLeave, long blockingIssues) {}
    public record Overview(LocalDate workDate, LocalDate businessDate, String timezone, Summary summary,
                           List<Department> departments, Page<ShiftRow> shifts) {}
}
