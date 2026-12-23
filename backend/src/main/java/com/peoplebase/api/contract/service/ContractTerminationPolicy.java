package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.dto.ContractPage.Termination;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
class ContractTerminationPolicy {
    static final String TERMINATE = "contract.terminate";
    private final ContractHistory history;
    private final ContractRenewalPolicy renewals;
    private final JdbcTemplate sql;
    private final Clock clock;

    static boolean authorized(Access actor) {
        return ContractFinalizationPolicy.headOrOwner(actor) && actor.hasOrganization("contract.view")
                && actor.hasOrganization(TERMINATE);
    }

    // Only called after the H03 target checks. The only permitted last day is the business date.
    Termination offer(Contract row, Access actor) {
        var day = actor.date();
        var employee = row.getEmployee();
        var start = row.getStartDate();
        var end = row.getEndDate();
        if (!authorized(actor) || row.getStatus() != ContractStatus.ACTIVE || start.isAfter(day)
                || end != null && day.isAfter(end) || row.getSignedDate() == null || row.getSignedDate().isAfter(day)
                || row.getFinalizedAt() == null || row.getFinalizedAt().isAfter(clock.instant())
                || employee.getActualJoinDate() == null || employee.getActualJoinDate().isAfter(start)
                || !history.active(row.getId())) return null;

        var exits = sql.query("""
                select r.approved_last_working_date, w.effective_date
                from resignation_requests r join workflow_requests w on w.id=r.request_id
                where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                """, (r,n) -> day.equals(r.getObject(1, LocalDate.class))
                        && day.plusDays(1).equals(r.getObject(2, LocalDate.class)), employee.getId());
        if (exits.size() > 1 || exits.contains(false)) return null;
        // An applied departure is never a license to backdate the contract.
        if (employee.getTerminationDate() != null && !day.equals(employee.getTerminationDate())
                || employee.getStatus() == EmployeeStatus.RESIGNED
                && (exits.isEmpty() || !day.equals(employee.getTerminationDate()))) return null;

        var children = sql.query("""
                select id,start_date,end_date from contracts
                where previous_contract_id=? and status<>'CANCELLED' order by id
                """, (r,n) -> new Successor(r.getLong(1),r.getObject(2, LocalDate.class),
                        r.getObject(3, LocalDate.class)), row.getId());
        if (children.size() > 1) return null;
        Successor next = children.isEmpty() ? null : children.getFirst();
        if (!renewals.consistent(row.getId(), next == null ? null : next.id(), day)) return null;
        long gap = 0;
        if (next != null) {
            var state = history.inspect(next.id());
            if (!exits.isEmpty() || !next.start().isAfter(day)
                    || !(ContractHistory.draft(state) || state == ContractHistory.State.PENDING)
                    || history.payrollUsed(next.id(), next.start(), next.end())) return null;
            gap = ChronoUnit.DAYS.between(day, next.start()) - 1;
        }
        if (payrollConflict(row, day)) return null;
        return new Termination(row.getVersion(), day, !exits.isEmpty(), gap);
    }

    private record Successor(long id, LocalDate start, LocalDate end) {}

    private boolean payrollConflict(Contract row, LocalDate day) {
        // Coverage changes only after the inclusive last day. Even on retained days both payroll
        // projections read version, status and termination_date. Frozen inputs cannot be reinterpreted.
        return !Boolean.TRUE.equals(sql.queryForObject("""
                select c.effective_period=daterange(c.start_date,c.end_date,'[]')
                  and c.effective_period @> ?::date
                  and not exists(select from compensation_assignments a
                      where a.employee_id=c.employee_id and (a.contract_id=c.id or a.contract_id is null)
                        and a.effective_period && (c.effective_period - daterange(c.start_date,?,'[]')))
                  and not exists(select from payroll_source_references where contract_id=c.id)
                  and not exists(select from payroll_periods p where p.period_span && c.effective_period
                      and (p.status<>'OPEN' or p.first_input_locked_at is not null or p.input_lock_history_unknown
                        or exists(select from payroll_source_snapshots s where s.period_id=p.id)
                        or exists(select from payroll_runs r where r.period_id=p.id)
                        or exists(select from payroll_correction_openings o where o.period_id=p.id)))
                from contracts c where c.id=?
                """, Boolean.class, day, day, row.getId()));
    }
}
