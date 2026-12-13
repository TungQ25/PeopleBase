package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollParticipationStore;
import com.peoplebase.api.payroll.repository.PayrollParticipationStore.Membership;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollParticipationResolver {
    private final PayrollContractResolver contracts;
    private final PayrollParticipationStore assignments;

    public enum Result { OUTSIDE_EMPLOYMENT, OTHER_PLAN, UNASSIGNED, EMPLOYMENT_REVIEW, CONTRACT_REVIEW, PARTICIPATING }

    public record Day(Membership membership, PayrollContractResolver.Day context, Result result) {}

    // Internal caller supplies an authorized employee. Preserve the full period for downstream denominators.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Day> resolve(long period, long employee) {
        var context = contracts.resolve(period, employee);
        var membership = assignments.days(period, employee);
        if (membership.size() != context.size()) throw inconsistent();
        var result = new ArrayList<Day>(context.size());
        for (int i = 0; i < context.size(); i++) {
            var current = membership.get(i);
            var day = context.get(i);
            if (!current.date().equals(day.employment().date())
                    || i > 0 && !current.date().equals(membership.get(i - 1).date().plusDays(1)))
                throw inconsistent();
            result.add(new Day(current, day, classify(current, day)));
        }
        return List.copyOf(result);
    }

    private Result classify(Membership membership, PayrollContractResolver.Day day) {
        return switch (day.employment().result()) {
            case BEFORE_JOIN, ONBOARDING_CANCELLED, AFTER_EXIT, CEO_EXCLUDED -> Result.OUTSIDE_EMPLOYMENT;
            case MISSING_EMPLOYMENT_CONTEXT, INACTIVE_POLICY_REVIEW, REHIRE_REVIEW, ACTIVE -> {
                if (membership.otherPlanOnly()) yield Result.OTHER_PLAN;
                if (membership.assignmentId() == null) yield Result.UNASSIGNED;
                yield switch (day.result()) {
                    case EMPLOYMENT_NOT_ACTIVE -> Result.EMPLOYMENT_REVIEW;
                    case MISSING_PRIMARY_CONTRACT, PENDING_EFFECTIVE -> Result.CONTRACT_REVIEW;
                    case COVERED -> Result.PARTICIPATING;
                };
            }
        };
    }

    private static ConflictException inconsistent() {
        return new ConflictException("Ngày tham gia kỳ lương bị trùng hoặc không khớp lịch sử nhân sự.");
    }
}
