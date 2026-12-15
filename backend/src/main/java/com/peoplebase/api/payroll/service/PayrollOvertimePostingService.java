package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.service.PayrollOvertimeSourceResolver.Source;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollOvertimePostingService {
    private final PayrollOvertimeSourceResolver sources;

    public enum Status { BLOCKED, NO_OVERTIME, COMPENSATORY_LEAVE, PAID_GRANT }

    public record Check(Source source, Status status, Long paidPostingId, List<String> blockers) {}
    public record Result(long employeeId, PeriodBasis basis, List<Check> checks) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result validate(String username, long period, long employee) {
        return validate(sources.resolve(username, period, employee));
    }

    static Result validate(PayrollOvertimeSourceResolver.Result result) {
        return new Result(result.employeeId(), result.basis(), result.sources().stream()
                .map(PayrollOvertimePostingService::check).toList());
    }

    // Keep every detail for reconciliation. Only a live PAID grant can advance to eligibility checks.
    private static Check check(Source source) {
        if (!source.blockers().isEmpty()) return new Check(source, Status.BLOCKED, null, source.blockers());
        var confirmation = source.detail().current();
        if ("CONFIRMED_NO_OVERTIME".equals(confirmation.status()))
            return new Check(source, Status.NO_OVERTIME, null, List.of());
        if ("COMPENSATORY_LEAVE".equals(confirmation.outcome()))
            return new Check(source, Status.COMPENSATORY_LEAVE, null, List.of());
        if (!"CONFIRMED".equals(confirmation.status()) || !"PAID".equals(confirmation.outcome())
                || confirmation.seconds().signum() <= 0)
            return blocked(source, "OT_INVALID_PAID_SOURCE");
        if (confirmation.grantId() == null) return blocked(source, "OT_PAID_POSTING_MISSING");
        if (confirmation.reversalId() != null) return blocked(source, "OT_PAID_POSTING_REVERSED");
        if (!confirmation.livePaidGrant()) return blocked(source, "OT_INVALID_PAID_SOURCE");
        return new Check(source, Status.PAID_GRANT, confirmation.grantId(), List.of());
    }

    private static Check blocked(Source source, String reason) {
        return new Check(source, Status.BLOCKED, null, List.of(reason));
    }
}
