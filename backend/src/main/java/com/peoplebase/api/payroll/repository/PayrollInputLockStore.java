package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class PayrollInputLockStore {
    private final JdbcTemplate jdbc;

    public record History(int version, Long snapshot, boolean complete, boolean reopened,
                          boolean hasRun, boolean adjustment) {
        public boolean editable() {
            return complete && !hasRun && (version == 0 || reopened);
        }
    }

    // Do not start a serializable capture with a read snapshot taken before another writer committed.
    public void reserveWriter(boolean locking) {
        // Publication can add an entirely new award before V43 sets the cutoff. Pin the publication
        // table before the first snapshot-taking SELECT, including when no award exists yet.
        if (locking) jdbc.execute("lock table kpi_bonus_awards in share mode nowait");
        jdbc.queryForObject("select id from user_accounts where account_type='SYSTEM_OWNER' for update nowait",
                Long.class);
    }

    public History history(long id) {
        return jdbc.queryForObject("""
                select coalesce(last.version_no,0),last.id,
                    not p.input_lock_history_unknown
                    and (p.first_input_locked_at is null)=(last.id is null)
                    and not exists(select from payroll_source_snapshots s
                        left join payroll_snapshot_manifests m on m.snapshot_id=s.id
                        where s.period_id=p.id and (not s.sealed or m.snapshot_id is null)),
                    p.status='OPEN' and exists(select from audit_logs a where a.entity_type='PayrollPeriod'
                        and a.entity_id=p.id and a.action='PAYROLL_UNLOCK_INPUT'
                        and a.after_data->'values'->>'snapshotId'=last.id::text),
                    exists(select from payroll_runs r where r.period_id=p.id
                        and (r.status<>'SUPERSEDED' or coalesce(to_jsonb(r)->>'workflow_version','0')<>'1')),
                    exists(select from payroll_adjustments a where a.target_period_id=p.id and a.status<>'REJECTED')
                from payroll_periods p left join lateral (
                    select id,version_no from payroll_source_snapshots where period_id=p.id
                    order by version_no desc limit 1
                ) last on true where p.id=?
                """, (rs,i) -> new History(rs.getInt(1), rs.getObject(2, Long.class), rs.getBoolean(3),
                rs.getBoolean(4), rs.getBoolean(5), rs.getBoolean(6)), id);
    }

    public List<Long> participants(long snapshot) {
        return jdbc.queryForList("""
                select employee_id from payroll_snapshot_attendance_days where snapshot_id=?
                union select employee_id from payroll_source_references where snapshot_id=? order by employee_id
                """, Long.class, snapshot, snapshot);
    }

    public Period transition(Period period, long snapshot, boolean lock) {
        int changed = lock ? jdbc.update("""
                update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=?
                where id=? and status='OPEN' and input_snapshot_id is null
                """, snapshot, period.id()) : jdbc.update("""
                update payroll_periods set status='OPEN',input_snapshot_id=null
                where id=? and status='INPUT_LOCKED' and input_snapshot_id=?
                """, period.id(), snapshot);
        if (changed != 1) throw new ConflictException("Trạng thái kỳ lương đã thay đổi.");
        return lockPeriod(period.id());
    }

    public record Period(long id, String code, String planCode, LocalDate start, LocalDate end,
                         long policyId, PayrollPeriodStatus status, Long snapshotId,
                         Instant firstLockedAt, boolean historyUnknown) {}

    // Read the row after waiting, independently of any cached JPA period.
    @Transactional(propagation = Propagation.MANDATORY)
    public Period lockPeriod(long id) {
        return jdbc.query("""
                select id, code, plan_code, start_date, end_date, policy_id, status,
                       input_snapshot_id, first_input_locked_at, input_lock_history_unknown
                from payroll_periods where id = ? for update
                """, (rs, i) -> {
                    var first = rs.getObject("first_input_locked_at", OffsetDateTime.class);
                    return new Period(rs.getLong("id"), rs.getString("code"), rs.getString("plan_code"),
                            rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
                            rs.getLong("policy_id"), PayrollPeriodStatus.valueOf(rs.getString("status")),
                            rs.getObject("input_snapshot_id", Long.class),
                            first == null ? null : first.toInstant(), rs.getBoolean("input_lock_history_unknown"));
                }, id).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }
}
