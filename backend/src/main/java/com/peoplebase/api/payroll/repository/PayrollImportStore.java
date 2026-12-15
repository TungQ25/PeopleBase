package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollImportStore {
    private final JdbcTemplate jdbc;

    public record Asset(String key, long size, String digest) {}

    public Optional<Asset> asset(long id, long actor, Instant now) {
        return jdbc.query("""
                select storage_key,byte_size,sha256 from document_assets
                where id=? and uploaded_by_id=? and uploaded_at<=? and classification='PAYROLL_INPUT'
                  and content_type='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
                for share
                """, (rs, n) -> new Asset(rs.getString(1), rs.getLong(2), rs.getString(3)),
                id, actor, Timestamp.from(now)).stream().findFirst();
    }

    public Map<String, Long> employees(Collection<String> codes) {
        var result = new HashMap<String, Long>();
        if (!codes.isEmpty()) jdbc.query("select employee_code,id from employees where employee_code in ("
                + String.join(",", Collections.nCopies(codes.size(), "?")) + ")",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getString(1), rs.getLong(2)),
                codes.toArray());
        return result;
    }

    public void requireNew(long period, String key, String digest) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_deduction_import_batches b join document_assets a on a.id=b.file_asset_id
                              where b.idempotency_key=? or (b.period_id=? and lower(a.sha256)=lower(?)))
                """, Boolean.class, key, period, digest)))
            throw new ConflictException("Khóa nhập hoặc tệp của kỳ này đã được sử dụng.");
    }

    public long batch(long period, long asset, long actor, Instant at, String note, String key) {
        return jdbc.queryForObject("""
                insert into payroll_deduction_import_batches(period_id,file_asset_id,imported_by_id,imported_at,
                    source_note,idempotency_key) values (?,?,?,?,?,?) returning id
                """, Long.class, period, asset, actor, Timestamp.from(at), note, key);
    }

    public int append(long period, long employee, long batch, long actor, Instant at,
                      BigDecimal bhxh, BigDecimal bhyt, BigDecimal bhtn, BigDecimal pit) {
        return jdbc.queryForObject("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,import_batch_id,
                    bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,entered_by_id,entered_at)
                select ?,?,coalesce(max(version_no),0)+1,?,?,?,?,?,?,?
                from payroll_deduction_inputs where period_id=? and employee_id=? returning version_no
                """, Integer.class, period, employee, batch, bhxh, bhyt, bhtn, pit, actor, Timestamp.from(at),
                period, employee);
    }
}
