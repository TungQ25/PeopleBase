package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import java.time.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollPeriodQueryStore {
    private final JdbcTemplate jdbc;

    private static final String SUMMARY = """
            select p.id,p.code,p.plan_code,p.policy_id,v.version_no,p.start_date,p.end_date,
                   p.payout_target_date,p.status,coalesce(m.revision,0),m.display_name
            from payroll_periods p join payroll_policies v on v.id=p.policy_id
            left join lateral (
                select revision,display_name from payroll_period_metadata where period_id=p.id
                order by revision desc limit 1
            ) m on true
            """;
    private static final RowMapper<Summary> ROW = (rs, n) -> new Summary(
            rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getInt(5),
            rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class), rs.getObject(8, LocalDate.class),
            PayrollPeriodStatus.valueOf(rs.getString(9)), rs.getLong(10), rs.getString(11));

    public List<Summary> list(String plan, PayrollPeriodStatus status, LocalDate from, LocalDate to) {
        String state = status == null ? null : status.name();
        return jdbc.query(SUMMARY + """
                where (?::text is null or p.plan_code=?) and (?::text is null or p.status=?)
                  and p.period_span && daterange(?,?,'[]')
                order by p.start_date desc,p.plan_code,p.id desc
                """, ROW, plan, plan, state, state, from, to);
    }

    public Summary find(long id) {
        return jdbc.query(SUMMARY + " where p.id=?", ROW, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }

    public List<Metadata> revisions(long id) {
        return jdbc.query("""
                select period_id,revision,display_name,note,changed_by_id,changed_at
                from payroll_period_metadata where period_id=? order by revision
                """, (rs, n) -> new Metadata(rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getString(4), rs.getLong(5), rs.getTimestamp(6).toInstant()), id);
    }

    public List<Event> events(long id) {
        return jdbc.query("""
                select action,actor_id,occurred_at,reason,(after_data->'values'->>'revision')::bigint
                from audit_logs where entity_type='PayrollPeriod' and entity_id=?
                  and action in ('PAYROLL_CREATE_PERIOD','PAYROLL_MANAGE_PERIOD')
                order by id
                """, (rs, n) -> new Event(rs.getString(1), rs.getObject(2, Long.class),
                rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getString(4), rs.getObject(5, Long.class)), id);
    }
}
