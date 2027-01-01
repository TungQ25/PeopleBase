package com.peoplebase.api.employee.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;

/** Read-only bridge to the existing Employee/LIFE evidence; never applies a plan. */
@Component
@RequiredArgsConstructor
public class ContractEmploymentEvidence {
    private final JdbcTemplate sql;
    private final TemporaryInactiveChecks inactive;
    private final ResignationChecks resignation;

    public boolean proven(long employee, LocalDate start, LocalDate day, Instant observedAt) {
        if (!Boolean.TRUE.equals(sql.queryForObject("""
                select e.actual_join_date<=? and e.onboarding_closed_at is null and e.termination_date is null
                  and e.status in ('ACTIVE','TEMPORARILY_INACTIVE')
                  and exists(select from employee_status_periods s where s.employee_id=e.id
                    and s.status='ACTIVE' and s.source_request_id is null and s.effective_from=e.actual_join_date
                    and s.recorded_at<=?)
                  and (select range_agg(daterange(s.effective_from,s.effective_to,'[)'))
                    from employee_status_periods s where s.employee_id=e.id
                      and s.status in ('ACTIVE','TEMPORARILY_INACTIVE') and s.recorded_at<=?) @> daterange(?,?,'[]')
                  and exists(select from employee_status_periods s where s.employee_id=e.id
                    and daterange(s.effective_from,s.effective_to,'[)') @> ?::date and s.status=e.status)
                  and (select range_agg(a.effective_period) from employee_assignments a
                    where a.employee_id=e.id) @> daterange(?,?,'[]')
                from employees e where e.id=?
                """, Boolean.class, start, java.sql.Timestamp.from(observedAt), java.sql.Timestamp.from(observedAt),
                start, day, day, start, day, employee))) return false;

        if (!temporarySources(employee,start,day,observedAt)) return false;

        var exits = sql.query("""
                select w.id, r.approved_last_working_date, w.effective_date
                from resignation_requests r join workflow_requests w on w.id=r.request_id
                where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                """, (r,n) -> new Exit(r.getLong(1),r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class)),employee);
        if (exits.size()>1) return false;
        for (var exit : exits) {
            if (exit.lwd()==null || !exit.lwd().plusDays(1).equals(exit.effective())
                    || day.isAfter(exit.lwd()) || !resignation.evidence(exit.id())) return false;
        }
        return true;
    }

    /** Proves the completed contractual interval, independently of today's Employee status. */
    public boolean expirationProven(long employee,LocalDate start,LocalDate end,LocalDate businessDate,Instant observedAt) {
        if (!Boolean.TRUE.equals(sql.queryForObject("""
                select e.actual_join_date<=? and e.onboarding_closed_at is null
                  and e.status in ('ACTIVE','TEMPORARILY_INACTIVE','RESIGNED')
                  and exists(select from employee_status_periods s where s.employee_id=e.id and s.status='ACTIVE'
                    and s.source_request_id is null and s.effective_from=e.actual_join_date and s.recorded_at<=?)
                  and (select range_agg(daterange(s.effective_from,s.effective_to,'[)'))
                    from employee_status_periods s where s.employee_id=e.id
                      and s.status in ('ACTIVE','TEMPORARILY_INACTIVE') and s.recorded_at<=?) @> daterange(?,?,'[]')
                  and (select range_agg(a.effective_period) from employee_assignments a
                    where a.employee_id=e.id) @> daterange(?,?,'[]')
                  and exists(select from employee_status_periods s where s.employee_id=e.id
                    and daterange(s.effective_from,s.effective_to,'[)') @> ?::date and s.status=e.status)
                  and (e.termination_date is null and e.status<>'RESIGNED'
                    or e.status='RESIGNED' and e.termination_date>=?)
                from employees e where e.id=?
                """,Boolean.class,start,java.sql.Timestamp.from(observedAt),java.sql.Timestamp.from(observedAt),
                start,end,start,end,businessDate,end,employee))) return false;
        if (!temporarySources(employee,start,end,observedAt)) return false;
        var exits=sql.query("""
                select w.id,r.approved_last_working_date,w.effective_date
                from resignation_requests r join workflow_requests w on w.id=r.request_id
                where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                """,(r,n)->new Exit(r.getLong(1),r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class)),employee);
        if (exits.size()>1) return false;
        for (var exit:exits) {
            if (exit.lwd()==null || end.isAfter(exit.lwd()) || !exit.lwd().plusDays(1).equals(exit.effective())
                    || !resignation.evidence(exit.id())) return false;
        }
        // An applied resignation needs its real receipt/status period/audit, not just a RESIGNED label.
        return Boolean.TRUE.equals(sql.queryForObject("""
                select e.status<>'RESIGNED' or exists(
                    select from resignation_requests r join workflow_requests w on w.id=r.request_id
                    join workflow_applications x on x.request_id=w.id and x.application_key=w.application_key
                    join employee_status_periods s on s.source_request_id=w.id and s.employee_id=e.id
                    where r.target_employee_id=e.id and w.status in ('APPROVED','COMPLETED')
                      and w.effective_date=e.termination_date+1 and r.approved_last_working_date=e.termination_date
                      and w.effective_date<=?
                      and x.request_type='RESIGNATION' and x.target_employee_id=e.id and x.business_date=w.effective_date
                      and x.applied_at<=? and s.status='RESIGNED' and s.effective_from=w.effective_date
                      and exists(select from audit_logs a where a.entity_type='Resignation' and a.entity_id=w.id
                        and a.action='RESIGNATION_EFFECTIVE' and a.actor_id=x.actor_id))
                from employees e where e.id=?
                """,Boolean.class,businessDate,java.sql.Timestamp.from(observedAt),employee));
    }

    private boolean temporarySources(long employee,LocalDate start,LocalDate day,Instant observedAt) {
        var sources = sql.query("""
                select s.source_request_id, s.status,
                  exists(select from workflow_requests w join temporary_inactive_requests t on t.request_id=w.id
                    join workflow_applications x on x.request_id=w.id and x.application_key=w.application_key
                    where w.id=s.source_request_id and x.target_employee_id=s.employee_id
                      and x.request_type='TEMPORARY_INACTIVE' and x.business_date=t.start_date
                      and x.applied_at<=? and (s.status='TEMPORARILY_INACTIVE'
                        or w.status='COMPLETED' and t.actual_end_date+1=s.effective_from)
                      and exists(select from audit_logs a where a.entity_type='TemporaryInactive'
                        and a.entity_id=w.id and a.action='TEMPORARY_INACTIVE_STARTED' and a.actor_id=x.actor_id)
                      and (s.status<>'ACTIVE' or exists(select from audit_logs a
                        where a.entity_type='TemporaryInactive' and a.entity_id=w.id
                          and a.action='TEMPORARY_INACTIVE_RETURNED'))) valid
                from employee_status_periods s where s.employee_id=? and s.source_request_id is not null
                  and daterange(s.effective_from,s.effective_to,'[)') && daterange(?,?,'[]')
                """, (r,n) -> new Source(r.getLong(1),r.getBoolean(3)), java.sql.Timestamp.from(observedAt), employee,start,day);
        for (var source : sources) if (!source.valid() || !inactive.evidence(source.id())) return false;

        return true;
    }

    private record Source(long id, boolean valid) {}
    private record Exit(long id, LocalDate lwd, LocalDate effective) {}
}
