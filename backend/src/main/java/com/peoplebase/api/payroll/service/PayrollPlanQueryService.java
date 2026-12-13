package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollPlanDtos.*;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.repository.PayrollPlanQueryStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayrollPlanQueryService {
    private final CompensationFoundation scope;
    private final PayrollPlanQueryStore store;
    private final PayrollInputStore periods;
    private final PayrollPlanEligibilityService evaluator;

    public List<Assignment> list(long employee, String code, LocalDate on, String username) {
        if (code != null && (code.isBlank() || code.strip().length() > 50))
            throw new BusinessRuleException("Mã kế hoạch lương không hợp lệ.");
        if (on != null && (on.getYear() < 1 || on.getYear() > 9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        return find(username, employee, null, code == null ? null : code.strip(), on);
    }

    public History history(long employee, long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID phân bổ không hợp lệ.");
        var rows = find(username, employee, id, null, null);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy phân bổ kế hoạch lương.");
        var row = rows.getFirst();
        return new History(row, store.events(row));
    }

    private List<Assignment> find(String username, long employee, Long id, String code, LocalDate on) {
        check(username, employee, on, List.of());
        var rows = store.find(employee, id, code, on);
        if (!rows.isEmpty()) check(username, employee, on, rows.stream()
                .map(r -> new Target(employee, r.effectiveFrom(), r.effectiveTo())).toList());
        return rows;
    }

    public Eligibility eligibility(long employee, long period, String username) {
        if (period <= 0) throw new BusinessRuleException("ID kỳ lương không hợp lệ.");
        check(username, employee, null, List.of());
        var range = periods.period(period);
        check(username, employee, null, List.of(new Target(employee, range.start(), range.end().plusDays(1))));
        var summary = evaluator.evaluate(period, employee);
        var plan = summary.days().getFirst().source().membership();
        var days = summary.days().stream().map(d -> new EligibilityDay(d.source().membership().date(),
                d.source().membership().assignmentId(), d.source().result().name(), d.outcome().name(),
                d.blockers().stream().map(Enum::name).toList())).toList();
        return new Eligibility(period, employee, plan.planCode(), plan.policyId(), summary.outcome().name(),
                summary.eligibleDays(), summary.blockers().stream().map(Enum::name).toList(), days);
    }

    private void check(String username, long employee, LocalDate on, List<Target> ranges) {
        if (employee <= 0) throw new BusinessRuleException("ID nhân viên không hợp lệ.");
        scope.checkReadScope(username, employee, on, ranges, PayrollPlanFoundation.VIEW);
    }
}
