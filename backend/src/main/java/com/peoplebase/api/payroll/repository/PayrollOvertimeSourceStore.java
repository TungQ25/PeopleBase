package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.PayrollOvertimeDtos.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollOvertimeSourceStore {
    private final JdbcTemplate jdbc;

    // Read immutable versions, including confirmations no longer in overtime_benefit_sources.
    public List<Version> history(long employee, LocalDate from, LocalDate to, LocalDate date, Long before, int limit) {
        return jdbc.query("""
                select v.id,d.request_id,d.id detail_id,d.work_date,v.version_no,v.confirmed_at,
                       v.outcome_status,v.compensation_outcome,v.confirmed_seconds,
                       d.current_confirmation_no=v.version_no and u.detail_id is null is_current,
                       u.occurred_at,g.id posting_id,r.id reversal_id
                from overtime_confirmation_versions v
                join overtime_request_details d on d.id=v.detail_id and d.employee_id=v.employee_id
                join workflow_requests h on h.id=d.request_id and h.status in ('APPROVED','COMPLETED')
                join overtime_approvals a on a.request_id=d.request_id and a.employee_id=d.employee_id
                left join overtime_unconfirmation_events u on u.detail_id=d.id and u.confirmation_no=v.version_no
                left join overtime_postings g on g.confirmation_id=v.id and g.posting_kind='GRANT'
                left join overtime_postings r on r.reverses_posting_id=g.id
                where d.employee_id=? and d.approved_span is not null and d.work_date>=? and d.work_date<?
                  and d.work_date=coalesce(?::date,d.work_date) and (?::bigint is null or v.id<?)
                order by v.id desc limit ?
                """, (rs, n) -> {
            var reopened = rs.getTimestamp("occurred_at");
            return new Version(rs.getLong("id"), rs.getLong("request_id"), rs.getLong("detail_id"),
                    rs.getObject("work_date", LocalDate.class), rs.getInt("version_no"),
                    rs.getTimestamp("confirmed_at").toInstant(), rs.getString("outcome_status"),
                    rs.getString("compensation_outcome"), rs.getBigDecimal("confirmed_seconds"),
                    rs.getBoolean("is_current"), reopened == null ? null : reopened.toInstant(),
                    rs.getObject("posting_id", Long.class), rs.getObject("reversal_id", Long.class));
        }, employee, from, to, date, before, before, limit);
    }

    // Include unassigned and out-of-employment sources even if payroll coverage has no candidate.
    public List<Long> employees(long period) {
        return jdbc.queryForList("""
                select distinct d.employee_id
                from payroll_periods p
                join overtime_request_details d on p.period_span @> d.work_date
                join workflow_requests h on h.id=d.request_id and h.status in ('APPROVED','COMPLETED')
                join overtime_approvals a on a.request_id=d.request_id and a.employee_id=d.employee_id
                where p.id=? and d.approved_span is not null
                  and (not exists (select from payroll_plan_assignments x
                          where x.employee_id=d.employee_id and x.effective_period @> d.work_date)
                       or exists (select from payroll_plan_assignments x
                          where x.employee_id=d.employee_id and x.effective_period @> d.work_date
                            and x.plan_code=p.plan_code))
                order by d.employee_id
                """, Long.class, period);
    }

    public record Claim(long detailId, long confirmationId, long postingId) {}

    // A replacement confirmation cannot earn a second original claim, even across payroll periods.
    public List<Claim> claims(long employee, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select c.ot_detail_id, r.ot_confirmation_id, r.ot_posting_id
                from payroll_earning_claims c
                join payroll_source_references r on r.id=c.source_reference_id and r.employee_id=c.employee_id
                where c.employee_id=? and c.ot_detail_id is not null and r.work_date>=? and r.work_date<?
                """, (rs, n) -> new Claim(rs.getLong(1), rs.getLong(2), rs.getLong(3)), employee, from, to);
    }

    public record ApprovedInterval(long detailId, String requestStatus, BigDecimal seconds) {}

    public List<ApprovedInterval> approvedIntervals(long employee, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select d.id,h.status,extract(epoch from upper(d.approved_span)-lower(d.approved_span)) seconds
                from overtime_request_details d join workflow_requests h on h.id=d.request_id
                where d.employee_id=? and d.work_date>=? and d.work_date<? and d.approved_span is not null
                    and h.status in ('APPROVED','COMPLETED')
                """, (rs, n) -> new ApprovedInterval(rs.getLong("id"), rs.getString("status"),
                rs.getBigDecimal("seconds")), employee, from, to);
    }

    public record Confirmation(long id, int version, String status, String outcome, long windowId,
                               long attendancePeriodId, Long calculationId, Instant confirmedAt,
                               Instant start, Instant end, BigDecimal seconds, boolean blocked, boolean stale,
                               Long grantId, Long reversalId, boolean livePaidGrant) {}

    public record Detail(long requestId, long detailId, long approvalDecisionId, LocalDate workDate,
                         long scheduleId, long policyId, String dayContext, String originalType,
                         String status, int lastVersion, Confirmation current, String employeeType,
                         Integer policyRevision, BigDecimal paidMultiplier) {}

    // Start with approved details so an absent or reopened confirmation cannot disappear.
    // The effective window and benefit can differ from the request after a correction.
    public List<Detail> read(long employee, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select d.request_id,d.id,d.work_date,d.schedule_id,d.policy_id,d.day_context,d.compensation_type,
                       a.decision_id,coalesce(t.effective_status,d.confirmation_status) detail_status,
                       d.last_confirmation_no,b.confirmation_id,b.version_no,b.compensation_outcome,b.window_id,
                       b.period_id,b.calculation_id,b.confirmed_seconds,b.blocked,
                       not overtime_live_calculation(b.calculation_id) stale,
                       v.outcome_status,v.confirmed_at,v.confirmed_start,v.confirmed_end,
                       b.posting_id,b.reversal_id,paid.posting_id is not null live_paid_grant,
                       et.code employee_type,op.revision_no,w.paid_multiplier
                from overtime_request_details d
                join employees e on e.id=d.employee_id
                join employee_types et on et.id=e.employee_type_id
                join workflow_requests h on h.id=d.request_id and h.status in ('APPROVED','COMPLETED')
                join overtime_approvals a on a.request_id=d.request_id and a.employee_id=d.employee_id
                left join overtime_confirmation_deadlines t on t.detail_id=d.id
                left join overtime_benefit_sources b on b.detail_id=d.id
                    and not exists(select from overtime_unconfirmation_events u
                        where u.detail_id=d.id and u.confirmation_no=b.version_no)
                left join overtime_confirmation_versions v on v.id=b.confirmation_id
                    and v.employee_id=d.employee_id and v.work_date=d.work_date and v.schedule_id=d.schedule_id
                    and v.approved_period=d.approved_span and v.day_context=d.day_context
                left join overtime_payroll_sources paid on paid.posting_id=b.posting_id
                    and paid.confirmation_id=v.id and paid.detail_id=d.id and paid.employee_id=d.employee_id
                    and paid.window_id=v.window_id and paid.confirmed_seconds=v.confirmed_seconds
                left join overtime_policies op on op.id=d.policy_id and op.effective_period @> d.work_date
                    and op.approved_at<=a.approved_at and op.approved_at<=v.confirmed_at
                -- A human correction can change the actual interval and the compensation window.
                -- Validate the approved interval without truncating confirmed seconds.
                left join overtime_windows w on w.id=v.window_id and w.policy_id=op.id
                    and w.schedule_id=d.schedule_id and w.day_context=d.day_context
                    and w.compensation_type=v.compensation_outcome and w.compensation_type='PAID'
                    and w.start_time<=d.approved_start and w.end_time>=d.approved_end
                where d.employee_id=? and d.work_date>=? and d.work_date<? and d.approved_span is not null
                order by d.work_date,d.request_id,d.detail_no
                """, (rs, n) -> {
            var start = rs.getTimestamp("confirmed_start");
            var end = rs.getTimestamp("confirmed_end");
            var current = rs.getString("outcome_status") == null ? null : new Confirmation(
                    rs.getLong("confirmation_id"), rs.getInt("version_no"), rs.getString("outcome_status"),
                    rs.getString("compensation_outcome"), rs.getLong("window_id"), rs.getLong("period_id"),
                    rs.getObject("calculation_id", Long.class), rs.getTimestamp("confirmed_at").toInstant(),
                    start == null ? null : start.toInstant(), end == null ? null : end.toInstant(),
                    rs.getBigDecimal("confirmed_seconds"), rs.getBoolean("blocked"), rs.getBoolean("stale"),
                    rs.getObject("posting_id", Long.class), rs.getObject("reversal_id", Long.class),
                    rs.getBoolean("live_paid_grant"));
            return new Detail(rs.getLong("request_id"), rs.getLong("id"), rs.getLong("decision_id"),
                    rs.getObject("work_date", LocalDate.class), rs.getLong("schedule_id"), rs.getLong("policy_id"),
                    rs.getString("day_context"), rs.getString("compensation_type"), rs.getString("detail_status"),
                    rs.getInt("last_confirmation_no"), current, rs.getString("employee_type"),
                    rs.getObject("revision_no", Integer.class), rs.getBigDecimal("paid_multiplier"));
        }, employee, from, to);
    }
}
