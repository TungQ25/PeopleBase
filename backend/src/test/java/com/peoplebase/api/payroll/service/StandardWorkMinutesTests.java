package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.StandardWorkMinutesService.summarize;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.WorkCreditScheduleStore.Slot;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Day;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Pattern;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class StandardWorkMinutesTests {
    private static final LocalDate START = LocalDate.of(2032, 2, 1);
    private static final LocalDate END = START.plusMonths(1);
    private static final Slot AM = new Slot("AM", 1, 1L, 1, LocalTime.of(8, 15), LocalTime.NOON, null);

    @Test
    void sumsEffectiveShiftsWithoutBreaksIncludingLeapDay() {
        var pm = new Slot("PM", 2, 2L, 1, LocalTime.of(13, 30), LocalTime.of(17, 0), null);
        var schedule = START.datesUntil(END).map(d -> d.getDayOfMonth() == 29
                ? day(d, AM, pm) : day(d, AM)).toList();
        var result = summarize(START, END, schedule);
        assertThat(result.standardMinutes()).isEqualTo(29 * 225 + 210);
        assertThat(result.days().getLast().shifts()).extracting(StandardWorkMinutesService.Shift::minutes)
                .containsExactly(225, 210);
    }

    @Test
    void blocksZeroMissingAndDuplicateDates() {
        var off = START.datesUntil(END).map(d -> day(d)).toList();
        var first = day(START, AM);
        for (var result : List.of(summarize(START, END, off),
                summarize(START, END, List.of(first)),
                summarize(START, START.plusDays(2), List.of(first, first)))) {
            assertThat(result.standardMinutes()).isNull();
            assertThat(result.blockers()).containsExactly("PAYROLL_CALCULATION_BLOCKING");
        }
    }

    @Test
    void neverRoundsFractionalMinutesOrReturnsPartialTotal() {
        var pm = new Slot("PM", 2, 2L, 1, LocalTime.NOON, LocalTime.of(17, 0, 1), null);
        var result = summarize(START, START.plusDays(1), List.of(day(START, AM, pm)));
        assertThat(result.standardMinutes()).isNull();
        assertThat(result.days().getFirst().blockers()).containsExactly("INVALID_SHIFT_MINUTES");
    }

    private Day day(LocalDate date, Slot... slots) {
        return new Day(date, 1L, 1L, 1L, 1L, "Asia/Ho_Chi_Minh", null, null, 0, null, 0,
                slots.length == 0 ? Pattern.OFF : Pattern.SCHEDULED, List.of(slots), List.of());
    }
}
