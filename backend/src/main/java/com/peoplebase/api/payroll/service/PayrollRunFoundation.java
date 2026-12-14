package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.Period;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollRunFoundation {
    public enum Action {
        VIEW("payroll.view"),RUN("payroll.run"),RECALCULATE("payroll.recalculate"),REVIEW("payroll.review"),
        APPROVE("payroll.approve"),RESOLVE("payroll.resolve_issue"),WAIVE("payroll.waive_issue"),RECONCILE("payroll.reconcile_sources"),
        HANDOVER("payroll.handover_finance"),FINANCE("payroll.adjust");
        public final String permission;
        Action(String permission) { this.permission=permission; }
    }
    public record Authority(long actorId,Action action,Proof grant,Proof protectedGrant) {}
    private final PayrollFoundation payroll;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final PayrollRunStore store;
    private final CompensationFoundation compensation;
    private final PayrollInputFoundation inputs;
    private final PayrollPlanFoundation plans;

    public long begin(String username,Action action,boolean write) {
        var actor=write ? payroll.lockActor(username) : auth.access(username);
        if(!actor.has(action.permission)) throw AuthorizationService.denied();
        if(action==Action.RUN) grants.organizationRole(actor,action.permission);
        grants.organizationRole(actor,"payroll.view");
        return actor.accountId();
    }
    public Authority authorize(String username,Period period,Action action) {
        return authorize(username,period,action,List.of());
    }
    public Authority authorize(String username,Period period,Action action,Collection<Long> additional) {
        var actor=auth.access(username);
        var ids=java.util.stream.Stream.concat(store.participants(period.periodId()).stream(),additional.stream()).distinct().sorted().toList();
        var dates=new ArrayList<PayrollFoundation.Target>();
        var range=compensationPeriod(period.periodId());
        for(long employee:ids) {
            range.start().datesUntil(range.end().plusDays(1)).forEach(d->dates.add(new PayrollFoundation.Target(employee,d)));
            var target=new CompensationFoundation.Target(employee,range.start(),range.end().plusDays(1));
            compensation.view(username,target); plans.view(username,target);
        }
        Proof grant;
        Proof extra=null;
        if(dates.isEmpty()) grant=grants.organizationRole(actor,action.permission);
        else {
            payroll.viewCoverage(username,dates);
            inputs.view(username,period.periodId(),ids);
            var checks=dates.stream().flatMap(t->java.util.stream.Stream.of(t,new PayrollFoundation.Target(t.employeeId(),actor.date())))
                    .distinct().map(t->auth.employeeAccess(actor,t.employeeId(),t.workDate())).toList();
            grant=grants.scopedRole(actor,action.permission,checks);
            var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
            if(action!=Action.VIEW && !sensitive.isEmpty()) extra=grants.scopedRole(actor,CompensationFoundation.UPDATE_PROTECTED,sensitive);
        }
        return new Authority(actor.accountId(),action,grant,extra);
    }
    public void authorizeEmployee(String username,long period,long employee,Action action) {
        var actor=auth.access(username);
        var range=compensationPeriod(period);
        var target=new CompensationFoundation.Target(employee,range.start(),range.end().plusDays(1));
        compensation.view(username,target); plans.view(username,target); inputs.view(username,period,List.of(employee));
        var checks=java.util.stream.Stream.concat(range.start().datesUntil(range.end().plusDays(1)),java.util.stream.Stream.of(actor.date()))
                .distinct().map(d->auth.employeeAccess(actor,employee,d)).toList();
        grants.scopedRole(actor,action.permission,checks);
        var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        if(!sensitive.isEmpty()) grants.scopedRole(actor,CompensationFoundation.UPDATE_PROTECTED,sensitive);
    }
    private final com.peoplebase.api.payroll.repository.PayrollInputStore periods;
    private com.peoplebase.api.payroll.repository.PayrollInputStore.Period compensationPeriod(long id) { return periods.period(id); }
}
