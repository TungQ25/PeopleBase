package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Change;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import java.time.*;
import java.util.List;

public final class MyAttendanceRequestDtos {
    private MyAttendanceRequestDtos() {}
    public enum ApplicationStatus { NOT_APPLIED, PENDING_APPLICATION, AWAITING_REOPEN, APPLIED }
    public record RequestSummary(long requestId,String type,LocalDate workDate,String slot,String eventType,
                                 Instant createdAt,Instant submittedAt,String status,long version,boolean applied,
                                 boolean canWithdraw,boolean canSubmit,boolean canCancel,
                                 String approvalStatus,ApplicationStatus applicationStatus) {}
    public record RequestList(LocalDate from,LocalDate to,String timezone,List<String> availableTypes,Page<RequestSummary> requests) {}
    public record Decision(String action,Instant decidedAt,long actorId,String reason) {}
    public record Event(String action,Instant occurredAt,long actorId,String reason) {}
    public record DeviceDetail(Change request,Instant createdAt,String reason,Decision decision,Instant appliedAt,List<Event> events) {}
}
