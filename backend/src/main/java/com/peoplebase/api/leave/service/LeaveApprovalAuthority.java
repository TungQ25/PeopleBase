package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
class LeaveApprovalAuthority {
    private static final String PROTECTED = "leave.approve_protected";
    private final AuthorizationService auth;
    private final EmployeeAssignmentService organization;
    private final UserAccountRepository accounts;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    record Task(long id, int step, String code, long permissionId, String permission, Long assigned, boolean alternate) {}
    record Proof(String source, String scope, Long grant, Long role, Long placement, String level) {}
    record Evidence(Proof action, Long protectedPermission, String snapshot) {}

    Evidence qualify(Access actor, Task task, long requester, Long employee, List<LocalDate> dates,
                     boolean reject, boolean alternate) {
        if (actor.accountId()==requester || employee.equals(actor.employeeId())) throw AuthorizationService.denied();
        if (!actor.owner() && accounts.findById(actor.accountId()).orElseThrow().getEmployee().getStatus()!=EmployeeStatus.ACTIVE)
            throw AuthorizationService.denied();
        var placement = organization.effectiveAssignment(employee,dates.getFirst());
        if ("MANAGER".equals(task.code()) && !alternate) {
            var line = organization.reportingLine(placement,dates.getFirst());
            if ((line.m1()==null || !line.m1().getId().equals(actor.employeeId()))
                    && (line.m2()==null || !line.m2().getId().equals(actor.employeeId()))) throw AuthorizationService.denied();
        }
        var checks = dates.stream().distinct().map(d -> auth.employeeAccess(actor,employee,d)).toList();
        var grants = new LinkedHashMap<String,Proof>();
        grants.put(task.permission(),proof(actor,task.permission(),checks));
        if ("CEO_MANAGER_HR".equals(task.code())) {
            if (actor.level()!=ManagementLevel.CEO || !organization.isProtectedTarget(placement,dates.getFirst()))
                throw AuthorizationService.denied();
            grants.put("leave.approve_hr",proof(actor,"leave.approve_hr",checks));
        }
        if (reject) grants.put("leave.reject",proof(actor,"leave.reject",checks));
        Long protectedId = null;
        var protectedTargets = checks.stream().filter(EmployeeAccess::protectedTarget).toList();
        if (!protectedTargets.isEmpty()) {
            grants.put(PROTECTED,proof(actor,PROTECTED,protectedTargets));
            protectedId = jdbc.queryForObject("select id from permissions where code=?",Long.class,PROTECTED);
        }
        return new Evidence(grants.get(task.permission()),protectedId,json.writeValueAsString(Map.of(
                "schemaVersion",1,"grants",grants,"step",task.code(),"employeeId",employee,"dates",dates)));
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
