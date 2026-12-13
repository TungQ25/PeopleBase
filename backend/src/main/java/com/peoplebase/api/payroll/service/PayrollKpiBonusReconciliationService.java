package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Evidence;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollKpiBonusReconciliationService {
    private final PayrollKpiBonusCutoffService cutoff;
    private final PayrollKpiBonusAmountService amounts;
    private final PayrollKpiBonusSourceStore store;

    public enum Status { READY, BLOCKED }
    public record Entry(long awardId, long proposalId, int version, Status status, List<String> blockers) {}
    public record Result(long periodId, long employeeId, List<Entry> entries, List<String> blockers) {}
    record Candidate(long awardId, long proposalId, int version, List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result reconcile(String username, long period, long employee) {
        return reconcile(cutoff.resolve(username, period, employee));
    }

    Result reconcile(PayrollKpiBonusCutoffService.Result result) {
        var candidates = result.details().stream().map(detail -> {
            var source = detail.eligibility().source();
            return new Candidate(source.awardId(), source.proposalId(), source.proposalVersion(),
                    amounts.blockers(result.context(), detail));
        }).toList();
        return reconcile(result.context(), candidates);
    }

    Result reconcile(PayrollKpiBonusAmountService.Result result) {
        var candidates = result.checks().stream().map(check -> {
            var source = check.detail().eligibility().source();
            return new Candidate(source.awardId(), source.proposalId(), source.proposalVersion(), check.blockers());
        }).toList();
        return reconcile(result.context(), candidates);
    }

    private Result reconcile(PayrollKpiBonusFoundation.Context context, List<Candidate> candidates) {
        long employee = context.authority().target().employeeId();
        return reconcile(context.periodId(), employee, candidates, store.evidence(context.periodId(), employee));
    }

    static Result reconcile(long period, long employee, List<Candidate> candidates, List<Evidence> evidence) {
        var byAward = candidates.stream().collect(Collectors.groupingBy(Candidate::awardId));
        var entries = new ArrayList<Entry>();
        var all = new LinkedHashSet<String>();
        for (var row : evidence) {
            var issues = new LinkedHashSet<String>();
            var matches = byAward.remove(row.awardId());
            boolean current = false;
            if (matches == null) {
                if (row.publishedHere()) issues.add("KPI_STALE_REVIEW");
            } else if (matches.size() != 1) {
                issues.add("KPI_DUPLICATE_AWARD");
            } else {
                var candidate = matches.getFirst();
                current = row.publishedHere() && row.proposalId() == candidate.proposalId()
                        && row.version() == candidate.version();
                if (!current) issues.add("KPI_SOURCE_MISMATCH");
                issues.addAll(candidate.blockers());
            }
            if (row.blockingIssue()) issues.add("KPI_BLOCKING_SOURCE_ISSUE");
            if (row.claimed()) issues.add(current && row.sameClaim()
                    ? "KPI_ALREADY_CLAIMED" : "KPI_CLAIM_SOURCE_CHANGED");
            entries.add(new Entry(row.awardId(), row.proposalId(), row.version(),
                    issues.isEmpty() ? Status.READY : Status.BLOCKED, List.copyOf(issues)));
            all.addAll(issues);
        }
        // Never silently drop a validated candidate if its publication evidence is missing.
        for (var candidate : candidates) {
            if (!byAward.containsKey(candidate.awardId())) continue;
            var issues = new LinkedHashSet<>(candidate.blockers());
            issues.add("KPI_SOURCE_MISMATCH");
            entries.add(new Entry(candidate.awardId(), candidate.proposalId(), candidate.version(),
                    Status.BLOCKED, List.copyOf(issues)));
            all.addAll(issues);
        }
        return new Result(period, employee, List.copyOf(entries), List.copyOf(all));
    }
}
