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
import org.springframework.security.access.AccessDeniedException;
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
        return view(username, target, VIEW);
    }

    Authority view(String username, Target target, String permission) {
        var actor = auth.access(username);
        if (!actor.has(permission) || !employees.existsById(target.employeeId())) throw AuthorizationService.denied();
        return authorize(actor, target, permission, VIEW_PROTECTED);
    }

    // The writer supplies the whole affected range, including the old range on revisions.
    public Authority lockAssignment(String username, Target target) {
        return lockAssignment(username, target, MANAGE);
    }

    Authority lockAssignment(String username, Target target, String permission) {
        var actor = payroll.lockActor(username);
        if (!actor.has(permission) || Objects.equals(actor.employeeId(), target.employeeId()))
            throw AuthorizationService.denied();
        employees.findByIdForUpdate(target.employeeId()).orElseThrow(AuthorizationService::denied);
        var current = auth.access(username);
        if (!actor.accountId().equals(current.accountId())) throw AuthorizationService.denied();
        return authorize(current, target, permission, UPDATE_PROTECTED);
    }

    void checkReadScope(String username, long employee, LocalDate effectiveOn, List<Target> ranges) {
        checkReadScope(username, employee, effectiveOn, ranges, VIEW);
    }

    // One grant must cover the whole result, even across different effective intervals.
    void checkReadScope(String username, long employee, LocalDate effectiveOn, List<Target> ranges, String permission) {
        checkReadScope(auth.access(username),employee,effectiveOn,ranges,permission);
    }

    void checkReadScope(Access actor,long employee,LocalDate effectiveOn,List<Target> ranges,String permission) {
        if (!actor.has(permission) || !employees.existsById(employee)) throw AuthorizationService.denied();
        var dates = new TreeSet<LocalDate>();
        dates.add(actor.date());
        if (effectiveOn != null) dates.add(effectiveOn);
        if (!ranges.isEmpty()) {
            for (var range : ranges) {
                if (range.employeeId() != employee) throw AuthorizationService.denied();
                dates.add(range.from());
            }
            var first = ranges.stream().map(Target::from).min(LocalDate::compareTo).orElseThrow();
            var last = ranges.stream().anyMatch(r -> r.to() == null) ? null
                    : ranges.stream().map(Target::to).max(LocalDate::compareTo).orElseThrow();
            for (var d : scope.boundaries(employee, first, last)) {
                if (ranges.stream().anyMatch(r -> !d.isBefore(r.from()) && (r.to() == null || d.isBefore(r.to()))))
                    dates.add(d);
            }
        }
        authorizeDates(actor, employee, dates, permission, VIEW_PROTECTED);
    }

    boolean canReadScope(Access actor,Target target,LocalDate effectiveOn) {
        try {
            checkReadScope(actor,target.employeeId(),effectiveOn,List.of(target),VIEW);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    boolean canChangeScope(Access actor, Target original) {
        if (Objects.equals(actor.employeeId(),original.employeeId())) return false;
        try {
            authorize(actor,original,MANAGE,UPDATE_PROTECTED);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private Authority authorize(Access actor, Target target, String permission, String protectedPermission) {
        var dates = new TreeSet<>(scope.boundaries(target.employeeId(), target.from(), target.to()));
        dates.add(target.from());
        dates.add(actor.date());
        var proofs = authorizeDates(actor, target.employeeId(), dates, permission, protectedPermission);
        return new Authority(actor.accountId(), target, proofs.grant(), proofs.protectedGrant());
    }

    private record Proofs(Proof grant, Proof protectedGrant) {}

    private Proofs authorizeDates(Access actor, long employee, Set<LocalDate> dates, String permission,
                                  String protectedPermission) {
        var checks = dates.stream().map(d -> auth.employeeAccess(actor, employee, d)).toList();
        var grant = grants.scopedRole(actor, permission, checks);
        var sensitive = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = sensitive.isEmpty() ? null : grants.scopedRole(actor, protectedPermission, sensitive);
        return new Proofs(grant, extra);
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
