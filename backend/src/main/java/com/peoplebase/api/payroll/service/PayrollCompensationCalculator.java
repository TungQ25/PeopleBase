package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.Rate;
import com.peoplebase.api.payroll.service.PayrollCalculationLine.Source;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

@Service
public class PayrollCompensationCalculator {
    private record Span(Rate rate, LocalDate from, LocalDate to, int units, int payable) {}

    public List<PayrollCalculationLine> calculate(PayrollCalculationSnapshot snapshot,
            List<PayrollOfficialWorkCreditService.Employee> credits) {
        var work = credits.stream().collect(Collectors.toMap(PayrollOfficialWorkCreditService.Employee::employeeId, e -> e));
        var results = new ArrayList<PayrollCalculationLine>();
        var population = snapshot.employees().stream().collect(Collectors.groupingBy(
                PayrollEmployeeSnapshotService.Day::employeeId, TreeMap::new, Collectors.toList()));
        for (var entry : population.entrySet()) {
            long employee = entry.getKey();
            var credit = work.get(employee);
            if (credit == null || credit.standardMinutes() <= 0) throw invalid("PAYROLL_CALCULATION_BLOCKING");
            var daily = credit.credits().stream().collect(Collectors.groupingBy(PayrollOfficialWorkCreditService.Credit::date));
            var spans = new TreeMap<String, List<Span>>();
            var expectedDays = new HashSet<LocalDate>();
            for (var day : entry.getValue().stream().sorted(Comparator.comparing(PayrollEmployeeSnapshotService.Day::date)).toList()) {
                if (!expectedDays.add(day.date()) || !day.contract().covers(day.date())
                        || "CONTRACTOR".equals(day.placement().employeeType()) || "CEO".equals(day.placement().level()))
                    throw invalid("INVALID_EMPLOYMENT_OR_CONTRACT");
                var allocations = daily.getOrDefault(day.date(), List.of());
                int payable = allocations.stream().mapToInt(c -> c.allocation().payableMinutes()).sum();
                var seconds = actualSeconds(allocations);
                var seen = new HashSet<String>();
                for (var rate : day.rates()) {
                    if (!seen.add(rate.component()) || !validRate(rate, day.date(), day.contract().id()))
                        throw invalid("INVALID_COMPENSATION_SOURCE");
                    int units = switch (rate.component()) {
                        case "BASE_SALARY", "POSITION_ALLOWANCE" -> payable;
                        case "PHONE_ALLOWANCE" -> 1;
                        case "TRANSPORT_ALLOWANCE" -> seconds.signum() > 0 ? 1 : 0;
                        case "MEAL_ALLOWANCE" -> mealUnits(snapshot, day, allocations, seconds);
                        default -> throw invalid("UNSUPPORTED_COMPENSATION_COMPONENT");
                    };
                    var segments = spans.computeIfAbsent(rate.component(), k -> new ArrayList<>());
                    var previous = segments.isEmpty() ? null : segments.getLast();
                    if (previous != null && previous.rate().equals(rate) && previous.to().equals(day.date()))
                        segments.set(segments.size()-1, new Span(rate,previous.from(),day.date().plusDays(1),
                                previous.units()+units,previous.payable()+payable));
                    else segments.add(new Span(rate,day.date(),day.date().plusDays(1),units,payable));
                }
                if (!seen.contains("BASE_SALARY")) throw invalid("MISSING_BASE_SALARY");
            }
            for (var component : spans.entrySet()) {
                int divisor = switch (component.getKey()) {
                    case "BASE_SALARY", "POSITION_ALLOWANCE" -> credit.standardMinutes();
                    case "PHONE_ALLOWANCE" -> snapshot.start().lengthOfMonth();
                    default -> 1;
                };
                var numerator = BigDecimal.ZERO;
                var allocated = BigDecimal.ZERO;
                for (var span : component.getValue()) {
                    numerator = numerator.add(span.rate().amount().multiply(BigDecimal.valueOf(span.units())));
                    var cumulative = roundCompensation(numerator, divisor);
                    var amount = cumulative.subtract(allocated);
                    allocated = cumulative;
                    results.add(new PayrollCalculationLine(employee,component.getKey(),"EARNING",amount,
                            new Source("COMPENSATION",span.rate().id(),span.from(),span.to()),
                            BigDecimal.valueOf(span.units()),span.rate().amount(),null,
                            "SUM(rate * units) / " + divisor + "; component HALF_UP VND; cumulative segment allocation",
                            credit.standardMinutes(),span.payable()));
                }
            }
        }
        if (!work.keySet().equals(population.keySet())) throw invalid("EMPLOYEE_COVERAGE_MISMATCH");
        return List.copyOf(results);
    }

    static BigDecimal roundCompensation(BigDecimal numerator, int divisor) {
        return numerator.divide(BigDecimal.valueOf(divisor), 0, RoundingMode.HALF_UP);
    }

    static boolean validRate(Rate rate, LocalDate date, long contractId) {
        return rate.amount() != null && rate.amount().signum() >= 0 && rate.amount().stripTrailingZeros().scale() <= 0
                && !date.isBefore(rate.from()) && (rate.toExclusive() == null || date.isBefore(rate.toExclusive()))
                && (rate.contractId() == null || rate.contractId() == contractId);
    }

    public static BigDecimal actualSeconds(List<PayrollOfficialWorkCreditService.Credit> credits) {
        return actualSeconds(credits.stream().map(c -> c.allocation().evidence()));
    }

    static BigDecimal actualSeconds(Stream<WorkCreditSourceService.Shift> shifts) {
        return shifts.filter(Objects::nonNull)
                .map(WorkCreditSourceService.Shift::attendance)
                .filter(a -> "ATTENDED".equals(a.presence()) && "COMPLETE".equals(a.completion()))
                .map(a -> a.normalSeconds()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static boolean meetsMealThreshold(BigDecimal seconds) {
        return seconds.compareTo(BigDecimal.valueOf(240L * 60)) > 0;
    }

    private static int mealUnits(PayrollCalculationSnapshot snapshot, PayrollEmployeeSnapshotService.Day day,
            List<PayrollOfficialWorkCreditService.Credit> allocations, BigDecimal seconds) {
        if ("PART_TIME".equals(day.placement().employeeType())) throw invalid("PART_TIME_MEAL_EXCLUDED");
        if (!meetsMealThreshold(seconds)) return 0;
        if (allocations.isEmpty() || snapshot.mealSchedules() == null) throw invalid("MEAL_FULL_TIME_CONFIGURATION_REQUIRED");
        long schedule = allocations.getFirst().day().schedule().scheduleId();
        var matched = snapshot.mealSchedules().stream().filter(p -> p.workCreditPolicyId()==snapshot.policy().workCreditId()
                && p.scheduleId()==schedule).toList();
        if (matched.size()!=1) throw invalid("MEAL_FULL_TIME_CONFIGURATION_REQUIRED");
        return matched.getFirst().fullTime() ? 1 : 0;
    }

    static ConflictException invalid(String code) {
        return new ConflictException("Không đủ căn cứ tính lương: " + code);
    }
}
