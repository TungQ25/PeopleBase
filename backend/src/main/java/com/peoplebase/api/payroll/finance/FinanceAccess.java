package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

/** Explicit Role grants only; no job-title mapping, default grant, Level borrowing or SELF. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY,noRollbackFor=org.springframework.security.access.AccessDeniedException.class)
class FinanceAccess {
    static final String VIEW="payroll.view_payment",PAY="payroll.pay",RECONCILE="payroll.reconcile_payment",
        REVERSE="payroll.reverse_payment",ADJ_VIEW="payroll.view_adjustment",ADJUST="payroll.adjust",
        ADJ_APPROVE="payroll.approve_adjustment",EXCEPTION="payroll.create_close_exception",
        EXCEPTION_APPROVE="payroll.approve_close_exception",DELIVER="payroll.deliver_payslip",CLOSE="payroll.close_period";
    private final AuthorizationService authorization;
    private final AccountService accounts;
    private final WorkflowGrantResolver resolver;
    private final EntityManager em;
    private final FinanceStore store;
    private final PayrollRunStore runs;
    record Authority(String permission,Proof proof) {
        FinanceAuditStore.Grant audit(){return new FinanceAuditStore.Grant(permission,proof.source(),proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId());}
    }
    Access live(Authentication actor){
        if(actor==null||!actor.isAuthenticated())throw new UnauthorizedException("Cần đăng nhập.");
        em.clear();var a=authorization.access(actor.getName());
        if(!(actor.getDetails() instanceof TokenIdentity token)||!a.accountId().equals(token.accountId()))
            throw new UnauthorizedException("Phiên đăng nhập không hợp lệ.");
        try{if(!accounts.sessionForToken(token).username().equals(actor.getName()))throw AuthorizationService.denied();}
        catch(org.springframework.security.core.userdetails.UsernameNotFoundException expired){throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");}
        return a;
    }
    Access lock(Authentication actor,Collection<Long> employees){
        var initial=live(actor);runs.reserve();
        var ids=new TreeSet<>(employees);if(initial.employeeId()!=null)ids.add(initial.employeeId());
        for(long employee:ids)store.jdbc().queryForList("select id from employees where id=? for share",employee);
        store.actor(initial.accountId());
        return live(actor);
    }
    Access require(Access actor,String permission){
        var checked=actor.withoutSelfGrants();
        checked=new Access(checked.accountId(),checked.employeeId(),checked.owner(),checked.date(),checked.level(),
            checked.teamId(),checked.departmentId(),checked.teamDepartmentId(),checked.roles(),
            checked.grants().stream().filter(g->actor.owner()||actor.roles().contains(g.source()))
                .filter(g->!CLOSE.equals(g.permission())||g.scope()==DataScopeType.ORGANIZATION).toList());
        if(!checked.has(permission))throw AuthorizationService.denied();
        return checked;
    }
    List<Authority> grant(Access actor,String permission,long employee,Collection<LocalDate> dates,boolean write){
        return grantChecks(actor,permission,checks(actor,employee,dates),write);
    }
    List<EmployeeAccess> checks(Access actor,long employee,Collection<LocalDate> dates){
        if(dates.isEmpty())throw new ConflictException("Thiếu ngày nguồn để kiểm phạm vi.");
        return dates.stream().distinct().sorted().map(d->authorization.employeeAccess(actor.withoutSelfGrants(),employee,d)).toList();
    }
    List<Authority> grantChecks(Access actor,String permission,List<EmployeeAccess> checks,boolean write){
        var a=require(actor,permission);
        var out=new ArrayList<Authority>();
        out.add(new Authority(permission,resolver.scopedRole(a,permission,checks)));
        if(checks.stream().anyMatch(EmployeeAccess::protectedTarget)){
            out.add(new Authority("payroll.view_protected",resolver.scopedRole(a,"payroll.view_protected",checks)));
            if(write)out.add(new Authority("payroll.update_protected",resolver.scopedRole(a,"payroll.update_protected",checks)));
        }
        return List.copyOf(out);
    }
    List<LocalDate> dates(Map<String,Object> source,LocalDate today){
        var days=new TreeSet<LocalDate>();LocalDate start=store.day(source,"start_date"),end=store.day(source,"end_date");
        if(end.isBefore(start))throw new ConflictException("Khoảng ngày kỳ nguồn không hợp lệ.");
        start.datesUntil(end.plusDays(1)).forEach(days::add);days.add(today);return List.copyOf(days);
    }
    List<Authority> slip(Access actor,String permission,Map<String,Object> slip,LocalDate today,boolean write){
        if(write)FinanceSoD.operational(new FinanceSoD.Actor(actor.accountId(),actor.employeeId(),actor.owner()?"SYSTEM_OWNER":"MEMBER","ACTIVE"),store.number(slip,"employee_id"));
        return grant(actor,permission,store.number(slip,"employee_id"),dates(slip,today),write);
    }
}
