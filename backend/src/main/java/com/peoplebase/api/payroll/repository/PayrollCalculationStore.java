package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.service.PayrollCalculationSnapshot;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollCalculationStore {
    private final JdbcTemplate jdbc;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Captured(long snapshotId, byte[] fingerprint, PayrollCalculationSnapshot source) {}

    public Captured load(long period, long snapshot) {
        return load(period,snapshot,false);
    }

    public Captured loadCurrent(long period,long snapshot) {
        return load(period,snapshot,true);
    }

    public Captured loadApproved(long period,long run) {
        return jdbc.query("""
                select s.id,m.source_bytes,m.fingerprint from payroll_runs r join payroll_periods p on p.id=r.period_id
                join payroll_source_snapshots s on s.id=r.snapshot_id join payroll_snapshot_manifests m on m.snapshot_id=s.id
                join payroll_calculation_receipts c on c.run_id=r.id
                where r.id=? and p.id=? and p.selected_run_id=r.id and r.status='APPROVED' and r.workflow_version=1
                  and s.sealed and not p.input_lock_history_unknown
                """,(r,n)->new Captured(r.getLong(1),r.getBytes(3),decode(r.getBytes(2),r.getBytes(3))),run,period)
                .stream().findFirst().orElseThrow(()->new ConflictException("Cần selected APPROVED Run có nguồn và receipt đầy đủ."));
    }

    private Captured load(long period,long snapshot,boolean allowCalculated) {
        return jdbc.query("""
                select m.source_bytes,m.fingerprint,m.format_version,s.policy_id,s.work_credit_policy_id,
                       s.overtime_basis_policy_id,p.code,p.start_date,p.end_date,
                       m.reference_count=(select count(*) from payroll_source_references where snapshot_id=s.id)
                       and m.day_count=(select count(*) from payroll_snapshot_attendance_days where snapshot_id=s.id)
                       and s.content_revision=m.reference_count+m.day_count complete
                from payroll_source_snapshots s join payroll_snapshot_manifests m on m.snapshot_id=s.id
                join payroll_periods p on p.id=s.period_id
                where s.id=? and s.period_id=? and s.sealed and p.input_snapshot_id=s.id
                  and (p.status='INPUT_LOCKED' or ? and p.status in ('CALCULATED','IN_REVIEW','APPROVED'))
                  and p.first_input_locked_at is not null
                  and not p.input_lock_history_unknown
                """, (rs, n) -> {
            var source = decode(rs.getBytes(1), rs.getBytes(2));
            if (rs.getInt(3) != source.format() || source.policy().periodId() != period
                    || source.policy().policyId() != rs.getLong(4)
                    || source.policy().workCreditId() != rs.getLong(5)
                    || source.policy().basisId() != rs.getLong(6)
                    || !source.periodCode().equals(rs.getString(7))
                    || !source.start().equals(rs.getObject(8, java.time.LocalDate.class))
                    || !source.end().equals(rs.getObject(9, java.time.LocalDate.class)) || !rs.getBoolean(10))
                throw invalid();
            return new Captured(snapshot, rs.getBytes(2), source);
        }, snapshot, period,allowCalculated).stream().findFirst().orElseThrow(PayrollCalculationStore::invalid);
    }

    public static PayrollCalculationSnapshot decode(byte[] bytes, byte[] fingerprint) {
        try {
            if (bytes == null || fingerprint == null
                    || !Arrays.equals(MessageDigest.getInstance("SHA-256").digest(bytes), fingerprint)) throw invalid();
            var result = JSON.readValue(bytes, PayrollCalculationSnapshot.class);
            if (result == null || (result.format() != 1 && result.format() != 2) || result.policy() == null
                    || result.periodCode() == null || result.periodCode().isBlank() || result.start() == null || result.end() == null
                    || result.start().getDayOfMonth() != 1
                    || !java.time.YearMonth.from(result.start()).atEndOfMonth().equals(result.end())
                    || result.work() == null || result.work().isEmpty() || result.employees() == null
                    || result.inputs() == null || result.overtime() == null || result.bonuses() == null
                    || result.format() == 2 && result.mealSchedules() == null
                    || result.employees().stream().anyMatch(e -> e == null || e.date() == null || e.placement() == null
                        || e.contract() == null || e.rates() == null || e.rates().stream().anyMatch(java.util.Objects::isNull))
                    || result.work().stream().anyMatch(e -> e == null || e.days() == null))
                throw invalid();
            return result;
        } catch (NoSuchAlgorithmException | tools.jackson.core.JacksonException | IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static ConflictException invalid() {
        return new ConflictException("Snapshot kỳ lương thiếu manifest hợp lệ hoặc không còn là nguồn đã khóa hiện hành.");
    }
}
