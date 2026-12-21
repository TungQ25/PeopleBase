package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.attendance.repository.AttendancePayrollSource.Day;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.*;
import com.peoplebase.api.payroll.repository.WorkCreditStore.Policy;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import com.peoplebase.api.payroll.repository.WorkCreditStore.Latest;
import com.peoplebase.api.payroll.service.StandardWorkMinutesService.Daily;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkCreditSourceService {
    private final WorkCreditFoundation access;
    private final StandardWorkMinutesService standard;
    private final PayrollPlanEligibilityService eligibility;
    private final AttendancePayrollSource attendance;
    private final WorkCreditSourceStore store;
    private final WorkCreditStore decisions;

    public record Applied(long id, int minutes) {}
    public record Shift(String slot, Attendance attendance, Leave leave, int lastRevision, Applied decision) {}
    public record Sources(Daily schedule, boolean required, Day finalized, List<Shift> shifts, List<String> blockers) {}
    public record Result(long employeeId, Policy policy, Integer standardMinutes, List<Sources> days,
                         Map<LocalDate, PayrollPlanEligibilityService.Evaluation> participation, List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result read(String username, long period, long employee) {
        return resolve(access.view(username, period, employee));
    }

    Result resolve(WorkCreditFoundation.Context context) {
        return resolve(context, eligibility.candidates(context.policy().periodId(), context.authority().target().employeeId()));
    }

    Result resolve(WorkCreditFoundation.Context context, List<PayrollPlanEligibilityService.Candidate> candidates) {
        var target = context.authority().target();
        return resolve(target, context.policy(), candidates,
                attendance.inspect(target.employeeId(), target.from(), target.to().minusDays(1)));
    }

    // Readiness has already authorized every date in the month and loaded the population.
    Result resolve(CompensationFoundation.Target target, Policy policy,
                   List<PayrollPlanEligibilityService.Candidate> candidates,
                   List<AttendancePayrollSource.Evidence> evidence) {
        long employee = target.employeeId();
        var summary = standard.calculate(target);
        var participation = candidates.stream().collect(Collectors.toUnmodifiableMap(
                PayrollPlanEligibilityService.Candidate::date, PayrollPlanEligibilityService.Candidate::evaluation));
        var required = candidates.stream()
                .filter(PayrollPlanEligibilityService.Candidate::joined)
                .map(PayrollPlanEligibilityService.Candidate::date).collect(Collectors.toSet());
        var published = evidence.stream().map(AttendancePayrollSource.Evidence::day).toList();
        var versions = published.stream().map(Day::periodVersionId).collect(Collectors.toSet());
        var finalized = published.stream().collect(Collectors.groupingBy(Day::workDate));
        var rows = store.results(employee, target.from(), target.to(), versions).stream()
                .collect(Collectors.groupingBy(Row::date));
        var leaves = store.approved(employee, target.from(), target.to()).stream()
                .collect(Collectors.groupingBy(Leave::date));
        var latest = decisions.latest(policy.periodId(), employee).stream()
                .collect(Collectors.groupingBy(Latest::date, Collectors.toMap(Latest::slot, d -> d)));
        var days = summary.days().stream().map(day -> {
            var date = day.source().date();
            if (!required.contains(date)) return new Sources(day, false, null, List.of(), List.of());
            return match(day, finalized.getOrDefault(date, List.of()), rows.getOrDefault(date, List.of()),
                    leaves.getOrDefault(date, List.of()), latest.getOrDefault(date, Map.of()));
        }).toList();
        var blockers = new LinkedHashSet<>(summary.blockers());
        days.forEach(d -> blockers.addAll(d.blockers()));
        return new Result(employee, policy, summary.standardMinutes(), days, participation, List.copyOf(blockers));
    }

    static Sources match(Daily day, List<Day> evidence, List<Row> rows, List<Leave> leaves,
                         Map<String, Latest> latest) {
        var issues = new LinkedHashSet<>(day.blockers());
        var source = day.source();
        var pinned = evidence.size() == 1 ? evidence.getFirst() : null;
        if (pinned == null) {
            issues.add(evidence.isEmpty() ? "MISSING_FINALIZED_ATTENDANCE" : "DUPLICATE_FINALIZED_ATTENDANCE");
            return new Sources(day, true, null, List.of(), List.copyOf(issues));
        }
        var results = new HashMap<String, Attendance>();
        if (rows.isEmpty() || !Objects.equals(source.scheduleId(), pinned.scheduleId()))
            issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
        for (var row : rows) {
            if (row.versionId() != pinned.periodVersionId()
                    || !Objects.equals(source.settingsId(), row.settingsId())
                    || !Objects.equals(source.inclusionId(), row.inclusionId())
                    || !Objects.equals(source.assignmentId(), row.assignmentId())
                    || !Objects.equals(source.correctionId(), row.correctionId()))
                issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
            var result = row.attendance();
            if (result != null && results.put(result.slot(), result) != null)
                issues.add("DUPLICATE_ATTENDANCE_RESULT");
        }
        var requests = new HashMap<String, Leave>();
        for (var leave : leaves) {
            if (requests.put(leave.slot(), leave) != null || leave.decisionId() == null)
                issues.add("LEAVE_CONFLICT_OR_HISTORY");
            if ("COMPENSATORY_LEAVE".equals(leave.type()) && (leave.reserve() == null
                    || leave.consume() == null || leave.consume() <= leave.reserve()))
                issues.add("COMPENSATORY_LEDGER_MISSING");
        }
        var shifts = new ArrayList<Shift>();
        for (var shift : day.shifts()) {
            var slot = shift.source();
            var result = results.remove(slot.slot());
            var leave = requests.remove(slot.slot());
            if (leave != null && !Objects.equals(leave.scheduledShiftId(), slot.scheduledShiftId()))
                issues.add("LEAVE_CONFLICT_OR_HISTORY");
            if (result == null || !Objects.equals(slot.revisionId(), result.revisionId())
                    || !Objects.equals(slot.scheduledShiftId(), result.scheduledShiftId())) {
                issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
                continue;
            }
            if (leave != null && !"ABSENT".equals(result.presence())) issues.add("LEAVE_CONFLICT_OR_HISTORY");
            var last = latest.get(slot.slot());
            Applied applied = null;
            if ("INCOMPLETE".equals(result.completion())) {
                if (result.acceptedIssueId() == null) issues.add("UNRESOLVED_INCOMPLETE");
                else if (last != null && last.verified() && last.versionId() == pinned.periodVersionId()
                        && last.sourceType().equals(pinned.correctedRunId() == null ? "BASE" : "CORRECTED")
                        && last.resultId() == result.resultId() && last.issueId() == result.acceptedIssueId()
                        && last.minutes() <= shift.minutes() && leave == null)
                    applied = new Applied(last.id(), last.minutes());
                else issues.add("WORK_CREDIT_DECISION_REQUIRED");
            }
            shifts.add(new Shift(slot.slot(), result, leave, last == null ? 0 : last.revision(), applied));
        }
        if (!results.isEmpty()) issues.add("ATTENDANCE_SCHEDULE_MISMATCH");
        if (!requests.isEmpty()) issues.add("LEAVE_CONFLICT_OR_HISTORY");
        return new Sources(day, true, pinned, List.copyOf(shifts), List.copyOf(issues));
    }
}
