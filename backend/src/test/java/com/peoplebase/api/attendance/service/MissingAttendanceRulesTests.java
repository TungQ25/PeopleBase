package com.peoplebase.api.attendance.service;

import static com.peoplebase.api.attendance.service.MissingAttendanceRules.validateReceipt;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class MissingAttendanceRulesTests {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate DAY = LocalDate.of(2030, 12, 30);

    @Test
    void receiptOnLastLocalDayCountsEvenWhenHrEntersItLater() {
        Instant midnight = Instant.parse("2031-01-02T17:00:00Z");
        validateReceipt(DAY, 3, ZONE, midnight.minusNanos(1), midnight.plusSeconds(3600));
        assertThatThrownBy(() -> validateReceipt(DAY, 3, ZONE, midnight, midnight))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("quá hạn");
    }

    @Test
    void zeroDaysMeansOnlyThroughEndOfWorkDate() {
        Instant midnight = Instant.parse("2030-12-30T17:00:00Z");
        validateReceipt(DAY, 0, ZONE, midnight.minusSeconds(1), midnight);
        assertThatThrownBy(() -> validateReceipt(DAY, 0, ZONE, midnight, midnight))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void overnightShiftCutoffStartsFromWorkDateNotCheckoutDate() {
        LocalDate workDate = LocalDate.of(2028, 2, 28);
        Instant checkout = Instant.parse("2028-02-28T23:00:00Z"); // 06:00 on leap day in Vietnam
        validateReceipt(workDate, 1, ZONE, checkout, checkout);
        assertThatThrownBy(() -> validateReceipt(workDate, 0, ZONE, checkout, checkout))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("quá hạn");
    }

    @Test
    void futureReceiptIsInvalidEvenWithinCutoff() {
        Instant now = Instant.parse("2030-12-30T10:00:00Z");
        assertThatThrownBy(() -> validateReceipt(DAY, 3, ZONE, now.plusSeconds(1), now))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("không hợp lệ");
    }
}
