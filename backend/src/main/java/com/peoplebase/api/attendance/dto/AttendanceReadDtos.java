package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Match;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Result;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public final class AttendanceReadDtos {
    private AttendanceReadDtos() {}

    public enum SourceType {
        BASE,
        CORRECTED
    }

    public record Page<T>(int page, int size, long total, List<T> items) {}

    public record LogVersion(
            Long revisionId,
            int revisionNo,
            Instant eventAt,
            boolean voided,
            Long actorId,
            Instant recordedAt,
            String reason,
            Long evidenceAssetId,
            LocalDate workDate,
            Long settingsId,
            String timezone,
            String dateSource,
            Instant previousEventAt) {}

    public record LogEntry(
            LocalDate workDate,
            Long settingsId,
            String timezone,
            Long logId,
            String source,
            String eventType,
            String status,
            LogVersion effective,
            Long missingRequestId) {}

    public record LogSearch(
            Long employeeId,
            LocalDate from,
            LocalDate to,
            Instant observedAt,
            Page<LogEntry> logs) {}

    public record LogHistory(
            Long employeeId,
            Long logId,
            String source,
            String eventType,
            Long missingRequestId,
            Instant observedAt,
            LogVersion raw,
            LogVersion effective,
            boolean excluded,
            Page<LogVersion> revisions,
            List<LocalDate> relatedWorkDates) {}

    public record Issue(
            Long id, String code, boolean blocking, String state, Long logId, String details) {}

    public record CalculationVersion(
            SourceType sourceType,
            Long id,
            Long sourceCorrectionId,
            int sourceRevisionNo,
            Long employeeId,
            LocalDate workDate,
            int revisionNo,
            Long settingsId,
            String timezone,
            Long scheduleId,
            Long policyId,
            Long actorId,
            String reason,
            Instant calculatedAt,
            Instant evaluatedAt,
            boolean current,
            List<Match> matches,
            List<Result> results,
            List<Issue> issues,
            List<Long> resolvedIssueIds) {}

    /** Last command outcome is historical, not a live claim that a shift is still pending. */
    public record LastAttempt(
            Long logId, Long revisionId, String status, String pendingCode, Instant recordedAt) {}

    public record DayResult(
            LocalDate workDate,
            Long settingsId,
            String timezone,
            String status,
            Long sourceCorrectionId,
            CalculationVersion calculation,
            LastAttempt lastAttempt,
            List<Issue> openBlockingIssues) {}

    public record CurrentResults(
            Long employeeId,
            LocalDate from,
            LocalDate to,
            Instant observedAt,
            List<DayResult> days) {}

    public record ManagementShift(String slot, LocalTime start, LocalTime end, Short lateGrace, Short earlyGrace) {}
    public record ManagementPeriod(long id, String state, Integer finalizedVersion) {}
    public record ManagementDay(Long employeeId, LocalDate workDate, LocalDate businessDate, String timezone,
                                String scheduleName, ManagementPeriod period, List<ManagementShift> shifts,
                                String resultStatus, CalculationVersion calculation, List<Issue> openBlockingIssues,
                                boolean evidenceRequired, boolean canCreate, boolean canEdit, boolean canVoid,
                                Map<String,Long> incompleteIssues) {}

    public record CalculationHistory(
            Long employeeId,
            LocalDate from,
            LocalDate to,
            Instant observedAt,
            Page<CalculationVersion> calculations) {}
}
