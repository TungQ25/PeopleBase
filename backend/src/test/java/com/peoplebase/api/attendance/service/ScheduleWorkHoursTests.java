package com.peoplebase.api.attendance.service;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.AFTERNOON_SHIFT;
import static com.peoplebase.api.attendance.enums.AttendanceSlot.MORNING_SHIFT;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.WorkScheduleDayRequest;
import com.peoplebase.api.attendance.entity.ShiftRevision;
import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class ScheduleWorkHoursTests {
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final List<WorkScheduleDayRequest> MONDAY_PATTERN = List.of(
            new WorkScheduleDayRequest((short) 1, MORNING_SHIFT, 1L),
            new WorkScheduleDayRequest((short) 1, AFTERNOON_SHIFT, 2L));

    @Test
    void rejectsOverlappingOrReversedWorkHoursDespiteDifferentMatchingWindows() {
        var afternoon = revision(MONDAY, null, "13:00", "17:00");
        for (var morning : List.of(
                revision(MONDAY, null, "08:00", "13:00:00.000001"),
                revision(MONDAY, null, "18:00", "20:00"))) {
            assertThatThrownBy(() -> validate(List.of(morning), afternoon, null))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("Thứ 2 (2026-12-21)");
        }
    }

    @Test
    void permitsTouchingWorkHoursAndRetainsExclusiveEndDates() {
        var afternoon = revision(MONDAY, null, "13:00", "17:00");
        var old = revision(MONDAY.minusDays(7), MONDAY, "08:00", "14:00");
        var next = revision(MONDAY, null, "08:00", "13:00");
        assertThatCode(() -> validate(List.of(old, next), afternoon, null))
                .doesNotThrowAnyException();
    }

    @Test
    void onlyChecksOccurrencesOnTheScheduledWeekdayAndWithinTheScheduleVersion() {
        var afternoon = revision(MONDAY, null, "13:00", "17:00");
        var overlapping = revision(MONDAY, MONDAY.plusDays(7), "08:00", "14:00");
        var later = revision(MONDAY.plusDays(7), null, "08:00", "12:00");
        assertThatCode(() -> validate(List.of(overlapping, later), afternoon, MONDAY.plusDays(1)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> validate(List.of(overlapping, later), afternoon, MONDAY))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void aShortAfternoonRevisionMustReachTheFirstScheduledDayToConflict() {
        var morning = revision(MONDAY, null, "08:00", "12:00");
        var tuesday = MONDAY.plusDays(1);
        var nextMonday = MONDAY.plusWeeks(1);
        var endsBeforeOccurrence = revision(tuesday, nextMonday, "11:30", "16:00");
        var includesOccurrence = revision(tuesday, nextMonday.plusDays(1), "11:30", "16:00");

        assertThatCode(() -> validate(List.of(morning), endsBeforeOccurrence, MONDAY))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> validate(List.of(morning), includesOccurrence, MONDAY))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("2026-12-28");
    }

    @Test
    void overlappingClockTimesOnDifferentWeekdaysDoNotConflict() {
        var pattern = List.of(MONDAY_PATTERN.get(0),
                new WorkScheduleDayRequest((short) 6, AFTERNOON_SHIFT, 2L));
        var morning = revision(MONDAY, null, "08:00", "13:30");
        var afternoon = revision(MONDAY, null, "13:00", "17:00");
        assertThatCode(() -> ScheduleCatalogService.validateWorkHours(
                pattern, Map.of(1L, List.of(morning), 2L, List.of(afternoon)), MONDAY, "TEST"))
                .doesNotThrowAnyException();
    }

    @Test
    void checksLaterCoEffectiveShiftRevisions() {
        var afternoon = revision(MONDAY, null, "13:00", "17:00");
        var old = revision(MONDAY, MONDAY.plusDays(7), "08:00", "12:00");
        var next = revision(MONDAY.plusDays(7), null, "08:00", "14:00");
        assertThatThrownBy(() -> validate(List.of(old, next), afternoon, MONDAY))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Thứ 2 (2026-12-28)");
    }

    private static void validate(List<ShiftRevision> mornings, ShiftRevision afternoon, LocalDate from) {
        ScheduleCatalogService.validateWorkHours(
                MONDAY_PATTERN, Map.of(1L, mornings, 2L, List.of(afternoon)), from, "TEST");
    }

    private static ShiftRevision revision(LocalDate from, LocalDate to, String start, String end) {
        ShiftRevision result = new ShiftRevision();
        result.setEffectiveFrom(from);
        result.setEffectiveTo(to);
        result.setStartTime(LocalTime.parse(start));
        result.setEndTime(LocalTime.parse(end));
        result.setCheckinFrom(result.getStartTime().minusMinutes(10));
        result.setCheckinTo(result.getStartTime().plusMinutes(10));
        result.setCheckoutFrom(result.getEndTime().minusMinutes(10));
        result.setCheckoutTo(result.getEndTime().plusMinutes(10));
        return result;
    }
}
