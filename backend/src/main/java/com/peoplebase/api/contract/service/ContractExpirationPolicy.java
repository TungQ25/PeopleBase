package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.dto.ContractPage.Expiration;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.service.ContractEmploymentEvidence;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;

@Component
@RequiredArgsConstructor
class ContractExpirationPolicy {
    static final String EXPIRE="contract.expire";
    private final ContractHistory history;
    private final ContractEmploymentEvidence employment;
    private final EmployeeIdentityService calendar;
    private final JdbcTemplate sql;
    private final Clock clock;

    static boolean authorized(Access actor) {
        return actor.hasOrganization("contract.view") && actor.hasOrganization(EXPIRE);
    }

    // Caller applies H03 at start and today. Only the completed interval is examined, never backdated writes.
    Expiration preview(Contract row,Access actor) {
        if (!authorized(actor) || row.getStatus()!=ContractStatus.ACTIVE) return null;
        var end=row.getEndDate();
        var day=actor.date();
        String blocker=null;
        if (end==null) blocker="Hợp đồng không xác định thời hạn không hết hạn tự nhiên.";
        else if (!day.isAfter(end)) blocker="Chỉ xác nhận hết hạn từ ngày sau ngày kết thúc thỏa thuận.";
        else if (row.getSignedDate()==null || row.getSignedDate().isAfter(day)
                || row.getFinalizedAt()==null || row.getFinalizedAt().isAfter(clock.instant())
                || !history.active(row.getId()) || !commencedInTerm(row.getId(),end))
            blocker="Không đủ chứng cứ hợp đồng đã có hiệu lực trong thời hạn.";
        else if (!employment.expirationProven(row.getEmployee().getId(),row.getStartDate(),end,day,clock.instant()))
            blocker="Không xác minh được chronology nhân sự hoặc ngày làm việc cuối cho thời hạn hợp đồng.";
        else if (!chain(row)) blocker="Không xác minh được lịch sử hoặc khoảng hiệu lực chuỗi hợp đồng.";
        else if (frozenPayroll(row)) blocker="Chưa đủ căn cứ xác minh hợp đồng trong nguồn lương đã khóa.";
        return new Expiration(blocker==null?row.getVersion():null,day,end==null?null:end.plusDays(1),
                end==null?0:Math.max(0,ChronoUnit.DAYS.between(end.plusDays(1),day)),blocker);
    }

    private boolean commencedInTerm(long id,LocalDate end) {
        var events=sql.query("""
                select occurred_at,(after_data->>'finalized_at')::timestamptz,(after_data->>'signed_date')::date
                from audit_logs where entity_type='Contract' and entity_id=?
                  and action in ('FINALIZE','ACTIVATE') and after_data->>'status'='ACTIVE'
                """,(r,n)->new Commencement(r.getObject(1,LocalDateTime.class).toInstant(ZoneOffset.UTC),
                r.getTimestamp(2)==null?null:r.getTimestamp(2).toInstant(),r.getObject(3,LocalDate.class)),id);
        if (events.isEmpty()) return false;
        try {
            return events.stream().allMatch(e->e.finalized()!=null && e.signed()!=null
                    && !e.at().isAfter(clock.instant()) && !e.finalized().isAfter(e.at())
                    && !e.signed().isAfter(calendar.businessDate(e.finalized()))
                    && !calendar.businessDate(e.at()).isAfter(end));
        } catch (BusinessRuleException missingHistoricalCalendar) { return false; }
    }

    private record Commencement(Instant at,Instant finalized,LocalDate signed) {}

    private record Node(long id,Long parent,LocalDate start,LocalDate end,ContractStatus status) {}

    private boolean chain(Contract row) {
        var nodes=sql.query("""
                select id,previous_contract_id,start_date,coalesce(termination_date,end_date),status
                from contracts where employee_id=? order by id
                """,(r,n)->new Node(r.getLong(1),r.getObject(2,Long.class),r.getObject(3,LocalDate.class),
                r.getObject(4,LocalDate.class),ContractStatus.valueOf(r.getString(5))),row.getEmployee().getId());
        var related=new HashSet<Long>();related.add(row.getId());
        boolean added;
        do {
            added=false;
            for (var node:nodes) if (node.parent()!=null && (related.contains(node.id()) || related.contains(node.parent()))) {
                added|=related.add(node.id());added|=related.add(node.parent());
            }
        } while (added);
        for (var node:nodes) {
            if (!related.contains(node.id())) continue;
            var state=history.lineage(node.id());
            boolean valid=switch(node.status()) {
                case DRAFT -> ContractHistory.draft(state);
                case PENDING_EFFECTIVE -> state==ContractHistory.State.PENDING;
                case ACTIVE -> state==ContractHistory.State.ACTIVE && node.end()!=null && commencedInTerm(node.id(),node.end())
                        || state==ContractHistory.State.ACTIVE && node.end()==null;
                case EXPIRED -> state==ContractHistory.State.EXPIRED;
                case TERMINATED -> state==ContractHistory.State.TERMINATED;
                case CANCELLED -> state==ContractHistory.State.CANCELLED;
            };
            if (!valid) return false;
            if (nodes.stream().filter(c->node.id()==(c.parent()==null?0:c.parent()) && c.status()!=ContractStatus.CANCELLED).count()>1) return false;
            if (node.parent()!=null) {
                var parent=nodes.stream().filter(c->c.id()==node.parent()).findFirst().orElse(null);
                if (parent==null || parent.status()==ContractStatus.CANCELLED || parent.end()==null
                        || !node.start().isAfter(parent.end())) return false;
            }
        }
        return !Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from contracts c where c.employee_id=? and c.id<>?
                    and c.effective_period && daterange(?,?,'[]'))
                """,Boolean.class,row.getEmployee().getId(),row.getId(),row.getStartDate(),row.getEndDate()));
    }

    private boolean frozenPayroll(Contract row) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from payroll_source_references r where r.contract_id=? and not exists(
                    select from payroll_contract_lineage_attestations w join contracts c on c.id=w.contract_id
                    where w.snapshot_id=r.snapshot_id and w.contract_id=r.contract_id and w.employee_id=c.employee_id
                      and w.schema_version=1 and w.contract_version=c.version and w.source_terms=contract_expiration_terms(c)))
                  or exists(select from payroll_periods p where p.period_span && daterange(?,?,'[]')
                    and (p.status<>'OPEN' or p.first_input_locked_at is not null or p.input_lock_history_unknown
                      or exists(select from payroll_source_snapshots s where s.period_id=p.id)
                      or exists(select from payroll_runs r where r.period_id=p.id)
                      or exists(select from payroll_correction_openings o where o.period_id=p.id))
                    and (p.input_lock_history_unknown or not exists(select from payroll_source_snapshots s where s.period_id=p.id)
                      or exists(select from payroll_source_snapshots s left join payroll_snapshot_manifests m on m.snapshot_id=s.id
                        where s.period_id=p.id and (not s.sealed or m.snapshot_id is null
                          or jsonb_typeof(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') is distinct from 'array'
                          or exists(select from jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') entry
                            where jsonb_typeof(entry->'contract') is distinct from 'object')))
                      or exists(select from payroll_snapshot_manifests m join payroll_source_snapshots s on s.id=m.snapshot_id,
                        lateral jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
                        where s.period_id=p.id and (d->'contract'->>'id')::bigint=? and not exists(
                          select from payroll_contract_lineage_attestations w join contracts c on c.id=w.contract_id
                          where w.snapshot_id=s.id and w.contract_id=c.id and c.id=? and w.schema_version=1
                            and w.employee_id=c.employee_id and w.contract_version=c.version
                            and w.source_terms=contract_expiration_terms(c)))))
                """,Boolean.class,row.getId(),row.getStartDate(),row.getEndDate(),row.getId(),row.getId()));
    }
}
