package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.repository.PayrollPeriodMetadataStore;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Authority;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class WorkCreditFoundation {
    public static final String VIEW = "payroll.view";
    public static final String RESOLVE = "payroll.resolve_work_credit";

    public record Context(Authority authority, WorkCreditStore.Policy policy) {}

    private final CompensationFoundation scope;
    private final AuthorizationService auth;
    private final PayrollFoundation payroll;
    private final PayrollInputStore periods;
    private final PayrollPeriodMetadataStore locks;
    private final WorkCreditStore store;

    public Context view(String username, long period, long employee) {
        return resolve(username, period, employee, false);
    }

    public Context lockDecision(String username, long period, long employee) {
        return resolve(username, period, employee, true);
    }

    private Context resolve(String username, long period, long employee, boolean write) {
        if (period <= 0 || employee <= 0) throw new BusinessRuleException("Kỳ lương hoặc nhân viên không hợp lệ.");
        if (!auth.access(username).has(write ? RESOLVE : VIEW)) throw AuthorizationService.denied();
        var range = periods.period(period);
        if (range.start().getDayOfMonth() != 1 || !YearMonth.from(range.start()).atEndOfMonth().equals(range.end()))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        var target = new Target(employee, range.start(), range.end().plusDays(1));
        var authority = write ? scope.lockAssignment(username, target, RESOLVE) : scope.view(username, target, VIEW);
        if (write) {
            locks.lockOpen(period);
            if (!range.equals(periods.period(period)) || periods.hasSnapshot(period))
                throw new ConflictException("Kỳ lương đã thay đổi hoặc đã có snapshot.");
        }
        return new Context(authority, store.policy(period));
    }

    public void auditDecision(String username, Context context, long id) {
        var authority = context.authority();
        long employee = authority.target().employeeId();
        var policy = context.policy();
        if (!context.equals(lockDecision(username, policy.periodId(), employee))) throw AuthorizationService.denied();
        var row = store.decision(id, policy.periodId(), employee, authority.actorId())
                .orElseThrow(AuthorizationService::denied);
        var values = new LinkedHashMap<String, String>();
        values.put("periodId", Long.toString(policy.periodId()));
        values.put("employeeId", Long.toString(employee));
        values.put("workDate", row.date().toString());
        values.put("slot", row.slot());
        values.put("payableMinutes", Integer.toString(row.minutes()));
        values.put("policyId", Long.toString(policy.policyId()));
        values.put("workCreditPolicyId", Long.toString(policy.workCreditPolicyId()));
        values.put("attendanceVersionId", Long.toString(row.versionId()));
        values.put("attendanceResultId", Long.toString(row.resultId()));
        values.put("sourceType", row.sourceType());
        values.put("acceptedIssueId", Long.toString(row.issueId()));
        values.put("evidenceAssetId", Long.toString(row.assetId()));
        values.put("revisionNo", Integer.toString(row.revision()));
        values.put("permission", RESOLVE);
        values.put("grant", authority.grant().toString());
        if (authority.protectedGrant() != null) values.put("protectedGrant", authority.protectedGrant().toString());
        payroll.recordAudit(authority.actorId(), "PAYROLL_WORK_CREDIT_RESOLVE", "WorkCreditDecision",
                id, row.reason(), Map.of(), values);
    }
}
