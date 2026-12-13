package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollPayslipFoundation {
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final PayrollFoundation payroll;
    private final PayrollInputStore periods;
    public record Authority(long actorId,Proof grant,Proof protectedGrant) {}
    public Authority staff(String username,long period,Collection<Long> employees,String permission,boolean write) {
        var actor=write?payroll.lockActor(username):auth.access(username);
        var p=periods.period(period);
        var checks=employees.stream().distinct().sorted().flatMap(e->java.util.stream.Stream.concat(
                p.start().datesUntil(p.end().plusDays(1)),java.util.stream.Stream.of(actor.date())).distinct()
                .map(d->auth.employeeAccess(actor,e,d))).toList();
        if(checks.isEmpty()) return new Authority(actor.accountId(),grants.organizationRole(actor,permission),null);
        grants.scopedRole(actor,"payroll.view",checks);
        var proof=grants.scopedRole(actor,permission,checks);
        var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        Proof extra=sensitive.isEmpty()?null:grants.scopedRole(actor,write?"payroll.update_protected":"payroll.view_protected",sensitive);
        if(write && !sensitive.isEmpty()) grants.scopedRole(actor,"payroll.view_protected",sensitive);
        return new Authority(actor.accountId(),proof,extra);
    }
    public void source(String username,long period,long employee,String kind) {
        String permission=switch(kind) {
            case "COMPENSATION" -> "payroll.view_compensation";
            case "DEDUCTION","MANUAL" -> "payroll.view_input";
            case "PAID_OT" -> "overtime.view";
            case "KPI_BONUS" -> "kpi.view";
            case "LEAVE" -> "leave.view";
            case "CONTRACT" -> "contract.view";
            case "EMPLOYMENT" -> "employee.view";
            default -> "attendance.view";
        };
        var actor=auth.access(username); var p=periods.period(period);
        var checks=java.util.stream.Stream.concat(p.start().datesUntil(p.end().plusDays(1)),java.util.stream.Stream.of(actor.date()))
                .distinct().map(d->auth.employeeAccess(actor,employee,d)).toList();
        grants.proof(actor,permission,checks);
    }
}
