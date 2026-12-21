package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.CompensationDtos.Assignment;
import com.peoplebase.api.payroll.dto.CompensationDtos.Event;
import com.peoplebase.api.payroll.dto.CompensationDtos.EmployeeLabel;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CompensationQueryStore {
    private final JdbcTemplate jdbc;

    public List<Assignment> find(long employee, Long id, String component, LocalDate on) {
        return jdbc.query("""
                select id,employee_id,component_code,contract_id,rate,effective_from,effective_to,
                       decision_asset_id,decided_by_id,decided_at
                from compensation_assignments
                where employee_id=? and (?::bigint is null or id=?)
                  and (?::text is null or component_code=?)
                  and (?::date is null or effective_period @> ?::date)
                order by effective_from desc,component_code,id desc
                """, (rs, n) -> assignment(rs),
                employee, id, id, component, component, on, on);
    }

    public List<Assignment> workspace(Long employee,String component) {
        return jdbc.query("""
                select id,employee_id,component_code,contract_id,rate,effective_from,effective_to,
                       decision_asset_id,decided_by_id,decided_at
                from compensation_assignments
                where (?::bigint is null or employee_id=?) and (?::text is null or component_code=?)
                order by id desc
                """,(rs,n) -> assignment(rs),employee,employee,component,component);
    }

    public EmployeeLabel employee(long id) {
        return jdbc.queryForObject("""
                select id,employee_code,concat_ws(' ',first_name,last_name) from employees where id=?
                """,(r,n) -> new EmployeeLabel(r.getLong(1),r.getString(2),r.getString(3)),id);
    }

    public Long predecessor(long id,long employee) {
        return jdbc.queryForList("""
                select a.id from audit_logs l join compensation_assignments a on a.id=l.entity_id
                where l.entity_type='CompensationAssignment' and l.action='COMPENSATION_REVISE'
                  and l.after_data->'values'->>'successorId'=? and a.employee_id=?
                order by l.id desc limit 1
                """,Long.class,Long.toString(id),employee).stream().findFirst().orElse(null);
    }

    private static Assignment assignment(ResultSet rs) throws SQLException {
        return new Assignment(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getObject(4,Long.class),
                rs.getBigDecimal(5),rs.getObject(6,LocalDate.class),rs.getObject(7,LocalDate.class),
                rs.getLong(8),rs.getLong(9),rs.getTimestamp(10).toInstant());
    }

    public List<Event> events(long id) {
        return jdbc.query("""
                select action,actor_id,occurred_at,reason,
                       nullif(after_data->'values'->>'effectiveTo','OPEN')::date,
                       (after_data->'values'->>'decisionAssetId')::bigint,
                       (after_data->'values'->>'successorId')::bigint
                from audit_logs where entity_type='CompensationAssignment' and entity_id=?
                  and action in ('COMPENSATION_ASSIGN','COMPENSATION_END','COMPENSATION_REVISE')
                order by id
                """, (rs, n) -> new Event(rs.getString(1), rs.getObject(2, Long.class),
                rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getString(4),
                rs.getObject(5, LocalDate.class), rs.getObject(6, Long.class), rs.getObject(7, Long.class)), id);
    }
}
