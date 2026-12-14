package com.peoplebase.api.payroll.service;

import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollReadiness;
import com.peoplebase.api.payroll.dto.PayrollReadiness.Day;
import com.peoplebase.api.payroll.dto.PayrollReadiness.WorkCreditPreview;
import com.peoplebase.api.payroll.dto.PayrollReadiness.OvertimeSummary;
import com.peoplebase.api.payroll.dto.PayrollReadiness.KpiBonusSummary;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore;
import com.peoplebase.api.payroll.service.PayrollOvertimeReconciliationService.Status;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import com.peoplebase.api.payroll.repository.PayrollCoverageStore;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Candidate;
import com.peoplebase.api.payroll.repository.PayrollInputCoverageStore;
import com.peoplebase.api.payroll.repository.PayrollInputCoverageStore.Deduction;
import com.peoplebase.api.payroll.service.PayrollInputValidation.Deductions;
import com.peoplebase.api.payroll.service.PayrollFoundation.Target;
import com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Authority;
import java.time.LocalDate;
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
    private final PayrollInputLockFoundation locks;
    private final PayrollInputLockStore history;
    private final PayrollCoreRepository periods;
    private final PayrollCoverageStore coverage;
    private final PayrollPlanEligibilityService eligibility;
    private final AttendancePayrollSource attendance;
    private final WorkCreditStore workCredit;
    private final WorkCreditSourceService creditSources;
    private final PayrollInputCoverageStore inputs;
    private final PayrollWorkbook workbook;
    private final PayrollOvertimeSourceStore overtimeSources;
    private final PayrollOvertimeFoundation overtimeAccess;
    private final PayrollOvertimeReconciliationService overtime;
    private final PayrollKpiBonusSourceStore bonusSources;
    private final PayrollKpiBonusReconciliationService bonuses;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public PayrollReadiness read(long id, String username) {
        foundation.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID kỳ lương phải lớn hơn 0.");
        var period = periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
        var start = period.getStartDate();
        var end = period.getEndDate();
        if (start.getDayOfMonth() != 1 || !YearMonth.from(start).atEndOfMonth().equals(end))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        return evaluate(id, username, start, end, period.getStatus(), false).report();
    }

    private record Evaluation(PayrollReadiness report, Set<Target> targets, List<Candidate> candidates,
                              Map<Long, PayableWorkMinutesService.Preview> work) {}

    record LockedSources(LockCheck check, List<Candidate> candidates, Map<Long, PayableWorkMinutesService.Preview> work) {}

    public record LockCheck(Authority authority, PayrollReadiness report, List<String> blockers) {
        public void requireReady() {
            if (!blockers.isEmpty() || !report.inputLockReady()
                    || report.holds().stream().anyMatch(h -> !"WORK_CREDIT".equals(h)))
                throw new ConflictException("Nguồn kỳ lương chưa đủ điều kiện khóa đầu vào.");
        }
    }

    // Never call read() here: suspending the writer would lose its transaction-local changes.
    @Transactional(propagation = Propagation.MANDATORY)
    public LockCheck checkForLock(long id, String username) {
        return lockedSources(id, username, false).check();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    LockedSources lockedSources(long id, String username, boolean retainWork) {
        var context = locks.begin(username, id, Action.LOCK);
        foundation.viewConfiguration(username);
        var period = context.period();
        var evaluation = evaluate(id, username, period.start(), period.end(), period.status(), retainWork);
        if (evaluation.targets().isEmpty())
            throw new ConflictException("Không có đối tượng để khóa đầu vào kỳ lương.");
        var authority = locks.authorize(username, context, evaluation.targets());
        var report = evaluation.report();
        var reasons = new LinkedHashSet<>(report.blockers());
        if (!report.attendanceComplete()) reasons.add("INCOMPLETE_ATTENDANCE");
        if (!report.compensationComplete()) reasons.add("INCOMPLETE_COMPENSATION");
        if (!report.inputComplete()) reasons.add("INCOMPLETE_PAYROLL_INPUT");
        if (!report.workCreditComplete()) reasons.add("INCOMPLETE_WORK_CREDIT");
        if (!report.overtimeComplete()) reasons.add("INCOMPLETE_OVERTIME");
        if (!report.kpiBonusComplete()) reasons.add("INCOMPLETE_KPI_BONUS");
        report.kpiBonusSummaries().forEach(k -> reasons.addAll(k.blockers()));
        return new LockedSources(new LockCheck(authority, report, List.copyOf(reasons)), evaluation.candidates(),
                retainWork ? Map.copyOf(evaluation.work()) : Map.of());
    }

    private Evaluation evaluate(long id, String username, LocalDate start, LocalDate end,
                                PayrollPeriodStatus status, boolean retainWork) {
        var candidates = eligibility.candidates(id, null);
        var issues = coverage.blockers(id);
        var deductions = inputs.deductions(id);
        var manual = inputs.manual(id);
        var inputEmployees = new HashSet<Long>();
        deductions.forEach(d -> inputEmployees.add(d.employee()));
        manual.forEach(m -> inputEmployees.add(m.employee()));
        var targets = new HashSet<Target>();
        var bonusEmployees = bonusSources.employees(id);
        bonusEmployees.forEach(employee -> start.datesUntil(end.plusDays(1))
                .forEach(date -> targets.add(new Target(employee, date))));
        var overtimeEmployees = new LinkedHashSet<>(overtimeSources.employees(id));
        overtimeEmployees.forEach(employee -> start.datesUntil(end.plusDays(1))
                .forEach(date -> targets.add(new Target(employee, date))));
        inputEmployees.forEach(employee -> start.datesUntil(end.plusDays(1))
                .forEach(date -> targets.add(new Target(employee, date))));
        // SWM includes dates outside the employee's participation interval.
        candidates.stream().map(Candidate::employee).distinct().forEach(employee ->
                start.datesUntil(end.plusDays(1)).forEach(date -> targets.add(new Target(employee, date))));
        issues.stream().filter(i -> i.employee() != null).forEach(i ->
                start.datesUntil(end.plusDays(1)).forEach(d -> targets.add(new Target(i.employee(), d))));
        if (!targets.isEmpty()) foundation.checkOrganizationCoverage(username, targets);

        var blockers = new LinkedHashSet<String>();
        if (status != PayrollPeriodStatus.OPEN) blockers.add("PERIOD_NOT_OPEN");
        var state = history.history(id);
        if (!state.complete() || status == PayrollPeriodStatus.OPEN && state.version() > 0 && !state.reopened())
            blockers.add("UNVERIFIED_SNAPSHOT_HISTORY");
        if (state.hasRun()) blockers.add("PAYROLL_RUN_EXISTS");
        if (state.adjustment()) blockers.add("UNVERIFIED_ADJUSTMENT");
        if (!state.reopened() && coverage.sealed(id)) blockers.add("SEALED_SNAPSHOT");
        if (!issues.isEmpty()) blockers.add("BLOCKING_PAYROLL_ISSUE");
        var employees = candidates.stream().collect(Collectors.groupingBy(
                Candidate::employee, LinkedHashMap::new, Collectors.toList()));
        var requiredInputs = candidates.stream().filter(Candidate::joined).map(Candidate::employee)
                .collect(Collectors.toSet());
        var assigned = candidates.stream().filter(c -> c.joined()
                        && c.evaluation().source().membership().assignmentId() != null)
                .map(Candidate::employee).collect(Collectors.toSet());
        boolean outside = !assigned.containsAll(inputEmployees);
        if (outside) blockers.add("INPUT_OUTSIDE_PAYROLL_POPULATION");
        var inputIssues = new HashMap<Long, List<String>>();
        requiredInputs.forEach(employee -> inputIssues.put(employee, new ArrayList<>()));
        var missing = new HashSet<>(requiredInputs);
        Long lastBatch = null;
        Map<String, List<PayrollWorkbook.RowData>> rows = Map.of();
        for (var d : deductions) {
            if (!missing.remove(d.employee())) continue;
            var reasons = inputIssues.get(d.employee());
            if (!d.confirmed()) reasons.add("UNCONFIRMED_DEDUCTIONS");
            else if (!d.valid()) reasons.add("INVALID_DEDUCTION_SOURCE");
            else if (d.batch() != null) {
                if (!d.batch().equals(lastBatch)) {
                    lastBatch = d.batch();
                    rows = readBatch(d);
                }
                var matches = rows.getOrDefault(d.code(), List.of());
                if (matches.size() != 1 || !new Deductions(d.bhxh(), d.bhyt(), d.bhtn(), d.pit())
                        .equals(matches.getFirst().amounts())) reasons.add("INVALID_DEDUCTION_SOURCE");
            }
        }
        for (long employee : missing)
            inputIssues.get(employee).addAll(List.of("MISSING_DEDUCTIONS", "UNCONFIRMED_DEDUCTIONS"));
        for (var m : manual) {
            var reasons = inputIssues.get(m.employee());
            if (reasons == null) continue;
            if (m.pending()) reasons.add("UNCONFIRMED_MANUAL_INPUT");
            if (m.invalid()) reasons.add("INVALID_MANUAL_INPUT_SOURCE");
        }
        int inputCovered = (int) inputIssues.values().stream().filter(List::isEmpty).count();
        var days = new ArrayList<Day>();
        int required = 0;
        int covered = 0;
        int compensationCovered = 0;
        var policy = workCredit.findPolicy(id);
        if (policy.isEmpty()) blockers.add("INVALID_WORK_CREDIT_POLICY");
        var previews = new ArrayList<WorkCreditPreview>();
        var work = new HashMap<Long, PayableWorkMinutesService.Preview>();
        for (var entry : employees.entrySet()) {
            long employee = entry.getKey();
            var evidence = attendance.inspect(employee, start, end);
            var sources = evidence.stream()
                    .collect(Collectors.groupingBy(e -> e.day().workDate()));
            var preview = policy.map(p -> PayableWorkMinutesService.calculate(creditSources.resolve(
                    new CompensationFoundation.Target(employee, start, end.plusDays(1)), p, entry.getValue(), evidence)));
            if (preview.isPresent()) {
                var result = preview.get();
                if (retainWork || overtimeEmployees.contains(employee)) work.put(employee, result);
                var pinned = result.source().policy();
                previews.add(new WorkCreditPreview(employee, pinned.workCreditPolicyId(), pinned.workCreditVersion(),
                        result.source().standardMinutes(), result.payableMinutes(), result.blockers()));
                blockers.addAll(result.blockers());
            } else {
                previews.add(new WorkCreditPreview(employee, null, null, null, null, List.of("INVALID_WORK_CREDIT_POLICY")));
            }
            for (var c : entry.getValue()) {
                var reasons = new LinkedHashSet<String>();
                c.evaluation().blockers().forEach(reason -> reasons.add(reason.name()));
                preview.ifPresentOrElse(p -> reasons.addAll(p.days().get(c.date().getDayOfMonth() - 1).blockers()),
                        () -> reasons.add("INVALID_WORK_CREDIT_POLICY"));
                if (!c.joined()) {
                    days.add(new Day(c.employee(), c.date(), null, null, null, List.copyOf(reasons)));
                    continue;
                }
                required++;
                var matches = sources.getOrDefault(c.date(), List.of());
                var source = matches.size() == 1 ? matches.getFirst().day() : null;
                if (matches.isEmpty()) reasons.add("MISSING_FINALIZED_ATTENDANCE");
                else if (source == null) reasons.add("DUPLICATE_FINALIZED_ATTENDANCE");
                else covered++;
                if (!c.salary()) reasons.add("MISSING_OR_OVERLAP_SALARY");
                if (!c.allowancesValid()) reasons.add("INVALID_ALLOWANCE_SOURCE");
                if (c.compensationCovered())
                    compensationCovered++;
                reasons.addAll(inputIssues.get(c.employee()));
                days.add(new Day(c.employee(), c.date(), source == null ? null : source.periodId(),
                        source == null ? null : source.periodVersionId(), source == null ? null : source.versionNo(),
                        List.copyOf(reasons)));
            }
        }
        if (required == 0) blockers.add("NO_CONFIRMED_EMPLOYEE_DAYS");
        days.forEach(d -> blockers.addAll(d.blockers()));
        var summaries = new ArrayList<OvertimeSummary>();
        var overtimeIssues = new LinkedHashSet<String>();
        var otPolicy = overtimeAccess.verifiedBasis(id);
        if (otPolicy.isEmpty()) overtimeIssues.add("INVALID_OT_BASIS_POLICY");
        else if (!overtimeEmployees.isEmpty()) {
            for (long employee : overtimeEmployees) {
                var report = overtime.forReadiness(new CompensationFoundation.Target(employee, start, end.plusDays(1)),
                        otPolicy.get(), employees.getOrDefault(employee, List.of()), work.get(employee));
                int ready = 0, blocked = 0, excluded = 0;
                for (var item : report.entries()) {
                    if (item.evaluation().otherPlan()) continue;
                    if (item.status() == Status.READY) ready++;
                    else if (item.status() == Status.BLOCKED) blocked++;
                    else excluded++;
                }
                summaries.add(new OvertimeSummary(employee, ready, blocked, excluded, report.blockers()));
                overtimeIssues.addAll(report.blockers());
            }
        }
        blockers.addAll(overtimeIssues);
        // Bonus exceptions belong to their awards, not to unrelated employee days or base pay.
        var bonusSummaries = bonusEmployees.stream().map(employee -> {
            var report = bonuses.reconcile(username, id, employee);
            int blocked = (int) report.entries().stream()
                    .filter(entry -> entry.status() == PayrollKpiBonusReconciliationService.Status.BLOCKED).count();
            return new KpiBonusSummary(employee, report.entries().size() - blocked, blocked, report.blockers());
        }).toList();
        boolean bonusComplete = bonusSummaries.stream().allMatch(summary -> summary.blocked() == 0);
        boolean inputComplete = !outside && inputCovered > 0 && inputCovered == requiredInputs.size()
                && candidates.stream().allMatch(c -> c.evaluation().outcome() == PayrollPlanEligibilityService.Outcome.ELIGIBLE);
        boolean workComplete = required > 0 && previews.stream().allMatch(p -> p.payableMinutes() != null);
        boolean checked = blockers.isEmpty() && bonusComplete;
        boolean lockReady = checked && inputComplete && workComplete && required == covered
                && required == compensationCovered && otPolicy.isPresent();
        var report = new PayrollReadiness(id, "ORGANIZATION", employees.size(), required, covered,
                required > 0 && required == covered, compensationCovered,
                required > 0 && required == compensationCovered, requiredInputs.size(), inputCovered,
                inputComplete, checked, lockReady, List.copyOf(blockers),
                List.of("WORK_CREDIT"), List.copyOf(days),
                workComplete, List.copyOf(previews),
                overtimeIssues.isEmpty(), List.copyOf(summaries), bonusComplete, bonusSummaries);
        return new Evaluation(report, targets, candidates, work);
    }

    // Latest inputs are ordered by batch. Read each archive once and retain only the current workbook.
    private Map<String, List<PayrollWorkbook.RowData>> readBatch(Deduction d) {
        try {
            return workbook.read(d.key(), d.size(), d.digest()).stream()
                    .collect(Collectors.groupingBy(PayrollWorkbook.RowData::code));
        } catch (BusinessRuleException | ConflictException unavailable) {
            return Map.of();
        }
    }
}
