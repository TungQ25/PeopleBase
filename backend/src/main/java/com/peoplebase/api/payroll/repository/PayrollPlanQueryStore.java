package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.PayrollPlanDtos.Assignment;
import com.peoplebase.api.payroll.dto.PayrollPlanDtos.Event;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollPlanQueryStore {
    private final JdbcTemplate jdbc;

    public List<Assignment> find(long employee, Long id, String code, LocalDate on) {
        return jdbc.query("""
                select a.id,a.employee_id,a.plan_code,p.id,a.source_policy_version,
                       a.effective_from,a.effective_to,a.created_by_id,a.created_at
                from payroll_plan_assignments a join payroll_policies p
                  on p.plan_code=a.plan_code and p.version_no=a.source_policy_version
                where a.employee_id=? and (?::bigint is null or a.id=?)
                  and (?::text is null or a.plan_code=?)
                  and (?::date is null or a.effective_period @> ?::date)
                order by a.effective_from desc,a.plan_code,a.id desc
                """, (rs, n) -> new Assignment(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getInt(5), rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class),
                rs.getLong(8), rs.getTimestamp(9).toInstant()), employee, id, id, code, code, on, on);
    }

    public List<Event> events(Assignment row) {
        return jdbc.query("""
                select action,actor_id,occurred_at,reason,
                       nullif(after_data->'values'->>'effectiveTo','OPEN')::date,
                       (after_data->'values'->>'decisionAssetId')::bigint
                from audit_logs where entity_type='PayrollPlanAssignment' and entity_id=?
                  and action in ('PAYROLL_PLAN_ASSIGN','PAYROLL_PLAN_END')
                  and after_data->'values'->>'employeeId'=?
                  and after_data->'values'->>'planCode'=?
                  and after_data->'values'->>'sourcePolicyVersion'=?
                  and after_data->'values'->>'effectiveFrom'=?
                order by id
                """, (rs, n) -> new Event(rs.getString(1), rs.getObject(2, Long.class),
                rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getString(4),
                rs.getObject(5, LocalDate.class), rs.getObject(6, Long.class)), row.id(),
                Long.toString(row.employeeId()), row.planCode(), Integer.toString(row.sourcePolicyVersion()),
                row.effectiveFrom().toString());
    }
}
