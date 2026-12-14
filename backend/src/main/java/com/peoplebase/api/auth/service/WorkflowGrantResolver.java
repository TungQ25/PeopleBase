package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.service.AuthorizationService.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WorkflowGrantResolver {
    private final JdbcTemplate jdbc;

    public record Proof(String source, String scope, Long grantId, Long roleId, Long assignmentId, String level) {}

    // Pin one live grant covering every affected date, never a permission from one grant and scope from another.
    public Proof proof(Access actor, String code, List<EmployeeAccess> checks) {
        if (checks.isEmpty()) throw AuthorizationService.denied();
        return resolve(actor, code, checks, false);
    }

    public Proof organizationRole(Access actor, String code) {
        return resolve(actor, code, List.of(), true);
    }

    public Proof scopedRole(Access actor, String code, List<EmployeeAccess> checks) {
        if (checks.isEmpty()) throw AuthorizationService.denied();
        return resolve(actor, code, checks, true);
    }

    private Proof resolve(Access actor, String code, List<EmployeeAccess> checks, boolean roleOnly) {
        for (var g : actor.grants()) {
            if (!code.equals(g.permission())) continue;
            if (checks.isEmpty() && g.scope() != com.peoplebase.api.auth.enums.DataScopeType.ORGANIZATION) continue;
            var one = new Access(actor.accountId(),actor.employeeId(),actor.owner(),actor.date(),actor.level(),
                    actor.teamId(),actor.departmentId(),actor.teamDepartmentId(),actor.roles(),List.of(g));
            if (!checks.stream().allMatch(c -> one.covers(code,c.employeeId(),c.location()))) continue;
            String scope = g.scope().name();
            if (actor.owner()) return new Proof("SYSTEM_OWNER",scope,null,null,null,null);
            if (!roleOnly && actor.level()!=null && actor.level().name().equals(g.source())) {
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
