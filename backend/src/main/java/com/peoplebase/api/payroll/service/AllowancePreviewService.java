package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.payroll.dto.CompensationDtos.AllowanceCode;
import com.peoplebase.api.payroll.dto.CompensationDtos.AllowancePreview;
import com.peoplebase.api.payroll.dto.CompensationDtos.AllowancePreviewRow;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Rate;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Row;
import com.peoplebase.api.payroll.repository.PayrollMealScheduleStore;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Outcome;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AllowancePreviewService {
    private final AuthorizationService auth;
    private final WorkCreditFoundation access;
    private final CompensationFoundation compensation;
    private final PayrollPlanEligibilityService eligibility;
    private final WorkCreditSourceService sources;
    private final PayrollEmployeeSnapshotStore rates;
    private final PayrollMealScheduleStore meals;

    private record RatedUnits(Rate rate, int units) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AllowancePreview preview(String username, long period, long employee, AllowanceCode code) {
        if (!auth.access(username).has(CompensationFoundation.VIEW)) throw AuthorizationService.denied();
        var context = access.view(username, period, employee);
        var target = context.authority().target();
        compensation.view(username, target);

        var blockers = new LinkedHashSet<String>();
        var candidates = eligibility.candidates(period, employee);
        if (candidates.isEmpty()) blockers.add("NO_PAYROLL_PARTICIPATION");
        candidates.forEach(candidate -> candidate.evaluation().blockers().forEach(blocker -> blockers.add(blocker.name())));
        var policy = context.policy();
        Integer divisor = null;
        var grouped = new LinkedHashMap<Long, RatedUnits>();
        if (blockers.isEmpty()) {
            var byDate = rates.rows(period, employee, code.name()).stream().collect(Collectors.groupingBy(Row::date));
            var applied = candidates.stream().filter(candidate -> byDate.containsKey(candidate.date())).toList();
            if (applied.isEmpty()) blockers.add("NO_EFFECTIVE_ALLOWANCE");
            else {
                var work = code == AllowanceCode.PHONE_ALLOWANCE ? null
                        : PayableWorkMinutesService.calculate(sources.resolve(context, candidates));
                divisor = switch (code) {
                    case PHONE_ALLOWANCE -> target.from().lengthOfMonth();
                    case POSITION_ALLOWANCE -> Objects.requireNonNull(work).source().standardMinutes();
                    default -> 1;
                };
                if (divisor == null || divisor <= 0) blockers.add("PAYROLL_CALCULATION_BLOCKING");
                var days = work == null ? Map.<LocalDate, PayableWorkMinutesService.Day>of()
                        : work.days().stream().collect(Collectors.toMap(d -> d.source().schedule().source().date(), Function.identity()));
                var mealSchedules = code != AllowanceCode.MEAL_ALLOWANCE ? Map.<Long, Boolean>of()
                        : meals.list(policy.workCreditPolicyId()).stream().collect(Collectors.toMap(
                                entry -> entry.scheduleId(), entry -> entry.fullTime()));
                for (var candidate : applied) {
                    var matches = byDate.get(candidate.date());
                    var evaluation = candidate.evaluation();
                    if (matches.size() != 1 || evaluation.outcome() != Outcome.ELIGIBLE
                            || !validRow(matches.getFirst(), evaluation)) {
                        blockers.add("INVALID_ALLOWANCE_SOURCE");
                        continue;
                    }
                    var row = matches.getFirst();
                    var units = units(code, row, days.get(candidate.date()), mealSchedules, blockers);
                    if (units != null) grouped.merge(row.rate().id(), new RatedUnits(row.rate(), units),
                            (previous, next) -> new RatedUnits(previous.rate(), previous.units() + next.units()));
                }
            }
        }
        var result = new ArrayList<AllowancePreviewRow>();
        var numerator = BigDecimal.ZERO;
        var total = BigDecimal.ZERO;
        int totalUnits = 0;
        if (blockers.isEmpty()) for (var row : grouped.values()) {
            var rate = row.rate();
            numerator = numerator.add(rate.amount().multiply(BigDecimal.valueOf(row.units())));
            var cumulative = PayrollCompensationCalculator.roundCompensation(numerator, divisor);
            result.add(new AllowancePreviewRow(rate.id(), rate.from(), rate.toExclusive(), rate.decisionAssetId(),
                    rate.amount().toBigIntegerExact().toString(), row.units(), cumulative.subtract(total).toPlainString()));
            total = cumulative;
            totalUnits += row.units();
        }
        return new AllowancePreview(employee, period, code, target.from(), target.to().minusDays(1),
                policy.workCreditPolicyId(), policy.workCreditVersion(), divisor,
                blockers.isEmpty() ? totalUnits : null, blockers.isEmpty() ? total.toPlainString() : null,
                List.copyOf(result), List.copyOf(blockers));
    }

    private static boolean validRow(Row row, PayrollPlanEligibilityService.Evaluation evaluation) {
        var context = evaluation.source().context();
        var contract = context.contract();
        return row.verifiedDecision() && contract != null && contract.covers(row.date())
                && row.placement().id() == context.employment().placementId()
                && PayrollCompensationCalculator.validRate(row.rate(), row.date(), contract.id());
    }

    private static Integer units(AllowanceCode code, Row row, PayableWorkMinutesService.Day day,
                                 Map<Long, Boolean> mealSchedules, Set<String> blockers) {
        if (code == AllowanceCode.PHONE_ALLOWANCE) return 1;
        if (code == AllowanceCode.MEAL_ALLOWANCE && "PART_TIME".equals(row.placement().employeeType())) {
            blockers.add("MEAL_PART_TIME_EXCLUDED");
            return null;
        }
        if (day == null || day.source().finalized() == null || day.minutes() == null) {
            if (day == null || day.blockers().isEmpty()) blockers.add("MISSING_FINALIZED_ATTENDANCE");
            else blockers.addAll(day.blockers());
            return null;
        }
        if (code == AllowanceCode.POSITION_ALLOWANCE) return day.minutes();
        var seconds = PayrollCompensationCalculator.actualSeconds(day.source().shifts().stream());
        if (code == AllowanceCode.TRANSPORT_ALLOWANCE) return seconds.signum() > 0 ? 1 : 0;
        if (!PayrollCompensationCalculator.meetsMealThreshold(seconds)) return 0;
        var scheduleId = day.source().schedule().source().scheduleId();
        var fullTime = scheduleId == null ? null : mealSchedules.get(scheduleId);
        if (fullTime != null) return fullTime ? 1 : 0;
        blockers.add("MEAL_FULL_TIME_CONFIGURATION_REQUIRED");
        return null;
    }
}
