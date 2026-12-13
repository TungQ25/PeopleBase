package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollCoverageStore {
    private final JdbcTemplate jdbc;

    public record Candidate(long employee, LocalDate date, boolean joined, boolean assigned, String status,
                            boolean contract, boolean salary, boolean allowancesValid,
                            boolean deductions, boolean manualPending) {
        public boolean compensationCovered() {
            return joined && assigned && "ACTIVE".equals(status) && contract && salary && allowancesValid;
        }
    }

    // Company-wide diagnostic population. A missing source must not remove an employee from the check.
    public List<Candidate> candidates(long period) {
        return candidates(period, null);
    }

    public List<Candidate> candidates(long period, Long employee) {
        return jdbc.query("""
                with days as (
                    select p.id,p.start_date+n d from payroll_periods p
                    cross join lateral generate_series(0,p.end_date-p.start_date) n where p.id=?
                ), exits as (
                    select r.target_employee_id employee_id,min(r.approved_last_working_date) lwd
                    from resignation_requests r join workflow_requests w on w.id=r.request_id
                    where w.status in ('APPROVED','COMPLETED') group by r.target_employee_id
                ), deductions as (
                    select distinct on (employee_id) employee_id,confirmed from payroll_deduction_inputs
                    where period_id=? order by employee_id,version_no desc
                )
                select e.id,x.d,e.actual_join_date is not null,a.id is not null,h.status,
                       c.id is not null,b.salary,b.allowances_valid,coalesce(i.confirmed,false),
                       exists(select from payroll_manual_inputs m where m.period_id=x.id
                              and m.employee_id=e.id and not m.confirmed)
                from days x join employees e on coalesce(e.actual_join_date,e.hire_date)<=x.d
                join employee_types t on t.id=e.employee_type_id
                left join exits r on r.employee_id=e.id
                left join employee_assignments a on a.employee_id=e.id and a.effective_period @> x.d
                left join employee_status_periods h on h.employee_id=e.id and h.effective_from<=x.d
                    and (h.effective_to is null or x.d<h.effective_to)
                left join contracts c on c.employee_id=e.id and c.effective_period @> x.d
                    and c.status in ('ACTIVE','EXPIRED','TERMINATED')
                -- Keep one row per employee/day even when all four optional allowances are active.
                cross join lateral (
                    select count(*) filter (where code='BASE_SALARY')=1
                               and bool_and(valid) filter (where code='BASE_SALARY') salary,
                           coalesce(bool_and(valid) filter (where code<>'BASE_SALARY'),true) allowances_valid
                    from (
                        select ca.component_code code,
                               c.id is not null and (ca.contract_id is null or ca.contract_id=c.id)
                               and d.classification='PAYROLL_DECISION' and d.byte_size>0
                               and d.uploaded_by_id=ca.decided_by_id and d.uploaded_at<=ca.decided_at
                               and ca.component_code in ('BASE_SALARY','MEAL_ALLOWANCE','TRANSPORT_ALLOWANCE',
                                                         'PHONE_ALLOWANCE','POSITION_ALLOWANCE')
                               and (ca.component_code<>'MEAL_ALLOWANCE' or t.code<>'PART_TIME') valid
                        from compensation_assignments ca join document_assets d on d.id=ca.decision_asset_id
                        where ca.employee_id=e.id and ca.effective_period @> x.d
                    ) active_rates
                ) b
                left join deductions i on i.employee_id=e.id
                where (?::bigint is null or e.id=?)
                    and (e.actual_join_date is not null or e.onboarding_closed_at is null)
                    and (e.termination_date is null or x.d<=e.termination_date)
                    and (r.lwd is null or x.d<=r.lwd)
                    and a.management_level is distinct from 'CEO'
                order by e.id,x.d
                """, (rs, n) -> new Candidate(rs.getLong(1), rs.getObject(2, LocalDate.class),
                rs.getBoolean(3), rs.getBoolean(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7),
                rs.getBoolean(8), rs.getBoolean(9), rs.getBoolean(10)), period, period, employee, employee);
    }

    public record Issue(Long employee) {}

    public List<Issue> blockers(long period) {
        return jdbc.query("""
                select distinct employee_id from payroll_issues
                where period_id=? and blocking and resolved_at is null
                """, (rs, n) -> new Issue(rs.getObject(1, Long.class)), period);
    }

    public boolean sealed(long period) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from payroll_source_snapshots where period_id=? and sealed)",
                Boolean.class, period));
    }
}
