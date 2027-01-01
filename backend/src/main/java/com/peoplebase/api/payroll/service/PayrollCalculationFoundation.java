package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollEmployeeSnapshotStore;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollCalculationFoundation {
    private final PayrollFoundation payroll;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final CompensationFoundation compensation;
    private final PayrollPlanFoundation plans;
    private final PayrollInputFoundation inputs;
    private final PayrollPlanEligibilityService eligibility;
    private final PayrollEmployeeSnapshotStore employees;
    private final WorkCreditScheduleResolver schedules;
    private final PayrollContractEquivalence contracts;

    public record Authority(long actorId,Proof runGrant,Proof protectedGrant) {}

    public long begin(String username,boolean write) {
        var actor=write ? payroll.lockActor(username) : auth.access(username);
        grants.organizationRole(actor,"payroll.run");
        grants.organizationRole(actor,"payroll.view");
        return actor.accountId();
    }

    public Authority authorize(String username,PayrollCalculationSnapshot source,boolean write) {
        var actor=auth.access(username);
        var run=grants.organizationRole(actor,"payroll.run");
        var targets=source.work().stream().flatMap(w->source.start().datesUntil(source.end().plusDays(1))
                .map(d->new PayrollFoundation.Target(w.employeeId(),d))).toList();
        payroll.viewCoverage(username,targets);
        var ids=source.work().stream().map(PayrollWorkCreditSnapshotService.Employee::employeeId).toList();
        inputs.view(username,source.policy().periodId(),ids);
        for(long employee:ids) {
            var target=new CompensationFoundation.Target(employee,source.start(),source.end().plusDays(1));
            compensation.view(username,target);
            plans.view(username,target);
        }
        var sensitive=targets.stream().map(t->auth.employeeAccess(actor,t.employeeId(),t.workDate()))
                .filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var current=ids.stream().map(id->auth.employeeAccess(actor,id,actor.date()))
                .filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var protectedTargets=new ArrayList<>(sensitive);
        protectedTargets.addAll(current);
        var extra=!write || protectedTargets.isEmpty() ? null
                : grants.scopedRole(actor,CompensationFoundation.UPDATE_PROTECTED,protectedTargets);
        return new Authority(actor.accountId(),run,extra);
    }

    // Compare current eligibility and schedule with the frozen source; never recapture amounts.
    public void verifyEmployees(long snapshot,PayrollCalculationSnapshot source) {
        var candidates=eligibility.candidates(source.policy().periodId(),null);
        if(candidates.size()!=source.employees().size() || candidates.stream().anyMatch(c->!c.compensationCovered())) throw stale();
        for(var employee:source.work()) {
            long id=employee.employeeId();
            var days=source.employees().stream().filter(d->d.employeeId()==id).toList();
            var rows=employees.rows(source.policy().periodId(),id);
            for(var day:days) {
                var current=candidates.stream().filter(c->c.employee()==id && c.date().equals(day.date())).findFirst().orElseThrow(PayrollCalculationFoundation::stale);
                var membership=current.evaluation().source();
                if(membership.membership().assignmentId()!=day.planAssignmentId()
                        || membership.membership().sourcePolicyVersion()!=day.sourcePolicyVersion()
                        || !contracts.equivalent(snapshot,id,day.date(),day.contract(),membership.context().contract())
                        || !Objects.equals(membership.context().employment().statusPeriodId(),day.statusPeriodId())) throw stale();
                var rates=rows.stream().filter(r->r.date().equals(day.date())).toList();
                if(rates.size()!=day.rates().size() || rates.stream().anyMatch(r->!r.placement().equals(day.placement()))
                        || !rates.stream().map(PayrollEmployeeSnapshotStore.Row::rate).toList().equals(day.rates())) throw stale();
            }
            var current=schedules.resolve(new CompensationFoundation.Target(id,source.start(),source.end().plusDays(1)));
            if(!current.equals(employee.days().stream().map(PayrollWorkCreditSnapshotService.Day::schedule).toList())) throw stale();
        }
    }

    private static ConflictException stale() { return new ConflictException("Nguồn nhân viên, mức lương hoặc lịch đã thay đổi sau khóa."); }
}
