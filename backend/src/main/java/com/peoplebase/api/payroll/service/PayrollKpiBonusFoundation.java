package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import com.peoplebase.api.payroll.service.CompensationFoundation.Authority;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.YearMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true, propagation = Propagation.MANDATORY)
public class PayrollKpiBonusFoundation {
    public static final String VIEW = "payroll.view";

    // The payout period is not the performance cycle. This context contains no bonus amounts.
    public record Context(Authority authority, long periodId, String payoutPeriodCode, String planCode,
                          long policyId, PayrollPeriodStatus status) {}

    private final AuthorizationService auth;
    private final CompensationFoundation scope;
    private final PayrollCoreRepository periods;

    public Context view(String username, long periodId, long employeeId) {
        if (periodId <= 0 || employeeId <= 0)
            throw new BusinessRuleException("Kỳ lương hoặc nhân viên không hợp lệ.");
        if (!auth.access(username).has(VIEW)) throw AuthorizationService.denied();
        var period = periods.findById(periodId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
        var start = period.getStartDate();
        var end = period.getEndDate();
        if (start.getDayOfMonth() != 1 || !YearMonth.from(start).atEndOfMonth().equals(end))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        var authority = scope.view(username, new Target(employeeId, start, end.plusDays(1)), VIEW);
        return new Context(authority, periodId, period.getCode(), period.getPlanCode(),
                period.getPolicyId(), period.getStatus());
    }
}
