package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollCoverageStore;
import com.peoplebase.api.payroll.service.PayrollParticipationResolver.Day;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollPlanEligibilityService {
    private final PayrollParticipationResolver participation;
    private final PayrollCoverageStore coverage;

    public enum Outcome { ELIGIBLE, BLOCKED, EXCLUDED }

    public enum Blocker {
        MISSING_PLAN_ASSIGNMENT, MISSING_EMPLOYMENT_CONTEXT, INACTIVE_POLICY_REVIEW, REHIRE_REVIEW,
        MISSING_PRIMARY_CONTRACT, CONTRACT_PENDING_EFFECTIVE, BLOCKING_PAYROLL_ISSUE
    }

    public record Evaluation(Day source, Outcome outcome, List<Blocker> blockers) {}

    public record Summary(long periodId, long employeeId, Outcome outcome, int eligibleDays,
                          List<Blocker> blockers, List<Evaluation> days) {}

    record Candidate(long employee, LocalDate date, boolean joined, boolean salary, boolean allowancesValid,
                     Evaluation evaluation) {
        boolean compensationCovered() {
            return evaluation.outcome() == Outcome.ELIGIBLE && salary && allowancesValid;
        }
    }

    // Same rules as evaluate(), using a single statement for the organization or a locked input target.
    List<Candidate> candidates(long period, Long employee) {
        var result = new ArrayList<Candidate>();
        for (var source : coverage.sources(period, employee)) {
            var e = source.employment();
            var employment = new PayrollEmploymentResolver.Day(e.date(), PayrollEmploymentResolver.classify(e),
                    e.statusId(), e.placementId());
            var contract = PayrollContractResolver.resolveDay(employment, source.contract());
            var membership = source.membership();
            var day = new Day(membership, contract, PayrollParticipationResolver.classify(membership, contract));
            var evaluation = evaluateDay(day);
            if (evaluation.outcome() != Outcome.EXCLUDED)
                result.add(new Candidate(source.employee(), e.date(), e.joined() != null,
                        source.salary(), source.allowancesValid(), evaluation));
        }
        return result;
    }

    boolean acceptsInput(long period, long employee) {
        var days = candidates(period, employee);
        return !days.isEmpty() && days.stream().allMatch(Candidate::compensationCovered)
                && !coverage.hasBlockingIssue(period, employee);
    }

    // Internal, after caller authorization. A period issue must not rewrite historical day outcomes.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Summary evaluate(long period, long employee) {
        var days = participation.resolve(period, employee).stream().map(this::evaluateDay).toList();
        var blockers = new LinkedHashSet<Blocker>();
        int eligible = 0;
        for (var day : days) {
            blockers.addAll(day.blockers());
            if (day.outcome() == Outcome.ELIGIBLE) eligible++;
        }
        if (coverage.hasBlockingIssue(period, employee)) blockers.add(Blocker.BLOCKING_PAYROLL_ISSUE);
        var outcome = !blockers.isEmpty() ? Outcome.BLOCKED : eligible == 0 ? Outcome.EXCLUDED : Outcome.ELIGIBLE;
        return new Summary(period, employee, outcome, eligible, List.copyOf(blockers), days);
    }

    private Evaluation evaluateDay(Day day) {
        return switch (day.result()) {
            case OTHER_PLAN, OUTSIDE_EMPLOYMENT -> new Evaluation(day, Outcome.EXCLUDED, List.of());
            case PARTICIPATING -> new Evaluation(day, Outcome.ELIGIBLE, List.of());
            case UNASSIGNED, EMPLOYMENT_REVIEW, CONTRACT_REVIEW -> {
                var reasons = new ArrayList<Blocker>();
                if (day.result() == PayrollParticipationResolver.Result.UNASSIGNED)
                    reasons.add(Blocker.MISSING_PLAN_ASSIGNMENT);
                // An assignment gap must not hide a second, independent source problem.
                switch (day.context().employment().result()) {
                    case MISSING_EMPLOYMENT_CONTEXT -> reasons.add(Blocker.MISSING_EMPLOYMENT_CONTEXT);
                    case REHIRE_REVIEW -> reasons.add(Blocker.REHIRE_REVIEW);
                    case INACTIVE_POLICY_REVIEW -> reasons.add(Blocker.INACTIVE_POLICY_REVIEW);
                    case ACTIVE -> {
                        switch (day.context().result()) {
                            case MISSING_PRIMARY_CONTRACT -> reasons.add(Blocker.MISSING_PRIMARY_CONTRACT);
                            case PENDING_EFFECTIVE -> reasons.add(Blocker.CONTRACT_PENDING_EFFECTIVE);
                            case COVERED -> { }
                            case EMPLOYMENT_NOT_ACTIVE -> throw new IllegalStateException("Inconsistent employment");
                        }
                    }
                    default -> throw new IllegalStateException("Unexpected employment outside plan review");
                }
                yield new Evaluation(day, Outcome.BLOCKED, List.copyOf(reasons));
            }
        };
    }
}
