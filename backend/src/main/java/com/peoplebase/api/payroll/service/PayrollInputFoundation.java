package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.payroll.repository.CompensationScopeRepository;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.repository.PayrollInputStore.Period;
import com.peoplebase.api.payroll.repository.PayrollPeriodMetadataStore;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollInputFoundation {
    public enum Action {
        VIEW("payroll.view_input"), ENTER("payroll.manage_input"),
        IMPORT("payroll.import_input"), CONFIRM("payroll.confirm_input");

        public final String permission;
        Action(String permission) { this.permission = permission; }
    }

    public record Authority(long actorId, Action action, Period period, List<Long> employees,
                            Proof grant, Proof protectedGrant) {}

    private final PayrollFoundation payroll;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final EmployeeRepository employees;
    private final CompensationScopeRepository scope;
    private final PayrollPeriodMetadataStore periods;
    private final PayrollInputStore inputs;

    public Authority view(String username, long period, Collection<Long> targets) {
        return resolve(username, Action.VIEW, period, targets);
    }

    List<Long> visibleEmployees(String username, long periodId, Collection<Long> candidates) {
        var actor = auth.access(username);
        if (!actor.has(Action.VIEW.permission)) throw AuthorizationService.denied();
        var period = inputs.period(periodId);
        var visible = new ArrayList<Long>();
        for (long employee : candidates) {
            try {
                authorize(actor, Action.VIEW, period, List.of(employee));
                visible.add(employee);
            } catch (AccessDeniedException denied) {
                // An organization-wide list contains only individually authorized targets.
            }
        }
        return visible;
    }

    public Authority lock(String username, Action action, long period, Collection<Long> targets) {
        if (action == null || action == Action.VIEW) throw AuthorizationService.denied();
        return resolve(username, action, period, targets);
    }

    // Caller resolves the complete employee set from the input rows, never from a client scope filter.
    private Authority resolve(String username, Action action, long periodId, Collection<Long> targets) {
        if (periodId <= 0 || targets == null || targets.isEmpty()
                || targets.stream().anyMatch(id -> id == null || id <= 0))
            throw new BusinessRuleException("Cần kỳ lương và nhân viên hợp lệ.");
        boolean write = action != Action.VIEW;
        var actor = write ? payroll.lockActor(username) : auth.access(username);
        var ids = targets.stream().distinct().sorted().toList();
        if (!actor.has(action.permission) || write && actor.employeeId() != null && ids.contains(actor.employeeId()))
            throw AuthorizationService.denied();
        for (long id : ids) {
            if (write) employees.findByIdForUpdate(id).orElseThrow(AuthorizationService::denied);
            else if (!employees.existsById(id)) throw AuthorizationService.denied();
        }
        if (write) periods.lockEditableInputs(periodId);
        var period = inputs.period(periodId);
        var current = write ? auth.access(username) : actor;
        if (!actor.accountId().equals(current.accountId())) throw AuthorizationService.denied();
        return authorize(current, action, period, ids);
    }

    private Authority authorize(Access current, Action action, Period period, List<Long> ids) {
        var checks = new ArrayList<AuthorizationService.EmployeeAccess>();
        for (long id : ids) {
            var dates = new TreeSet<>(scope.boundaries(id, period.start(), period.end().plusDays(1)));
            dates.add(period.start());
            dates.add(current.date());
            for (var date : dates) checks.add(auth.employeeAccess(current, id, date));
        }
        var grant = grants.scopedRole(current, action.permission, checks);
        var sensitive = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = sensitive.isEmpty() ? null : grants.scopedRole(current,
                action == Action.VIEW ? CompensationFoundation.VIEW_PROTECTED : CompensationFoundation.UPDATE_PROTECTED,
                sensitive);
        return new Authority(current.accountId(), action, period, ids, grant, extra);
    }

    public void auditManual(String username, Authority authority, long employee, long id) {
        if (authority.action() != Action.ENTER) throw AuthorizationService.denied();
        auditManual(username, authority, employee, id, false);
    }

    void auditManual(String username, Authority authority, long employee, long id, boolean acknowledgeZero) {
        verify(username, authority, employee);
        if (authority.action() == Action.IMPORT || !inputs.matchesManual(authority.period().id(), employee, id,
                authority.actorId(), authority.action() == Action.CONFIRM)) throw AuthorizationService.denied();
        record(authority, employee, "PayrollManualInput", id, confirmationRefs(authority, acknowledgeZero));
    }

    // V11 deductions have a composite key. The period is the audit entity ID, with employee/version in the payload.
    public void auditDeduction(String username, Authority authority, long employee, int version, Long batch) {
        if (authority.action() != Action.ENTER) throw AuthorizationService.denied();
        verify(username, authority, employee);
        recordDeduction(authority, employee, version, batch, false);
    }

    void auditConfirmation(String username, Authority authority, long employee, int version, Long batch,
                           boolean acknowledgeZero) {
        if (authority.action() != Action.CONFIRM) throw AuthorizationService.denied();
        verify(username, authority, employee);
        recordDeduction(authority, employee, version, batch, acknowledgeZero);
    }

    private Map<String, String> confirmationRefs(Authority authority, boolean acknowledgeZero) {
        var refs = new LinkedHashMap<String, String>();
        if (authority.action() == Action.CONFIRM) {
            refs.put("sourceVerified", "true");
            refs.put("acknowledgeZero", Boolean.toString(acknowledgeZero));
        }
        return refs;
    }

    public void auditImport(String username, Authority authority, long batch, Map<Long, Integer> versions) {
        if (authority.action() != Action.IMPORT || versions.isEmpty()
                || !authority.equals(lock(username, Action.IMPORT, authority.period().id(), authority.employees())))
            throw AuthorizationService.denied();
        var allowed = Set.copyOf(authority.employees());
        versions.forEach((employee, version) -> {
            if (!allowed.contains(employee)) throw AuthorizationService.denied();
            recordDeduction(authority, employee, version, batch, false);
        });
    }

    private void recordDeduction(Authority authority, long employee, int version, Long batch, boolean acknowledgeZero) {
        if (authority.action() == Action.IMPORT && batch == null || authority.action() == Action.ENTER && batch != null
                || !inputs.matchesDeduction(authority.period().id(), employee, version, authority.actorId(),
                        authority.action() == Action.CONFIRM, batch)) throw AuthorizationService.denied();
        var refs = confirmationRefs(authority, acknowledgeZero);
        refs.put("versionNo", Integer.toString(version));
        if (batch != null) refs.put("importBatchId", batch.toString());
        record(authority, employee, "PayrollDeductionInput", authority.period().id(), refs);
    }

    private void verify(String username, Authority authority, long employee) {
        if (!authority.employees().contains(employee) || !authority.equals(lock(username, authority.action(),
                authority.period().id(), authority.employees()))) throw AuthorizationService.denied();
    }

    private void record(Authority authority, long employee, String entity, long id, Map<String, String> refs) {
        refs.put("periodId", Long.toString(authority.period().id()));
        refs.put("employeeId", Long.toString(employee));
        refs.put("permission", authority.action().permission);
        refs.put("grant", authority.grant().toString());
        if (authority.protectedGrant() != null) refs.put("protectedGrant", authority.protectedGrant().toString());
        payroll.recordAudit(authority.actorId(), "PAYROLL_INPUT_" + authority.action(), entity, id,
                authority.action().permission, Map.of(), refs);
    }
}
