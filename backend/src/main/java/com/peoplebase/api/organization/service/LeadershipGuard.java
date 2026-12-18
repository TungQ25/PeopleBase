package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.dto.LeadershipCommands.Revision;
import com.peoplebase.api.organization.dto.OrganizationCommands;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LeadershipGuard {
    private final EntityManager em;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final OrganizationMutationSupport mutations;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Revision revision(String username, Long department, Long employee) {
        var actor = owner(username, "organization.view");
        if (employee != null && (!actor.hasOrganization("employee.view")
                || !actor.hasOrganization("employee.view_protected"))) throw AuthorizationService.denied();
        return new Revision(actor.date(), token(actor, department, employee));
    }

    private Access owner(String username, String permission) {
        Access actor = authorization.access(username);
        if (!actor.owner() || !actor.hasOrganization(permission)) throw AuthorizationService.denied();
        return actor;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Access lock(String username, String permission, Long department, Long employee, String revision) {
        owner(username, permission);
        String quoted = OrganizationCommands.requireRevision(revision);
        var account = accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        if (employee != null) {
            if (em.find(Employee.class, employee, LockModeType.PESSIMISTIC_WRITE) == null)
                throw new ConflictException("Không tìm thấy nhân viên được chọn.");
            accounts.findByEmployeeIdForUpdate(employee);
        }
        var context = calendar.lockBusinessDate(clock);
        if (department != null) mutations.lockHierarchy();
        em.refresh(account);
        var actor = owner(username, permission);
        if (!actor.accountId().equals(account.getId())) throw AuthorizationService.denied();
        if (!context.date().equals(actor.date()) || !quoted.equals("\"" + token(actor, department, employee) + "\""))
            throw new ConflictException("Dữ liệu quyết định đã thay đổi. Vui lòng tải lại.");
        return actor;
    }

    // Bind the token to the business day, source, target and scheduled decisions. No personal fields.
    private String token(Access actor, Long department, Long employee) {
        return (String) em.createNativeQuery("""
                with target as (select cast(:department as bigint) d, cast(:employee as bigint) e)
                select encode(sha256(convert_to(cast(jsonb_build_array(
                    cast(:day as date), d, e,
                    (select jsonb_agg(row(id,updated_at,active,is_hr_department) order by id)
                        from departments where id=d or is_hr_department),
                    (select jsonb_agg(row(id,version,active) order by id) from teams where department_id=d),
                    (select row(version,status,actual_join_date,termination_date) from employees where id=e),
                    (select jsonb_agg(row(id,version,effective_from,effective_to,management_level,department_id,
                            team_id,position_id,reporting_profile) order by id) from employee_assignments
                        where employee_id=e or management_level='CEO'),
                    (select jsonb_agg(row(id,version,effective_from,effective_to,manager_id,department_id,team_id) order by id)
                        from manager_assignments where manager_id=e or department_id=d
                            or team_id in (select id from teams where department_id=d)),
                    (select row(id,status,version) from user_accounts where employee_id=e),
                    (select row(id,version,active) from roles where code='HR_MANAGER' and e is not null),
                    (select jsonb_agg(row(id,status,effective_from,effective_to) order by id)
                        from employee_status_periods where employee_id=e),
                    (select jsonb_agg(row(g.id,g.version,g.valid_from,g.valid_to) order by g.id)
                        from account_roles g join user_accounts a on a.id=g.account_id
                        where a.employee_id=e and g.hr_appointment_id is not null),
                    (select jsonb_agg(row(id,revision,approved_at,effective_from,effective_to) order by id)
                        from organization_settings where approved_at is not null)
                ) as text), 'UTF8')), 'hex') from target
                """).setParameter("day", actor.date()).setParameter("department", department)
                .setParameter("employee", employee).getSingleResult();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockPersonnelHierarchy() {
        mutations.lockHierarchy();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void audit(Access actor, String action, String type, Long id, Map<String, String> before,
                      Map<String, String> after, String reason) {
        mutations.auditDecision(actor, action, type, id, before, after, reason.strip());
    }
}
