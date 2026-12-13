package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollReadiness;
import com.peoplebase.api.payroll.dto.PayrollReadiness.Day;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import com.peoplebase.api.payroll.repository.PayrollCoverageStore;
import com.peoplebase.api.payroll.repository.PayrollCoverageStore.Candidate;
import com.peoplebase.api.payroll.service.PayrollFoundation.Target;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class PayrollReadinessService {
    private final PayrollFoundation foundation;
    private final PayrollCoreRepository periods;
    private final PayrollCoverageStore coverage;
    private final AttendancePayrollSource attendance;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public PayrollReadiness read(long id, String username) {
        foundation.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID kỳ lương phải lớn hơn 0.");
        var period = periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
        var start = period.getStartDate();
        var end = period.getEndDate();
        if (start.getDayOfMonth() != 1 || !YearMonth.from(start).atEndOfMonth().equals(end))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");

        var candidates = coverage.candidates(id);
        var issues = coverage.blockers(id);
        var targets = new HashSet<Target>();
        candidates.forEach(c -> targets.add(new Target(c.employee(), c.date())));
        issues.stream().filter(i -> i.employee() != null).forEach(i ->
                start.datesUntil(end.plusDays(1)).forEach(d -> targets.add(new Target(i.employee(), d))));
        if (!targets.isEmpty()) foundation.checkOrganizationCoverage(username, targets);

        var blockers = new LinkedHashSet<String>();
        if (period.getStatus() != PayrollPeriodStatus.OPEN) blockers.add("PERIOD_NOT_OPEN");
        if (coverage.sealed(id)) blockers.add("SEALED_SNAPSHOT");
        if (!issues.isEmpty()) blockers.add("BLOCKING_PAYROLL_ISSUE");
        var employees = candidates.stream().collect(Collectors.groupingBy(
                Candidate::employee, LinkedHashMap::new, Collectors.toList()));
        var days = new ArrayList<Day>();
        int required = 0;
        int covered = 0;
        int compensationCovered = 0;
        for (var entry : employees.entrySet()) {
            var sources = attendance.inspect(entry.getKey(), start, end).stream()
                    .collect(Collectors.groupingBy(e -> e.day().workDate()));
            for (var c : entry.getValue()) {
                var reasons = new ArrayList<String>();
                if (!c.joined() || !c.assigned() || c.status() == null || "RESIGNED".equals(c.status()))
                    reasons.add("MISSING_EMPLOYMENT_CONTEXT");
                if (!c.joined()) {
                    days.add(new Day(c.employee(), c.date(), null, null, null, List.copyOf(reasons)));
                    continue;
                }
                required++;
                var matches = sources.getOrDefault(c.date(), List.of());
                var source = matches.size() == 1 ? matches.getFirst().day() : null;
                if (matches.isEmpty()) reasons.add("MISSING_FINALIZED_ATTENDANCE");
                else if (source == null) reasons.add("DUPLICATE_FINALIZED_ATTENDANCE");
                else {
                    covered++;
                    if (matches.getFirst().incomplete()) reasons.add("WORK_CREDIT_DECISION_REQUIRED");
                }
                if ("TEMPORARILY_INACTIVE".equals(c.status())) reasons.add("INACTIVE_POLICY_REVIEW");
                if (!c.contract()) reasons.add("MISSING_PRIMARY_CONTRACT");
                if (!c.salary()) reasons.add("MISSING_OR_OVERLAP_SALARY");
                if (!c.allowancesValid()) reasons.add("INVALID_ALLOWANCE_SOURCE");
                if (c.assigned() && "ACTIVE".equals(c.status()) && c.contract() && c.salary() && c.allowancesValid())
                    compensationCovered++;
                if (!c.deductions()) reasons.add("UNCONFIRMED_DEDUCTIONS");
                if (c.manualPending()) reasons.add("UNCONFIRMED_MANUAL_INPUT");
                days.add(new Day(c.employee(), c.date(), source == null ? null : source.periodId(),
                        source == null ? null : source.periodVersionId(), source == null ? null : source.versionNo(),
                        List.copyOf(reasons)));
            }
        }
        if (required == 0) blockers.add("NO_CONFIRMED_EMPLOYEE_DAYS");
        days.forEach(d -> blockers.addAll(d.blockers()));
        // No employee-to-plan binding or operational capture contract exists in V11.
        return new PayrollReadiness(id, "ORGANIZATION", employees.size(), required, covered,
                required > 0 && required == covered, compensationCovered,
                required > 0 && required == compensationCovered, blockers.isEmpty(), false, List.copyOf(blockers),
                List.of("PLAN_ELIGIBILITY", "WORK_CREDIT", "OT_KPI_CAPTURE", "INPUT_LOCK"), List.copyOf(days));
    }
}
