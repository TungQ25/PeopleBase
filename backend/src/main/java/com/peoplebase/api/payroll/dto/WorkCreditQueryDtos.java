package com.peoplebase.api.payroll.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class WorkCreditQueryDtos {
    private WorkCreditQueryDtos() {}

    public record Preview(long periodId, long employeeId, String planCode, long policyId, int policyVersion,
                          long workCreditPolicyId, int workCreditVersion, Integer standardMinutes,
                          Integer payableMinutes, List<String> blockers, List<Day> days) {}

    public record Day(LocalDate workDate, boolean attendanceRequired, Long scheduleId, Long assignmentId,
                      Long correctionId, int correctionRevision, Long calendarId, int calendarRevision,
                      Long attendancePeriodId, Long attendanceVersionId, Integer attendanceVersionNo,
                      String sourceType, Long runId, Integer standardMinutes, Integer payableMinutes,
                      List<String> blockers, List<Shift> shifts) {}

    public record Shift(String slot, long shiftId, Long shiftRevisionId, Long scheduledShiftId,
                        int standardMinutes, Integer payableMinutes, String reasonCode, String presence,
                        Long attendanceResultId, Long acceptedIssueId, Long leaveRequestId, Long leaveRevision,
                        Long decisionId, Integer lastRevision) {}

    public record Revision(long id, LocalDate workDate, String slot, int revision, String sourceType,
                           long attendanceVersionId, long attendanceResultId, long acceptedIssueId,
                           int payableMinutes, long evidenceAssetId, String reason, long decidedById, Instant decidedAt) {}

    public record History(long periodId, long employeeId, long workCreditPolicyId, List<Revision> items, Long nextBeforeId) {}
}
