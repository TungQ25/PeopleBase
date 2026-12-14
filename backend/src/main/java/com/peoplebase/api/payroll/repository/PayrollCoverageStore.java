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

    public record Source(long employee, PayrollEmploymentStore.Evidence employment,
                         PayrollParticipationStore.Membership membership, PayrollContractStore.Contract contract,
                         boolean salary, boolean allowancesValid) {}

    // Company-wide diagnostic population. A missing source must not remove an employee from the check.
    public List<Source> sources(long period, Long employee) {
        return jdbc.query("""
                with days as (
                    select p.plan_code,p.policy_id,p.start_date+n d from payroll_periods p
                    cross join lateral generate_series(0,p.end_date-p.start_date) n where p.id=?
                ), exits as (
                    select r.target_employee_id employee_id,min(r.approved_last_working_date) lwd,
                           count(*) <> count(r.approved_last_working_date)
                           or count(distinct r.approved_last_working_date)>1 ambiguous
                    from resignation_requests r join workflow_requests w on w.id=r.request_id
                    where w.status in ('APPROVED','COMPLETED') group by r.target_employee_id
                ), history as (
                    select employee_id,min(effective_from) resigned_from from employee_status_periods
                    where status='RESIGNED' group by employee_id
                )
                select e.id,x.d,e.hire_date,e.actual_join_date,e.termination_date,r.lwd,r.ambiguous,
                       hist.resigned_from,h.id status_id,h.status,h.effective_from,a.id placement_id,a.management_level,
                       x.plan_code,x.policy_id,pa.id assignment_id,pa.source_policy_version,
                       c.id contract_id,c.version,c.contract_type,c.status contract_status,c.start_date,c.end_date,
                       c.termination_date contract_termination,b.salary,b.allowances_valid
                from days x join employees e on coalesce(e.actual_join_date,e.hire_date)<=x.d
                join employee_types t on t.id=e.employee_type_id
                left join exits r on r.employee_id=e.id
                left join history hist on hist.employee_id=e.id
                left join payroll_plan_assignments pa on pa.employee_id=e.id and pa.plan_code=x.plan_code
                    and pa.effective_period @> x.d
                left join employee_assignments a on a.employee_id=e.id and a.effective_period @> x.d
                left join employee_status_periods h on h.employee_id=e.id and h.effective_from<=x.d
                    and (h.effective_to is null or x.d<h.effective_to)
                left join contracts c on c.employee_id=e.id and c.effective_period @> x.d
                    and c.status in ('PENDING_EFFECTIVE','ACTIVE','EXPIRED','TERMINATED')
                -- Keep one row per employee/day even when all four optional allowances are active.
                cross join lateral (
                    select count(*) filter (where code='BASE_SALARY')=1
                               and bool_and(valid) filter (where code='BASE_SALARY') salary,
                           coalesce(bool_and(valid) filter (where code<>'BASE_SALARY'),true) allowances_valid
                    from (
                        select ca.component_code code,
                               c.id is not null and c.status<>'PENDING_EFFECTIVE'
                               and (ca.contract_id is null or ca.contract_id=c.id)
                               and d.classification='PAYROLL_DECISION' and d.byte_size>0
                               and d.uploaded_by_id=ca.decided_by_id and d.uploaded_at<=ca.decided_at
                               and ca.component_code in ('BASE_SALARY','MEAL_ALLOWANCE','TRANSPORT_ALLOWANCE',
                                                         'PHONE_ALLOWANCE','POSITION_ALLOWANCE')
                               and (ca.component_code<>'MEAL_ALLOWANCE' or t.code<>'PART_TIME') valid
                        from compensation_assignments ca join document_assets d on d.id=ca.decision_asset_id
                        where ca.employee_id=e.id and ca.effective_period @> x.d
                    ) active_rates
                ) b
                where (?::bigint is null or e.id=?)
                    and e.onboarding_closed_at is null
                    and (pa.id is not null or not exists (
                        select from payroll_plan_assignments other where other.employee_id=e.id
                        and other.plan_code<>x.plan_code and other.effective_period @> x.d))
                    and a.management_level is distinct from 'CEO'
                order by e.id,x.d
                """, (rs, n) -> {
            var date = rs.getObject("d", LocalDate.class);
            var employment = new PayrollEmploymentStore.Evidence(date, rs.getObject("hire_date", LocalDate.class),
                    rs.getObject("actual_join_date", LocalDate.class), false, rs.getObject("termination_date", LocalDate.class),
                    rs.getObject("lwd", LocalDate.class), rs.getBoolean("ambiguous"),
                    rs.getObject("resigned_from", LocalDate.class), rs.getObject("status_id", Long.class),
                    rs.getString("status"), rs.getObject("effective_from", LocalDate.class),
                    rs.getObject("placement_id", Long.class), rs.getString("management_level"));
            var membership = new PayrollParticipationStore.Membership(date, rs.getString("plan_code"),
                    rs.getLong("policy_id"), rs.getObject("assignment_id", Long.class),
                    rs.getObject("source_policy_version", Integer.class), false);
            Long id = rs.getObject("contract_id", Long.class);
            var contract = id == null ? null : new PayrollContractStore.Contract(id, rs.getLong("version"),
                    rs.getString("contract_type"), rs.getString("contract_status"), rs.getObject("start_date", LocalDate.class),
                    rs.getObject("end_date", LocalDate.class), rs.getObject("contract_termination", LocalDate.class));
            return new Source(rs.getLong("id"), employment, membership, contract,
                    rs.getBoolean("salary"), rs.getBoolean("allowances_valid"));
        }, period, employee, employee);
    }

    public record Issue(Long employee) {}

    public boolean hasBlockingIssue(long period, long employee) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_calculation_blockers where period_id=? and blocking and resolved_at is null
                              and (employee_id is null or employee_id=?))
                """, Boolean.class, period, employee));
    }

    public List<Issue> blockers(long period) {
        return jdbc.query("""
                select distinct employee_id from payroll_calculation_blockers
                where period_id=? and blocking and resolved_at is null
                """, (rs, n) -> new Issue(rs.getObject(1, Long.class)), period);
    }

    public boolean sealed(long period) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from payroll_source_snapshots where period_id=? and sealed)",
                Boolean.class, period));
    }
}
