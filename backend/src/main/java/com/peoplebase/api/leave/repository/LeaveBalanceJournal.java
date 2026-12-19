package com.peoplebase.api.leave.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.entity.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class LeaveBalanceJournal {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Optional<Decision> replay(Command request, Long actor, Long employee, LocalDate start, String operation) {
        return jdbc.query("""
                select d.*, (actor_id=? and employee_id=? and year_start=? and operation=?
                    and request_data=cast(? as jsonb)) as matches
                from leave_balance_decisions d join leave_entitlements e on e.id=d.entitlement_id
                where request_key=?
                """, (rs,n) -> {
            if (!rs.getBoolean("matches")) throw new ConflictException("Mã yêu cầu đã được sử dụng cho lệnh khác.");
            return new Decision(request.requestKey(), rs.getLong("entitlement_id"), rs.getObject("basis_date",LocalDate.class),
                    rs.getString("outcome"),
                    rs.getObject("entry_no", Long.class), rs.getBigDecimal("available"));
        }, actor, employee, start, operation, json.writeValueAsString(request), request.requestKey()).stream().findFirst();
    }

    public void record(Command request, Long actor, String operation, LocalDate basis, Decision result) {
        jdbc.update("""
                insert into leave_balance_decisions(request_key,entitlement_id,actor_id,operation,basis_date,
                    request_data,outcome,entry_no,available) values (?,?,?,?,?,cast(? as jsonb),?,?,?)
                """, request.requestKey(), result.entitlementId(), actor, operation, basis,
                json.writeValueAsString(request), result.outcome(), result.entryNo(), result.available());
    }

    public Map<Long,String> outcomes(Long id) {
        Map<Long,String> result = new HashMap<>();
        jdbc.query("""
                select reserve_no, case when bool_or(kind='REFUND') then 'REFUND' else min(kind) end
                from leave_reservation_settlements where source_id=? group by reserve_no
                """, rs -> { result.put(rs.getLong(1),rs.getString(2)); }, id);
        return result;
    }

    public boolean closed(Long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from leave_year_transfers where source_id=?)", Boolean.class, id));
    }

    public java.math.BigDecimal correctedUsage(long year) {
        return jdbc.queryForObject("""
                select coalesce(sum(case when target_id=? then 0.5 else 0 end
                    -case when source_id=? then 0.5 else 0 end),0) from leave_correction_funding
                """,java.math.BigDecimal.class,year,year);
    }

    public void transfer(Long source, Long target, LeavePolicyAssignment assignment, LeavePolicy policy,
                         BigDecimal available, UUID key) {
        jdbc.update("""
                insert into leave_year_transfers(source_id,target_id,assignment_id,policy_id,source_available,cap,request_key)
                values (?,?,?,?,?,?,?)
                """, source, target, assignment.getId(), policy.getId(), available, policy.getMaxCarryForwardDays(), key);
    }

    public boolean evidence(Long id, Long actor) {
        return id != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from document_assets where id=? and uploaded_by_id=? and byte_size>0)
                """, Boolean.class, id, actor));
    }

    public List<ReviewDecision> reviewHistory(long employee, Long year, String operation, LocalDate month, long actor) {
        return jdbc.query("""
                select d.outcome,e.year_start,d.basis_date,d.recorded_at,d.actor_id,d.request_data->>'reason' as reason,
                    d.entry_no,coalesce(t.available_before,d.available) as before,d.available,
                    case when d.outcome in ('POSTED','BELOW_THRESHOLD')
                         then (d.request_data->>'scheduledDays')::numeric end as scheduled,
                    case when d.outcome in ('POSTED','BELOW_THRESHOLD')
                         then (d.request_data->>'qualifyingDays')::numeric end as qualifying,
                    case when d.actor_id=? and d.outcome in ('POSTED','BELOW_THRESHOLD')
                         then (d.request_data->>'evidenceAssetId')::bigint end as evidence,
                    p.code,p.revision_no
                from leave_balance_decisions d
                join leave_entitlements e on e.id=d.entitlement_id
                left join leave_balance_transactions t on t.entitlement_id=d.entitlement_id and t.entry_no=d.entry_no
                left join leave_policies p on p.id=t.policy_id
                where e.employee_id=? and (cast(? as bigint) is null or e.id=?) and d.operation=?
                and (cast(? as text) is null or d.request_data->>'month'=?)
                order by d.decision_no desc
                """, (rs,n) -> new ReviewDecision(rs.getString("outcome"), rs.getObject("year_start", LocalDate.class),
                rs.getObject("basis_date", LocalDate.class),
                rs.getObject("recorded_at", OffsetDateTime.class).toInstant(), rs.getLong("actor_id"), rs.getString("reason"),
                rs.getObject("entry_no", Long.class), rs.getBigDecimal("before"), rs.getBigDecimal("available"),
                rs.getBigDecimal("scheduled"), rs.getBigDecimal("qualifying"), rs.getObject("evidence", Long.class),
                rs.getString("code"), rs.getObject("revision_no", Integer.class)),
                actor, employee, year, year, operation, Objects.toString(month, null), Objects.toString(month, null));
    }

    public Optional<CarryTerms> frozenCarry(long source, long target) {
        return jdbc.query("""
                select p.code,p.revision_no,t.source_available,t.cap,t.transferred
                from leave_year_transfers t join leave_policies p on p.id=t.policy_id
                where t.source_id=? and t.target_id=?
                """, (rs,n) -> new CarryTerms(rs.getString("code"), rs.getInt("revision_no"),
                rs.getBigDecimal("source_available"), rs.getBigDecimal("cap"), rs.getBigDecimal("transferred")),
                source, target).stream().findFirst();
    }

    public PriorYearReserve reserveReview(long source, Long target) {
        var totals = new HashMap<String,BigDecimal>();
        jdbc.query("""
                select coalesce(o.kind,'PENDING') as kind, sum(-l.days) as days
                from leave_balance_transactions l
                left join lateral (
                    select case when bool_or(s.kind='REFUND') then 'REFUND' else min(s.kind) end as kind
                    from leave_reservation_settlements s where s.source_id=l.entitlement_id and s.reserve_no=l.entry_no
                ) o on true
                where l.entitlement_id=? and l.transaction_kind='RESERVE'
                group by coalesce(o.kind,'PENDING')
                """, rs -> { totals.put(rs.getString("kind"), rs.getBigDecimal("days")); }, source);
        BigDecimal released = totals.getOrDefault("RELEASE", BigDecimal.ZERO).add(totals.getOrDefault("REFUND", BigDecimal.ZERO));
        BigDecimal credited = target == null ? BigDecimal.ZERO : jdbc.queryForObject("""
                select coalesce(sum(credited),0) from leave_reservation_settlements where source_id=? and credit_id=?
                """, BigDecimal.class, source, target);
        BigDecimal corrected = target == null ? BigDecimal.ZERO : jdbc.queryForObject("""
                select coalesce(sum(days),0) from leave_correction_carry_routes where source_id=? and target_id=?
                """, BigDecimal.class, source, target);
        return new PriorYearReserve(totals.getOrDefault("PENDING", BigDecimal.ZERO),
                totals.getOrDefault("CONSUME", BigDecimal.ZERO), released, credited, corrected);
    }

    public List<Issue> unresolved(Long id) {
        return jdbc.query("""
                select operation,basis_date,outcome from (
                    select distinct on (operation,request_data->>'month') operation,basis_date,outcome
                    from leave_balance_decisions where entitlement_id=? and operation in ('ACCRUAL','CARRY')
                    order by operation,request_data->>'month',decision_no desc
                ) latest where outcome like 'ISSUE_%' order by basis_date,operation
                """, (rs,n) -> new Issue(rs.getString(1),rs.getObject(2,LocalDate.class),rs.getString(3)), id);
    }
}
