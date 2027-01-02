package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Source;
import com.peoplebase.api.payroll.service.PayrollKpiBonusFoundation.Context;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Summary;
import java.util.LinkedHashSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollKpiBonusEligibilityService {
    private final PayrollKpiBonusSourceResolver sources;
    private final PayrollPlanEligibilityService plans;

    public enum Outcome { ELIGIBLE, BLOCKED }
    public record Evaluation(Source source, Outcome outcome, List<String> blockers) {}
    public record Result(Context context, List<Evaluation> details) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result evaluate(String username, long period, long employee) {
        var resolved = sources.resolve(username, period, employee);
        if (resolved.sources().isEmpty()) return new Result(resolved.context(), List.of());
        var summary = plans.evaluate(period, employee);
        return new Result(resolved.context(), resolved.sources().stream().map(s -> evaluate(s, summary)).toList());
    }

    // The performance cycle pins the tier. Payroll participation belongs to the payout period.
    static Evaluation evaluate(Source source, Summary plan) {
        var issues = new LinkedHashSet<String>();
        if (!source.regular()) issues.add("KPI_INELIGIBLE_EMPLOYEE_TYPE");
        if (source.resigned()) issues.add("KPI_RESIGNED_REVIEW");
        if (!source.policyValid()) issues.add("KPI_INVALID_BONUS_POLICY");
        if (!source.tierValid()) issues.add("KPI_INVALID_BONUS_TIER");
        issues.addAll(populationBlockers(plan));
        return new Evaluation(source, issues.isEmpty() ? Outcome.ELIGIBLE : Outcome.BLOCKED, List.copyOf(issues));
    }

    static List<String> populationBlockers(Summary plan) {
        var issues = new LinkedHashSet<String>();
        plan.blockers().forEach(reason -> issues.add(reason.name()));
        for (var day : plan.days()) {
            var context = day.source().context();
            if (context.employment().result() == PayrollEmploymentResolver.Result.CEO_EXCLUDED)
                issues.add("KPI_CEO_EXCLUDED");
            if (day.outcome() == PayrollPlanEligibilityService.Outcome.ELIGIBLE
                    && "PROBATION".equals(context.contract().type()))
                issues.add("KPI_PROBATION_CONTRACT");
        }
        if (plan.outcome() == PayrollPlanEligibilityService.Outcome.EXCLUDED)
            issues.add("KPI_OUTSIDE_PAYROLL_POPULATION");
        return List.copyOf(issues);
    }

}
