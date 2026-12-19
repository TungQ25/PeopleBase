package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.payroll.dto.CompensationDtos.SalarySegment;
import com.peoplebase.api.payroll.dto.CompensationDtos.SalarySegmentPreview;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Rate;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Row;
import java.math.BigDecimal;
import java.time.LocalDate;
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
public class SalarySegmentPreviewService {
    private final AuthorizationService auth;
    private final WorkCreditFoundation workAccess;
    private final CompensationFoundation compensation;
    private final PayrollPlanEligibilityService eligibility;
    private final WorkCreditSourceService workSources;
    private final PayrollEmployeeSnapshotStore rates;

    private record Span(Rate rate, LocalDate start, LocalDate endExclusive, int payable) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SalarySegmentPreview preview(String username, long period, long employee) {
        if (!auth.access(username).has(CompensationFoundation.VIEW)) throw AuthorizationService.denied();
        var context = workAccess.view(username, period, employee);
        var target = context.authority().target();
        compensation.view(username, target);

        var candidates = eligibility.candidates(period, employee);
        var work = PayableWorkMinutesService.calculate(workSources.resolve(context, candidates));
        var blockers = new LinkedHashSet<>(work.blockers());
        var standard = work.source().standardMinutes();
        if (standard == null || standard <= 0) blockers.add("PAYROLL_CALCULATION_BLOCKING");
        if (candidates.isEmpty()) blockers.add("NO_PAYROLL_PARTICIPATION");
        if (candidates.stream().anyMatch(candidate -> !candidate.salary())) blockers.add("INVALID_BASE_SALARY_SOURCE");

        var end = target.to().minusDays(1);
        var policy = context.policy();
        var segments = blockers.isEmpty()
                ? segments(rates.baseSalaryRows(period, employee), work, standard) : List.<SalarySegment>of();
        if (blockers.isEmpty() && segments.isEmpty()) blockers.add("INVALID_BASE_SALARY_SOURCE");
        var amount = blockers.isEmpty() ? segments.stream().map(row -> new BigDecimal(row.amount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString() : null;
        return new SalarySegmentPreview(employee, period, target.from(), end, policy.workCreditPolicyId(),
                policy.workCreditVersion(), standard, work.payableMinutes(), amount, segments, List.copyOf(blockers));
    }

    static List<SalarySegment> segments(List<Row> rates, PayableWorkMinutesService.Preview work, int standard) {
        var byDate = rates.stream().collect(Collectors.groupingBy(Row::date));
        var spans = new ArrayList<Span>();
        for (var day : work.days()) {
            var date = day.source().schedule().source().date();
            var evaluation = work.source().participation().get(date);
            if (evaluation == null) continue;
            var matches = byDate.getOrDefault(date, List.of());
            if (matches.size() != 1) return List.of();
            var row = matches.getFirst();
            var contract = evaluation.source().context().contract();
            var rate = row.rate();
            if (day.minutes() == null || contract == null || !contract.covers(date)
                    || row.placement().id() != evaluation.source().context().employment().placementId()
                    || !PayrollCompensationCalculator.validRate(rate, date, contract.id())) return List.of();
            var previous = spans.isEmpty() ? null : spans.getLast();
            if (previous != null && previous.rate().id() == rate.id() && previous.endExclusive().equals(date))
                spans.set(spans.size() - 1, new Span(rate, previous.start(), date.plusDays(1),
                        previous.payable() + day.minutes()));
            else spans.add(new Span(rate, date, date.plusDays(1), day.minutes()));
        }

        var result = new ArrayList<SalarySegment>();
        var numerator = BigDecimal.ZERO;
        var allocated = BigDecimal.ZERO;
        for (var span : spans) {
            var rate = span.rate().amount();
            numerator = numerator.add(rate.multiply(BigDecimal.valueOf(span.payable())));
            var cumulative = PayrollCompensationCalculator.roundCompensation(numerator, standard);
            result.add(new SalarySegment(span.rate().id(), span.start(), span.endExclusive(),
                    rate.toBigIntegerExact().toString(), span.payable(), cumulative.subtract(allocated).toPlainString()));
            allocated = cumulative;
        }
        return List.copyOf(result);
    }
}
