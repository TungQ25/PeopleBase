package com.peoplebase.api.employee.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
@RequiredArgsConstructor
class TemporaryInactiveChecks {
    private final JdbcTemplate sql;

    boolean exists(String predicate,Object...args) {
        return Boolean.TRUE.equals(sql.queryForObject("select exists("+predicate+")",Boolean.class,args));
    }

    static boolean reserved(JdbcTemplate sql,long employee,LocalDate day) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from temporary_inactive_requests p join workflow_requests w on w.id=p.request_id
                where p.target_employee_id=? and w.status='APPROVED' and ? between p.start_date and p.end_date)
                """,Boolean.class,employee,day));
    }

    String plan(long employee,long request,LocalDate start,LocalDate end,LocalDate today) {
        if (start.isBefore(today)) return "DATE_PASSED";
        if (!exists("""
                select from employees e join employee_assignments a on a.employee_id=e.id
                where e.id=? and e.status='ACTIVE' and e.actual_join_date<=? and a.effective_period @> ?::date
                and a.management_level<>'CEO'
                """,employee,today,today)) return "NOT_ELIGIBLE";
        if (!exists("""
                select from employee_status_periods where employee_id=? and status='ACTIVE'
                  and effective_from<? and effective_period @> ?::date and effective_to is null
                """,employee,start,today)) return "STATUS_CONFLICT";
        if (exists("""
                select from temporary_inactive_requests p join workflow_requests w on w.id=p.request_id
                where p.target_employee_id=? and w.id<>? and w.status in ('APPROVED','COMPLETED')
                and p.start_date<=? and coalesce(p.actual_end_date,p.end_date)+1>=?
                """,employee,request,end.plusDays(1),start)) return "OVERLAP";
        if (exists("""
                select from workflow_requests where target_employee_id=? and status='APPROVED'
                 and request_type='PERSONNEL_CHANGE' and effective_date between ? and ?
                """,employee,start,end)) return "PERSONNEL_CONFLICT";
        if (exists("""
                select from employee_assignments where employee_id=? and management_level='CEO'
                 and effective_period && daterange(?,?,'[]')
                """,employee,start,end)) return "NOT_ELIGIBLE";
        if (exists("""
                select from resignation_requests r join workflow_requests w on w.id=r.request_id
                where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED') and r.approved_last_working_date<?
                """,employee,end.plusDays(1))) return "LWD_CONFLICT";
        return null;
    }

    // Hold existing source relations stable until the status periods and receipt have committed.
    void lockSources() {
        sql.execute("""
                lock table leave_workflow_slots,overtime_request_details,attendance_periods,attendance_results,
                  payroll_periods,payroll_items,payroll_work_credit_results,payroll_run_work_credits in share mode
                """);
    }

    String external(long employee,LocalDate start,LocalDate end,boolean returning) {
        if (!returning && exists("""
                select from leave_workflow_slots where employee_id=? and status='APPROVED' and work_date between ? and ?
                """,employee,start,end)) return "LEAVE_CONFLICT";
        if (!returning && exists("""
                select from overtime_request_details d join workflow_requests w on w.id=d.request_id
                where d.employee_id=? and w.status in ('APPROVED','COMPLETED') and d.blocks_overlap
                  and d.work_date between ? and ?
                """,employee,start,end)) return "OVERTIME_CONFLICT";
        if (exists("""
                select from attendance_periods p where p.state='FINALIZED' and p.period_span && daterange(?,?,'[]')
                and exists(select from attendance_results a where a.employee_id=? and p.period_span @> a.work_date
                    and a.work_date between ? and ?)
                """,start,end,employee,start,end)) return "ATTENDANCE_FINAL";
        if (exists("""
                select from payroll_periods p join payroll_items i on i.period_id=p.id
                where i.employee_id=? and p.status in ('APPROVED','CLOSED') and p.period_span && daterange(?,?,'[]')
                """,employee,start,end)) return "PAYROLL_FINAL";
        // Even a draft work credit can pin the old ACTIVE row by a PERIOD foreign key.
        if (!returning && exists("""
                select from payroll_work_credit_results where employee_id=? and work_date>=? and active_status_period_id is not null
                union all select from payroll_run_work_credits where employee_id=? and work_date>=? and active_status_period_id is not null
                """,employee,start,employee,start)) return "PAYROLL_SOURCE";
        if (returning && exists("""
                select from attendance_results where employee_id=? and work_date between ? and ? and inactive_status_period_id is not null
                """,employee,start,end)) return "ATTENDANCE_SOURCE";
        return null;
    }

    boolean evidence(long id) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select coalesce((select count(*)=case when w.routing_snapshot->>'first'='TI_MANAGER' then 2 else 1 end
                  and count(distinct d.actor_id)=count(*) and max(d.decided_at)=w.decided_at
                  and bool_and((
                   d.decision='APPROVE' and t.status='APPROVED' and d.actor_id=t.assigned_to_id
                   and t.step_code=case when t.step_no=1 then w.routing_snapshot->>'first' else 'TI_HR' end
                   and t.step_no between 1 and 2 and d.authorization_snapshot->'route'=w.routing_snapshot
                   and d.authorization_snapshot->>'step'=t.step_code
                   and d.authorization_snapshot->'actor'=to_jsonb(d.actor_id)
                   and d.authorization_snapshot->'day'=to_jsonb(d.business_date)
                   and d.authorization_snapshot->>'permission'=v.code
                   and d.authorization_snapshot->'proof'=jsonb_build_object('source',d.authority_source,
                     'scope',d.authority_scope,'grantId',d.role_grant_id,'roleId',d.role_id,
                     'assignmentId',d.level_assignment_id,'level',d.management_level)
                   and v.code=case t.step_code when 'TI_MANAGER' then 'temporary_inactive.decide_manager'
                        when 'TI_HR' then 'temporary_inactive.decide_hr' end
                   and exists(select from approval_routing_events r where r.task_id=t.id and r.request_id=w.id
                     and r.id=(select max(latest.id) from approval_routing_events latest where latest.task_id=t.id)
                     and r.authorization_snapshot=d.authorization_snapshot->'selection'
                     and r.authorization_snapshot->'candidates' @> jsonb_build_array(d.actor_id))
                   and exists(select from audit_logs l where l.entity_type='TemporaryInactive' and l.entity_id=w.id
                     and l.action='TEMPORARY_INACTIVE_APPROVED' and l.actor_id=d.actor_id
                     and l.after_data#>>'{values,task}'=t.id::text)
                  ) is true)
                from workflow_requests w join temporary_inactive_requests p on p.request_id=w.id
                join approval_tasks t on t.request_id=w.id left join approval_decisions d on d.task_id=t.id
                left join permissions v on v.id=t.required_permission_id
                where w.id=? and w.request_type='TEMPORARY_INACTIVE' and w.status in ('APPROVED','COMPLETED')
                  and w.routing_snapshot->'author'=to_jsonb(w.requester_id) and w.effective_date=p.start_date
                  and w.routing_snapshot->'start'=to_jsonb(p.start_date) and w.routing_snapshot->'end'=to_jsonb(p.end_date)
                  and w.routing_snapshot->'employee'=to_jsonb(p.target_employee_id)
                group by w.id),false)
                """,Boolean.class,id));
    }

    boolean hasEffect(long id) {
        return exists("""
                select from employee_status_periods where source_request_id=?
                union all select from workflow_applications where request_id=?
                union all select from audit_logs where entity_type='TemporaryInactive' and entity_id=?
                  and action='TEMPORARY_INACTIVE_STARTED'
                """,id,id,id);
    }
}
