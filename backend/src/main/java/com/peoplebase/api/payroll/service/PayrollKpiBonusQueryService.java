package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollKpiBonusDtos.*;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.service.PayrollKpiBonusReconciliationService.Status;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayrollKpiBonusQueryService {
    private final PayrollKpiBonusFoundation access;
    private final PayrollKpiBonusCutoffService cutoff;
    private final PayrollKpiBonusAmountService amounts;
    private final PayrollKpiBonusReconciliationService reconciliation;
    private final PayrollKpiBonusSourceStore store;

    public Sources sources(String username, long period, long employee) {
        var result = cutoff.resolve(username, period, employee);
        var report = reconciliation.reconcile(result);
        var timings = result.details().stream().collect(Collectors.toMap(
                d -> d.eligibility().source().proposalId(), d -> d.timing().name(), (first, ignored) -> first));
        var entries = report.entries().stream().map(e -> new Entry(e.awardId(), e.proposalId(), e.version(),
                timings.get(e.proposalId()), e.status().name(), e.blockers())).toList();
        return new Sources(period, employee, result.context().payoutPeriodCode(), result.context().status().name(),
                result.cutoff().firstLockedAt(), result.cutoff().historyUnknown(), entries, report.blockers());
    }

    public Amounts amounts(String username, long period, long employee) {
        var result = amounts.validate(username, period, employee);
        var report = reconciliation.reconcile(result);
        var checks = result.checks().stream().collect(Collectors.toMap(
                c -> c.detail().eligibility().source().proposalId(), Function.identity(), (first, ignored) -> first));
        var entries = report.entries().stream().map(e -> {
            var check = e.status() == Status.READY ? checks.get(e.proposalId()) : null;
            return new Amount(e.proposalId(), e.version(), check == null ? null : check.approvedAmount(),
                    check == null ? null : check.previewVnd(), e.blockers());
        }).toList();
        return new Amounts(period, employee, entries);
    }

    public History history(String username, long period, long employee, Long cycle, Long before, int limit) {
        access.view(username, period, employee);
        if (cycle != null && cycle <= 0 || before != null && before <= 0 || limit < 1 || limit > 100)
            throw new BusinessRuleException("Chu kỳ, mốc hoặc số bản ghi lịch sử thưởng KPI không hợp lệ.");
        var rows = store.history(period, employee, cycle, before, limit + 1);
        var items = List.copyOf(rows.subList(0, Math.min(limit, rows.size())));
        return new History(period, employee, items, rows.size() > limit ? items.getLast().proposalId() : null);
    }
}
