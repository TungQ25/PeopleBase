package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.WorkCreditPolicyDtos.*;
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
public class WorkCreditPolicyStore {
    private final JdbcTemplate jdbc;
    private static final String SELECT = """
            select id,version_no,lower(effective_period),upper(effective_period),
                   decision_asset_id,approved_by_id,approved_at from work_credit_policies
            """;
    private static final RowMapper<Policy> ROW = (rs, i) -> new Policy(rs.getLong(1), rs.getInt(2),
            rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class),
            rs.getLong(5), rs.getLong(6), rs.getTimestamp(7).toInstant());

    public List<Policy> list(LocalDate on) {
        return jdbc.query(SELECT + " where (?::date is null or effective_period @> ?::date) order by version_no desc",
                ROW, on, on);
    }

    public Policy find(long id) {
        return jdbc.query(SELECT + " where id=?", ROW, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách quy đổi công."));
    }

    public boolean lockDecision(long asset, long actor, Instant now) {
        return !jdbc.queryForList("""
                select id from document_assets where id=? and uploaded_by_id=? and uploaded_at<=?
                    and byte_size>0 and classification='PAYROLL_DECISION' for share
                """, Long.class, asset, actor, Timestamp.from(now)).isEmpty();
    }

    // Serialized by the command authority lock. The V11 unique version also protects against concurrent inserts.
    public int lastVersion() {
        return jdbc.queryForObject("select coalesce(max(version_no),0) from work_credit_policies", Integer.class);
    }

    public boolean registered(Register input) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from work_credit_policies where decision_asset_id=?
                    and effective_period=daterange(?,?,'[)'))
                """, Boolean.class, input.decisionAssetId(), input.effectiveFrom(), input.effectiveTo()));
    }

    public Policy insert(Register input, int version, long actor, Instant now) {
        long id = jdbc.queryForObject("""
                insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at)
                values (?,daterange(?,?,'[)'),?,?,?) returning id
                """, Long.class, version, input.effectiveFrom(), input.effectiveTo(),
                input.decisionAssetId(), actor, Timestamp.from(now));
        return find(id);
    }
}
