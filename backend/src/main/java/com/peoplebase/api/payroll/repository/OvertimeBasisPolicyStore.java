package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.OvertimeBasisPolicyDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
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

    public record PeriodBasis(long periodId, String planCode, long policyId, int policyVersion,
                              long basisId, int basisVersion, List<String> componentCodes) {}

    // The period pins the policy chain even when a newer version covers the same month.
    public Optional<PeriodBasis> findForPeriod(long period) {
        return jdbc.query("""
                select p.id,p.plan_code,v.id,v.version_no,b.id,b.version_no,b.basis_component_codes
                from payroll_periods p
                join payroll_policies v on v.id=p.policy_id and v.plan_code=p.plan_code
                join overtime_basis_policies b on b.id=v.overtime_basis_policy_id
                join document_assets pv on pv.id=v.decision_asset_id
                join document_assets pb on pb.id=b.decision_asset_id
                where p.id=? and v.effective_period @> p.period_span and b.effective_period @> p.period_span
                  and pv.classification='PAYROLL_DECISION' and pv.byte_size>0
                  and pv.uploaded_by_id=v.approved_by_id and pv.uploaded_at<=v.approved_at
                  and pb.classification='PAYROLL_DECISION' and pb.byte_size>0
                  and pb.uploaded_by_id=b.approved_by_id and pb.uploaded_at<=b.approved_at
                """, (rs, i) -> new PeriodBasis(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4),
                rs.getLong(5), rs.getInt(6), List.of((String[]) rs.getArray(7).getArray())), period)
                .stream().findFirst();
    }

    public record Rate(long assignmentId, String component, BigDecimal rate, LocalDate from, LocalDate to) {
        public boolean covers(LocalDate date) {
            return !date.isBefore(from) && (to == null || date.isBefore(to));
        }
    }

    // Only read segments selected by the period's OT basis, within the authorized month.
    public List<Rate> rates(long period, long employee) {
        return jdbc.query("""
                select c.id,c.component_code,c.rate,c.effective_from,c.effective_to
                from payroll_periods p join payroll_policies v on v.id=p.policy_id
                join overtime_basis_policies b on b.id=v.overtime_basis_policy_id
                join compensation_assignments c on c.effective_period && p.period_span
                    and c.component_code=any(b.basis_component_codes)
                where p.id=? and c.employee_id=?
                order by c.effective_from,c.component_code,c.id
                """, (rs, i) -> new Rate(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3),
                rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)), period, employee);
    }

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
