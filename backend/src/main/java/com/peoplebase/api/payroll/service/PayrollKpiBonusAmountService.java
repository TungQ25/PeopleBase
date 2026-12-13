package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Amount;
import com.peoplebase.api.payroll.service.PayrollKpiBonusCutoffService.Detail;
import com.peoplebase.api.payroll.service.PayrollKpiBonusFoundation.Context;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollKpiBonusAmountService {
    private final PayrollKpiBonusCutoffService cutoff;
    private final CompensationFoundation compensation;
    private final PayrollKpiBonusSourceStore store;

    public record Check(Detail detail, BigDecimal approvedAmount, BigDecimal previewVnd, List<String> blockers) {}
    public record Result(Context context, List<Check> checks) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result validate(String username, long period, long employee) {
        var result = cutoff.resolve(username, period, employee);
        var context = result.context();
        compensation.view(username, context.authority().target());
        var checks = result.details().stream().map(detail -> {
            return check(context, detail);
        }).toList();
        return new Result(context, checks);
    }

    // An already scoped payroll reader can reconcile blockers without receiving compensation values.
    List<String> blockers(Context context, Detail detail) {
        return check(context, detail).blockers();
    }

    private Check check(Context context, Detail detail) {
        var amount = store.amount(context.authority().target().employeeId(), context.payoutPeriodCode(),
                detail.eligibility().source()).orElse(null);
        var blockers = new ArrayList<>(detail.eligibility().blockers());
        if (context.status() != PayrollPeriodStatus.OPEN) blockers.add("PERIOD_NOT_OPEN");
        switch (detail.timing()) {
            case MISSED_CUTOFF -> blockers.add("KPI_MISSED_CUTOFF");
            case UNKNOWN -> blockers.add("KPI_CUTOFF_UNKNOWN");
            default -> { }
        }
        blockers.addAll(issues(amount));
        if (!detail.candidate() || !blockers.isEmpty())
            return new Check(detail, null, null, List.copyOf(blockers));
        return new Check(detail, amount.approved(), amount.approved().setScale(0, RoundingMode.HALF_UP), List.of());
    }

    static List<String> issues(Amount amount) {
        if (amount == null) return List.of("KPI_SOURCE_MISMATCH");
        var issues = new ArrayList<String>();
        if (!amount.traceValid()) issues.add("KPI_INVALID_APPROVAL_TRACE");
        if (!amount.componentValid()) issues.add("KPI_INVALID_COMPONENT");
        if (!"VND".equals(amount.currency())) issues.add("KPI_INVALID_CURRENCY");
        if (amount.approved() == null || amount.approved().signum() < 0 || amount.proposed() == null
                || amount.approved().compareTo(amount.proposed()) != 0)
            issues.add("KPI_INVALID_APPROVED_AMOUNT");
        return List.copyOf(issues);
    }
}
