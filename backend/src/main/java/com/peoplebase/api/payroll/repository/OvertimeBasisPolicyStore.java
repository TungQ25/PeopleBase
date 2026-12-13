package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.OvertimeBasisPolicyDtos.*;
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
public class OvertimeBasisPolicyStore {
    private final JdbcTemplate jdbc;
    private static final String SELECT = """
            select id,version_no,lower(effective_period),upper(effective_period),
                   basis_component_codes,decision_asset_id,approved_by_id,approved_at from overtime_basis_policies
            """;
    private static final RowMapper<Policy> ROW = (rs, i) -> new Policy(rs.getLong(1), rs.getInt(2),
            rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class),
            List.of((String[]) rs.getArray(5).getArray()), rs.getLong(6), rs.getLong(7), rs.getTimestamp(8).toInstant());

    public List<String> eligibleComponents() {
        return jdbc.queryForList("""
                select code from pay_components where direction='EARNING' and rate_based
                    and code in ('BASE_SALARY','MEAL_ALLOWANCE','TRANSPORT_ALLOWANCE',
                                 'PHONE_ALLOWANCE','POSITION_ALLOWANCE')
                """, String.class);
    }

    public List<Policy> list(LocalDate on) {
        return jdbc.query(SELECT + " where (?::date is null or effective_period @> ?::date) order by version_no desc",
                ROW, on, on);
    }

    public Policy find(long id) {
        return jdbc.query(SELECT + " where id=?", ROW, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách căn cứ tính OT."));
    }

    // Serialized by the command authority lock. The V11 unique version also protects against concurrent inserts.
    public int lastVersion() {
        return jdbc.queryForObject("select coalesce(max(version_no),0) from overtime_basis_policies", Integer.class);
    }

    public boolean registered(Register input) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from overtime_basis_policies where decision_asset_id=?
                    and effective_period=daterange(?,?,'[)'))
                """, Boolean.class, input.decisionAssetId(), input.effectiveFrom(), input.effectiveTo()));
    }

    public Policy insert(Register input, List<String> codes, int version, long actor, Instant now) {
        long id = jdbc.queryForObject("""
                insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,
                    decision_asset_id,approved_by_id,approved_at)
                values (?,daterange(?,?,'[)'),?::varchar[],?,?,?) returning id
                """, Long.class, version, input.effectiveFrom(), input.effectiveTo(),
                codes.toArray(String[]::new), input.decisionAssetId(), actor, Timestamp.from(now));
        return find(id);
    }
}
