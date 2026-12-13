package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.payroll.repository.PayrollPlanAssignmentStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Authority;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollPlanFoundation {
    public static final String VIEW = "payroll.view_plan_assignment";
    public static final String MANAGE = "payroll.manage_plan_assignment";
    public enum Change { ASSIGN, END }

    private final CompensationFoundation scope;
    private final PayrollPlanAssignmentStore assignments;
    private final PayrollFoundation payroll;

    public Authority view(String username, Target target) {
        return scope.view(username, target, VIEW);
    }

    public Authority lock(String username, Target target) {
        return scope.lockAssignment(username, target, MANAGE);
    }

    public void audit(String username, Authority authority, long id, Change change, String reason, long decisionAssetId) {
        var target = authority.target();
        if (!authority.equals(lock(username, target))) throw AuthorizationService.denied();
        var row = assignments.lockSource(id, target.employeeId()).orElseThrow(AuthorizationService::denied);
        // Ending an open assignment requires authority over the entire original range.
        if (!row.from().equals(target.from()) || switch (change) {
            case ASSIGN -> row.creator() != authority.actorId() || !Objects.equals(row.to(), target.to());
            case END -> target.to() != null || row.to() == null;
        }) throw AuthorizationService.denied();

        var data = new LinkedHashMap<String, String>();
        data.put("employeeId", Long.toString(target.employeeId()));
        data.put("planCode", row.plan());
        data.put("sourcePolicyVersion", Integer.toString(row.version()));
        data.put("effectiveFrom", row.from().toString());
        data.put("effectiveTo", Objects.toString(row.to(), "OPEN"));
        data.put("permission", MANAGE);
        data.put("decisionAssetId", Long.toString(decisionAssetId));
        data.put("grant", authority.grant().toString());
        if (authority.protectedGrant() != null) data.put("protectedGrant", authority.protectedGrant().toString());
        payroll.recordAudit(authority.actorId(), "PAYROLL_PLAN_" + change, "PayrollPlanAssignment", id,
                reason, change == Change.END ? Map.of("effectiveTo", "OPEN") : Map.of(), data);
    }
}
