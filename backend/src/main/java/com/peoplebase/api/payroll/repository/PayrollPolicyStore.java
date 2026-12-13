package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollPolicyDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollPolicyStore {
    private final JdbcTemplate jdbc;
    private static final String SELECT = """
            select id,plan_code,version_no,lower(effective_period),upper(effective_period),
                   currency,rounding_rule,work_credit_policy_id,overtime_basis_policy_id,
                   decision_asset_id,approved_by_id,approved_at from payroll_policies
            """;
    private static final RowMapper<Policy> ROW = (rs, i) -> new Policy(rs.getLong(1), rs.getString(2),
            rs.getInt(3), rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class),
            rs.getString(6), rs.getString(7), rs.getLong(8), rs.getLong(9),
            rs.getLong(10), rs.getLong(11), rs.getTimestamp(12).toInstant());

    public List<Policy> list(String plan, LocalDate on) {
        return jdbc.query(SELECT + """
                where (?::text is null or plan_code=?) and (?::date is null or effective_period @> ?::date)
                order by plan_code,version_no desc
                """, ROW, plan, plan, on, on);
    }

    public Policy find(long id) {
        return jdbc.query(SELECT + " where id=?", ROW, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách lương."));
    }

    // Serialized by the command authority lock. The V11 unique version also protects against concurrent inserts.
    public int lastVersion(String plan) {
        return jdbc.queryForObject("select coalesce(max(version_no),0) from payroll_policies where plan_code=?",
                Integer.class, plan);
    }

    // V11 keeps both source versions immutable and repeats these checks with temporal foreign keys.
    public boolean covered(Register input) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                with requested as (select daterange(?,?,'[)') span)
                select exists(select from work_credit_policies w, requested where w.id=? and w.effective_period @> span)
                   and exists(select from overtime_basis_policies o, requested where o.id=? and o.effective_period @> span)
                """, Boolean.class, input.effectiveFrom(), input.effectiveTo(),
                input.workCreditPolicyId(), input.overtimeBasisPolicyId()));
    }

    public boolean registered(Register input) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_policies where plan_code=? and decision_asset_id=?
                    and effective_period=daterange(?,?,'[)'))
                """, Boolean.class, input.planCode(), input.decisionAssetId(), input.effectiveFrom(), input.effectiveTo()));
    }

    public Policy insert(Register input, int version, long actor, Instant now) {
        long id = jdbc.queryForObject("""
                insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,
                    overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at)
                values (?,?,daterange(?,?,'[)'),?,?,?,?,?) returning id
                """, Long.class, input.planCode(), version, input.effectiveFrom(), input.effectiveTo(),
                input.workCreditPolicyId(), input.overtimeBasisPolicyId(), input.decisionAssetId(), actor, Timestamp.from(now));
        return find(id);
    }
}
