package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.Objects;
import static com.peoplebase.api.contract.service.ContractDraftPolicy.*;
import static com.peoplebase.api.contract.service.ContractFinalizationPolicy.FINALIZE;
import static com.peoplebase.api.contract.service.ContractHistory.*;
import static com.peoplebase.api.contract.service.ContractTerminationPolicy.TERMINATE;

/** Shared authority, session and dependency locks for Contract commands. */
@Component
@RequiredArgsConstructor
class ContractCommandGuard {
    private final AuthorizationService auth;
    private final AccountService accounts;
    private final EmployeeIdentityService calendar;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final Clock clock;

    Access access(String username, String permission) {
        var actor = auth.access(username).withoutSelfGrants();
        auth.requireOrganization(actor, "contract.view");
        auth.requireOrganization(actor, permission);
        if ((CREATE.equals(permission) || RENEW.equals(permission)) && !canCreate(actor)) throw AuthorizationService.denied();
        if (FINALIZE.equals(permission) && !ContractFinalizationPolicy.authorized(actor)) throw AuthorizationService.denied();
        if (TERMINATE.equals(permission) && !ContractTerminationPolicy.authorized(actor)) throw AuthorizationService.denied();
        if (!actor.date().equals(calendar.businessDate(clock.instant()))) throw stale();
        return actor;
    }

    void recheck(String username, Access actor, String permission) {
        var live = access(username, permission);
        if (!live.accountId().equals(actor.accountId()) || !live.date().equals(actor.date())) throw stale();
    }

    void checkSession(Authentication session, Access actor) {
        if (session.getDetails() instanceof TokenIdentity token && actor.accountId().equals(token.accountId())) {
            try {
                var live = accounts.sessionForToken(token);
                if (!live.inactive() && session.getName().equals(live.username())) return;
            } catch (UsernameNotFoundException revoked) {
                // Keep the public error independent of the revocation reason.
            }
        }
        throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
    }

    Access lock(String username, Access initial, long employee, Long contract, String permission) {
        // Match LIFE plan -> IAM policy -> employee/account -> settings -> hierarchy -> contract order.
        sql.queryForList("select pg_advisory_xact_lock(hashtextextended('personnel-change:' || ?::text,0))", employee);
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for share");
        sql.queryForList("""
                select id from employees where id=? or id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("select id from user_accounts where id=? for share", initial.accountId());
        var day = calendar.lockBusinessDate(clock).date();
        sql.queryForList("""
                select id from employee_assignments where employee_id=? or employee_id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("""
                select id from manager_assignments where manager_id=? or manager_id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("""
                select g.id from account_roles g join roles r on r.id=g.role_id
                where g.account_id=? order by g.id for share of g,r
                """, initial.accountId());
        if (ContractActivationPolicy.ACTIVATE.equals(permission) || ContractExpirationPolicy.EXPIRE.equals(permission)) {
            sql.queryForList("select id from employee_status_periods where employee_id=? order by id for share", employee);
        }
        if (contract != null) {
            sql.queryForList("select id from contracts where employee_id=? order by id for update", employee);
            // All source and successor periods, under the same owner lock as the payroll writer.
            if (!permission.equals(ContractDocumentService.DOWNLOAD) && !permission.equals(ContractDocumentService.UPLOAD)) sql.queryForList("""
                    select p.id from payroll_periods p where exists(select from contracts c
                        where c.employee_id=? and p.period_span && daterange(c.start_date,c.end_date,'[]'))
                    order by p.id for share of p
                    """, employee);
        }
        if (TERMINATE.equals(permission)) {
            sql.queryForList("""
                    select id from compensation_assignments where employee_id=? order by id for share
                    """, employee);
        }
        if (RETURN.equals(permission) || CANCEL.equals(permission) || TERMINATE.equals(permission)
                || ContractActivationPolicy.ACTIVATE.equals(permission) || ContractExpirationPolicy.EXPIRE.equals(permission)) {
            // LIFE locks the workflow header before the employee advisory lock. Do not request the
            // header in reverse order. The shared advisory lock serializes LIFE, pin the LWD row too.
            sql.queryForList("""
                    select r.approved_last_working_date from resignation_requests r
                    join workflow_requests w on w.id=r.request_id
                    where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                    order by w.id for share of r
                    """, employee);
        }
        // Discard preflight entities after all dependency locks.
        em.clear();
        var actor = access(username, permission);
        if (!initial.date().equals(actor.date()) || !day.equals(actor.date()) || !initial.accountId().equals(actor.accountId())
                || !Objects.equals(initial.employeeId(), actor.employeeId())) throw stale();
        return actor;
    }

    private static ConflictException stale() {
        return new ConflictException("Hợp đồng hoặc điều kiện thao tác đã thay đổi. Vui lòng tải lại.");
    }
}
