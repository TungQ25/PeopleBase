package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.dto.BalanceEntry;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CompensatoryJournal {
    private static final BigDecimal MINUTE = BigDecimal.valueOf(60);
    private final JdbcTemplate jdbc;

    public record Source(long confirmation, long detail, long window, long policy, BigDecimal rate,
                         BigDecimal confirmedSeconds, Instant confirmedAt) {
        public BigDecimal seconds() { return confirmedSeconds.multiply(rate); }
    }

    public record Head(long number, long minutes, BigDecimal remainder) {
        public BigDecimal seconds() { return BigDecimal.valueOf(minutes).multiply(MINUTE).add(remainder); }
    }

    public LocalDate workDate(long employee, long confirmation) {
        return jdbc.query("select work_date from overtime_confirmation_versions where id=? and employee_id=?",
                (rs,n) -> rs.getObject(1,LocalDate.class),confirmation,employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy xác nhận OT của nhân viên."));
    }

    public Source lockSource(long employee, long confirmation) {
        return jdbc.query("""
                select c.id,d.id,c.window_id,p.id,p.credit_minutes_per_ot_minute,c.confirmed_seconds,c.confirmed_at
                from overtime_confirmation_versions c
                join overtime_request_details d on d.id=c.detail_id and d.current_confirmation_no=c.version_no
                join workflow_requests w on w.id=d.request_id and w.status in ('APPROVED','COMPLETED')
                join overtime_approvals a on a.request_id=w.id
                join overtime_windows benefit on benefit.id=c.window_id and benefit.policy_id=d.policy_id
                  and benefit.schedule_id=c.schedule_id and benefit.day_context=c.day_context
                  and benefit.compensation_type=c.compensation_outcome
                join compensatory_policies p on p.id=benefit.compensatory_policy_id and p.effective_period @> c.work_date
                where c.id=? and c.employee_id=? and c.outcome_status='CONFIRMED'
                  and c.compensation_outcome='COMPENSATORY_LEAVE' and c.confirmed_seconds>0
                  and p.approved_at<=c.confirmed_at
                  and not exists(select from overtime_issues i where i.detail_id=d.id and i.blocking and i.resolved_at is null)
                  and not exists(select from overtime_unconfirmation_events e where e.detail_id=d.id and e.confirmation_no=c.version_no)
                for update of d for share of w,p
                """,(rs,n) -> new Source(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),
                rs.getBigDecimal(5),rs.getBigDecimal(6),rs.getTimestamp(7).toInstant()),confirmation,employee)
                .stream().findFirst().orElseThrow(() -> new ConflictException("OT chưa có nguồn nghỉ bù ổn định và hợp lệ."));
    }

    public BigDecimal posted(long detail) {
        return jdbc.queryForObject("""
                select coalesce(sum(l.delta_seconds),0) from compensatory_leave_ledger l
                join overtime_postings p on p.id=l.posting_id where p.detail_id=?
                """,BigDecimal.class,detail);
    }

    public Optional<Receipt> replay(long employee, long actor, Credit input, String key) {
        return jdbc.query("""
                select posting_id,confirmation_id,entry_no,delta_seconds,available_after::numeric*60+remainder_after,
                  employee_id=? and actor_id=? and confirmation_id=? and evidence_asset_id=? and reason=? as matches
                from compensatory_leave_ledger where idempotency_key=?
                """,(rs,n) -> {
            if (!rs.getBoolean(6)) throw new ConflictException("Mã lệnh đã được dùng cho giao dịch khác.");
            return new Receipt(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getBigDecimal(4),rs.getBigDecimal(5));
        },employee,actor,input.confirmationId(),input.evidenceAssetId(),input.reason().trim(),key).stream().findFirst();
    }

    public Head lock(long employee, Long creator) {
        if (creator!=null) jdbc.update("""
                insert into compensatory_leave_accounts(employee_id,created_by_id) values (?,?)
                on conflict(employee_id) do nothing
                """,employee,creator);
        if (jdbc.queryForList("select employee_id from compensatory_leave_accounts where employee_id=? for update",
                Long.class,employee).isEmpty()) throw new ConflictException("Chưa có quỹ nghỉ bù.");
        return jdbc.query("""
                select entry_no,available_after,remainder_after from compensatory_leave_ledger
                where employee_id=? order by entry_no desc limit 1
                """,(rs,n) -> new Head(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3)),employee)
                .stream().findFirst().orElse(new Head(0,0,BigDecimal.ZERO));
    }

    public long grant(Source s, long employee, long actor, Credit input, String key, Instant at) {
        return jdbc.queryForObject("""
                insert into overtime_postings(confirmation_id,detail_id,employee_id,window_id,compensation_type,
                    confirmed_seconds,posting_kind,actor_id,posted_at,reason,evidence_asset_id,idempotency_key)
                values (?,?,?,?,'COMPENSATORY_LEAVE',?,'GRANT',?,?,?,?,?) returning id
                """,Long.class,s.confirmation(),s.detail(),employee,s.window(),s.confirmedSeconds(),actor,
                Timestamp.from(at),input.reason().trim(),input.evidenceAssetId(),key);
    }

    public record Entry(long employee, long actor, String kind, BigDecimal delta, String reason, Instant at,
                        String key, Long request, UUID workflow, Long asset, Source source, Long posting) {}

    public void append(Head head, Entry entry) {
        append(head,entry,null,null);
    }

    public void append(Head head, Entry entry, Long sourceEntry, Long reversal) {
        var after = head.seconds().add(entry.delta());
        if (after.signum()<0) throw new ConflictException("Không đủ quỹ nghỉ bù cho các ca đã chọn.");
        var parts = after.divideAndRemainder(MINUTE);
        if (parts[0].compareTo(BigDecimal.valueOf(Long.MAX_VALUE))>0)
            throw new ConflictException("Quỹ vượt giới hạn lưu trữ. Cần kiểm tra tỷ lệ quy đổi.");
        long minutes = parts[0].longValueExact()-head.minutes();
        var s = entry.source();
        jdbc.update("""
                insert into compensatory_leave_ledger(employee_id,entry_no,entry_kind,minutes,available_before,
                   remainder_before,remainder_after,posting_id,confirmation_id,confirmed_seconds,window_id,
                   comp_policy_id,credit_minutes_per_ot_minute,actor_id,recorded_at,reason,evidence_asset_id,
                   idempotency_key,leave_request_id,workflow_key,adjustment_source_no,reverses_entry_no,reverses_entry_kind)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,entry.employee(),head.number()+1,entry.kind(),minutes,head.minutes(),head.remainder(),parts[1],
                entry.posting(),s==null ? null : s.confirmation(),s==null ? null : s.confirmedSeconds(),
                s==null ? null : s.window(),s==null ? null : s.policy(),s==null ? null : s.rate(),entry.actor(),
                Timestamp.from(entry.at()),entry.reason(),entry.asset(),entry.key(),entry.request(),entry.workflow(),
                sourceEntry,reversal,reversal==null ? null : "ADJUSTMENT");
    }

    public BigDecimal duration(long request, long employee) {
        var value = jdbc.queryForObject("""
                select sum(extract(epoch from (r.end_time-r.start_time))) from leave_request_days d
                join scheduled_shifts s on s.id=d.scheduled_shift_id join shift_revisions r on r.id=s.shift_revision_id
                where d.request_id=? and d.employee_id=?
                """,BigDecimal.class,request,employee);
        if (value==null || value.signum()<=0) throw new ConflictException("Thiếu thời lượng ca nghỉ bù.");
        return value;
    }

    public Optional<BigDecimal> reservation(long employee, long request) {
        return jdbc.query("""
                select -delta_seconds from compensatory_leave_ledger where employee_id=? and leave_request_id=?
                    and entry_kind='RESERVE'
                """,(rs,n) -> rs.getBigDecimal(1),employee,request).stream().findFirst();
    }

    public Balance balance(long employee) {
        return jdbc.queryForObject("""
                select coalesce(sum(l.delta_seconds),0),
                    coalesce(-sum(l.delta_seconds) filter(where l.entry_kind='RESERVE' and w.status='PENDING'),0),
                    coalesce(-sum(l.delta_seconds) filter(where l.entry_kind='RESERVE' and w.status='APPROVED'),0)
                    +coalesce((select sum(c.new_seconds-c.old_seconds) from leave_compensatory_corrections c
                        join leave_shift_corrections v using(request_key) join workflow_requests h on h.id=v.request_id
                        where c.employee_id=? and h.status='APPROVED'),0)
                from compensatory_leave_ledger l left join workflow_requests w on w.id=l.leave_request_id
                where l.employee_id=?
                """,(rs,n) -> new Balance(employee,rs.getBigDecimal(1),rs.getBigDecimal(2),rs.getBigDecimal(3)),employee,employee);
    }

    public boolean hasAccount(long employee) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from compensatory_leave_accounts where employee_id=?)", Boolean.class, employee));
    }

    public List<Policy> policies() {
        return jdbc.query("""
                select id,code,revision_no,day_context,effective_from,effective_to,credit_minutes_per_ot_minute,approved_at
                from compensatory_policies order by day_context,code,revision_no desc
                """, (rs,n) -> new Policy(new PolicyReference(rs.getLong(1),rs.getString(2),rs.getInt(3)),rs.getString(4),
                rs.getObject(5,LocalDate.class),rs.getObject(6,LocalDate.class),rs.getBigDecimal(7),rs.getTimestamp(8).toInstant()));
    }

    public List<BalanceEntry> history(long employee) {
        return movements(employee).stream().map(Movement::entry).toList();
    }

    public List<Movement> movements(long employee) {
        return jdbc.query("""
                select l.entry_no,l.entry_kind,l.recorded_at,l.delta_seconds,
                    l.available_after::numeric*60+l.remainder_after as available_seconds,
                    l.available_before::numeric*60+l.remainder_before as before_seconds,
                    l.adjustment_source_no,l.reverses_entry_no,l.reason,l.actor_id,l.leave_request_id,
                    o.id as confirmation_id,p.id as policy_id,p.code,p.revision_no,
                    coalesce(o.work_date,(select (l.recorded_at at time zone s.business_timezone)::date
                        from organization_settings s where s.approved_at is not null
                        and s.effective_period @> (l.recorded_at at time zone s.business_timezone)::date)) as basis_date
                from compensatory_leave_ledger l
                left join compensatory_leave_ledger parent on parent.employee_id=l.employee_id
                    and parent.entry_no=l.adjustment_source_no
                left join compensatory_leave_ledger original on original.employee_id=parent.employee_id
                    and original.entry_no=parent.adjustment_source_no
                left join compensatory_reconciliations r on r.employee_id=l.employee_id and r.entry_no=l.entry_no
                left join overtime_confirmation_versions o on o.employee_id=l.employee_id
                    and o.id=coalesce(r.confirmation_id,l.confirmation_id,parent.confirmation_id,original.confirmation_id)
                left join overtime_windows w on w.id=o.window_id
                left join compensatory_policies p on p.id=case when r.entry_no is not null then w.compensatory_policy_id
                    else coalesce(l.comp_policy_id,parent.comp_policy_id,original.comp_policy_id) end
                where l.employee_id=? order by l.entry_no desc
                """, (rs,n) -> {
            var entry = new BalanceEntry(rs.getLong("entry_no"),rs.getString("entry_kind"),
                    rs.getObject("basis_date",LocalDate.class),rs.getTimestamp("recorded_at").toInstant(),
                    rs.getBigDecimal("delta_seconds"),rs.getBigDecimal("available_seconds"),
                    rs.getObject("adjustment_source_no",Long.class),rs.getObject("reverses_entry_no",Long.class),
                    false,rs.getString("reason"));
            var policy = rs.getObject("policy_id",Long.class);
            return new Movement(entry,rs.getBigDecimal("before_seconds"),rs.getLong("actor_id"),
                    rs.getObject("confirmation_id",Long.class),rs.getObject("leave_request_id",Long.class),
                    policy == null ? null : new PolicyReference(policy,rs.getString("code"),rs.getInt("revision_no")));
        }, employee);
    }

    public record Candidate(long id, int version, LocalDate day, Instant recordedAt, PolicyReference policy,
                            BigDecimal rate, BigDecimal confirmed, BigDecimal expected, BigDecimal net,
                            boolean creditable, boolean reconcilable) {}

    public List<Candidate> candidates(long employee) {
        return jdbc.query("""
                select b.confirmation_id,b.version_no,b.work_date,v.confirmed_at,p.id,p.code,p.revision_no,
                    b.credit_minutes_per_ot_minute,
                    case when b.compensation_outcome='COMPENSATORY_LEAVE' then b.confirmed_seconds end confirmed_seconds,
                    coalesce(r.expected_seconds,b.credit_seconds,0) expected,
                    coalesce(r.net_seconds,overtime_credit_net(b.detail_id)) net,
                    (v.outcome_status='CONFIRMED' and b.compensation_outcome='COMPENSATORY_LEAVE'
                        and b.confirmed_seconds>0 and b.posting_id is null and p.approved_at<=v.confirmed_at
                        and exists(select from overtime_approvals a where a.request_id=b.request_id)
                        and not exists(select from overtime_unconfirmation_events e
                            where e.detail_id=b.detail_id and e.confirmation_no=b.version_no)
                        and not exists(select from overtime_postings g where g.detail_id=b.detail_id
                            and g.compensation_type='PAID' and g.posting_kind='GRANT'
                            and not exists(select from overtime_postings x where x.reverses_posting_id=g.id))) creditable,
                    r.confirmation_id is not null reconcilable
                from overtime_benefit_sources b
                join overtime_confirmation_versions v on v.id=b.confirmation_id
                left join compensatory_policies p on p.id=b.compensatory_policy_id and p.effective_period @> b.work_date
                left join compensatory_reconciliation_sources r on r.confirmation_id=b.confirmation_id
                where b.employee_id=? and not b.blocked and overtime_live_calculation(b.calculation_id)
                  and (b.credit_seconds>0 or r.net_seconds>0)
                order by b.work_date desc,b.confirmation_id desc
                """, (rs,n) -> {
            var policy = rs.getObject(5,Long.class);
            return new Candidate(rs.getLong(1),rs.getInt(2),rs.getObject(3,LocalDate.class),
                    rs.getTimestamp(4).toInstant(),policy == null ? null : new PolicyReference(policy,rs.getString(6),rs.getInt(7)),
                    rs.getBigDecimal(8),rs.getBigDecimal(9),rs.getBigDecimal(10),rs.getBigDecimal(11),
                    rs.getBoolean(12),rs.getBoolean(13));
        }, employee);
    }
}
