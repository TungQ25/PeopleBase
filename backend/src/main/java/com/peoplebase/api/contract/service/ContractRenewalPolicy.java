package com.peoplebase.api.contract.service;

import com.peoplebase.api.contract.dto.ContractPage.Renewal;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.entity.Employee;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
@RequiredArgsConstructor
class ContractRenewalPolicy {
    private final JdbcTemplate sql;
    private final EntityManager em;
    private final ContractHistory history;

    // Caller has already applied H03 visibility to the source and, when editing, the draft.
    Renewal offer(Contract source, Long draftId, LocalDate today) {
        if (source.getStatus() != ContractStatus.ACTIVE && source.getStatus() != ContractStatus.EXPIRED
                && source.getStatus() != ContractStatus.TERMINATED) return null;
        var end = source.getStatus() == ContractStatus.TERMINATED ? source.getTerminationDate() : source.getEndDate();
        if (end == null || !consistent(source.getId(), draftId, today)) return null;
        var next = end.plusDays(1);
        // Even a one-day successor must fit the employee's approved employment window.
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Long.class);
        var employee = query.from(Employee.class);
        query.select(employee.get("id")).where(cb.equal(employee, source.getEmployee()),
                ContractDraftPolicy.eligiblePeriod(cb, query, employee, next, next));
        if (em.createQuery(query).getSingleResultOrNull() == null) return null;
        return new Renewal(source.getContractCode(), end, next, draftId == null ? source.getVersion() : null);
    }

    // V6 pins the employee and predecessor and makes the chain acyclic. UNION also bounds a corrupt legacy cycle.
    // Every ancestor must have exactly its known child. The selected source may only have the draft being edited.
    private boolean consistent(long id, Long draftId, LocalDate today) {
        // A cancelled sibling is history only if every step proves that it never took effect.
        var cancelled = sql.query("""
                with recursive ancestors(id) as (
                    select ?::bigint union
                    select c.previous_contract_id from ancestors a join contracts c on c.id=a.id
                    where c.previous_contract_id is not null
                )
                select c.id,c.start_date,c.end_date from ancestors a
                join contracts c on c.previous_contract_id=a.id where c.status='CANCELLED'
                """, (r,n) -> new Cancelled(r.getLong(1), r.getObject(2, LocalDate.class),
                        r.getObject(3, LocalDate.class)), id);
        for (var child : cancelled) {
            if (history.inspect(child.id()) != ContractHistory.State.CANCELLED
                    || history.payrollUsed(child.id(), child.start(), child.end())) return false;
        }
        return Boolean.TRUE.equals(sql.queryForObject("""
                with recursive chain(id, child_id) as (
                    select ?::bigint, ?::bigint
                    union
                    select c.previous_contract_id, c.id from chain x join contracts c on c.id=x.id
                    where c.previous_contract_id is not null
                )
                select not exists (select 1 from contracts later where later.previous_contract_id=?)
                    and bool_or(c.previous_contract_id is null) and bool_and(
                    c.finalized_at is not null and c.finalized_by_id is not null and c.signed_date is not null
                    and exists (select 1 from audit_logs a where a.entity_type='Contract' and a.entity_id=c.id
                        and a.action='FINALIZE' and a.actor_id=c.finalized_by_id)
                    and case c.status
                        when 'ACTIVE' then c.end_date is not null and ? between c.start_date and c.end_date
                        when 'EXPIRED' then c.end_date is not null and c.end_date < ?
                        when 'TERMINATED' then c.termination_date is not null and c.termination_date <= ?
                            and c.terminated_at is not null and c.terminated_by_id is not null
                            and exists (select 1 from audit_logs a where a.entity_type='Contract' and a.entity_id=c.id
                                and a.action='TERMINATE' and a.actor_id=c.terminated_by_id)
                        else false end
                    and not exists (select 1 from contracts other where other.previous_contract_id=c.id
                        and other.status<>'CANCELLED'
                        and other.id is distinct from x.child_id)
                    and (x.child_id is null or (child.id is not null and child.previous_contract_id=c.id
                        and child.employee_id=c.employee_id
                        and child.start_date > coalesce(c.termination_date,c.end_date)
                        and exists (select 1 from audit_logs a where a.entity_type='Contract' and a.entity_id=child.id
                            and a.action='RENEW' and a.after_data->>'previous_contract_id'=c.id::text)))
                )
                from chain x join contracts c on c.id=x.id left join contracts child on child.id=x.child_id
                """, Boolean.class, id, draftId, draftId, today, today, today));
    }

    private record Cancelled(long id, LocalDate start, LocalDate end) {}
}
