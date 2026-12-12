package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation;
import com.peoplebase.api.overtime.service.OvertimeRequestService.Header;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class OvertimeApprovalAuthority {
    private final AuthorizationService auth;
    private final JdbcTemplate jdbc;

    record Proof(String source, String scope, Long grantId, Long roleId, Long assignmentId, String level) {}
    record Authority(Proof grant, Proof protectedGrant, Long protectedPermissionId) {}

    Authority require(Access actor, long employee, Header header, Operation operation, List<LocalDate> dates) {
        boolean self = Objects.equals(actor.employeeId(),employee);
        boolean creator = header.requester()==actor.accountId();
        String permission;
        String extra;
        switch (operation) {
            case WITHDRAW -> {
                if (!self && !creator) throw AuthorizationService.denied();
                permission = self ? "overtime.create" : "overtime.create_for_others";
                extra = "overtime.request_protected";
            }
            case CANCEL -> {
                permission = "overtime.cancel";
                extra = "overtime.cancel_protected";
            }
            default -> {
                if (self || creator) throw AuthorizationService.denied();
                permission = "overtime.approve";
                extra = "overtime.approve_protected";
            }
        }
        return require(actor,employee,dates,permission,extra);
    }

    void view(Access actor,long employee,List<LocalDate> dates) {
        require(actor,employee,dates,"overtime.view","overtime.view_protected");
    }

    Authority compensation(Access actor,long employee,Header header,List<LocalDate> dates,String permission) {
        if (!permission.equals("overtime.view") && (Objects.equals(actor.employeeId(),employee)
                || actor.accountId()==header.requester())) throw AuthorizationService.denied();
        return require(actor,employee,dates,permission,permission+"_protected");
    }

    Authority confirm(Access actor,long employee,Header header,LocalDate date,boolean reopen) {
        if (Objects.equals(actor.employeeId(),employee) || actor.accountId()==header.requester())
            throw AuthorizationService.denied();
        String permission = reopen ? "overtime.unconfirm" : "overtime.confirm";
        return require(actor,employee,List.of(date),permission,permission+"_protected");
    }

    Authority calculate(Access actor,long employee,LocalDate date) {
        return require(actor,employee,List.of(date),"overtime.calculate","overtime.calculate_protected");
    }

    private Authority require(Access actor,long employee,List<LocalDate> dates,String permission,String extra) {
        var checks = new ArrayList<EmployeeAccess>();
        checks.add(auth.employeeAccess(actor,employee,actor.date()));
        for (var date : dates) checks.add(auth.employeeAccess(actor,employee,date));
        var primary = proof(actor,permission,checks);
        var protectedChecks = checks.stream().filter(EmployeeAccess::protectedTarget).toList();
        if (protectedChecks.isEmpty()) return new Authority(primary,null,null);
        var additional = proof(actor,extra,protectedChecks);
        return new Authority(primary,additional,jdbc.queryForObject(
                "select id from permissions where active and code=?",Long.class,extra));
    }

    // Pin one live grant covering every affected date, never a permission from one grant and scope from another.
    private Proof proof(Access actor, String code, List<EmployeeAccess> checks) {
        for (var g : actor.grants()) {
            if (!code.equals(g.permission())) continue;
            var one = new Access(actor.accountId(),actor.employeeId(),actor.owner(),actor.date(),actor.level(),
                    actor.teamId(),actor.departmentId(),actor.teamDepartmentId(),actor.roles(),List.of(g));
            if (!checks.stream().allMatch(c -> one.covers(code,c.employeeId(),c.location()))) continue;
            String scope = g.scope().name();
            if (actor.owner()) return new Proof("SYSTEM_OWNER",scope,null,null,null,null);
            if (actor.level()!=null && actor.level().name().equals(g.source())) {
                var placements = jdbc.query("""
                        select a.id from employee_assignments a join management_level_permissions m
                          on m.management_level=a.management_level join permissions p on p.id=m.permission_id
                        where a.employee_id=? and a.management_level=? and a.effective_from<=?
                          and (a.effective_to is null or a.effective_to>?) and p.active and p.code=? and m.scope=?
                        """,(rs,n) -> rs.getLong(1),actor.employeeId(),g.source(),actor.date(),actor.date(),code,scope);
                if (placements.size()==1) return new Proof("MANAGEMENT_LEVEL",scope,null,null,placements.getFirst(),g.source());
            }
            if (!actor.roles().contains(g.source())) continue;
            var roles = jdbc.query("""
                    select a.id,r.id from account_roles a join roles r on r.id=a.role_id
                    join role_permissions rp on rp.role_id=r.id join permissions p on p.id=rp.permission_id
                    where a.account_id=? and r.active and p.active and r.code=? and r.default_scope=? and p.code=?
                        and a.valid_from<=clock_timestamp() and (a.valid_to is null or a.valid_to>clock_timestamp())
                        and (r.code<>'HR_MANAGER' or exists(select from manager_assignments h where h.id=a.hr_appointment_id
                            and h.manager_id=? and h.effective_period @> cast(? as date)))
                    order by a.id limit 1
                    """,(rs,n) -> new Proof("ROLE",scope,rs.getLong(1),rs.getLong(2),null,null),
                    actor.accountId(),g.source(),scope,code,actor.employeeId(),actor.date());
            if (!roles.isEmpty()) return roles.getFirst();
        }
        throw AuthorizationService.denied();
    }
}
