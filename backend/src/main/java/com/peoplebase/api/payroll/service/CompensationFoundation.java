package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.payroll.repository.CompensationScopeRepository;
import com.peoplebase.api.payroll.repository.CompensationRepository;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class CompensationFoundation {
    public static final String CATALOG = "payroll.manage_pay_component";
    public static final String VIEW = "payroll.view_compensation";
    public static final String MANAGE = "payroll.manage_compensation";
    public static final String VIEW_PROTECTED = "payroll.view_protected";
    public static final String UPDATE_PROTECTED = "payroll.update_protected";

    public record Target(long employeeId, LocalDate from, LocalDate to) {
        public Target {
            if (employeeId <= 0 || from == null || from.getYear() < 1 || from.getYear() > 9999
                    || to != null && (!to.isAfter(from) || to.getYear() > 9999))
                throw new BusinessRuleException("Nhân viên hoặc khoảng hiệu lực không hợp lệ.");
        }
    }

    public record Authority(long actorId, Target target, Proof grant, Proof protectedGrant) {}
    public enum Change { ASSIGN, END, REVISE }

    private final PayrollFoundation payroll;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final EmployeeRepository employees;
    private final CompensationScopeRepository scope;
    private final CompensationRepository assignments;

    public void requireCatalogAccess(String username) {
        grants.organizationRole(auth.access(username), CATALOG);
    }

    public PayrollFoundation.View lockCatalog(String username) {
        var actor = payroll.lockActor(username);
        return new PayrollFoundation.View(actor.accountId(), grants.organizationRole(actor, CATALOG), null);
    }

    public Authority view(String username, Target target) {
        var actor = auth.access(username);
        if (!actor.has(VIEW) || !employees.existsById(target.employeeId())) throw AuthorizationService.denied();
        return authorize(actor, target, VIEW, VIEW_PROTECTED);
    }

    // The writer supplies the whole affected range, including the old range on revisions.
    public Authority lockAssignment(String username, Target target) {
        var actor = payroll.lockActor(username);
        if (!actor.has(MANAGE) || Objects.equals(actor.employeeId(), target.employeeId()))
            throw AuthorizationService.denied();
        employees.findByIdForUpdate(target.employeeId()).orElseThrow(AuthorizationService::denied);
        var current = auth.access(username);
        if (!actor.accountId().equals(current.accountId())) throw AuthorizationService.denied();
        return authorize(current, target, MANAGE, UPDATE_PROTECTED);
    }

    private Authority authorize(Access actor, Target target, String permission, String protectedPermission) {
        var dates = new TreeSet<>(scope.boundaries(target.employeeId(), target.from(), target.to()));
        dates.add(target.from());
        dates.add(actor.date());
        var checks = dates.stream().map(d -> auth.employeeAccess(actor, target.employeeId(), d)).toList();
        var grant = grants.scopedRole(actor, permission, checks);
        var sensitive = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = sensitive.isEmpty() ? null : grants.scopedRole(actor, protectedPermission, sensitive);
        return new Authority(actor.accountId(), target, grant, extra);
    }

    // Never copy rates, full entities or evidence contents into audit payloads.
    public void audit(String username, Authority authority, long assignmentId, Change change, String reason) {
        audit(username, authority, assignmentId, change, reason, Map.of());
    }

    void audit(String username, Authority authority, long assignmentId, Change change, String reason,
               Map<String, String> references) {
        var target = authority.target();
        if (!authority.equals(lockAssignment(username, target))) throw AuthorizationService.denied();
        if (!assignments.existsByIdAndEmployeeId(assignmentId, target.employeeId()))
            throw new BusinessRuleException("Mức lương hoặc phụ cấp không thuộc nhân viên đã kiểm tra.");
        var data = new LinkedHashMap<>(references);
        data.put("employeeId", Long.toString(target.employeeId()));
        data.put("effectiveFrom", target.from().toString());
        data.putIfAbsent("effectiveTo", Objects.toString(target.to(), "OPEN"));
        data.put("permission", MANAGE);
        data.put("grant", authority.grant().toString());
        if (authority.protectedGrant() != null) data.put("protectedGrant", authority.protectedGrant().toString());
        payroll.recordAudit(authority.actorId(), "COMPENSATION_" + change.name(), "CompensationAssignment",
                assignmentId, reason, change == Change.ASSIGN ? Map.of() : Map.of("effectiveTo", "OPEN"), data);
    }
}
