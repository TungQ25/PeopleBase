package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.employee.dto.Resignation.Command;
import com.peoplebase.api.employee.dto.Resignation.Sources;
import com.peoplebase.api.employee.service.ResignationWorkflow.Context;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.service.LeadershipGuard;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.peoplebase.api.employee.service.ResignationWorkflow.stale;

@Component
@RequiredArgsConstructor
class ResignationApplication {
    private final JdbcTemplate sql;
    private final EntityManager em;
    private final AccountService accounts;
    private final RoleAdministrationService roles;
    private final TemporaryInactiveRouting routing;
    private final TemporaryInactiveChecks inactive;
    private final ResignationChecks checks;
    private final LeadershipGuard audit;
    private final ObjectMapper json;

    private boolean foreignIssue(Context c) {
        return checks.exists("""
                select from workflow_issues i where i.request_id=? and i.state='OPEN' and i.blocking
                and not exists(select from audit_logs a where a.entity_type='Resignation'
                  and a.action='RESIGNATION_BLOCKED' and a.entity_id=i.request_id
                  and a.after_data#>>'{values,issue}'=i.id::text)
                """,c.id());
    }

    private Long inactivePeriod(long employee,LocalDate lwd) {
        return sql.query("""
                select t.request_id from temporary_inactive_requests t
                join workflow_requests w on w.id=t.request_id and w.status='APPROVED'
                join workflow_applications x on x.request_id=w.id and x.application_key=w.application_key
                join employee_status_periods s on s.inactive_source_id=w.id
                where t.target_employee_id=? and t.actual_end_date is null and ? between t.start_date and t.end_date
                  and s.effective_to=t.end_date+1
                """,(r,n)->r.getLong(1),employee,lwd).stream().findFirst().orElse(null);
    }

    private boolean hrBinding(long employee,LocalDate day) {
        return checks.exists("""
                select from manager_assignments m join departments d on d.id=m.department_id and d.is_hr_department
                join user_accounts a on a.employee_id=m.manager_id
                join account_roles g on g.hr_appointment_id=m.id and g.account_id=a.id
                join roles r on r.id=g.role_id and r.code='HR_MANAGER'
                join organization_settings z on z.approved_at<=clock_timestamp() and z.effective_from<=m.effective_from
                  and (z.effective_to is null or z.effective_to>m.effective_from)
                where m.manager_id=? and m.effective_period @> ?::date and g.revoked_by_id is null
                  and g.valid_from=(m.effective_from::timestamp at time zone z.business_timezone)
                  and (m.effective_to is null and g.valid_to is null or m.effective_to is not null
                    and exists(select from organization_settings h where h.approved_at<=clock_timestamp()
                      and h.effective_from<=m.effective_to and (h.effective_to is null or h.effective_to>m.effective_to)
                      and g.valid_to=(m.effective_to::timestamp at time zone h.business_timezone)))
                """,employee,day);
    }

    String problem(Context c) {
        LocalDate day=c.day(),lwd=c.entry().approvedLwd();
        long employee=c.target().employee();
        if (lwd==null || !lwd.plusDays(1).equals(c.entry().effectiveDate()) || !checks.evidence(c.id()))
            return "APPROVAL_EVIDENCE";
        if (day.isBefore(c.entry().effectiveDate())) return "UPCOMING";
        if (day.isAfter(c.entry().effectiveDate())) return "OVERDUE";
        if (foreignIssue(c) || checks.exists("""
                select from workflow_applications where request_id=?
                union all select from employee_status_periods where resignation_source_id=?
                union all select from audit_logs where entity_type='Resignation' and entity_id=? and action='RESIGNATION_EFFECTIVE'
                """,c.id(),c.id(),c.id())) return "INVALID_SOURCE";
        String conflict=checks.conflicts(employee,lwd);
        if (conflict!=null) return conflict;
        if (!checks.eligible(employee,lwd) || !checks.eligible(employee,day)) return "NOT_ELIGIBLE";
        if (checks.hrHead(employee,day) && (!c.actor().owner() || !hrBinding(employee,day)
                || !c.actor().hasOrganization("manager_assignment.terminate")
                || !c.actor().hasOrganization("role.assign") || !c.actor().hasOrganization("account.manage_protected")))
            return "HR_BINDING";
        if (checks.exists("select from employee_status_periods where employee_id=? and effective_from>=?",employee,day))
            return "TEMPORAL_CONFLICT";
        var period=inactivePeriod(employee,lwd);
        return switch (c.entry().employee().employeeStatus()) {
            case ACTIVE -> period==null && checks.exists("""
                    select from employee_status_periods where employee_id=? and status='ACTIVE'
                    and effective_from<? and effective_to is null
                    """,employee,day)?null:"INVALID_SOURCE";
            case TEMPORARILY_INACTIVE -> period!=null && inactive.evidence(period)?null:"INACTIVE_CONFLICT";
            default -> "NOT_ELIGIBLE";
        };
    }

    void apply(String username,Context c,Command input,String reason) {
        long employee=c.target().employee(),actor=c.actor().accountId();
        var day=c.day();
        boolean head=checks.hrHead(employee,day);
        if (head && (!c.actor().owner() || !input.confirmHrManagerEnd())) throw AuthorizationService.denied();
        var before=new LinkedHashMap<String,String>();
        before.put("employeeStatus",c.entry().employee().employeeStatus().name());
        before.put("accountStatus",sql.query("select status from user_accounts where employee_id=?",
                (r,n)->r.getString(1),employee).stream().findFirst().orElse("NONE"));
        var after=new LinkedHashMap<String,String>();
        after.put("employeeStatus","RESIGNED");
        after.put("accountStatus",before.get("accountStatus").equals("NONE")?"NONE":"DISABLED");
        after.put("lwd",c.entry().approvedLwd().toString());
        after.put("effectiveDate",day.toString());
        var terms=sql.query("""
                select id from manager_assignments where manager_id=? and effective_period @> ?::date order by id for update
                """,(r,n)->r.getLong(1),employee,day);
        for (Long id:terms) {
            var term=em.find(ManagerAssignment.class,id);
            if (term.getDepartment()!=null && term.getDepartment().isHrDepartment())
                after.put("endedHrGrant",roles.decideHrGrant(username,term,day,input.confirmHrManagerEnd(),reason).toString());
            term.setEffectiveTo(day);
            em.flush();
            audit.audit(c.actor(),"RESIGNATION_TERM_ENDED","ManagerAssignment",id,Map.of(),
                    Map.of("request",Long.toString(c.id()),"effectiveTo",day.toString()),reason);
        }
        after.put("terms",terms.toString());
        if (head && !after.containsKey("endedHrGrant")) throw stale();
        Long assignment=sql.queryForObject("""
                update employee_assignments set effective_to=?,updated_at=clock_timestamp(),updated_by=?,version=version+1
                where employee_id=? and effective_from<? and effective_period @> ?::date returning id
                """,Long.class,day,Long.toString(actor),employee,day,day);
        after.put("assignment",assignment.toString());
        Long period=inactivePeriod(employee,c.entry().approvedLwd());
        if (period!=null) {
            closeInactive(c,period,reason);
            after.put("inactiveRequest",period.toString());
        }
        if (sql.update("""
                update employee_status_periods set effective_to=? where employee_id=? and status=?
                 and effective_from<? and (effective_to is null or effective_to>=?)
                """,day,employee,before.get("employeeStatus"),day,day)!=1) throw stale();
        Long status=sql.queryForObject("""
                insert into employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username)
                values(?,'RESIGNED',?,?,?) returning id
                """,Long.class,employee,day,c.id(),username);
        after.put("period",status.toString());
        if (sql.update("""
                update employees set status='RESIGNED',termination_date=?,version=version+1,updated_at=clock_timestamp(),updated_by=?
                where id=? and status=? and actual_join_date<=? and termination_date is null
                """,c.entry().approvedLwd(),Long.toString(actor),employee,before.get("employeeStatus"),c.entry().approvedLwd())!=1)
            throw stale();
        accounts.disableForEmployee(employee,actor,reason);
        em.flush();
        // AccountService changes the token version on a status transition. A prior disable has no transition.
        if ("DISABLED".equals(before.get("accountStatus")) && sql.update("""
                update user_accounts set token_version=token_version+1,version=version+1
                where employee_id=? and status='DISABLED'
                """,employee)!=1) throw stale();
        String key="RESIGNATION:"+c.id()+":"+day;
        sql.update("""
                insert into workflow_applications(request_id,request_type,target_employee_id,business_date,
                    application_key,applied_at,actor_id,before_data,after_data)
                values(?,'RESIGNATION',?,?,?,clock_timestamp(),?,?::jsonb,?::jsonb)
                """,c.id(),employee,day,key,actor,json.writeValueAsString(before),json.writeValueAsString(after));
        if (sql.update("""
                update workflow_requests set application_key=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status='APPROVED' and effective_date=? and application_key is null
                """,key,actor,c.id(),c.version(),day)!=1) throw stale();
        audit.audit(c.actor(),"RESIGNATION_LIFECYCLE_UPDATED","Resignation",c.id(),before,after,reason);
    }

    private void closeInactive(Context c,long id,String reason) {
        if (sql.update("""
                update temporary_inactive_requests set actual_end_date=?,ended_by_id=?,ended_at=clock_timestamp(),
                end_reason=? where request_id=? and actual_end_date is null
                """,c.entry().approvedLwd(),c.actor().accountId(),reason,id)!=1) throw stale();
        if (sql.update("""
                update workflow_requests set status='COMPLETED',updated_by_id=?,updated_at=clock_timestamp()
                where id=? and status='APPROVED' and application_key is not null
                """,c.actor().accountId(),id)!=1) throw stale();
        audit.audit(c.actor(),"TEMPORARY_INACTIVE_ENDED_BY_RESIGNATION","TemporaryInactive",id,Map.of(),
                Map.of("resignation",Long.toString(c.id()),"lastDay",c.entry().approvedLwd().toString()),reason);
    }

    boolean canReconcile(Context c) {
        var a=c.actor();
        if (!routing.operate(a,c.target(),"resignation.reconcile")
                || !a.hasOrganization("contract.view") || !a.hasOrganization("leave.view")
                || !a.hasOrganization("overtime.view")) return false;
        // A former HR head no longer has a live assignment. Do not lose the protected-target check.
        return c.entry().approvedLwd()!=null && (!checks.hrHead(c.target().employee(),c.entry().approvedLwd())
                || a.owner() && a.hasOrganization("employee.view_protected") && a.hasOrganization("employee.update_protected")
                && a.hasOrganization("leave.view_protected") && a.hasOrganization("overtime.view_protected"));
    }

    Sources sources(Context c) {
        if (!canReconcile(c)) throw AuthorizationService.denied();
        return sql.queryForObject("""
                select exists(select from contracts where employee_id=? and finalized_at is not null and
                        (status='EXPIRED' and end_date=? or status='TERMINATED' and termination_date=?
                         and termination_reason is not null and terminated_by_id is not null and terminated_at is not null))
                    and not exists(select from contracts where employee_id=? and status in ('ACTIVE','PENDING_EFFECTIVE')),
                    (select count(distinct request_id) from leave_resignation_exceptions where resignation_id=?),
                    (select count(distinct request_id) from overtime_resignation_exceptions where resignation_id=?)
                """,(r,n)->new Sources(r.getBoolean(1),r.getLong(2),r.getLong(3)),
                c.target().employee(),c.entry().approvedLwd(),c.entry().approvedLwd(),c.target().employee(),c.id(),c.id());
    }

    boolean ready(Context c) {
        return "RECONCILING".equals(c.entry().phase()) && !foreignIssue(c) && sources(c).clear()
                && checks.exists("""
                select from workflow_applications x join audit_logs a on a.entity_id=x.request_id
                  and a.entity_type='Resignation' and a.action='RESIGNATION_EFFECTIVE' and a.actor_id=x.actor_id
                join employees e on e.id=x.target_employee_id
                where x.request_id=? and e.termination_date=? and x.business_date=?
                and not exists(select from user_accounts u where u.employee_id=e.id and u.status<>'DISABLED')
                """,c.id(),c.entry().approvedLwd(),c.entry().effectiveDate());
    }

    void reconcile(Context c) {
        if (!canReconcile(c)) throw AuthorizationService.denied();
        sql.queryForList("select id from contracts where employee_id=? order by id for update",c.target().employee());
        sql.queryForList("""
                select id from workflow_requests where target_employee_id=? and request_type in ('LEAVE','OVERTIME')
                order by id for update
                """,c.target().employee());
        if (!checks.evidence(c.id()) || !ready(c)) throw stale();
        if (sql.update("""
                update resignation_requests set reconciliation_completed_at=clock_timestamp(),contract_basis_confirmed_by_id=?
                where request_id=? and reconciliation_completed_at is null and contract_basis_confirmed_by_id is null
                """,c.actor().accountId(),c.id())!=1) throw stale();
        if (sql.update("""
                update workflow_requests set status='COMPLETED',updated_by_id=?,updated_at=clock_timestamp()
                where id=? and status='APPROVED' and version=? and application_key is not null
                """,c.actor().accountId(),c.id(),c.version()+1)!=1) throw stale();
    }
}
