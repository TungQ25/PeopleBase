package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.service.PayableWorkMinutesService.Preview;
import com.peoplebase.api.payroll.service.WorkCreditSourceService.Shift;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollWorkCreditSnapshotService {
    private final PayrollEmployeeSnapshotService employees;

    public enum Origin { BASE, CORRECTED }
    public record Allocation(Slot slot, int standardMinutes, int payableMinutes, String reason, Shift evidence) {}
    public record Day(WorkCreditScheduleResolver.Day schedule, AttendancePayrollSource.Day finalized,
                      Origin origin, List<Allocation> allocations) {}
    public record Employee(long employeeId, int standardMinutes, int payableMinutes, List<Day> days) {}
    public record Prepared(PayrollEmployeeSnapshotService.Prepared employees, List<Employee> work) {}

    public Prepared prepare(long periodId, String username) {
        var sources = employees.prepareSources(periodId, username, true);
        var prepared = sources.employees();
        var report = prepared.check().report();
        if (!report.attendanceComplete() || !report.workCreditComplete()) throw incomplete();
        var period = prepared.check().authority().context().period();
        var dates = new TreeMap<Long, Set<LocalDate>>();
        for (var day : prepared.days()) {
            if (!dates.computeIfAbsent(day.employeeId(), key -> new HashSet<>()).add(day.date())) throw incomplete();
        }
        if (!dates.keySet().equals(sources.work().keySet())) throw incomplete();
        var work = new ArrayList<Employee>();
        for (var entry : dates.entrySet()) {
            long employee = entry.getKey();
            var preview = sources.work().get(employee);
            var policy = preview.source().policy();
            if (policy.periodId() != periodId || policy.policyId() != prepared.policy().policyId()
                    || policy.workCreditPolicyId() != prepared.policy().workCreditId()
                    || policy.workCreditVersion() != prepared.policy().workCreditVersion()) throw incomplete();
            work.add(capture(employee, period.start(), period.end(), entry.getValue(), preview));
        }
        return new Prepared(prepared, List.copyOf(work));
    }

    // The denominator spans the full month. Only participating days have finalized attendance.
    static Employee capture(long employee, LocalDate start, LocalDate end, Set<LocalDate> participation, Preview preview) {
        if (preview.source().employeeId() != employee || !preview.blockers().isEmpty()
                || preview.payableMinutes() == null || preview.source().standardMinutes() == null) throw incomplete();
        var days = new ArrayList<Day>();
        int standard = 0, payable = 0;
        var expected = start;
        for (var day : preview.days()) {
            var source = day.source();
            var schedule = source.schedule();
            var pin = source.finalized();
            if (!expected.equals(schedule.source().date()) || expected.isAfter(end)
                    || source.required() != participation.contains(expected) || source.required() != (pin != null)
                    || !day.blockers().isEmpty() || day.minutes() == null) throw incomplete();
            Origin origin = null;
            if (pin != null) {
                // V37 permits a finalized BASE day without a run only when there is no shift to credit.
                boolean corrected = schedule.source().correctionId() != null;
                if (pin.employeeId() != employee || !pin.workDate().equals(expected)
                        || corrected != (pin.correctedRunId() != null)
                        || corrected && pin.baseRunId() != null
                        || !corrected && pin.baseRunId() == null && !schedule.shifts().isEmpty()) throw incomplete();
                origin = corrected ? Origin.CORRECTED : Origin.BASE;
            }
            var slots = allocations(day);
            int earned = slots.stream().mapToInt(Allocation::payableMinutes).sum();
            if (earned != day.minutes()) throw incomplete();
            standard += slots.stream().mapToInt(Allocation::standardMinutes).sum();
            payable += earned;
            days.add(new Day(schedule.source(), pin, origin, slots));
            expected = expected.plusDays(1);
        }
        if (!expected.equals(end.plusDays(1)) || standard != preview.source().standardMinutes()
                || payable != preview.payableMinutes()) throw incomplete();
        return new Employee(employee, standard, payable, List.copyOf(days));
    }

    static List<Allocation> allocations(PayableWorkMinutesService.Day day) {
        var source = day.source();
        var scheduled = source.schedule().shifts();
        int required = source.required() ? scheduled.size() : 0;
        if (source.shifts().size() != required || day.credits().size() != required
                || !source.blockers().isEmpty() || !source.schedule().blockers().isEmpty()) throw incomplete();
        var result = new ArrayList<Allocation>();
        var seen = new HashSet<String>();
        for (int i = 0; i < scheduled.size(); i++) {
            var shift = scheduled.get(i);
            var slot = shift.source();
            if (!seen.add(slot.slot())) throw incomplete();
            if (!source.required()) {
                // Exclusion may also mean another plan. Do not infer an employment exit.
                result.add(new Allocation(slot, shift.minutes(), 0, "NOT_REQUIRED", null));
                continue;
            }
            var evidence = source.shifts().get(i);
            var credit = day.credits().get(i);
            if (!slot.slot().equals(evidence.slot()) || !slot.slot().equals(credit.slot())
                    || credit.minutes() == null || credit.minutes() < 0 || credit.minutes() > shift.minutes())
                throw incomplete();
            result.add(new Allocation(slot, shift.minutes(), credit.minutes(), credit.reason(), evidence));
        }
        return List.copyOf(result);
    }

    private static ConflictException incomplete() {
        return new ConflictException("Thiếu hoặc sai nguồn chấm công, lịch hoặc phút hưởng lương của kỳ.");
    }
}
