package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollOvertimeDtos.*;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayrollOvertimeQueryService {
    private final PayrollOvertimeFoundation access;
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
