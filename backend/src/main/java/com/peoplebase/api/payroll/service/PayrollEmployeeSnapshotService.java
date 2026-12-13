package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore.*;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Candidate;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class PayrollEmployeeSnapshotService {
    private final PayrollReadinessService readiness;
    private final PayrollPlanFoundation plans;
    private final CompensationFoundation compensation;
    private final PayrollEmployeeSnapshotStore store;
    private final WorkCreditStore work;
    private final PayrollOvertimeFoundation overtime;

    public record Policy(long periodId, String planCode, long policyId, int version, long workCreditId,
                         int workCreditVersion, long basisId, int basisVersion) {}
    public record Day(long employeeId, LocalDate date, long statusPeriodId, Placement placement,
                      long planAssignmentId, int sourcePolicyVersion, Contract contract, List<Rate> rates) {}
    public enum Kind { EMPLOYMENT, CONTRACT, COMPENSATION }
    public record Reference(long employeeId, Kind kind, long sourceId) {}
    public record Prepared(PayrollReadinessService.LockCheck check, Policy policy, List<Day> days,
                           List<Reference> references) {}

    // Intermediate evidence only. The final writer must enforce all other source blockers and HOLDs.
    @Transactional(propagation = Propagation.MANDATORY)
    public Prepared prepare(long periodId, String username) {
        return prepareSources(periodId, username, false).employees();
    }

    record Sources(Prepared employees, Map<Long, PayableWorkMinutesService.Preview> work) {}

    @Transactional(propagation = Propagation.MANDATORY)
    Sources prepareSources(long periodId, String username, boolean retainWork) {
        // MANDATORY joins an existing transaction; an isolation annotation alone cannot upgrade it.
        var isolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (isolation == null || isolation != TransactionDefinition.ISOLATION_REPEATABLE_READ
                && isolation != TransactionDefinition.ISOLATION_SERIALIZABLE)
            throw new ConflictException("Cần giao dịch đọc nhất quán để chụp nguồn kỳ lương.");
        var sources = readiness.lockedSources(periodId, username, retainWork);
        var check = sources.check();
        var period = check.authority().context().period();
        if (!check.report().compensationComplete() || sources.candidates().stream()
                .anyMatch(c -> !c.joined() || !c.compensationCovered())) throw incomplete();
        var credit = work.policy(periodId);
        var basis = overtime.verifiedBasis(periodId).orElseThrow(PayrollEmployeeSnapshotService::incomplete);
        if (period.policyId() != credit.policyId() || basis.policyId() != credit.policyId()
                || basis.policyVersion() != credit.policyVersion()) throw incomplete();
        var policy = new Policy(periodId, period.planCode(), period.policyId(), credit.policyVersion(),
                credit.workCreditPolicyId(), credit.workCreditVersion(), basis.basisId(), basis.basisVersion());

        var days = new ArrayList<Day>();
        var refs = new LinkedHashSet<Reference>();
        var employees = sources.candidates().stream().collect(Collectors.groupingBy(
                Candidate::employee, TreeMap::new, Collectors.toList()));
        for (var entry : employees.entrySet()) {
            long employee = entry.getKey();
            var target = new CompensationFoundation.Target(employee, period.start(), period.end().plusDays(1));
            plans.view(username, target);
            compensation.view(username, target);
            var rows = store.rows(periodId, employee).stream().collect(Collectors.groupingBy(Row::date));
            for (var candidate : entry.getValue()) {
                var matches = rows.remove(candidate.date());
                if (matches == null || matches.isEmpty()) throw incomplete();
                var source = candidate.evaluation().source();
                var membership = source.membership();
                var contract = source.context().contract();
                var employment = source.context().employment();
                var placement = matches.getFirst().placement();
                if (placement.id() != employment.placementId() || membership.policyId() != policy.policyId()
                        || !policy.planCode().equals(membership.planCode())) throw incomplete();
                refs.add(new Reference(employee, Kind.EMPLOYMENT, placement.id()));
                refs.add(new Reference(employee, Kind.CONTRACT, contract.id()));
                var components = new HashSet<String>();
                for (var row : matches) {
                    var rate = row.rate();
                    if (!placement.equals(row.placement()) || !components.add(rate.component())
                            || rate.contractId() != null && rate.contractId() != contract.id()) throw incomplete();
                    refs.add(new Reference(employee, Kind.COMPENSATION, rate.id()));
                }
                if (!components.contains("BASE_SALARY")) throw incomplete();
                days.add(new Day(employee, candidate.date(), employment.statusPeriodId(), placement,
                        membership.assignmentId(), membership.sourcePolicyVersion(), contract,
                        matches.stream().map(Row::rate).toList()));
            }
        }
        if (days.isEmpty() || days.size() != check.report().requiredDays()) throw incomplete();
        return new Sources(new Prepared(check, policy, List.copyOf(days), List.copyOf(refs)), sources.work());
    }

    private static ConflictException incomplete() {
        return new ConflictException("Thiếu hoặc sai nguồn nhân viên, hợp đồng, chính sách hoặc mức lương.");
    }
}
