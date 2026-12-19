package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Authority;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true, propagation = Propagation.MANDATORY)
public class PayrollOvertimeFoundation {
    public static final String VIEW = "payroll.view";

    public record Context(Authority authority, PeriodBasis basis) {}

    private final AuthorizationService auth;
    private final CompensationFoundation scope;
    private final PayrollInputStore periods;
    private final OvertimeBasisPolicyStore policies;

    public Context view(String username, long period, long employee) {
        if (period <= 0 || employee <= 0)
            throw new BusinessRuleException("Kỳ lương hoặc nhân viên không hợp lệ.");
        if (!auth.access(username).has(VIEW)) throw AuthorizationService.denied();
        var range = periods.period(period);
        if (range.start().getDayOfMonth() != 1 || !YearMonth.from(range.start()).atEndOfMonth().equals(range.end()))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        var authority = sourceAuthority(username,employee,range.start(),range.end());
        return new Context(authority, verifiedBasis(period).orElseThrow(
                () -> new ConflictException("Thiếu chính sách hoặc chứng từ căn cứ tính OT hợp lệ.")));
    }

    public Authority sourceAuthority(String username,long employee,java.time.LocalDate from,java.time.LocalDate to) {
        return scope.view(username,new Target(employee,from,to.plusDays(1)),VIEW);
    }

    Optional<PeriodBasis> verifiedBasis(long period) {
        return policies.findForPeriod(period).filter(basis -> {
            var codes = basis.componentCodes();
            return !codes.isEmpty() && new HashSet<>(codes).size() == codes.size()
                    && policies.eligibleComponents().containsAll(codes);
        });
    }
}
