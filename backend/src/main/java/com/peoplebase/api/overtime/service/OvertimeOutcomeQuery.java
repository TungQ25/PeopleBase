package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.service.CompensatoryWorkspaceService;
import com.peoplebase.api.overtime.dto.OvertimeOutcomeDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.EmployeeLabel;
import com.peoplebase.api.payroll.service.PayrollOvertimeFoundation;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class OvertimeOutcomeQuery {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;
    private final OvertimeManagementQuery management;
    private final OvertimeApprovalAuthority authority;
    private final CompensatoryWorkspaceService leave;
    private final PayrollOvertimeFoundation payroll;

    private record Candidate(long detail, long request, String code, long employee, long requester,
                             String requestStatus, LocalDate date, List<LocalDate> dates, String type,
                             Long confirmation, Integer version, BigDecimal seconds, Status status,
                             Long grantId, Long reversalId, boolean payrollCaptured, boolean eligibilityBlocked,
                             boolean leaveOutstanding, boolean correctionLocked, boolean preparedBefore) {
        Row row(EmployeeLabel label) {
            return new Row(detail,request,code,label,date,type,confirmation,version,seconds,status);
        }
    }

    public Page list(Filter filter,String username) {
        var actor = management.viewer(username);
        var month = Objects.requireNonNullElse(filter.month(),YearMonth.from(actor.date()));
        if (month.getYear()<1 || month.getYear()>9999) throw new BusinessRuleException("Tháng tăng ca không hợp lệ.");
        int limit = Objects.requireNonNullElse(filter.limit(),20);
        var term = OvertimeManagementQuery.normalized(filter.search());
        var labels = new HashMap<Long,EmployeeLabel>();
        var visible = new HashMap<Long,Boolean>();
        var items = new ArrayList<Row>();
        Long next = null;
        try (var rows = candidates(month.atDay(1),month.atEndOfMonth(),filter.beforeId(),null,null)) {
            var it = rows.iterator();
            while (it.hasNext()) {
                var candidate = it.next();
                if (filter.type()!=null && !filter.type().name().equals(candidate.type())
                        || filter.status()!=null && filter.status()!=candidate.status()) continue;
                if (!visible.computeIfAbsent(candidate.request(),key -> visible(actor,candidate))) continue;
                var label = labels.computeIfAbsent(candidate.employee(),id -> management.label(actor,id));
                if (!matches(term,candidate,label)) continue;
                if (items.size()==limit) {
                    next = items.getLast().detailId();
                    break;
                }
                items.add(candidate.row(label));
            }
        }
        return new Page(month,items,next);
    }

    public Outcome detail(long id,String username) {
        var actor = management.viewer(username);
        Candidate candidate;
        try (var rows = candidates(null,null,null,id,null)) {
            candidate = rows.findFirst().orElseThrow(OvertimeOutcomeQuery::missing);
        }
        if (!visible(actor,candidate)) throw missing();
        var approval = jdbc.queryForObject("""
                select d.approved_start,d.approved_end,d.compensation_type,a.decision_id,p.revision_no
                from overtime_request_details d join overtime_approvals a on a.request_id=d.request_id
                join overtime_policies p on p.id=d.policy_id where d.id=?
                """,(r,n) -> new ApprovalSource(r.getObject(1,LocalTime.class),r.getObject(2,LocalTime.class),
                r.getString(3),r.getLong(4),r.getInt(5)),id);
        var history = jdbc.query("""
                select v.id,v.version_no,v.compensation_outcome,v.confirmed_seconds,v.confirmed_by_id,
                       v.confirmed_at,v.reason,v.adjustment_asset_id is not null adjusted,
                       u.occurred_at,u.reason reopen_reason
                from overtime_confirmation_versions v
                left join overtime_unconfirmation_events u on u.detail_id=v.detail_id and u.confirmation_no=v.version_no
                where v.detail_id=? order by v.version_no desc
                """,(r,n) -> new Version(r.getLong("id"),r.getInt("version_no"),r.getString("compensation_outcome"),
                r.getBigDecimal("confirmed_seconds"),r.getLong("confirmed_by_id"),instant(r,"confirmed_at"),
                r.getString("reason"),instant(r,"occurred_at"),r.getString("reopen_reason"),r.getBoolean("adjusted")),id);
        var correction = correction(actor,candidate);
        var payrollLinks = payrollLinks(actor,candidate,username);
        var events = sourceHistory(actor,candidate,username,history,!payrollLinks.isEmpty());
        return new Outcome(candidate.row(management.label(actor,candidate.employee())),approval,history,
                payrollLinks,leaveLink(actor,candidate,username),events,correction,
                correction.isEmpty() ? null : "PAID".equals(candidate.type()) ? "COMPENSATORY_LEAVE" : "PAID");
    }

    private Stream<Candidate> candidates(LocalDate from,LocalDate to,Long before,Long detail,Long request) {
        return jdbc.queryForStream("""
                select d.id,d.request_id,d.employee_id,d.work_date,w.request_code,w.requester_id,w.status,
                       coalesce(v.compensation_outcome,d.compensation_type) as type,v.id as confirmation_id,
                       v.version_no,v.confirmed_seconds,b.blocked or not overtime_live_calculation(b.calculation_id) as blocked,
                       case when b.compensation_outcome='PAID' then b.posting_id end posting_id,
                       case when b.compensation_outcome='PAID' then b.reversal_id end reversal_id,
                       coalesce(overtime_credit_net(d.id),0)<>0 as has_credit,
                       exists(select from payroll_source_references p where p.ot_confirmation_id=v.id) as captured,
                       exists(select from overtime_postings g where g.detail_id=d.id and g.compensation_type='PAID') as prepared_before,
                       coalesce(a.state='FINALIZED',false) or %s as correction_lock,
                       array(select distinct line.work_date from overtime_request_details line where line.request_id=d.request_id
                           order by line.work_date) as dates
                from overtime_request_details d join workflow_requests w on w.id=d.request_id
                left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                left join overtime_benefit_sources b on b.detail_id=d.id and b.confirmation_id=v.id
                left join attendance_periods a on a.id=v.period_id
                where w.status in ('APPROVED','COMPLETED') and d.approved_span is not null
                  and (cast(? as date) is null or d.work_date between ? and ?)
                  and (cast(? as bigint) is null or d.id<?)
                  and d.id=coalesce(cast(? as bigint),d.id) and d.request_id=coalesce(cast(? as bigint),d.request_id)
                order by d.id desc
                """.formatted(kpiReferences.overtime("v.id")),(r,n) -> {
            var dates = Arrays.stream((java.sql.Date[])r.getArray("dates").getArray()).map(java.sql.Date::toLocalDate).toList();
            Long confirmation = r.getObject("confirmation_id",Long.class);
            var seconds = r.getBigDecimal("confirmed_seconds");
            var type = r.getString("type");
            var blocked = r.getBoolean("blocked");
            var grant = r.getObject("posting_id",Long.class);
            var reversal = r.getObject("reversal_id",Long.class);
            var hasCredit = r.getBoolean("has_credit");
            var status = confirmation==null ? Status.PENDING : blocked ? Status.BLOCKED
                    : seconds.signum()==0 && !hasCredit ? Status.ZERO
                    : "COMPENSATORY_LEAVE".equals(type) || hasCredit ? Status.LEAVE_REVIEW
                    : reversal!=null ? Status.PAID_REVERSED : grant!=null ? Status.PAID_PREPARED : Status.PAID_READY;
            return new Candidate(r.getLong("id"),r.getLong("request_id"),r.getString("request_code"),
                    r.getLong("employee_id"),r.getLong("requester_id"),r.getString("status"),
                    r.getObject("work_date",LocalDate.class),dates,type,confirmation,r.getObject("version_no",Integer.class),
                    seconds,status,grant,reversal,r.getBoolean("captured"),blocked,hasCredit,r.getBoolean("correction_lock"),
                    r.getBoolean("prepared_before"));
        },from,from,to,before,before,detail,request);
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy kết quả hưởng tăng ca trong phạm vi được cấp.");
    }

    private static boolean matches(String term,Candidate row,EmployeeLabel label) {
        return OvertimeManagementQuery.normalized(row.code()).contains(term)
                || OvertimeManagementQuery.normalized(label.name()).contains(term)
                || OvertimeManagementQuery.normalized(label.code()).contains(term);
    }

    private boolean visible(Access actor,Candidate candidate) {
        try {
            authority.view(actor,candidate.employee(),candidate.dates());
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private boolean canAct(Access actor,Candidate candidate,String permission) {
        if (!actor.has(permission)) return false;
        try {
            authority.compensation(actor,candidate.employee(),candidate.requester(),candidate.dates(),permission);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private List<Long> correction(Access actor,Candidate candidate) {
        if (!"APPROVED".equals(candidate.requestStatus()) || !canAct(actor,candidate,"overtime.correct_compensation"))
            return List.of();
        try (var rows = candidates(null,null,null,null,candidate.request())) {
            var request = rows.toList();
            if (request.stream().anyMatch(r -> r.confirmation()==null || r.eligibilityBlocked() || r.correctionLocked()
                    || r.payrollCaptured() || !r.type().equals(candidate.type())
                    || "PAID".equals(r.type()) && r.grantId()!=null && r.reversalId()==null)) return List.of();
            return request.stream().map(Candidate::confirmation).toList();
        }
    }

    private LeaveLink leaveLink(Access actor,Candidate candidate,String username) {
        if (candidate.confirmation()==null || !actor.hasOrganization("leave.view_compensatory")
                || !"COMPENSATORY_LEAVE".equals(candidate.type()) && !candidate.leaveOutstanding()) return null;
        try {
            return leave.sources(candidate.employee(),username).stream()
                    .filter(s -> s.confirmationId()==candidate.confirmation())
                    .map(s -> new LeaveLink(s.confirmationId(),s.netSeconds(),s.expectedSeconds(),s.deltaSeconds(),
                            s.canCredit(),s.canReconcile())).findFirst().orElse(null);
        } catch (AccessDeniedException denied) {
            return null;
        }
    }

    private List<SourceEvent> sourceHistory(Access actor,Candidate candidate,String username,List<Version> versions,
                                            boolean canSeePayroll) {
        var events = new ArrayList<SourceEvent>();
        if (canSeePayroll) events.addAll(jdbc.query("""
                select id,reverses_posting_id,confirmation_id,posting_kind,confirmed_seconds,actor_id,posted_at,reason
                from overtime_postings where detail_id=? and compensation_type='PAID' order by id desc
                """,(r,n) -> {
            String kind = r.getString("posting_kind");
            var amount = r.getBigDecimal("confirmed_seconds");
            return new SourceEvent("PAYROLL",r.getLong("id"),r.getObject("reverses_posting_id",Long.class),
                    r.getLong("confirmation_id"),kind,("REVERSAL".equals(kind) ? amount.negate() : amount)
                    .stripTrailingZeros().toPlainString(),r.getLong("actor_id"),instant(r,"posted_at"),r.getString("reason"));
        },candidate.detail()));
        if (actor.hasOrganization("leave.view_compensatory") && versions.stream().anyMatch(v -> "COMPENSATORY_LEAVE".equals(v.type()))) {
            var ids = new HashSet<>(versions.stream().map(Version::id).toList());
            try {
                for (var movement : leave.workspace(candidate.employee(),username).history()) {
                    if (!ids.contains(movement.confirmationId())) continue;
                    var entry = movement.entry();
                    events.add(new SourceEvent("LEAVE",entry.entryNo(),entry.reversedEntry()==null ? entry.sourceEntry() : entry.reversedEntry(),
                            movement.confirmationId(),entry.kind(),entry.amount().stripTrailingZeros().toPlainString(),
                            movement.actorId(),entry.recordedAt(),entry.reason()));
                }
            } catch (AccessDeniedException denied) {
                // The ledger has its own scope, including its historical dates.
            }
        }
        return events.stream().sorted(Comparator.comparing(SourceEvent::at).reversed()).toList();
    }

    private record Period(long id, String code, String state, LocalDate from, LocalDate to,
                          Long reference, boolean claimed, BigDecimal pinnedSeconds) {}

    private List<PayrollLink> payrollLinks(Access actor,Candidate candidate,String username) {
        if (!actor.hasOrganization("payroll.view")) return List.of();
        var periods = jdbc.query("""
                select p.id,p.code,p.status,p.start_date,p.end_date,r.id as source_reference,r.ot_confirmed_seconds,r.claimed
                from payroll_periods p
                left join lateral (
                    select s.id,s.ot_confirmed_seconds,c.item_id is not null claimed
                    from payroll_source_references s
                    left join payroll_earning_claims c on c.source_reference_id=s.id and c.ot_detail_id=s.ot_detail_id
                    where s.period_id=p.id and s.employee_id=? and s.ot_detail_id=?
                    order by claimed desc,s.id desc limit 1
                ) r on true
                where r.id is not null or (? and p.period_span @> cast(? as date) and exists(
                    select from payroll_plan_assignments x where x.employee_id=? and x.plan_code=p.plan_code
                       and x.effective_period @> cast(? as date)))
                order by p.start_date desc,p.id desc
                """,(r,n) -> new Period(r.getLong("id"),r.getString("code"),r.getString("status"),
                r.getObject("start_date",LocalDate.class),r.getObject("end_date",LocalDate.class),
                r.getObject("source_reference",Long.class),r.getBoolean("claimed"),r.getBigDecimal("ot_confirmed_seconds")),
                candidate.employee(),candidate.detail(),"PAID".equals(candidate.type()) || candidate.preparedBefore(),
                candidate.date(),candidate.employee(),candidate.date());
        var result = new ArrayList<PayrollLink>();
        for (var period : periods) {
            try {
                payroll.sourceAuthority(username,candidate.employee(),period.from(),period.to());
            } catch (AccessDeniedException denied) {
                continue;
            }
            var source = period.pinnedSeconds();
            if (source==null && candidate.grantId()!=null)
                source = candidate.reversalId()==null ? candidate.seconds() : BigDecimal.ZERO;
            if (source==null && candidate.preparedBefore()) source = BigDecimal.ZERO;
            var current = candidate.seconds()==null || candidate.eligibilityBlocked() ? null
                    : "PAID".equals(candidate.type()) ? candidate.seconds() : BigDecimal.ZERO;
            var action = sourceAction(actor,candidate,period);
            result.add(new PayrollLink(period.id(),period.code(),period.state(),period.reference(),period.claimed(),
                    source,current,source==null || current==null ? null : current.subtract(source),
                    candidate.grantId(),candidate.reversalId(),action));
        }
        return result;
    }

    private String sourceAction(Access actor,Candidate candidate,Period period) {
        if (!"OPEN".equals(period.state()) || period.reference()!=null || !canAct(actor,candidate,"overtime.post_paid"))
            return null;
        if (candidate.status()==Status.PAID_READY && candidate.reversalId()==null) return "POST_PAID";
        if (candidate.grantId()!=null && candidate.reversalId()==null && !candidate.payrollCaptured()) return "REVERSE_PAID";
        return null;
    }

    private static Instant instant(ResultSet row,String column) throws SQLException {
        var value = row.getTimestamp(column);
        return value==null ? null : value.toInstant();
    }
}
