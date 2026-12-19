package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.Claim;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.Evaluation;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.Outcome;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollOvertimeReconciliationService {
    private final PayrollOvertimeFoundation access;
    private final PayrollOvertimeSourceResolver sources;
    private final PayrollOvertimeEligibilityService eligibility;
    private final PayrollOvertimeSourceStore store;
    private final PayrollOvertimeBasisService basis;

    public enum Status { READY, BLOCKED, EXCLUDED }
    public record Entry(Evaluation evaluation, Status status, List<String> blockers) {}
    public record Result(long employeeId, PeriodBasis policy, List<Entry> entries, List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result reconcile(String username, long period, long employee) {
        var context = access.view(username, period, employee);
        return reconcile(context, () -> basis.blockers(context));
    }

    Result reconcile(PayrollOvertimeFoundation.Context context, Supplier<List<String>> basisCheck) {
        var target = context.authority().target();
        var checked = eligibility.evaluate(PayrollOvertimePostingService.validate(sources.resolve(context)));
        var claims = store.claims(target.employeeId(), target.from(), target.to());
        return reconcile(checked, claims, basisCheck);
    }

    // Organization coverage is checked by PayrollReadinessService before resolving any employee.
    Result forReadiness(CompensationFoundation.Target target, PeriodBasis policy,
                        List<PayrollPlanEligibilityService.Candidate> days, PayableWorkMinutesService.Preview work) {
        var postings = PayrollOvertimePostingService.validate(sources.resolve(target, policy));
        var checked = eligibility.evaluate(postings, days);
        var claims = store.claims(target.employeeId(), target.from(), target.to());
        return reconcile(checked, claims, () -> work == null ? List.of("INVALID_WORK_CREDIT_POLICY")
                : basis.resolve(policy, work, days).blockers());
    }

    static Result reconcile(PayrollOvertimeEligibilityService.Result checked, List<Claim> claims,
                            Supplier<List<String>> basisCheck) {
        var claimed = claims.stream().collect(Collectors.toMap(Claim::detailId, c -> c));
        var counts = checked.details().stream().collect(Collectors.groupingBy(
                e -> e.posting().source().detail().detailId(), Collectors.counting()));
        var entries = new ArrayList<Entry>();
        var all = new LinkedHashSet<String>();
        List<String> basisIssues = null;
        for (var evaluation : checked.details()) {
            var detail = evaluation.posting().source().detail();
            var issues = new LinkedHashSet<>(evaluation.blockers());
            if (!evaluation.otherPlan()) {
                if (counts.get(detail.detailId()) > 1) issues.add("OT_DUPLICATE_DETAIL");
                var claim = claimed.get(detail.detailId());
                if (claim != null) {
                    var current = detail.current();
                    boolean unchanged = current != null && current.id() == claim.confirmationId()
                            && Objects.equals(current.grantId(), claim.postingId()) && current.livePaidGrant()
                            && current.reversalId() == null;
                    issues.add(unchanged ? "OT_ALREADY_CLAIMED" : "OT_CLAIM_SOURCE_CHANGED");
                }
            }
            if (evaluation.outcome() == Outcome.ELIGIBLE && issues.isEmpty()) {
                if (basisIssues == null) basisIssues = basisCheck.get();
                issues.addAll(basisIssues);
            }
            var status = !issues.isEmpty() ? Status.BLOCKED
                    : evaluation.outcome() == Outcome.EXCLUDED ? Status.EXCLUDED : Status.READY;
            entries.add(new Entry(evaluation, status, List.copyOf(issues)));
            all.addAll(issues);
        }
        return new Result(checked.employeeId(), checked.basis(), List.copyOf(entries), List.copyOf(all));
    }
}
