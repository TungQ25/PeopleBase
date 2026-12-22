package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.Current;
import com.peoplebase.api.payroll.repository.PayrollInputQueryStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Source;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.Detail;
import com.peoplebase.api.payroll.service.PayrollOvertimeReconciliationService.Status;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollInputSnapshotService {
    private final PayrollWorkCreditSnapshotService workCredit;
    private final PayrollInputFoundation access;
    private final PayrollInputQueryStore inputs;
    private final PayrollOvertimeReconciliationService overtime;
    private final PayrollOvertimeBasisService basis;
    private final PayrollKpiBonusAmountService amounts;
    private final PayrollKpiBonusReconciliationService bonuses;

    public record PaidDetail(Detail detail, long planAssignmentId, long contractId, BigDecimal multiplier) {}
    public record Overtime(long employeeId, PayrollOvertimeBasisService.Preview basis, List<PaidDetail> details) {}
    public record Bonus(long employeeId, Source source, BigDecimal approvedAmount, BigDecimal previewVnd) {}
    public record Prepared(PayrollWorkCreditSnapshotService.Prepared work, List<Current> inputs,
                           List<Overtime> overtime, List<Bonus> bonuses) {
        // On first lock V43 supplies this timestamp only after the transition. Check before commit.
        public void verifyFirstLock(Instant firstLockedAt) {
            var original = work.employees().check().authority().context().period().firstLockedAt();
            if (firstLockedAt == null || original != null && !original.equals(firstLockedAt)) throw invalid();
            bonuses.forEach(b -> verifyCutoff(b.source(), firstLockedAt));
        }
    }

    public Prepared prepare(long period, String username) {
        var work = workCredit.prepare(period, username);
        var check = work.employees().check();
        var report = check.report();
        if (!report.inputComplete() || !report.overtimeComplete() || !report.kpiBonusComplete()
                || !check.blockers().isEmpty()) throw invalid();
        var employees = work.work().stream().map(PayrollWorkCreditSnapshotService.Employee::employeeId).toList();
        if (employees.size() != report.inputRequiredEmployees()) throw invalid();
        access.view(username, period, employees);
        var current = employees.stream().map(id -> current(period, id)).toList();
        var paid = new ArrayList<Overtime>();
        var details = new HashSet<Long>();
        var eligible = new HashSet<>(employees);
        for (var summary : report.overtimeSummaries()) {
            if (summary.ready() == 0) continue;
            long employee = summary.employeeId();
            if (!eligible.contains(employee)) throw invalid();
            var result = overtime.reconcile(username, period, employee);
            var selected = paidDetails(result, details);
            var rate = basis.preview(username, period, employee);
            if (selected.size() != summary.ready() || !rate.blockers().isEmpty() || rate.hourlyRate() == null
                    || !rate.policy().equals(result.policy())) throw invalid();
            paid.add(new Overtime(employee, rate, selected));
        }
        var awards = new HashSet<Long>();
        var captured = new ArrayList<Bonus>();
        var cutoff = check.authority().context().period().firstLockedAt();
        for (var summary : report.kpiBonusSummaries()) {
            if (summary.ready() == 0) continue;
            long employee = summary.employeeId();
            if (!eligible.contains(employee)) throw invalid();
            var checked = amounts.validate(username, period, employee);
            var result = bonuses.reconcile(checked);
            if (!result.blockers().isEmpty() || result.entries().size() != summary.ready()
                    || checked.checks().size() != summary.ready()) throw invalid();
            for (var item : checked.checks()) {
                var source = item.detail().eligibility().source();
                if (!item.blockers().isEmpty() || !item.detail().candidate() || item.approvedAmount() == null
                        || item.previewVnd() == null || !awards.add(source.awardId())) throw invalid();
                if (cutoff != null) verifyCutoff(source, cutoff);
                captured.add(new Bonus(employee, source, item.approvedAmount(), item.previewVnd()));
            }
        }
        return new Prepared(work, current, List.copyOf(paid), List.copyOf(captured));
    }

    // Read the same latest rows validated by readiness in the enclosing repeatable-read transaction.
    private Current current(long period, long employee) {
        var deductions = inputs.deductions(period, employee, true);
        var manual = inputs.manual(period, employee);
        if (deductions.size() != 1 || !deductions.getFirst().decision().confirmed()
                || manual.stream().anyMatch(m -> !m.decision().confirmed())) throw invalid();
        return new Current(period, employee, deductions.getFirst(), List.copyOf(manual));
    }

    static List<PaidDetail> paidDetails(PayrollOvertimeReconciliationService.Result result, Set<Long> seen) {
        if (!result.blockers().isEmpty()) throw invalid();
        var selected = new ArrayList<PaidDetail>();
        for (var entry : result.entries()) {
            var item = entry.evaluation();
            if (item.otherPlan() || entry.status() == Status.EXCLUDED) continue;
            var posting = item.posting();
            var detail = posting.source().detail();
            var confirmation = detail.current();
            if (entry.status() != Status.READY || confirmation == null || !confirmation.livePaidGrant()
                    || confirmation.reversalId() != null || posting.paidPostingId() == null
                    || !posting.paidPostingId().equals(confirmation.grantId()) || !seen.add(detail.detailId()))
                throw invalid();
            selected.add(new PaidDetail(detail, item.assignmentId(), item.contractId(), item.multiplier()));
        }
        return List.copyOf(selected);
    }

    static void verifyCutoff(Source source, Instant cutoff) {
        if (!source.approvedAt().isBefore(cutoff)) throw invalid();
    }

    private static ConflictException invalid() {
        return new ConflictException("Đầu vào, OT hoặc thưởng KPI chưa đủ điều kiện chụp nguồn kỳ lương.");
    }
}
