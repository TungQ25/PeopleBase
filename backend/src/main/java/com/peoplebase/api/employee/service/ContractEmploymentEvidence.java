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

    private record Source(long id, boolean valid) {}
    private record Exit(long id, LocalDate lwd, LocalDate effective) {}
}
