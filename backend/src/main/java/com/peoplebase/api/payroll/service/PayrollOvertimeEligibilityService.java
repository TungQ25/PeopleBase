package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.PayrollParticipationStore;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService.Check;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService.Status;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Candidate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollOvertimeEligibilityService {
    private final PayrollOvertimePostingService postings;
    private final PayrollPlanEligibilityService plans;
    private final PayrollParticipationStore participation;

    public enum Outcome { ELIGIBLE, BLOCKED, EXCLUDED }

    public record Evaluation(Check posting, Outcome outcome, Long assignmentId, Long contractId,
                             BigDecimal multiplier, List<String> blockers, boolean otherPlan) {}
    public record Result(long employeeId, PeriodBasis basis, List<Evaluation> details) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result evaluate(String username, long period, long employee) {
        return evaluate(postings.validate(username, period, employee));
    }

    Result evaluate(PayrollOvertimePostingService.Result result) {
        long employee = result.employeeId();
        long period = result.basis().periodId();
        if (result.checks().isEmpty()) return new Result(employee, result.basis(), List.of());
        return evaluate(result, plans.candidates(period, employee));
    }

    Result evaluate(PayrollOvertimePostingService.Result result, List<Candidate> days) {
        long employee = result.employeeId();
        long period = result.basis().periodId();
        var candidates = days.stream()
                .collect(Collectors.toMap(Candidate::date, c -> c));
        // Coverage omits both other-plan days and employees outside the employment interval.
        var otherPlan = participation.days(period, employee).stream()
                .filter(PayrollParticipationStore.Membership::otherPlanOnly)
                .map(PayrollParticipationStore.Membership::date).collect(Collectors.toSet());
        var details = result.checks().stream().map(check -> {
            var date = check.source().detail().workDate();
            return evaluate(check, candidates.get(date), otherPlan.contains(date));
        }).toList();
        return new Result(employee, result.basis(), details);
    }

    static Evaluation evaluate(Check check, Candidate day, boolean otherPlan) {
        if (otherPlan || check.status() == Status.NO_OVERTIME || check.status() == Status.COMPENSATORY_LEAVE)
            return new Evaluation(check, Outcome.EXCLUDED, null, null, null, List.of(), otherPlan);
        if (check.status() == Status.BLOCKED)
            return new Evaluation(check, Outcome.BLOCKED, null, null, null, check.blockers(), false);

        var detail = check.source().detail();
        var issues = new ArrayList<String>();
        Long assignment = null;
        Long contract = null;
        if (day == null) {
            issues.add("OT_OUTSIDE_EMPLOYMENT");
        } else {
            var evaluation = day.evaluation();
            evaluation.blockers().forEach(reason -> issues.add(reason.name()));
            assignment = evaluation.source().membership().assignmentId();
            var primary = evaluation.source().context().contract();
            if (primary != null) contract = primary.id();
            if (!day.salary()) issues.add("MISSING_OR_OVERLAP_SALARY");
            if (!day.allowancesValid()) issues.add("INVALID_ALLOWANCE_SOURCE");
        }
        if ("CONTRACTOR".equals(detail.employeeType())) issues.add("OT_INELIGIBLE_EMPLOYEE_TYPE");
        if (detail.policyRevision() == null) issues.add("OT_POLICY_NOT_EFFECTIVE");
        else if (detail.paidMultiplier() == null || detail.paidMultiplier().signum() <= 0)
            issues.add("OT_INVALID_MULTIPLIER");
        return issues.isEmpty()
                ? new Evaluation(check, Outcome.ELIGIBLE, assignment, contract, detail.paidMultiplier(), List.of(), false)
                : new Evaluation(check, Outcome.BLOCKED, assignment, contract, null, List.copyOf(issues), false);
    }
}
