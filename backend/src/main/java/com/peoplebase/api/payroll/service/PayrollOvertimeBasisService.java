package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.PeriodBasis;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore.Rate;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollOvertimeBasisService {
    private final PayrollOvertimeFoundation access;
    private final CompensationFoundation compensation;
    private final OvertimeBasisPolicyStore policies;
    private final PayrollPlanEligibilityService plans;
    private final AttendancePayrollSource attendance;
    private final WorkCreditStore workPolicies;
    private final WorkCreditSourceService workSources;
    private final com.peoplebase.api.payroll.repository.PayrollMealScheduleStore meals;

    record Day(LocalDate date, int payableMinutes, BigDecimal actualSeconds) {}

    // Sum before rounding a component. Keep the time-salary divisor separate from actual OT basis hours.
    static BigDecimal earned(String component, List<Rate> rates, List<Day> days, int standardMinutes) {
        var numerator = BigDecimal.ZERO;
        for (var day : days) {
            for (var rate : rates) {
                if (!component.equals(rate.component()) || !rate.covers(day.date())) continue;
                int units = switch (component) {
                    case "BASE_SALARY", "POSITION_ALLOWANCE" -> day.payableMinutes();
                    case "PHONE_ALLOWANCE" -> 1;
                    case "TRANSPORT_ALLOWANCE" -> day.actualSeconds().signum() > 0 ? 1 : 0;
                    default -> throw new IllegalArgumentException("Chưa xác định cách tính thành phần lương.");
                };
                numerator = numerator.add(rate.rate().multiply(BigDecimal.valueOf(units)));
            }
        }
        int divisor = switch (component) {
            case "BASE_SALARY", "POSITION_ALLOWANCE" -> standardMinutes;
            case "PHONE_ALLOWANCE" -> days.getFirst().date().lengthOfMonth();
            default -> 1;
        };
        return numerator.divide(BigDecimal.valueOf(divisor), 0, RoundingMode.HALF_UP);
    }

    public record Preview(long employeeId, PeriodBasis policy, BigDecimal actualSeconds,
                          BigDecimal earnedAmount, BigDecimal hourlyRate, List<String> blockers) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preview preview(String username, long period, long employee) {
        var context = access.view(username, period, employee);
        compensation.view(username, context.authority().target());
        return resolve(context);
    }

    List<String> blockers(PayrollOvertimeFoundation.Context context) {
        return resolve(context).blockers();
    }

    private Preview resolve(PayrollOvertimeFoundation.Context context) {
        var target = context.authority().target();
        long employee = target.employeeId();
        long period = context.basis().periodId();
        var candidates = plans.candidates(period, employee);
        var evidence = attendance.inspect(employee, target.from(), target.to().minusDays(1));
        var policy = workPolicies.findPolicy(period);
        if (policy.isEmpty())
            return new Preview(employee, context.basis(), null, null, null, List.of("INVALID_WORK_CREDIT_POLICY"));
        var work = PayableWorkMinutesService.calculate(workSources.resolve(target, policy.get(), candidates, evidence));
        return resolve(context.basis(), work, candidates);
    }

    // Reuse the already scoped, finalized work-credit sources within the caller's read transaction.
    Preview resolve(PeriodBasis basis, PayableWorkMinutesService.Preview work,
                    List<PayrollPlanEligibilityService.Candidate> candidates) {
        long employee = work.source().employeeId();
        if (basis.periodId() != work.source().policy().periodId() || basis.policyId() != work.source().policy().policyId())
            throw new IllegalArgumentException("Nguồn công và căn cứ OT không cùng kỳ hoặc chính sách.");
        var issues = new LinkedHashSet<>(work.blockers());
        for (var candidate : candidates) {
            if (candidate.employee() != employee) throw new IllegalArgumentException("Sai nhân viên tính căn cứ OT.");
            if (!candidate.salary()) issues.add("MISSING_OR_OVERLAP_SALARY");
            if (!candidate.allowancesValid()) issues.add("INVALID_ALLOWANCE_SOURCE");
        }
        var days = new ArrayList<Day>();
        for (var day : work.days()) {
            var source = day.source();
            if (source.shifts().stream().anyMatch(s -> "INCOMPLETE".equals(s.attendance().completion())))
                issues.add("OT_ACTUAL_HOURS_UNRESOLVED");
            if (!source.required() || source.finalized() == null || day.minutes() == null) continue;
            days.add(new Day(source.schedule().source().date(), day.minutes(), source.finalized().normalWorkingSeconds()));
        }
        if (!issues.isEmpty()) return new Preview(employee, basis, null, null, null, List.copyOf(issues));
        var fullTime = new HashMap<LocalDate,Boolean>();
        var configurations = meals.list(work.source().policy().workCreditPolicyId());
        boolean partTime = "PART_TIME".equals(meals.employeeType(employee));
        for (var day : work.days()) {
            var schedule = day.source().schedule().source();
            configurations.stream().filter(p -> Objects.equals(schedule.scheduleId(),p.scheduleId())).findFirst()
                    .ifPresent(p -> fullTime.put(schedule.date(),p.fullTime() && !partTime));
        }
        return calculate(employee, basis, work.source().standardMinutes(), days,
                policies.rates(basis.periodId(), employee),fullTime);
    }

    static Preview calculate(long employee, PeriodBasis basis, int standardMinutes, List<Day> days, List<Rate> rates) {
        return calculate(employee,basis,standardMinutes,days,rates,Map.of());
    }

    static Preview calculate(long employee, PeriodBasis basis, int standardMinutes, List<Day> days, List<Rate> rates,
                             Map<LocalDate,Boolean> fullTime) {
        var seconds = days.stream().map(Day::actualSeconds).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (seconds.signum() <= 0)
            return new Preview(employee, basis, seconds, null, null, List.of("OT_ACTUAL_HOURS_ZERO"));
        if (standardMinutes <= 0)
            return new Preview(employee, basis, seconds, null, null, List.of("PAYROLL_CALCULATION_BLOCKING"));
        var total = BigDecimal.ZERO;
        boolean matched = false;
        for (var code : basis.componentCodes()) {
            var active = rates.stream().filter(rate -> code.equals(rate.component()))
                    .filter(rate -> days.stream().anyMatch(day -> rate.covers(day.date()))).toList();
            if (active.isEmpty()) continue;
            matched = true;
            if ("MEAL_ALLOWANCE".equals(code)) {
                if (days.stream().anyMatch(day -> day.actualSeconds().compareTo(BigDecimal.valueOf(240 * 60)) > 0
                        && active.stream().anyMatch(rate -> rate.covers(day.date())) && !fullTime.containsKey(day.date())))
                    return new Preview(employee, basis, seconds, null, null, List.of("OT_MEAL_FULL_TIME_UNVERIFIED"));
                total = total.add(days.stream().filter(day -> Boolean.TRUE.equals(fullTime.get(day.date()))
                        && day.actualSeconds().compareTo(BigDecimal.valueOf(240 * 60))>0)
                        .flatMap(day -> active.stream().filter(rate -> rate.covers(day.date())).map(Rate::rate))
                        .reduce(BigDecimal.ZERO,BigDecimal::add));
                continue;
            }
            total = total.add(earned(code, active, days, standardMinutes));
        }
        if (!matched)
            return new Preview(employee, basis, seconds, null, null, List.of("OT_BASIS_COMPONENT_MISSING"));
        var hourly = total.multiply(BigDecimal.valueOf(3600)).divide(seconds, 0, RoundingMode.HALF_UP);
        return new Preview(employee, basis, seconds, total, hourly, List.of());
    }
}
