package com.peoplebase.api;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;

import static org.assertj.core.api.Assertions.*;

import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.service.AttendanceCalculationEngine;
import com.peoplebase.api.attendance.service.AttendanceCalculationEngine.Input;
import com.peoplebase.api.common.exception.ConflictException;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

/** Rule-level tests only; committed source/provenance is verified by PostgreSQL integration. */
@Tag("unit")
class AttendanceCalculationEngineTests {
    private final AttendanceCalculationEngine engine = new AttendanceCalculationEngine();
    private final LocalDate date = LocalDate.of(2030, 1, 2);

    @Test
    void matchingEndpointsAreInclusiveAndOneMicrosecondOutsideIsUnmatched() {
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 5))));
        var inputs =
                List.of(
                        input(1, "CHECK_IN", 7, 30),
                        input(2, "CHECK_IN", 8, 30),
                        new Input(3L, null, "CHECK_IN", at(8, 30).plusNanos(1000), false, false),
                        input(4, "CHECK_OUT", 11, 30),
                        input(5, "CHECK_OUT", 12, 30),
                        new Input(6L, null, "CHECK_OUT", at(12, 30).plusNanos(1000), false, false));
        var matches = engine.match(inputs, day, null);
        assertThat(matches)
                .extracting(Match::status)
                .containsExactly(
                        "MATCHED", "MATCHED", "UNMATCHED", "MATCHED", "MATCHED", "UNMATCHED");
        assertThat(engine.calculate(day, matches, null).getFirst().normalWorkingSeconds())
                .isEqualByComparingTo("14400");
    }

    @Test
    void exactGraceBoundaryDoesNotRoundAwayARealMicrosecondViolation() {
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 5))));
        var exact =
                engine.calculate(
                                day,
                                engine.match(
                                        List.of(
                                                input(1, "CHECK_IN", 8, 5),
                                                input(2, "CHECK_OUT", 11, 55)),
                                        day,
                                        null),
                                null)
                        .getFirst();
        assertThat(exact.lateSeconds()).isEqualByComparingTo("300");
        assertThat(exact.lateViolation()).isFalse();
        assertThat(exact.earlyLeaveViolation()).isFalse();
        var over =
                engine.calculate(
                                day,
                                engine.match(
                                        List.of(
                                                new Input(
                                                        1L,
                                                        null,
                                                        "CHECK_IN",
                                                        at(8, 5).plusNanos(1000),
                                                        false,
                                                        false),
                                                input(2, "CHECK_OUT", 11, 55)),
                                        day,
                                        null),
                                null)
                        .getFirst();
        assertThat(over.lateSeconds()).isEqualByComparingTo("300.000001");
        assertThat(over.lateViolation()).isTrue();
        assertThat(over.normalWorkingSeconds()).isEqualByComparingTo("13799.999999");
    }

    @Test
    void ambiguousWindowsNeverChooseAnArbitraryShift() {
        var afternoon =
                new RevisionSource(
                        2L,
                        1,
                        date.minusDays(1),
                        null,
                        LocalTime.of(13, 0),
                        LocalTime.of(17, 0),
                        LocalTime.of(8, 30),
                        LocalTime.of(13, 30),
                        LocalTime.of(16, 30),
                        LocalTime.of(17, 30),
                        (short) 0,
                        (short) 0);
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(
                                new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 0)),
                                new Candidate(AFTERNOON_SHIFT, 2L, afternoon)));
        assertThatThrownBy(() -> engine.match(List.of(input(1, "CHECK_IN", 8, 30)), day, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void overlappingNormalWorkIntervalsCannotBeDoubleCounted() {
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(
                                new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 0)),
                                new Candidate(AFTERNOON_SHIFT, 2L, revision(2, 11, 15, 0))));
        assertThatThrownBy(() -> engine.calculate(day, List.of(), null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void checkOutBeforeCheckInNeedsEvidenceCorrection() {
        var r =
                new RevisionSource(
                        1L,
                        1,
                        date.minusDays(1),
                        null,
                        LocalTime.of(8, 0),
                        LocalTime.NOON,
                        LocalTime.of(7, 30),
                        LocalTime.of(8, 30),
                        LocalTime.of(7, 30),
                        LocalTime.of(12, 30),
                        (short) 0,
                        (short) 0);
        var day = day(date, "Asia/Ho_Chi_Minh", List.of(new Candidate(MORNING_SHIFT, 1L, r)));
        var matches =
                engine.match(
                        List.of(input(1, "CHECK_IN", 8, 0), input(2, "CHECK_OUT", 7, 45)),
                        day,
                        null);
        assertThatThrownBy(() -> engine.calculate(day, matches, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void voidExcludedAndMovedInputsCannotBecomeEffectiveEvents() {
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 0))));
        var matches =
                engine.match(
                        List.of(
                                new Input(1L, 2L, "CHECK_IN", at(8, 0), true, false),
                                new Input(2L, null, "CHECK_OUT", at(12, 0), false, true),
                                new Input(
                                        3L,
                                        4L,
                                        "CHECK_OUT",
                                        at(12, 0).minus(Duration.ofDays(1)),
                                        false,
                                        false)),
                        day,
                        null);
        assertThat(matches)
                .extracting(Match::status)
                .containsExactly("VOIDED", "EXCLUDED", "OUT_OF_DAY");
        var result = engine.calculate(day, matches, null).getFirst();
        assertThat(result.inLogId()).isNull();
        assertThat(result.outLogId()).isNull();
        assertThat(result.normalWorkingSeconds()).isEqualByComparingTo("0");
    }

    @Test
    void coveringReasonRetainsEvidenceAndProducesNoOrdinaryWorkingSeconds() {
        var day =
                day(
                        date,
                        "Asia/Ho_Chi_Minh",
                        List.of(new Candidate(MORNING_SHIFT, 1L, revision(1, 8, 12, 0))));
        for (String cover : List.of("HOLIDAY", "TEMPORARY_INACTIVE", "AFTER_APPROVED_LWD")) {
            var matches =
                    engine.match(
                            List.of(input(1, "CHECK_IN", 8, 5), input(2, "CHECK_OUT", 12, 0)),
                            day,
                            cover);
            assertThat(matches).extracting(Match::status).containsOnly("UNSCHEDULED_ATTENDANCE");
            var result = engine.calculate(day, matches, cover).getFirst();
            assertThat(result.presence()).isEqualTo("NOT_REQUIRED");
            assertThat(result.normalWorkingSeconds()).isEqualByComparingTo("0");
            assertThat(result.lateViolation()).isFalse();
        }
    }

    @Test
    void timezoneGapIsRejectedRatherThanShiftedSilently() {
        var local = LocalDate.of(2026, 3, 8);
        var r =
                new RevisionSource(
                        1L,
                        1,
                        local.minusDays(1),
                        null,
                        LocalTime.of(2, 30),
                        LocalTime.of(4, 0),
                        LocalTime.of(2, 0),
                        LocalTime.of(3, 0),
                        LocalTime.of(3, 30),
                        LocalTime.of(4, 30),
                        (short) 0,
                        (short) 0);
        var day = day(local, "America/New_York", List.of(new Candidate(MORNING_SHIFT, 1L, r)));
        assertThatThrownBy(
                        () ->
                                engine.match(
                                        List.of(
                                                new Input(
                                                        1L,
                                                        null,
                                                        "CHECK_IN",
                                                        Instant.parse("2026-03-08T07:15:00Z"),
                                                        false,
                                                        false)),
                                        day,
                                        null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void timezoneOverlapIsRejectedRatherThanChoosingAnOffset() {
        var local = LocalDate.of(2026, 11, 1);
        var r =
                new RevisionSource(
                        1L,
                        1,
                        local.minusDays(1),
                        null,
                        LocalTime.of(1, 30),
                        LocalTime.of(4, 0),
                        LocalTime.of(1, 0),
                        LocalTime.of(2, 0),
                        LocalTime.of(3, 30),
                        LocalTime.of(4, 30),
                        (short) 0,
                        (short) 0);
        var day = day(local, "America/New_York", List.of(new Candidate(MORNING_SHIFT, 1L, r)));
        assertThatThrownBy(
                        () ->
                                engine.match(
                                        List.of(
                                                new Input(
                                                        1L,
                                                        null,
                                                        "CHECK_IN",
                                                        Instant.parse("2026-11-01T05:15:00Z"),
                                                        false,
                                                        false)),
                                        day,
                                        null))
                .isInstanceOf(ConflictException.class);
    }

    private Instant at(int h, int m) {
        return date.atTime(h, m).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    }

    private Input input(long id, String type, int h, int m) {
        return new Input(id, null, type, at(h, m), false, false);
    }

    private RevisionSource revision(long id, int start, int end, int grace) {
        return new RevisionSource(
                id,
                1,
                date.minusDays(1),
                null,
                LocalTime.of(start, 0),
                LocalTime.of(end, 0),
                LocalTime.of(start - 1, 30),
                LocalTime.of(start, 30),
                LocalTime.of(end - 1, 30),
                LocalTime.of(end, 30),
                (short) grace,
                (short) grace);
    }

    private DayPreview day(LocalDate date, String zone, List<Candidate> candidates) {
        return new DayPreview(
                date,
                "FIXED_WEEKLY",
                1L,
                1L,
                new SettingsSource(1L, zone),
                null,
                null,
                List.of(),
                null,
                List.of(),
                candidates,
                List.of(),
                List.of(),
                null,
                0,
                List.of());
    }
}
