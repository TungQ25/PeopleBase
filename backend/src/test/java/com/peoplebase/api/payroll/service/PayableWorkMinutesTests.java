package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayableWorkMinutesService.credit;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.Attendance;
import com.peoplebase.api.payroll.repository.WorkCreditSourceStore.Leave;
import com.peoplebase.api.payroll.service.WorkCreditSourceService.Applied;
import com.peoplebase.api.payroll.service.WorkCreditSourceService.Shift;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayableWorkMinutesTests {
    private static final String AM = "MORNING_SHIFT";

    private Shift shift(String presence, String cover, String seconds, String leave, Integer decided) {
        var completion = switch (presence) {
            case "ATTENDED" -> "COMPLETE";
            case "INCOMPLETE" -> "INCOMPLETE";
            default -> "NO_ATTENDANCE";
        };
        var result = new Attendance(1, AM, 2, 3L, presence, completion, cover, null, null,
                new BigDecimal(seconds), BigDecimal.ZERO, BigDecimal.ZERO, false, false,
                "INCOMPLETE".equals(presence) ? 4L : null);
        var request = leave == null ? null : new Leave(LocalDate.of(2031, 2, 3), AM, 5, leave, 3, 3, 0, 6L, 7L, 8L);
        return new Shift(AM, result, request, decided == null ? 0 : 1, decided == null ? null : new Applied(9, decided));
    }

    @Test
    void incompleteRequiresBoundedExplicitDecision() {
        for (int minutes : new int[]{0, 90, 240})
            assertThat(credit(shift("INCOMPLETE", null, "0", null, minutes), 240, false).minutes()).isEqualTo(minutes);
        assertThat(credit(shift("INCOMPLETE", null, "0", null, null), 240, false).minutes()).isNull();
        assertThat(credit(shift("INCOMPLETE", null, "0", null, 241), 240, false).minutes()).isNull();
    }

    @Test
    void discardsRemaindersBeforeSummingAndNeverCountsLeaveTwice() {
        var first = credit(shift("ATTENDED", null, "14399.999999", null, null), 240, false);
        var second = credit(shift("ATTENDED", null, "59.9", null, null), 240, false);
        assertThat(first.minutes() + second.minutes()).isEqualTo(239);
        assertThat(credit(shift("ABSENT", null, "0", null, null), 240, false).minutes()).isZero();
        for (var type : new String[]{"ANNUAL_LEAVE", "COMPENSATORY_LEAVE"}) {
            var paid = credit(shift("ABSENT", null, "0", type, null), 240, false);
            assertThat(paid.minutes()).isEqualTo(240);
            assertThat(paid.reason()).isEqualTo(type);
        }
        assertThat(credit(shift("NOT_REQUIRED", "HOLIDAY", "0", null, null), 240, true).minutes()).isEqualTo(240);
    }

    @Test
    void unpaidIsZeroAndOverlapsOrInconsistentSourcesBlock() {
        assertThat(credit(shift("ABSENT", null, "0", "UNPAID_LEAVE", null), 240, false).minutes()).isZero();
        assertThat(credit(shift("ATTENDED", null, "60", "ANNUAL_LEAVE", null), 240, false).minutes()).isNull();
        assertThat(credit(shift("ATTENDED", null, "14400.01", null, null), 240, false).minutes()).isNull();
        assertThat(credit(shift("NOT_REQUIRED", "TEMPORARY_INACTIVE", "0", null, null), 240, false).minutes()).isNull();
        assertThat(credit(shift("NOT_REQUIRED", "HOLIDAY", "0", null, null), 240, false).minutes()).isNull();
    }
}
