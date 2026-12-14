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
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public record Authority(long actorId,Proof grant,Proof protectedGrant) {}
    public record Self(long actorId,long employeeId,Proof grant) {}
    public Self self(String username) {
        // READ COMMITTED callers re-read authority after these locks; no stale snapshot after waiting.
        jdbc.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for share",Long.class);
        jdbc.queryForList("select id from user_accounts where lower(username)=lower(?) for share",Long.class,username);
        var actor=auth.access(username);
        if(actor.employeeId()==null || !auth.canSelf(actor,"payslip.view_self",actor.employeeId())) throw AuthorizationService.denied();
        var onlySelf=new AuthorizationService.Access(actor.accountId(),actor.employeeId(),actor.owner(),actor.date(),actor.level(),actor.teamId(),
                actor.departmentId(),actor.teamDepartmentId(),actor.roles(),actor.grants().stream()
                    .filter(g->g.scope()==com.peoplebase.api.auth.enums.DataScopeType.SELF).toList());
        var proof=grants.proof(onlySelf,"payslip.view_self",List.of(auth.employeeAccess(actor,actor.employeeId(),actor.date())));
        return new Self(actor.accountId(),actor.employeeId(),proof);
    }
    public Authority staff(String username,long period,Collection<Long> employees,String permission,boolean write) {
        var actor=write?payroll.lockActor(username):auth.access(username);
        var p=periods.period(period);
        var checks=employees.stream().distinct().sorted().flatMap(e->java.util.stream.Stream.concat(
                p.start().datesUntil(p.end().plusDays(1)),java.util.stream.Stream.of(actor.date())).distinct()
                .map(d->auth.employeeAccess(actor,e,d))).toList();
        if(checks.isEmpty()) {
            grants.organizationRole(actor,"payroll.view");
            return new Authority(actor.accountId(),grants.organizationRole(actor,permission),null);
        }
        grants.scopedRole(actor,"payroll.view",checks);
        var proof=grants.scopedRole(actor,permission,checks);
        var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        Proof extra=sensitive.isEmpty()?null:grants.scopedRole(actor,write?"payroll.update_protected":"payroll.view_protected",sensitive);
        if(write && !sensitive.isEmpty()) grants.scopedRole(actor,"payroll.view_protected",sensitive);
        return new Authority(actor.accountId(),proof,extra);
    }
    public Authority source(String username,long period,long employee,String kind) {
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
        var proof=grants.proof(actor,permission,checks);
        String protectedPermission=switch(kind) {
            case "EMPLOYMENT" -> "employee.view_protected";
            case "PAID_OT" -> "overtime.view_protected";
            case "LEAVE" -> "leave.view_protected";
            case "COMPENSATION","DEDUCTION","MANUAL","CONTRACT","KPI_BONUS" -> "payroll.view_protected";
            default -> "attendance.view_protected";
        };
        var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra=sensitive.isEmpty()?null:grants.proof(actor,protectedPermission,sensitive);
        return new Authority(actor.accountId(),proof,extra);
    }
}
