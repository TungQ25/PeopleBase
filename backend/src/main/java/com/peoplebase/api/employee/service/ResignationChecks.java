package com.peoplebase.api.employee.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.ResignationWorkflow.Context;

@Component
@RequiredArgsConstructor
class ResignationChecks {
    private final JdbcTemplate sql;

    boolean exists(String predicate,Object...args) {
        return Boolean.TRUE.equals(sql.queryForObject("select exists("+predicate+")",Boolean.class,args));
    }

    static boolean conflict(JdbcTemplate sql,long employee,LocalDate day) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from resignation_requests p join workflow_requests w on w.id=p.request_id
                  where p.target_employee_id=? and w.status in ('APPROVED','COMPLETED') and p.effective_date<=?)
                """,Boolean.class,employee,day));
    }

    EmployeeStatus status(long employee) {
        return sql.query("select status from employees where id=?",(r,n)->EmployeeStatus.valueOf(r.getString(1)),
                employee).stream().findFirst().orElse(null);
    }

    boolean eligible(long employee,LocalDate day) {
        return exists("""
                select from employees e join employee_assignments a on a.employee_id=e.id
                where e.id=? and e.actual_join_date<=? and e.status in ('ACTIVE','TEMPORARILY_INACTIVE')
                  and a.effective_period @> ?::date and a.management_level<>'CEO'
                """,employee,day,day);
    }

    String plan(long employee,long id,LocalDate lwd,LocalDate today) {
        if (lwd==null || lwd.isBefore(today) || lwd.getYear()>9999 || lwd.equals(LocalDate.of(9999,12,31)))
            return "DATE_PASSED";
        if (!eligible(employee,today)) return "NOT_ELIGIBLE";
        if (exists("""
                select from workflow_requests where request_type='RESIGNATION' and target_employee_id=?
                and id<>? and status in ('PENDING','APPROVED')
                """,employee,id)) return "OVERLAP";
        return null;
    }

    String conflicts(long employee,LocalDate lwd) {
        LocalDate day=lwd.plusDays(1);
        if (exists("""
                select from workflow_requests where request_type='PERSONNEL_CHANGE' and target_employee_id=?
                  and status='APPROVED' and effective_date>=?
                union all select from employee_assignments where employee_id=? and effective_from>=?
                union all select from manager_assignments where manager_id=? and effective_from>=?
                """,employee,day,employee,day,employee,day)) return "PERSONNEL_CONFLICT";
        if (exists("""
                select from temporary_inactive_requests t join workflow_requests w on w.id=t.request_id
                where t.target_employee_id=? and w.status='APPROVED' and t.end_date>=?
                  and not exists(select from workflow_applications x where x.request_id=w.id)
                """,employee,lwd)) return "INACTIVE_CONFLICT";
        // These PERIOD foreign keys pin a specific status row. A payroll or attendance
        // period alone is not proof of a conflict and must not postpone resignation.
        if (exists("""
                select from payroll_work_credit_results where employee_id=? and work_date>=?
                  and active_status_period_id is not null
                union all select from payroll_run_work_credits where employee_id=? and work_date>=?
                  and active_status_period_id is not null
                union all select from attendance_results where employee_id=? and work_date>=?
                  and inactive_status_period_id is not null
                union all select from kpi_assignment_revisions k where k.employee_id=? and k.employee_assignment_id is not null
                    and k.effective_day && daterange(?,null,'[)')
                """,employee,day,employee,day,employee,day,employee,day)) return "TEMPORAL_CONFLICT";
        return null;
    }

    boolean hrHead(long employee,LocalDate day) {
        return exists("""
                select from manager_assignments m join departments d on d.id=m.department_id
                where m.manager_id=? and d.is_hr_department and m.effective_period @> ?::date
                """,employee,day);
    }

    boolean pendingEvidence(Context c) {
        return exists("""
                select from workflow_requests w join resignation_requests r on r.request_id=w.id
                where w.id=? and w.routing_snapshot->'author'=to_jsonb(w.requester_id)
                and w.routing_snapshot->'employee'=to_jsonb(w.target_employee_id)
                and w.routing_snapshot->'lwd'=to_jsonb(r.proposed_last_working_date)
                and ((w.routing_snapshot->>'first'='RES_HR' and w.current_step_no=1
                     and w.routing_snapshot#>>'{initial,m1}' is null and w.routing_snapshot#>>'{initial,m2}' is null)
                  or (w.routing_snapshot->>'first'='RES_MANAGER' and w.current_step_no=2
                     and exists(select from approval_tasks t join approval_decisions d on d.task_id=t.id
                          where t.request_id=w.id and t.step_no=1 and t.step_code='RES_MANAGER'
                           and t.status='APPROVED' and d.decision='APPROVE' and d.actor_id<>?)))
                """,c.id(),c.actor().accountId());
    }

    boolean evidence(long id) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select coalesce((select count(*)=case when w.routing_snapshot->>'first'='RES_MANAGER' then 2 else 1 end
                  and w.routing_snapshot->>'first' in ('RES_MANAGER','RES_HR')
                  and count(distinct d.actor_id)=count(*) and max(d.decided_at)=w.decided_at
                  and bool_and((
                   d.decision='APPROVE' and t.status='APPROVED' and d.actor_id=t.assigned_to_id
                   and d.actor_id<>w.requester_id and not exists(select from user_accounts u where u.id=d.actor_id and u.employee_id=w.target_employee_id)
                   and d.authority_source in ('ROLE','MANAGEMENT_LEVEL')
                   and (t.step_code<>'RES_HR' or d.authority_scope='ORGANIZATION')
                   and t.step_code=case when t.step_no=1 then w.routing_snapshot->>'first' else 'RES_HR' end
                   and t.step_no between 1 and 2 and d.authorization_snapshot->'route'=w.routing_snapshot
                   and d.authorization_snapshot->>'step'=t.step_code
                   and d.authorization_snapshot->'actor'=to_jsonb(d.actor_id)
                   and d.authorization_snapshot->'day'=to_jsonb(d.business_date)
                   and d.authorization_snapshot->>'permission'=v.code
                   and d.authorization_snapshot->'proof'=jsonb_build_object('source',d.authority_source,
                     'scope',d.authority_scope,'grantId',d.role_grant_id,'roleId',d.role_id,
                     'assignmentId',d.level_assignment_id,'level',d.management_level)
                   and v.code=case t.step_code when 'RES_MANAGER' then 'resignation.decide_manager'
                        when 'RES_HR' then 'resignation.decide_hr' end
                   and exists(select from approval_routing_events r where r.task_id=t.id and r.request_id=w.id
                     and r.id=(select max(latest.id) from approval_routing_events latest where latest.task_id=t.id)
                     and r.authorization_snapshot=d.authorization_snapshot->'selection'
                     and r.authorization_snapshot->'candidates' @> jsonb_build_array(d.actor_id))
                   and exists(select from audit_logs l where l.entity_type='Resignation' and l.entity_id=w.id
                     and l.action='RESIGNATION_APPROVED' and l.actor_id=d.actor_id
                     and l.after_data#>>'{values,task}'=t.id::text)
                  ) is true)
                from workflow_requests w join resignation_requests p on p.request_id=w.id
                join approval_tasks t on t.request_id=w.id left join approval_decisions d on d.task_id=t.id
                left join permissions v on v.id=t.required_permission_id
                where w.id=? and w.request_type='RESIGNATION' and w.status in ('APPROVED','COMPLETED')
                  and w.routing_snapshot->'author'=to_jsonb(w.requester_id) and w.effective_date=p.effective_date
                  and w.routing_snapshot->'lwd'=to_jsonb(p.proposed_last_working_date) and p.approved_last_working_date=p.proposed_last_working_date
                  and w.routing_snapshot->'employee'=to_jsonb(p.target_employee_id)
                group by w.id),false)
                """,Boolean.class,id));
    }

}
