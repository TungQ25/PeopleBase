package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.repository.PayrollEmploymentStore;
import com.peoplebase.api.payroll.repository.PayrollEmploymentStore.Evidence;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollEmploymentResolver {
    private final PayrollEmploymentStore store;

    public enum Result {
        ACTIVE, BEFORE_JOIN, ONBOARDING_CANCELLED, AFTER_EXIT, CEO_EXCLUDED,
        MISSING_EMPLOYMENT_CONTEXT, INACTIVE_POLICY_REVIEW, REHIRE_REVIEW
    }

    public record Day(LocalDate date, Result result, Long statusPeriodId, Long placementId) {}

    // Internal payroll source for an already scoped employee. ACTIVE is not a pay decision.
    @Transactional(readOnly = true)
    public List<Day> resolve(long period, long employee) {
        var rows = store.days(period, employee);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy kỳ lương hoặc nhân viên.");
        return rows.stream().map(e -> new Day(e.date(), classify(e), e.statusId(), e.placementId())).toList();
    }

    static Result classify(Evidence e) {
        var date = e.date();
        if (e.cancelled()) return Result.ONBOARDING_CANCELLED;
        if (e.joined() == null)
            return date.isBefore(e.planned()) ? Result.BEFORE_JOIN : Result.MISSING_EMPLOYMENT_CONTEXT;
        if (date.isBefore(e.joined())) return Result.BEFORE_JOIN;
        if (e.ambiguousExit() || e.terminated() != null && e.lastWorkingDay() != null
                && !e.terminated().equals(e.lastWorkingDay())) return Result.MISSING_EMPLOYMENT_CONTEXT;

        // An approved LWD is inclusive even if Lifecycle has not yet applied the exit.
        LocalDate end = e.lastWorkingDay() != null ? e.lastWorkingDay() : e.terminated();
        if (end != null && date.isAfter(end) || e.resignedFrom() != null && !date.isBefore(e.resignedFrom())) {
            // A later status segment alone cannot prove a new HR-confirmed employment interval.
            if (e.statusFrom() != null && !"RESIGNED".equals(e.status())
                    && (end != null && e.statusFrom().isAfter(end)
                        || e.resignedFrom() != null && e.statusFrom().isAfter(e.resignedFrom())))
                return Result.REHIRE_REVIEW;
            return Result.AFTER_EXIT;
        }
        if ("CEO".equals(e.level())) return Result.CEO_EXCLUDED;
        if (e.placementId() == null || e.statusId() == null) return Result.MISSING_EMPLOYMENT_CONTEXT;
        if ("TEMPORARILY_INACTIVE".equals(e.status())) return Result.INACTIVE_POLICY_REVIEW;
        return "ACTIVE".equals(e.status()) ? Result.ACTIVE : Result.MISSING_EMPLOYMENT_CONTEXT;
    }
}
