package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import java.sql.Timestamp;
import java.time.*;
import java.util.function.IntSupplier;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PayrollPolicyDecision {
    private final JdbcTemplate jdbc;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    LocalDate businessDate() {
        return calendar.businessDateContext(clock).date();
    }

    // Called after the command authority lock, before appending the policy version.
    BusinessDateContext validate(long actor, long asset, LocalDate start, LocalDate end,
                                 int expectedVersion, IntSupplier lastVersion) {
        var business = calendar.lockBusinessDate(clock);

        if (start.isBefore(business.date()) || start.getYear() > 9999
                || end != null && (!end.isAfter(start) || end.getYear() > 9999))
            throw new BusinessRuleException("Khoảng hiệu lực không hợp lệ hoặc bắt đầu trong quá khứ.");
        int version = lastVersion.getAsInt();
        if (version != expectedVersion || version == Integer.MAX_VALUE)
            throw new ConflictException("Phiên bản chính sách đã thay đổi hoặc không thể tăng tiếp.");
        if (!lockDecision(asset, actor, business.checkedAt()))
            throw new BusinessRuleException("Chứng từ quyết định lương không hợp lệ hoặc không thuộc người thực hiện.");
        var now = calendar.lockBusinessDate(clock);
        if (!now.date().equals(business.date()) || !now.settingsId().equals(business.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ đã thay đổi. Vui lòng thực hiện lại.");
        return now;
    }

    boolean lockDecision(long asset, long actor, Instant now) {
        return !jdbc.queryForList("""
                select id from document_assets where id=? and uploaded_by_id=? and uploaded_at<=?
                    and byte_size>0 and classification='PAYROLL_DECISION' for share
                """, Long.class, asset, actor, Timestamp.from(now)).isEmpty();
    }
}
