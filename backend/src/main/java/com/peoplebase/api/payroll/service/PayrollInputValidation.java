package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollCoverageStore;
import com.peoplebase.api.payroll.repository.PayrollCoverageStore.Candidate;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Authority;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollInputValidation {
    public enum ManualComponent {
        PROJECT_BONUS, OTHER_EARNINGS, ADVANCE_RECOVERY, OTHER_DEDUCTIONS
    }

    public record Deductions(BigDecimal bhxh, BigDecimal bhyt, BigDecimal bhtn, BigDecimal pit) {
        public Deductions {
            bhxh = vnd(bhxh);
            bhyt = vnd(bhyt);
            bhtn = vnd(bhtn);
            pit = vnd(pit);
        }

        public boolean hasZero() {
            return bhxh.signum() == 0 || bhyt.signum() == 0 || bhtn.signum() == 0 || pit.signum() == 0;
        }
    }

    public record Manual(ManualComponent component, BigDecimal amount, String sourceNote,
                         Long evidenceAssetId, String idempotencyKey) {
        public Manual {
            if (component == null) throw new BusinessRuleException("Thiếu thành phần nhập tay.");
            amount = vnd(amount);
            sourceNote = source(sourceNote);
            idempotencyKey = required(idempotencyKey, 255);
            if (evidenceAssetId != null && evidenceAssetId <= 0
                    || evidenceAssetId == null && (component == ManualComponent.ADVANCE_RECOVERY
                    || component == ManualComponent.OTHER_EARNINGS))
                throw new BusinessRuleException("Cần chứng từ hợp lệ cho khoản nhập tay.");
        }
    }

    private final PayrollInputFoundation access;
    private final PayrollCoverageStore coverage;
    private final PayrollPolicyDecision decisions;
    private final Clock clock;

    public Authority lockPeriod(String username, Action action, long period, Collection<Long> employees) {
        var authority = access.lock(username, action, period, employees);
        var start = authority.period().start();
        if (start.getDayOfMonth() != 1 || !YearMonth.from(start).atEndOfMonth().equals(authority.period().end()))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        return authority;
    }

    // Import uses this result to reject a row without marking the batch transaction rollback-only.
    public boolean eligible(Authority authority, long employee) {
        if (authority.action() == Action.VIEW || !authority.employees().contains(employee))
            throw AuthorizationService.denied();
        var days = coverage.candidates(authority.period().id(), employee);
        return !days.isEmpty() && days.stream().allMatch(Candidate::compensationCovered);
    }

    public void checkEmployee(Authority authority, long employee) {
        if (!eligible(authority, employee))
            throw new BusinessRuleException("Nhân viên chưa đủ nguồn việc làm, hợp đồng hoặc lương trong kỳ.");
    }

    public void checkManualEntry(Authority authority, long employee, Manual input) {
        if (authority.action() != Action.ENTER) throw AuthorizationService.denied();
        checkEmployee(authority, employee);
        if (input.evidenceAssetId() != null
                && !decisions.lockDecision(input.evidenceAssetId(), authority.actorId(), clock.instant()))
            throw new BusinessRuleException("Chứng từ không hợp lệ hoặc không thuộc người nhập.");
    }

    public static String source(String note) {
        return required(note, 2000);
    }

    private static String required(String text, int max) {
        if (text == null || text.isBlank() || text.length() > max || text.indexOf(0) >= 0)
            throw new BusinessRuleException("Nguồn hoặc khóa nhập liệu không hợp lệ.");
        return text.strip();
    }

    private static BigDecimal vnd(BigDecimal value) {
        // Bound exponent expansion to the PostgreSQL NUMERIC integer limit before normalization.
        if (value == null || value.signum() < 0 || (long) value.precision() - value.scale() > 131072
                || value.stripTrailingZeros().scale() > 0)
            throw new BusinessRuleException("Phải nhập đủ số tiền nguyên VND không âm.");
        return value.signum() == 0 ? BigDecimal.ZERO : value.setScale(0);
    }
}
