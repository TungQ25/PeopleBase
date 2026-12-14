package com.peoplebase.api.attendance.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

final class MissingAttendanceRules {
    private MissingAttendanceRules() {}

    // Use the shift work date even when check-out falls on the following calendar day.
    static void validateReceipt(LocalDate workDate, int cutoffDays, ZoneId businessZone,
            Instant receivedAt, Instant now) {
        if (cutoffDays < 0) throw new IllegalArgumentException("Cutoff must be non-negative");
        if (receivedAt.isAfter(now)) {
            throw new BusinessRuleException("Thời điểm tiếp nhận không hợp lệ.",
                    Map.of("receivedAt", "Không được chọn thời điểm trong tương lai."));
        }
        if (receivedAt.atZone(businessZone).toLocalDate().isAfter(workDate.plusDays(cutoffDays))) {
            throw new BusinessRuleException("Đã quá hạn yêu cầu bổ sung chấm công.",
                    Map.of("receivedAt", "Đã quá hạn tiếp nhận theo ngày công."));
        }
    }
}
