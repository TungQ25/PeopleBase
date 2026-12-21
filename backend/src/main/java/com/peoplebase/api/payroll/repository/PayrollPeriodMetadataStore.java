package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollPeriodMetadataStore {
    private final JdbcTemplate jdbc;
    private final PayrollInputLockStore locks;

    public void lockEditableInputs(long id) {
        var period = locks.lockPeriod(id);
        if (period.status() != com.peoplebase.api.payroll.enums.PayrollPeriodStatus.OPEN
                || !locks.history(id).editable())
            throw new ConflictException("Kỳ lương đã khóa hoặc chưa xác minh lịch sử mở khóa.");
    }

    public void lockOpen(long id) {
        var state = jdbc.queryForList("select status from payroll_periods where id=? for update", String.class, id)
                .stream().findFirst().orElseThrow(PayrollPeriodMetadataStore::missing);
        if (!state.equals("OPEN") || hasSealedSources(id))
            throw new ConflictException("Kỳ lương không còn mở hoặc nguồn đã khóa.");
    }

    public boolean hasSealedSources(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from payroll_source_snapshots where period_id=? and sealed)", Boolean.class, id));
    }

    public Metadata current(long id) {
        return jdbc.query("""
                select p.id,coalesce(m.revision,0),m.display_name,m.note,m.changed_by_id,m.changed_at
                from payroll_periods p left join payroll_period_metadata m on m.period_id=p.id
                where p.id=? order by m.revision desc limit 1
                """, (rs, i) -> {
                    var at = rs.getTimestamp(6);
                    return new Metadata(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                            rs.getObject(5, Long.class), at == null ? null : at.toInstant());
                }, id).stream().findFirst().orElseThrow(PayrollPeriodMetadataStore::missing);
    }

    public void append(long id, UpdateMetadata request, long actor, Instant at) {
        jdbc.update("""
                insert into payroll_period_metadata(period_id,revision,display_name,note,changed_by_id,changed_at)
                values (?,?,?,?,?,?)
                """, id, request.expectedRevision() + 1, request.displayName(), request.note(), actor, Timestamp.from(at));
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy kỳ lương.");
    }
}
