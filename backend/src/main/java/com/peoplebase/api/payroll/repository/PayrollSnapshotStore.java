package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.service.PayrollEmployeeSnapshotService.Policy;
import com.peoplebase.api.payroll.service.PayrollInputSnapshotService.Prepared;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import com.peoplebase.api.payroll.service.PayrollEmployeeSnapshotService.Kind;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollSnapshotStore {
    private final JdbcTemplate jdbc;

    public record Header(long id, int version) {}
    public record Seal(Instant at, String fingerprint) {}

    // The caller already holds the period row. Do not adopt abandoned or legacy drafts.
    public Header create(Policy policy, long actor, boolean relock) {
        return jdbc.query("""
                insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,
                                                     overtime_basis_policy_id,prepared_by_id)
                select ?, coalesce(max(s.version_no),0)+1, ?, ?, ?, ?
                from payroll_source_snapshots s left join payroll_snapshot_manifests m on m.snapshot_id=s.id
                where s.period_id=?
                having count(*)=count(m.snapshot_id) and count(*) filter(where not s.sealed)=0
                   and (count(*)>0)=?
                returning id,version_no
                """, (rs, n) -> new Header(rs.getLong(1), rs.getInt(2)), policy.periodId(), policy.policyId(),
                policy.workCreditId(), policy.basisId(), actor, policy.periodId(), relock)
                .stream().findFirst().orElseThrow(PayrollSnapshotStore::conflict);
    }

    public Seal persist(Header header, Prepared source, byte[] payload, long actor) {
        long id = header.id();
        var employees = source.work().employees();
        long period = employees.policy().periodId();
        var refs = new ArrayList<Object[]>();
        for (var ref : employees.references()) {
            if (ref.kind() == Kind.COMPENSATION) continue;
            refs.add(new Object[]{id, period, ref.employeeId(), ref.kind().name(),
                    ref.kind() == Kind.EMPLOYMENT ? ref.sourceId() : null,
                    ref.kind() == Kind.CONTRACT ? ref.sourceId() : null});
        }
        jdbc.batchUpdate("""
                insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,
                    assignment_id,contract_id) values (?,?,?,?,?,?)
                """, refs);
        // A rate can span days assigned to another plan. Never bridge a gap in participation.
        record Span(long employee, long rate, String component, LocalDate from, LocalDate end) {}
        var spans = new ArrayList<Span>();
        var last = new HashMap<Long, Integer>();
        for (var day : employees.days()) {
            for (var rate : day.rates()) {
                var index = last.get(rate.id());
                if (index != null && spans.get(index).end().equals(day.date())) {
                    var previous = spans.get(index);
                    spans.set(index, new Span(day.employeeId(), rate.id(), rate.component(),
                            previous.from(), day.date().plusDays(1)));
                } else {
                    last.put(rate.id(), spans.size());
                    spans.add(new Span(day.employeeId(), rate.id(), rate.component(), day.date(), day.date().plusDays(1)));
                }
            }
        }
        jdbc.batchUpdate("""
                insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,
                    compensation_id,compensation_component_code,compensation_span)
                values (?,?,?,'COMPENSATION',?,?,daterange(?,?,'[)'))
                """, spans.stream().map(s -> new Object[]{id, period, s.employee(), s.rate(), s.component(),
                        s.from(), s.end()}).toList());
        int count = refs.size() + spans.size();
        var days = new ArrayList<Object[]>();
        var leaves = new ArrayList<Object[]>();
        for (var employee : source.work().work()) {
            for (var day : employee.days()) {
                var pin = day.finalized();
                if (pin == null) continue;
                days.add(new Object[]{id, period, employee.employeeId(), pin.workDate(), pin.periodVersionId()});
                for (var allocation : day.allocations()) {
                    var leave = allocation.evidence().leave();
                    if (leave != null) leaves.add(new Object[]{id, period, employee.employeeId(), pin.workDate(),
                            leave.slot(), leave.scheduledShiftId(), leave.requestId(), leave.type()});
                }
            }
        }
        if (days.size() != employees.days().size()) throw conflict();
        jdbc.batchUpdate("""
                insert into payroll_snapshot_attendance_days(snapshot_id,period_id,employee_id,work_date,period_version_id)
                values (?,?,?,?,?)
                """, days);
        jdbc.batchUpdate("""
                insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,work_date,
                    slot,scheduled_shift_id,leave_request_id,leave_type_code) values (?,?,?,'LEAVE',?,?,?,?,?)
                """, leaves);
        count += leaves.size();
        for (var input : source.inputs()) {
            count += jdbc.update("""
                    insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,deduction_version_no)
                    values (?,?,?,'DEDUCTION',?)
                    """, id, period, input.employeeId(), input.deduction().versionNo());
            for (var manual : input.manual())
                count += jdbc.update("""
                        insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,
                            manual_input_id,manual_component_code) values (?,?,?,'MANUAL',?,?)
                        """, id, period, input.employeeId(), manual.id(), manual.componentCode());
        }
        for (var ot : source.overtime()) {
            for (var item : ot.details()) {
                var detail = item.detail();
                var confirmation = detail.current();
                count += jdbc.update("""
                        insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,work_date,
                            ot_detail_id,ot_confirmation_id,ot_posting_id,ot_window_id,ot_confirmed_seconds,ot_multiplier)
                        values (?,?,?,'PAID_OT',?,?,?,?,?,?,?)
                        """, id, period, ot.employeeId(), detail.workDate(), detail.detailId(), confirmation.id(),
                        confirmation.grantId(), confirmation.windowId(), confirmation.seconds(), item.multiplier());
            }
        }
        for (var bonus : source.bonuses()) {
            var award = bonus.source();
            count += jdbc.update("""
                    insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,
                        bonus_proposal_id,bonus_version_no,bonus_award_id,payout_period_code,bonus_approved_amount)
                    values (?,?,?,'KPI_BONUS',?,?,?,?,?)
                    """, id, period, bonus.employeeId(), award.proposalId(), award.proposalVersion(), award.awardId(),
                    employees.check().authority().context().period().code(), bonus.approvedAmount());
        }
        jdbc.update("""
                insert into payroll_snapshot_manifests(snapshot_id,format_version,source_bytes,reference_count,day_count)
                values (?,1,?,?,?)
                """, id, payload, count, days.size());
        return jdbc.query("""
                update payroll_source_snapshots s set sealed_by_id=?,sealed_at=clock_timestamp()
                from payroll_snapshot_manifests m
                where s.id=? and s.period_id=? and m.snapshot_id=s.id and not s.sealed
                    and s.content_revision=m.reference_count+m.day_count
                returning s.sealed_at,encode(m.fingerprint,'hex')
                """, (rs, n) -> new Seal(rs.getTimestamp(1).toInstant(), rs.getString(2)), actor, id, period)
                .stream().findFirst().orElseThrow(PayrollSnapshotStore::conflict);
    }

    private static ConflictException conflict() {
        return new ConflictException("Lịch sử hoặc thành phần snapshot kỳ lương không khớp.");
    }
}
