package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.RequestView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class OvertimeQueryService {
    private final AuthorizationService auth;
    private final OvertimeApprovalAuthority authority;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    private static Instant instant(ResultSet r,String column) throws SQLException {
        var ts = r.getTimestamp(column);
        return ts==null ? null : ts.toInstant();
    }

    private static String status(String value) {
        return "PENDING".equals(value) ? "PENDING_APPROVAL" : value;
    }

    private Access viewer(long employee,String username) {
        var actor = auth.access(username);
        authority.view(actor,employee,List.of());
        return actor;
    }

    private record Candidate(Summary summary,List<LocalDate> dates) {}

    public Page list(long employee,LocalDate from,LocalDate to,Status filter,Long before,int limit,String username) {
        if (limit<1 || limit>100 || before!=null && before<=0 || from!=null && to!=null && from.isAfter(to))
            throw new BusinessRuleException("Khoảng ngày, mốc phân trang hoặc kích thước trang không hợp lệ.");
        var actor = viewer(employee,username);
        String state = filter==null ? null : filter==Status.PENDING_APPROVAL ? "PENDING" : filter.name();
        var items = new ArrayList<Summary>();
        var visibility = new HashMap<List<LocalDate>,Boolean>();
        // Filter whole requests before pagination. Out-of-scope rows never contribute to a cursor or count.
        while (true) {
            var rows = jdbc.query("""
                    select w.id,w.request_code,w.status,w.version,min(d.work_date),max(d.work_date),count(*),
                        count(d.current_confirmation_no),count(*) filter(where t.effective_status='OVERDUE_CONFIRMATION'),
                        coalesce(sum(v.confirmed_seconds),0),array_agg(distinct d.work_date order by d.work_date)
                    from workflow_requests w join overtime_request_details d on d.request_id=w.id
                    left join overtime_confirmation_deadlines t on t.detail_id=d.id
                    left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                    where d.employee_id=? and w.id<coalesce(cast(? as bigint),9223372036854775807)
                        and w.status=coalesce(?,w.status)
                    group by w.id having bool_or(d.work_date between coalesce(cast(? as date),d.work_date)
                        and coalesce(cast(? as date),d.work_date))
                    order by w.id desc limit 100
                    """,(r,n) -> new Candidate(new Summary(r.getLong(1),r.getString(2),status(r.getString(3)),
                    r.getLong(4),r.getObject(5,LocalDate.class),r.getObject(6,LocalDate.class),r.getInt(7),
                    r.getInt(8),r.getInt(9),r.getBigDecimal(10)),Arrays.stream((java.sql.Date[])r.getArray(11).getArray())
                    .map(java.sql.Date::toLocalDate).toList()),employee,before,state,from,to);
            for (var row : rows) {
                before = row.summary().id();
                if (!visibility.computeIfAbsent(row.dates(),dates -> {
                    try {
                        authority.view(actor,employee,dates);
                        return true;
                    } catch (AccessDeniedException denied) {
                        return false;
                    }
                })) continue;
                if (items.size()==limit) return new Page(items,items.getLast().id());
                items.add(row.summary());
            }
            if (rows.size()<100) return new Page(items,null);
        }
    }

    private Access check(long employee,long id,String username) {
        var actor = viewer(employee,username);
        var dates = jdbc.queryForList("""
                select distinct work_date from overtime_request_details where employee_id=? and request_id=?
                """,LocalDate.class,employee,id);
        if (dates.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy đơn OT.");
        authority.view(actor,employee,dates);
        return actor;
    }

    public Request request(long employee,long id,String username) {
        check(employee,id,username);
        var details = jdbc.query("""
                select d.*,t.deadline,t.effective_status,c.id as calculation_id,c.exception_code,
                    lower(c.calculated_span) as calculated_start,upper(c.calculated_span) as calculated_end,
                    c.id is not null and not overtime_live_calculation(c.id) as stale,
                    exists(select from overtime_resignation_exceptions x where x.detail_id=d.id) as resignation_conflict,
                    v.id as confirmation_id,v.confirmed_start,v.confirmed_end,v.confirmed_seconds,
                    v.compensation_outcome,v.window_id as effective_window
                from overtime_request_details d
                left join overtime_confirmation_deadlines t on t.detail_id=d.id
                left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                left join lateral (
                    select a.* from overtime_calculations a where a.detail_id=d.id
                        and (v.id is null or a.id=v.calculation_id)
                    order by overtime_live_calculation(a.id) desc,a.id desc limit 1
                ) c on true where d.request_id=? order by d.detail_no
                """,(r,n) -> new Detail(r.getLong("id"),r.getInt("detail_no"),r.getObject("work_date",LocalDate.class),
                r.getString("business_timezone"),r.getLong("schedule_id"),r.getString("day_context"),r.getLong("window_id"),
                r.getObject("window_start",LocalTime.class),r.getObject("window_end",LocalTime.class),
                r.getObject("requested_start",LocalTime.class),r.getObject("requested_end",LocalTime.class),
                r.getObject("approved_start",LocalTime.class),r.getObject("approved_end",LocalTime.class),
                r.getString("effective_status"),instant(r,"deadline"),r.getInt("last_confirmation_no"),
                r.getObject("current_confirmation_no",Integer.class),r.getObject("calculation_id",Long.class),
                instant(r,"calculated_start"),instant(r,"calculated_end"),r.getString("exception_code"),r.getBoolean("stale"),
                r.getBoolean("resignation_conflict"),r.getObject("confirmation_id",Long.class),instant(r,"confirmed_start"),instant(r,"confirmed_end"),
                r.getBigDecimal("confirmed_seconds"),r.getString("compensation_outcome"),r.getObject("effective_window",Long.class)),id);
        var issues = issues(id);
        return jdbc.queryForObject("""
                select w.request_code,w.requester_id,w.reason,w.status,w.version,w.submitted_at,
                    a.id,a.actor_id,a.decided_at,a.decision,a.reason,o.policy_id,p.revision_no,o.compensation_type
                from workflow_requests w join overtime_requests o on o.request_id=w.id
                join overtime_policies p on p.id=o.policy_id left join approval_decisions a on a.request_id=w.id
                where w.id=? and o.employee_id=?
                """,(r,n) -> new Request(id,employee,r.getString(1),r.getLong(2),r.getString(3),status(r.getString(4)),
                r.getLong(5),instant(r,"submitted_at"),r.getObject(7,Long.class),r.getObject(8,Long.class),
                instant(r,"decided_at"),r.getString(10),r.getString(11),r.getLong(12),r.getInt(13),r.getString(14),
                details,issues),id,employee);
    }

    private List<Issue> issues(long id) {
        return jdbc.query("""
                select 'WORKFLOW' as source,id,null::bigint as detail_id,code,blocking,reason,created_at,
                    resolved_by_id,resolved_at,resolution_reason from workflow_issues where request_id=?
                union all
                select 'OVERTIME',i.id,i.detail_id,i.code,i.blocking,i.details,i.created_at,i.resolved_by_id,
                    i.resolved_at,i.resolution_reason from overtime_issues i
                join overtime_request_details d on d.id=i.detail_id where d.request_id=?
                order by created_at,source,id
                """,(r,n) -> new Issue(r.getString(1),r.getLong(2),r.getObject(3,Long.class),r.getString(4),
                r.getBoolean(5),r.getString(6),instant(r,"created_at"),r.getObject(8,Long.class),instant(r,"resolved_at"),
                r.getString(10)),id,id);
    }

    public History history(long employee,long id,String username) {
        var actor = check(employee,id,username);
        var events = jdbc.query("""
                select operation,actor_id,recorded_at,null::bigint as detail_id,result->>'reason' as reason,
                    result->>'status' as status,null::bigint as issue_id,null::bigint as decision_id,result as snapshot,
                    request_key
                from overtime_request_commands where request_id=?
                union all
                select case when result->>'issueId' is not null then 'APPROVAL_BLOCKED' else operation end,
                    actor_id,recorded_at,null,payload->>'reason',result->>'status',(result->>'issueId')::bigint,
                    (result->>'decisionId')::bigint,null,request_key from overtime_workflow_commands where request_id=?
                union all
                select c.operation,c.actor_id,coalesce(u.occurred_at,v.confirmed_at),c.detail_id,c.payload->>'reason',
                    c.result->>'status',(c.result->>'limitIssueId')::bigint,null,null,c.request_key
                from overtime_confirmation_commands c join overtime_request_details d on d.id=c.detail_id
                join overtime_confirmation_versions v on v.detail_id=c.detail_id and v.version_no=c.version_no
                left join overtime_unconfirmation_events u on c.operation='UNCONFIRM' and u.detail_id=c.detail_id
                    and u.confirmation_no=c.version_no where d.request_id=?
                union all
                select payload->>'operation',actor_id,created_at,null,payload->>'reason',null,
                    (payload->>'issueId')::bigint,null,null,request_key from overtime_compensation_commands where request_id=?
                order by recorded_at,request_key
                """,(r,n) -> new Event(r.getString(1),r.getLong(2),instant(r,"recorded_at"),r.getObject(4,Long.class),
                r.getString(5),r.getString(6),r.getObject(7,Long.class),r.getObject(8,Long.class),
                r.getString(9)==null?null:json.readValue(r.getString(9),RequestView.class)),id,id,id,id);
        // An earlier draft may cover dates that are no longer in the current payload.
        authority.view(actor,employee,events.stream().filter(e -> e.snapshot()!=null)
                .flatMap(e -> e.snapshot().details().stream()).map(line -> line.requested().workDate()).distinct().toList());
        var calculations = jdbc.query("""
                select c.*,lower(c.calculated_span) as start_at,upper(c.calculated_span) as end_at
                from overtime_calculations c join overtime_request_details d on d.id=c.detail_id
                where d.request_id=? order by c.id
                """,(r,n) -> new Calculation(r.getLong("id"),r.getLong("detail_id"),r.getLong("attendance_run_id"),
                r.getObject("in_match_id",Long.class),r.getObject("out_match_id",Long.class),instant(r,"start_at"),
                instant(r,"end_at"),r.getString("exception_code"),r.getObject("issue_id",Long.class),
                r.getLong("actor_id"),instant(r,"calculated_at")),id);
        var versions = jdbc.query("""
                select v.*,lower(v.calculated_period) as start_at,upper(v.calculated_period) as end_at,
                    w.paid_multiplier,w.compensatory_policy_id,p.credit_minutes_per_ot_minute,
                    u.actor_id as reopened_by,u.occurred_at,u.reason as reopen_reason
                from overtime_confirmation_versions v join overtime_request_details d on d.id=v.detail_id
                join overtime_windows w on w.id=v.window_id
                left join compensatory_policies p on p.id=w.compensatory_policy_id
                left join overtime_unconfirmation_events u on u.detail_id=v.detail_id and u.confirmation_no=v.version_no
                where d.request_id=? order by d.detail_no,v.version_no
                """,(r,n) -> new Confirmation(r.getLong("id"),r.getLong("detail_id"),r.getInt("version_no"),
                r.getObject("calculation_id",Long.class),r.getLong("period_id"),r.getString("outcome_status"),
                instant(r,"start_at"),instant(r,"end_at"),instant(r,"confirmed_start"),instant(r,"confirmed_end"),
                r.getBigDecimal("confirmed_seconds"),r.getLong("confirmed_by_id"),instant(r,"confirmed_at"),
                r.getString("reason"),r.getObject("adjustment_asset_id",Long.class),r.getString("compensation_outcome"),
                r.getLong("window_id"),r.getBigDecimal("paid_multiplier"),r.getObject("compensatory_policy_id",Long.class),
                r.getBigDecimal("credit_minutes_per_ot_minute"),r.getObject("reopened_by",Long.class),
                instant(r,"occurred_at"),r.getString("reopen_reason")),id);
        var postings = jdbc.query("""
                select p.* from overtime_postings p join overtime_request_details d on d.id=p.detail_id
                where d.request_id=? order by p.id
                """,(r,n) -> new Posting(r.getLong("id"),r.getLong("detail_id"),r.getLong("confirmation_id"),
                r.getString("posting_kind"),r.getObject("reverses_posting_id",Long.class),r.getString("compensation_type"),
                r.getBigDecimal("confirmed_seconds"),r.getLong("actor_id"),instant(r,"posted_at"),r.getString("reason")),id);
        return new History(id,events,calculations,versions,postings,issues(id));
    }
}
