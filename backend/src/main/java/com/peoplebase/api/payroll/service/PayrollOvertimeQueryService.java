package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollOvertimeDtos.*;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.ApprovedInterval;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayrollOvertimeQueryService {
    private final PayrollOvertimeFoundation access;
    private final CompensationFoundation compensation;
    private final PayrollOvertimeReconciliationService reconciliation;
    private final PayrollOvertimeBasisService hourly;
    private final PayrollOvertimeSourceStore store;

    public Sources sources(long period, long employee, String username) {
        var report = reconciliation.reconcile(username, period, employee);
        var policy = report.policy();
        var details = report.entries().stream().map(entry -> {
            var evaluation = entry.evaluation();
            var check = evaluation.posting();
            var d = check.source().detail();
            var c = d.current();
            return new Detail(d.requestId(), d.detailId(), d.workDate(), d.policyId(), d.lastVersion(),
                    c == null ? null : c.id(), c == null ? null : c.version(), c == null ? null : c.outcome(),
                    c == null ? null : c.seconds(), c == null ? null : c.grantId(), c == null ? null : c.reversalId(),
                    check.status().name(), evaluation.otherPlan(), evaluation.multiplier(),
                    entry.status().name(), entry.blockers());
        }).toList();
        return new Sources(period, employee, policy.planCode(), policy.policyId(), policy.policyVersion(),
                policy.basisId(), policy.basisVersion(), report.blockers(), details);
    }

    public Basis basis(long period, long employee, String username) {
        var result = hourly.preview(username, period, employee);
        var policy = result.policy();
        return new Basis(period, employee, policy.basisId(), policy.basisVersion(), policy.componentCodes(),
                result.actualSeconds(), result.earnedAmount(), result.hourlyRate(), result.blockers());
    }

    public PayPreview payPreview(long period, long employee, String username) {
        var context = access.view(username, period, employee);
        var target = context.authority().target();
        compensation.view(username, target);

        var basis = hourly.resolve(context);
        var report = reconciliation.reconcile(context, basis::blockers);
        var approved = store.approvedIntervals(employee, target.from(), target.to()).stream()
                .collect(Collectors.toMap(ApprovedInterval::detailId, Function.identity()));
        var blockers = new LinkedHashSet<>(report.blockers());
        boolean hasReady = report.entries().stream().anyMatch(e -> e.status() == PayrollOvertimeReconciliationService.Status.READY);
        if (!hasReady && blockers.isEmpty()) blockers.add("OT_NO_ELIGIBLE_PAID_SOURCE");
        var rows = report.entries().stream().map(entry -> {
            var check = entry.evaluation().posting();
            var detail = check.source().detail();
            var interval = approved.get(detail.detailId());
            var confirmation = detail.current();
            var multiplier = entry.evaluation().multiplier();
            String outcome = confirmation == null ? null : "CONFIRMED_NO_OVERTIME".equals(confirmation.status())
                    ? confirmation.status() : confirmation.outcome();
            String amount = null;
            if (blockers.isEmpty() && entry.status() == PayrollOvertimeReconciliationService.Status.READY)
                amount = amountText(PayrollEarningsCalculator.paidOvertimeAmount(
                        confirmation.seconds(), basis.hourlyRate(), multiplier));
            return new PreviewRow(detail.requestId(), interval.requestStatus(), detail.detailId(), detail.workDate(),
                    detail.dayContext(), detail.policyId(), detail.policyRevision(),
                    confirmation == null ? null : confirmation.windowId(),
                    confirmation == null ? null : confirmation.version(), amountText(interval.seconds()),
                    confirmation == null ? null : amountText(confirmation.seconds()),
                    outcome, amountText(multiplier),
                    entry.status().name(), amount, entry.blockers());
        }).toList();
        String total = blockers.isEmpty() ? rows.stream().map(PreviewRow::amount).filter(Objects::nonNull)
                .map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString() : null;
        return new PayPreview(period, employee, target.from(), target.to().minusDays(1),
                context.basis().basisId(), context.basis().basisVersion(), context.basis().componentCodes(),
                amountText(basis.actualSeconds()), amountText(basis.earnedAmount()), amountText(basis.hourlyRate()),
                total, rows, List.copyOf(blockers));
    }

    private static String amountText(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    public History history(long period, long employee, LocalDate date, Long beforeId, int limit, String username) {
        var target = access.view(username, period, employee).authority().target();
        if (date != null && (date.isBefore(target.from()) || !date.isBefore(target.to())))
            throw new BusinessRuleException("Ngày OT phải thuộc kỳ lương.");
        if (beforeId != null && beforeId <= 0 || limit < 1 || limit > 100)
            throw new BusinessRuleException("Mốc hoặc số bản ghi lịch sử OT không hợp lệ.");
        var rows = store.history(employee, target.from(), target.to(), date, beforeId, limit + 1);
        var items = List.copyOf(rows.subList(0, Math.min(limit, rows.size())));
        return new History(period, employee, items, rows.size() > limit ? items.getLast().id() : null);
    }
}
