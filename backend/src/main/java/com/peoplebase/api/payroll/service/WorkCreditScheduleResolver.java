package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.ScheduleCorrectionRepository;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Row;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkCreditScheduleResolver {
    private final WorkCreditFoundation access;
    private final WorkCreditScheduleStore schedules;
    private final ScheduleCorrectionRepository corrections;
    private final Clock clock;

    public enum Pattern { SCHEDULED, OFF, UNRESOLVED }

    public record Day(LocalDate date, Long assignmentId, Long scheduleId, Long inclusionId,
                      Long settingsId, String timezone, Long calendarId, String calendarType,
                      int calendarRevision, Long correctionId, int correctionRevision,
                      Pattern pattern, List<Slot> slots, List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Day> resolve(String username, long period, long employee) {
        return resolve(access.view(username, period, employee));
    }

    List<Day> resolve(WorkCreditFoundation.Context context) {
        var target = context.authority().target();
        long employee = target.employeeId();
        var from = target.from();
        var to = target.to();
        var rows = schedules.read(employee, from, to, clock.instant()).stream().collect(Collectors.groupingBy(Row::date));
        var pending = corrections.pending(employee, from, to).stream()
                .map(ScheduleCorrectionRepository.PendingIssue::getWorkDate).collect(Collectors.toSet());
        var stale = new HashSet<>(corrections.staleReconciliations(employee, from, to));
        return from.datesUntil(to).map(date -> day(rows.get(date), pending.contains(date), stale.contains(date))).toList();
    }

    private Day day(List<Row> rows, boolean pending, boolean stale) {
        var source = rows.getFirst();
        var issues = new LinkedHashSet<String>();
        if (source.scheduleId() == null) issues.add("ASSIGNMENT_MISSING");
        else if (source.inclusionId() == null) issues.add("CYCLE_COVERAGE_MISSING");
        if (source.settingsId() == null) issues.add("APPROVED_SETTINGS_MISSING");
        if (source.configurationIssue()) issues.add("OPEN_CONFIGURATION_ISSUE");
        if (pending) issues.add("PENDING_SOURCE_RECONCILIATION");
        if (stale) issues.add("STALE_SOURCE_RECONCILIATION");
        var slots = new ArrayList<Slot>();
        var seen = new HashSet<String>();
        for (var row : rows) {
            if (row.mismatch()) issues.add("STORED_SOURCE_DIFFERS");
            var slot = row.slot();
            if (!seen.add(slot == null ? "OFF" : slot.slot())) {
                issues.add("AMBIGUOUS_SCHEDULE_SOURCE");
                continue;
            }
            if (slot == null) continue;
            if (slot.revisionId() == null) {
                issues.add("SHIFT_REVISION_MISSING");
                continue;
            }
            if (!slots.isEmpty() && slot.start().isBefore(slots.getLast().end())) issues.add("SHIFT_OVERLAP");
            slots.add(slot);
        }
        var pattern = !issues.isEmpty() ? Pattern.UNRESOLVED : slots.isEmpty() ? Pattern.OFF : Pattern.SCHEDULED;
        return new Day(source.date(), source.assignmentId(), source.scheduleId(), source.inclusionId(),
                source.settingsId(), source.timezone(), source.calendarId(), source.calendarType(),
                source.calendarRevision(), source.correctionId(), source.correctionRevision(),
                pattern, List.copyOf(slots), List.copyOf(issues));
    }
}
