package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollSnapshotDtos.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollSnapshotQueryStore {
    private final JdbcTemplate jdbc;

    // Scope includes employees no longer assigned to this plan, even on earlier pages.
    public List<Long> participants(long period) {
        return jdbc.queryForList("""
                select employee_id from payroll_snapshot_attendance_days where period_id=?
                union select employee_id from payroll_source_references where period_id=?
                union select employee_id from payroll_work_credit_results where period_id=?
                """, Long.class, period, period, period);
    }

    public List<Version> versions(long period, Integer version, Integer before, int limit) {
        return jdbc.query("""
                select s.id,s.version_no,p.input_snapshot_id=s.id,s.sealed,s.prepared_at,s.sealed_at,
                       s.policy_id,s.work_credit_policy_id,s.overtime_basis_policy_id,
                       m.format_version,encode(m.fingerprint,'hex'),m.reference_count,m.day_count
                from payroll_source_snapshots s join payroll_periods p on p.id=s.period_id
                left join payroll_snapshot_manifests m on m.snapshot_id=s.id
                where s.period_id=? and (?::int is null or s.version_no=?)
                  and (?::int is null or s.version_no<?)
                order by s.version_no desc limit ?
                """, (rs,i) -> {
                    var sealed = rs.getTimestamp(6);
                    return new Version(rs.getLong(1), rs.getInt(2), rs.getBoolean(3), rs.getBoolean(4),
                            rs.getTimestamp(5).toInstant(), sealed == null ? null : sealed.toInstant(),
                            rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getObject(10, Integer.class),
                            rs.getString(11), rs.getObject(12, Integer.class), rs.getObject(13, Integer.class));
                }, period, version, version, before, before, limit);
    }

    public Detail detail(long period, int version) {
        var snapshot = versions(period, version, null, 1).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phiên bản snapshot của kỳ lương."));
        long id = snapshot.snapshotId();
        var counts = jdbc.query("""
                select source_kind,count(*) from payroll_source_references
                where snapshot_id=? group by source_kind order by source_kind
                """, (rs,i) -> new Count(rs.getString(1), rs.getLong(2)), id);
        var attendance = jdbc.query("""
                select v.period_id,v.id,v.version_no,count(*) from payroll_snapshot_attendance_days d
                join attendance_period_versions v on v.id=d.period_version_id
                where d.snapshot_id=? group by v.period_id,v.id,v.version_no order by v.period_id,v.id
                """, (rs,i) -> new Attendance(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getLong(4)), id);
        var events = jdbc.query("""
                select action,actor_id,occurred_at from audit_logs
                where (entity_type='PayrollSourceSnapshot' and entity_id=? and action='PAYROLL_SNAPSHOT_SEAL')
                   or (entity_type='PayrollPeriod' and entity_id=?
                       and action in ('PAYROLL_LOCK_INPUT','PAYROLL_UNLOCK_INPUT','PAYROLL_RELOCK_INPUT')
                       and after_data->'values'->>'snapshotId'=?)
                order by id
                """, (rs,i) -> new Event(rs.getString(1), rs.getLong(2),
                        rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC)), id, period, Long.toString(id));
        return new Detail(period, snapshot, counts, attendance, events);
    }
}
