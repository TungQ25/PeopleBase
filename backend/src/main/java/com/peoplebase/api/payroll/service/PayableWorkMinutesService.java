package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.service.WorkCreditSourceService.Sources;
import com.peoplebase.api.payroll.service.WorkCreditSourceService.Shift;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayableWorkMinutesService {
    private final WorkCreditFoundation access;
    private final WorkCreditSourceService sources;

    public record Credit(String slot, String reason, Integer minutes) {}
    public record Day(Sources source, List<Credit> credits, Integer minutes, List<String> blockers) {}
    public record Preview(WorkCreditSourceService.Result source, List<Day> days, Integer payableMinutes,
                          List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preview preview(String username, long period, long employee) {
        return calculate(sources.resolve(access.view(username, period, employee)));
    }

    static Preview calculate(WorkCreditSourceService.Result source) {
        var blockers = new LinkedHashSet<>(source.blockers());
        var days = new ArrayList<Day>();
        int total = 0;
        for (var day : source.days()) {
            var evaluation = source.participation().get(day.schedule().source().date());
            var issues = new LinkedHashSet<>(day.schedule().blockers());
            issues.addAll(day.blockers());
            if (evaluation != null) evaluation.blockers().forEach(b -> issues.add(b.name()));
            var credits = new ArrayList<Credit>();
            int minutes = 0;
            if (evaluation != null && issues.isEmpty()) {
                if (!day.required() || day.finalized() == null || day.shifts().size() != day.schedule().shifts().size())
                    issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
                else for (int i = 0; i < day.shifts().size(); i++) {
                    var shift = day.shifts().get(i);
                    var scheduled = day.schedule().shifts().get(i);
                    if (!shift.slot().equals(scheduled.source().slot())) {
                        issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
                        break;
                    }
                    var credit = credit(shift, scheduled.minutes(), day.schedule().source().calendarId() != null);
                    credits.add(credit);
                    if (credit.minutes() == null) issues.add(credit.reason());
                    else minutes += credit.minutes();
                }
            }
            blockers.addAll(issues);
            days.add(new Day(day, List.copyOf(credits), issues.isEmpty() ? minutes : null, List.copyOf(issues)));
            if (issues.isEmpty()) total += minutes;
        }
        if (source.standardMinutes() == null || total > source.standardMinutes())
            blockers.add("PAYROLL_CALCULATION_BLOCKING");
        return new Preview(source, List.copyOf(days), blockers.isEmpty() ? total : null, List.copyOf(blockers));
    }

    static Credit credit(Shift shift, int limit, boolean holiday) {
        var slot = shift.slot();
        var attendance = shift.attendance();
        if ("TEMPORARY_INACTIVE".equals(attendance.coveringReason()))
            return new Credit(slot, "INACTIVE_POLICY_REVIEW", null);
        if (holiday != "HOLIDAY".equals(attendance.coveringReason()))
            return new Credit(slot, "ATTENDANCE_SCHEDULE_MISMATCH", null);
        if (shift.leave() != null) {
            if (!"ABSENT".equals(attendance.presence()) || holiday)
                return new Credit(slot, "LEAVE_CONFLICT_OR_HISTORY", null);
            return switch (shift.leave().type()) {
                case "UNPAID_LEAVE" -> new Credit(slot, "UNPAID_LEAVE", 0);
                case "ANNUAL_LEAVE", "COMPENSATORY_LEAVE" -> new Credit(slot, shift.leave().type(), limit);
                default -> new Credit(slot, "LEAVE_POLICY_REQUIRED", null);
            };
        }
        return switch (attendance.presence()) {
            case "INCOMPLETE" -> shift.decision() == null || shift.decision().minutes() > limit
                    ? new Credit(slot, "WORK_CREDIT_DECISION_REQUIRED", null)
                    : new Credit(slot, "ACCEPTED_INCOMPLETE", shift.decision().minutes());
            case "ATTENDED" -> {
                var seconds = attendance.normalSeconds();
                if (!"COMPLETE".equals(attendance.completion()) || seconds.signum() < 0
                        || seconds.compareTo(BigDecimal.valueOf(limit * 60L)) > 0)
                    yield new Credit(slot, "INVALID_ATTENDANCE_DURATION", null);
                // Finalized normal seconds already exclude lost time. Drop the remainder per slot.
                yield new Credit(slot, "ATTENDED", seconds.divideToIntegralValue(BigDecimal.valueOf(60)).intValueExact());
            }
            case "ABSENT" -> new Credit(slot, "ABSENT", 0);
            case "NOT_REQUIRED" -> holiday ? new Credit(slot, "HOLIDAY", limit)
                    : new Credit(slot, "UNRESOLVED_COVER", null);
            default -> new Credit(slot, "UNRESOLVED_ATTENDANCE", null);
        };
    }
}
