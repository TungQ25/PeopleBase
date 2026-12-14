package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Cutoff;
import com.peoplebase.api.payroll.service.PayrollKpiBonusEligibilityService.Evaluation;
import com.peoplebase.api.payroll.service.PayrollKpiBonusFoundation.Context;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollKpiBonusCutoffService {
    private final PayrollKpiBonusEligibilityService eligibility;
    private final PayrollKpiBonusSourceStore store;

    public enum Timing { BEFORE_FIRST_LOCK, BEFORE_CUTOFF, MISSED_CUTOFF, UNKNOWN }
    public record Detail(Evaluation eligibility, Timing timing, boolean candidate) {}
    public record Result(Context context, Cutoff cutoff, List<Detail> details) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result resolve(String username, long period, long employee) {
        var result = eligibility.evaluate(username, period, employee);
        var cutoff = store.cutoff(period);
        var status = result.context().status();
        var details = result.details().stream().map(e -> {
            var timing = classify(status, cutoff, e.source().approvedAt());
            boolean candidate = status == PayrollPeriodStatus.OPEN && e.blockers().isEmpty()
                    && (timing == Timing.BEFORE_FIRST_LOCK || timing == Timing.BEFORE_CUTOFF);
            return new Detail(e, timing, candidate);
        }).toList();
        return new Result(result.context(), cutoff, details);
    }

    // Before the first lock this is provisional. A future writer must recheck in its lock transaction.
    static Timing classify(PayrollPeriodStatus status, Cutoff cutoff, Instant approvedAt) {
        if (cutoff.historyUnknown()) return Timing.UNKNOWN;
        if (cutoff.firstLockedAt() == null)
            return status == PayrollPeriodStatus.OPEN ? Timing.BEFORE_FIRST_LOCK : Timing.UNKNOWN;
        return approvedAt.isBefore(cutoff.firstLockedAt()) ? Timing.BEFORE_CUTOFF : Timing.MISSED_CUTOFF;
    }
}
