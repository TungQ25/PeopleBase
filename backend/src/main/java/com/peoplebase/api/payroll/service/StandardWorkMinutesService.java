package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.repository.WorkCreditStore.Policy;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Day;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Pattern;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StandardWorkMinutesService {
    private final WorkCreditFoundation access;
    private final WorkCreditScheduleResolver schedules;

    public record Shift(Slot source, int minutes) {}
    public record Daily(Day source, Integer minutes, List<Shift> shifts, List<String> blockers) {}
    public record Summary(Integer standardMinutes, List<Daily> days, List<String> blockers) {}
    public record Result(long employeeId, Policy policy, Summary summary) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result calculate(String username, long period, long employee) {
        var context = access.view(username, period, employee);
        return new Result(employee, context.policy(), calculate(context));
    }

    Summary calculate(WorkCreditFoundation.Context context) {
        var target = context.authority().target();
        return summarize(target.from(), target.to(), schedules.resolve(context));
    }

    static Summary summarize(LocalDate from, LocalDate to, List<Day> schedule) {
        var days = new ArrayList<Daily>();
        var expected = from;
        int total = 0;
        boolean complete = true;
        for (var source : schedule) {
            var day = measure(source);
            days.add(day);
            if (!expected.equals(source.date()) || day.minutes() == null) complete = false;
            else total += day.minutes();
            expected = expected.plusDays(1);
        }
        if (!complete || !expected.equals(to) || total == 0) {
            return new Summary(null, List.copyOf(days), List.of("PAYROLL_CALCULATION_BLOCKING"));
        }
        return new Summary(total, List.copyOf(days), List.of());
    }

    // Effective slots already exclude overlaps and duplicates. Calendar markers stay
    // on the theoretical schedule and do not themselves authorize paid credit.
    private static Daily measure(Day day) {
        if (!day.blockers().isEmpty()) return new Daily(day, null, List.of(), day.blockers());
        if (day.pattern() != (day.slots().isEmpty() ? Pattern.OFF : Pattern.SCHEDULED)) {
            return new Daily(day, null, List.of(), List.of("INVALID_SCHEDULE_PATTERN"));
        }
        var shifts = new ArrayList<Shift>();
        int total = 0;
        for (var slot : day.slots()) {
            var length = Duration.between(slot.start(), slot.end());
            if (!length.isPositive() || !length.equals(Duration.ofMinutes(length.toMinutes()))) {
                return new Daily(day, null, List.of(), List.of("INVALID_SHIFT_MINUTES"));
            }
            int minutes = Math.toIntExact(length.toMinutes());
            shifts.add(new Shift(slot, minutes));
            total += minutes;
        }
        return new Daily(day, total, List.copyOf(shifts), List.of());
    }
}
