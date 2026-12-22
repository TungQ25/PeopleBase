package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import java.time.LocalDate;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Service;

/** Re-evaluates the frozen V37 evidence; preview totals are witnesses, not authority. */
@Service
public class PayrollOfficialWorkCreditService {
    public record Credit(long employeeId, LocalDate date, PayrollWorkCreditSnapshotService.Day day,
                         PayrollWorkCreditSnapshotService.Allocation allocation, Long activeStatusPeriodId) {}
    public record Employee(long employeeId, int standardMinutes, int payableMinutes, List<Credit> credits) {}

    public List<Employee> calculate(PayrollCalculationSnapshot snapshot) {
        var participation = new HashMap<Long, Map<LocalDate, PayrollEmployeeSnapshotService.Day>>();
        for (var day : snapshot.employees()) {
            if (day.date().isBefore(snapshot.start()) || day.date().isAfter(snapshot.end())
                    || "CEO".equals(day.placement().level()) || day.statusPeriodId() <= 0
                    || participation.computeIfAbsent(day.employeeId(), k -> new HashMap<>()).put(day.date(), day) != null)
                throw invalid();
        }
        var seen = new HashSet<Long>();
        var result = new ArrayList<Employee>();
        for (var employee : snapshot.work()) {
            if (!seen.add(employee.employeeId()) || !participation.containsKey(employee.employeeId())) throw invalid();
            var dates = participation.get(employee.employeeId());
            var credits = new ArrayList<Credit>();
            int standard = 0, payable = 0;
            var expected = snapshot.start();
            for (var day : employee.days()) {
                if (day == null || day.schedule() == null || day.finalized() != null && day.origin() == null
                        || day.allocations() == null) throw invalid();
                var schedule = day.schedule();
                var active = dates.get(schedule.date());
                if (!expected.equals(schedule.date()) || !schedule.blockers().isEmpty()
                        || schedule.slots().size() != day.allocations().size()
                        || active != null && (day.finalized() == null
                            || day.finalized().employeeId() != employee.employeeId()
                            || !day.finalized().workDate().equals(expected)
                            || (day.origin() == PayrollWorkCreditSnapshotService.Origin.CORRECTED)
                                != (day.finalized().correctedRunId() != null))
                        || active == null && day.finalized() != null) throw invalid();
                var slots = new HashSet<String>();
                for (int i = 0; i < day.allocations().size(); i++) {
                    var allocation = day.allocations().get(i);
                    var slot = allocation.slot();
                    var duration = Duration.between(slot.start(), slot.end());
                    int minutes = Math.toIntExact(duration.toMinutes());
                    if (!slots.add(slot.slot()) || !slot.equals(schedule.slots().get(i)) || minutes <= 0
                            || slot.revisionId() == null || !duration.equals(Duration.ofMinutes(minutes))
                            || minutes != allocation.standardMinutes()) throw invalid();
                    if (active == null) {
                        if (allocation.evidence() != null || allocation.payableMinutes() != 0
                                || !"NOT_REQUIRED".equals(allocation.reason())) throw invalid();
                    } else {
                        var evidence = allocation.evidence();
                        if (evidence == null || evidence.attendance() == null || !slot.slot().equals(evidence.slot())
                                || evidence.attendance().revisionId() != slot.revisionId()) throw invalid();
                        var calculated = PayableWorkMinutesService.credit(evidence, minutes, schedule.calendarId() != null);
                        if (calculated.minutes() == null || calculated.minutes() != allocation.payableMinutes()
                                || !calculated.reason().equals(allocation.reason())) throw invalid();
                    }
                    standard = Math.addExact(standard, minutes);
                    payable = Math.addExact(payable, allocation.payableMinutes());
                    credits.add(new Credit(employee.employeeId(), expected, day, allocation,
                            active == null ? null : active.statusPeriodId()));
                }
                expected = expected.plusDays(1);
            }
            if (!expected.equals(snapshot.end().plusDays(1)) || standard <= 0 || payable > standard
                    || standard != employee.standardMinutes() || payable != employee.payableMinutes()) throw invalid();
            result.add(new Employee(employee.employeeId(), standard, payable, List.copyOf(credits)));
        }
        if (!seen.equals(participation.keySet())) throw invalid();
        return List.copyOf(result);
    }

    private static ConflictException invalid() {
        return new ConflictException("Nguồn công trong snapshot không đầy đủ hoặc không khớp công thức/chính sách.");
    }
}
