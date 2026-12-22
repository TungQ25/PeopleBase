package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.Detail;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollOvertimeSourceResolver {
    private final PayrollOvertimeFoundation access;
    private final PayrollOvertimeSourceStore store;

    public record Source(Detail detail, List<String> blockers) {}
    public record Result(long employeeId, PeriodBasis basis, List<Source> sources) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result resolve(String username, long period, long employee) {
        return resolve(access.view(username, period, employee));
    }

    Result resolve(PayrollOvertimeFoundation.Context context) {
        var target = context.authority().target();
        return resolve(target, context.basis());
    }

    Result resolve(CompensationFoundation.Target target, PeriodBasis basis) {
        var sources = store.read(target.employeeId(), target.from(), target.to()).stream()
                .map(PayrollOvertimeSourceResolver::inspect).toList();
        return new Result(target.employeeId(), basis, sources);
    }

    // Confirmation evidence only. A stable confirmation does not authorize cash payment.
    private static Source inspect(Detail detail) {
        var current = detail.current();
        if (current == null) return new Source(detail, List.of("OT_PENDING_CONFIRMATION"));
        var issues = new ArrayList<String>();
        if (current.calculationId() == null || current.stale()) issues.add("OT_STALE_CALCULATION");
        if (current.blocked()) issues.add("OT_BLOCKED_SOURCE");
        return new Source(detail, List.copyOf(issues));
    }
}
