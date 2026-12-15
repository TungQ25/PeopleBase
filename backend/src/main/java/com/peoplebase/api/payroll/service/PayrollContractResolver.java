package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollContractStore;
import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollContractResolver {
    private final PayrollEmploymentResolver employment;
    private final PayrollContractStore contracts;

    public enum Result { EMPLOYMENT_NOT_ACTIVE, MISSING_PRIMARY_CONTRACT, PENDING_EFFECTIVE, COVERED }

    public record Day(PayrollEmploymentResolver.Day employment, Result result, Contract contract) {}

    // Internal source for an already scoped employee. Keep the employment reason for downstream review.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Day> resolve(long period, long employee) {
        var days = employment.resolve(period, employee);
        var sources = contracts.intersecting(period, employee);
        return days.stream().map(day -> resolveDay(day, sources.stream()
                .filter(source -> source.covers(day.date())).findFirst().orElse(null))).toList();
    }

    static Day resolveDay(PayrollEmploymentResolver.Day day, Contract source) {
        if (day.result() != PayrollEmploymentResolver.Result.ACTIVE)
            return new Day(day, Result.EMPLOYMENT_NOT_ACTIVE, null);
        if (source == null) return new Day(day, Result.MISSING_PRIMARY_CONTRACT, null);
        var result = "PENDING_EFFECTIVE".equals(source.status()) ? Result.PENDING_EFFECTIVE : Result.COVERED;
        return new Day(day, result, source);
    }
}
