package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.RequestView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.math.BigDecimal;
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
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final OvertimeWorkflowService workflow;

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

    private Access selfViewer(String username) {
        var actor = auth.access(username);
        if (actor.employeeId()==null || !auth.canSelf(actor,"overtime.view",actor.employeeId()))
            throw AuthorizationService.denied();
        authority.view(actor,actor.employeeId(),List.of());
        return actor;
    }

    private YearMonth period(YearMonth month, LocalDate today) {
        if (month==null) return YearMonth.from(today);
        if (month.getYear()<1 || month.getYear()>9999) throw new BusinessRuleException("Tháng tăng ca không hợp lệ.");
        return month;
    }

    public Page personalList(YearMonth month, Status status, Long before, int limit, String username) {
        var actor = selfViewer(username);
        var selected = period(month,calendar.businessDateContext(clock).date());
        return list(actor.employeeId(),selected.atDay(1),selected.atEndOfMonth(),status,before,limit,actor,true);
    }

    public PersonalOverview personalOverview(YearMonth month, String username) {
        var actor = selfViewer(username);
        var time = calendar.businessDateContext(clock);
        return overview(month,actor,actor.employeeId(),time.date(),time);
    }

    public ManagementLimitUsage managementLimitUsage(long employee,LocalDate on,String username) {
        var actor = auth.access(username).withoutSelfGrants();
        auth.requireOrganization(actor,OvertimePolicyService.MANAGE);
        var time = calendar.businessDateContext(clock);
        var date = Objects.requireNonNullElse(on,time.date());
        if (date.getYear()<1 || date.getYear()>9999) throw new BusinessRuleException("Ngày áp dụng không hợp lệ.");
        authority.view(actor,employee,List.of(date));
        var data = overview(null,actor,employee,date,time);
        return new ManagementLimitUsage(date,data.policy(),data.currentMonth(),data.currentYear());
    }

    private PersonalOverview overview(YearMonth month, Access actor, long employee, LocalDate today,
                                      EmployeeIdentityService.BusinessDateContext time) {
        var currentMonth = YearMonth.from(today);
        var selected = period(month,today);
        var yearStart = today.withDayOfYear(1);
        var yearEnd = today.withDayOfYear(today.lengthOfYear());
        var visible = new HashMap<List<LocalDate>,Boolean>();
        var daily = jdbc.query("""
                select d.request_id,d.work_date,
                    sum(extract(epoch from upper(d.requested_span)-lower(d.requested_span))) requested,
                    coalesce(sum(extract(epoch from upper(d.approved_span)-lower(d.approved_span)))
                        filter(where w.status in ('APPROVED','COMPLETED')),0) approved,
                    coalesce(sum(v.confirmed_seconds) filter(where w.status in ('APPROVED','COMPLETED')),0) confirmed,
                    count(v.id) filter(where w.status in ('APPROVED','COMPLETED')) confirmed_intervals,
                    count(*) filter(where w.status='APPROVED' and d.approved_span is not null and v.id is null) waiting,
                    coalesce(sum(extract(epoch from upper(d.active_window)-lower(d.active_window))) filter(where d.blocks_overlap),0) committed,
                    array(select distinct item.work_date from overtime_request_details item where item.request_id=d.request_id
                        order by item.work_date) dates
                from overtime_request_details d join workflow_requests w on w.id=d.request_id
                left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                where d.employee_id=? and (d.work_date between ? and ? or d.work_date between ? and ?)
                group by d.request_id,d.work_date
                """,(r,n) -> new Daily(r.getObject("work_date",LocalDate.class),r.getBigDecimal("requested"),r.getBigDecimal("approved"),
                r.getBigDecimal("confirmed"),r.getInt("confirmed_intervals"),r.getInt("waiting"),r.getBigDecimal("committed"),dates(r,"dates")),
                employee,yearStart,yearEnd,selected.atDay(1),selected.atEndOfMonth());
        var totals = new Totals(BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,0);
        var monthUsage = new LimitUsage(BigDecimal.ZERO,BigDecimal.ZERO);
        var yearUsage = new LimitUsage(BigDecimal.ZERO,BigDecimal.ZERO);
        int confirmedIntervals = 0;
        for (var row : daily) {
            if (!visible.computeIfAbsent(row.dates(),days -> visible(actor,employee,days))) continue;
            var rowMonth = YearMonth.from(row.date());
            if (selected.equals(rowMonth)) {
                totals = new Totals(totals.requestedSeconds().add(row.requested()),
                        totals.approvedSeconds().add(row.approved()),totals.confirmedSeconds().add(row.confirmed()),
                        totals.pendingConfirmation()+row.waiting());
                confirmedIntervals += row.confirmedIntervals();
            }
            if (currentMonth.equals(rowMonth)) monthUsage = plus(monthUsage,row);
            if (today.getYear()==row.date().getYear()) yearUsage = plus(yearUsage,row);
        }
        // Read the effective policy for today's schedule and day context. Submit checks every candidate date again.
        var policies = jdbc.query("""
                select distinct p.code,p.revision_no,p.calendar_month_limit_minutes,p.year_limit_minutes,
                    p.normal_day_limit_minutes,p.scheduled_day_off_limit_minutes,p.holiday_limit_minutes,
                    p.week_limit_minutes,p.attendance_cycle_limit_minutes
                from employee_schedule_assignments a join overtime_windows w on w.schedule_id=a.schedule_id
                join overtime_policies p on p.id=w.policy_id
                where a.employee_id=? and a.effective_period @> cast(? as date)
                    and p.effective_period @> cast(? as date) and p.approved_at<=?
                    and w.day_context=case when exists(select from work_calendar_days where calendar_date=?) then 'HOLIDAY'
                        when exists(select from work_schedule_days s where s.schedule_id=a.schedule_id and s.weekday=?)
                        then 'NORMAL_WORKING_DAY' else 'SCHEDULED_DAY_OFF' end
                """,(r,n) -> new LimitPolicy(r.getString(1),r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5),r.getInt(6),
                r.getInt(7),r.getInt(8),r.getInt(9)),employee,today,today,java.sql.Timestamp.from(time.checkedAt()),
                today,today.getDayOfWeek().getValue());
        return new PersonalOverview(today,time.timezone(),selected,totals,policies.size()==1 ? policies.getFirst() : null,
                monthUsage,yearUsage,confirmedIntervals);
    }

    private record Daily(LocalDate date,BigDecimal requested,BigDecimal approved,BigDecimal confirmed,int confirmedIntervals,
                         int waiting,BigDecimal committed,List<LocalDate> dates) {}

    private LimitUsage plus(LimitUsage usage, Daily row) {
        return new LimitUsage(usage.confirmedSeconds().add(row.confirmed()),usage.committedSeconds().add(row.committed()));
    }

    private List<LocalDate> dates(ResultSet row, String field) throws SQLException {
        return Arrays.stream((java.sql.Date[])row.getArray(field).getArray()).map(java.sql.Date::toLocalDate).toList();
    }

    private boolean visible(Access actor,long employee,List<LocalDate> dates) {
        try {
            authority.view(actor,employee,dates);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    public Page list(long employee,LocalDate from,LocalDate to,Status filter,Long before,int limit,String username) {
        return list(employee,from,to,filter,before,limit,viewer(employee,username),false);
    }

    private Page list(long employee,LocalDate from,LocalDate to,Status filter,Long before,int limit,Access actor,boolean personal) {
        if (limit<1 || limit>100 || before!=null && before<=0 || from!=null && to!=null && from.isAfter(to))
            throw new BusinessRuleException("Khoảng ngày, mốc phân trang hoặc kích thước trang không hợp lệ.");
        String state = filter==null ? null : filter==Status.PENDING_APPROVAL ? "PENDING" : filter.name();
        var items = new ArrayList<Summary>();
        var visibility = new HashMap<List<LocalDate>,Boolean>();
        // Filter whole requests before pagination. Out-of-scope rows never contribute to a cursor or count.
        while (true) {
            var rows = jdbc.query("""
                    select w.id,w.request_code,w.status,w.version,min(d.work_date),max(d.work_date),count(*),
                        count(d.current_confirmation_no),count(*) filter(where t.effective_status='OVERDUE_CONFIRMATION'),
                        coalesce(sum(v.confirmed_seconds),0),array_agg(distinct d.work_date order by d.work_date) dates,
                        sum(extract(epoch from upper(d.requested_span)-lower(d.requested_span))),
                        sum(extract(epoch from upper(d.approved_span)-lower(d.approved_span)))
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
                    r.getInt(8),r.getInt(9),r.getBigDecimal(10),r.getBigDecimal(12),r.getBigDecimal(13),false),
                    dates(r,"dates")),employee,before,state,from,to);
            for (var row : rows) {
                before = row.summary().id();
                if (!visibility.computeIfAbsent(row.dates(),dates -> visible(actor,employee,dates))) continue;
                if (items.size()==limit) return new Page(items,items.getLast().id());
                var summary = row.summary();
                if (personal && workflow.canCancelSelf(actor,employee,summary.id(),summary.status(),row.dates())) {
                    summary = new Summary(summary.id(),summary.requestCode(),summary.status(),summary.version(),
                            summary.firstDate(),summary.lastDate(),summary.details(),summary.confirmed(),summary.overdue(),
                            summary.confirmedSeconds(),summary.requestedSeconds(),summary.approvedSeconds(),true);
                }
                items.add(summary);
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
        var actor = check(employee,id,username);
        var details = jdbc.query("""
                select d.*,t.deadline,coalesce(v.outcome_status,t.effective_status) as effective_status,c.id as calculation_id,c.exception_code,
                    lower(c.calculated_span) as calculated_start,upper(c.calculated_span) as calculated_end,
                    c.id is not null and not overtime_live_calculation(c.id) as stale,
                    exists(select from overtime_resignation_exceptions x where x.detail_id=d.id) as resignation_conflict,
                    v.id as confirmation_id,v.confirmed_start,v.confirmed_end,v.confirmed_seconds,
                    v.compensation_outcome,v.window_id as effective_window,
                    extract(epoch from upper(d.requested_span)-lower(d.requested_span)) requested_seconds,
                    extract(epoch from upper(d.approved_span)-lower(d.approved_span)) approved_seconds,
                    extract(epoch from upper(c.calculated_span)-lower(c.calculated_span)) calculated_seconds,
                    c.in_match_id is not null and c.out_match_id is not null as evidence_matched,
                    case when v.id is null then null when v.confirmed_seconds=0 then 'NONE'
                        when b.blocked or not overtime_live_calculation(v.calculation_id) then 'REVIEW_REQUIRED'
                        when v.compensation_outcome='PAID' and b.reversal_id is not null then 'PAYROLL_SOURCE_REVERSED'
                        when v.compensation_outcome='PAID' and b.posting_id is not null then 'PAYROLL_SOURCE_RECORDED'
                        when v.compensation_outcome='PAID' then 'PAYROLL_SOURCE_PENDING'
                        when b.credit_seconds=overtime_credit_net(d.id) then 'COMPENSATORY_RECORDED'
                        else 'COMPENSATORY_PENDING' end as compensation_state
                from overtime_request_details d
                left join overtime_confirmation_deadlines t on t.detail_id=d.id
                left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                left join overtime_benefit_sources b on b.confirmation_id=v.id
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
                r.getBigDecimal("confirmed_seconds"),r.getString("compensation_outcome"),r.getObject("effective_window",Long.class),
                r.getBigDecimal("requested_seconds"),r.getBigDecimal("approved_seconds"),r.getBigDecimal("calculated_seconds"),
                r.getBoolean("evidence_matched"),r.getString("compensation_state")),id);
        var issues = issues(id);
        var dates = details.stream().map(Detail::workDate).distinct().toList();
        return jdbc.queryForObject("""
                select w.request_code,w.requester_id,w.reason,w.status,w.version,w.submitted_at,
                    a.id,a.actor_id,a.decided_at,a.decision,a.reason,o.policy_id,p.revision_no,o.compensation_type
                from workflow_requests w join overtime_requests o on o.request_id=w.id
                join overtime_policies p on p.id=o.policy_id left join approval_decisions a on a.request_id=w.id
                where w.id=? and o.employee_id=?
                """,(r,n) -> {
            var status = status(r.getString(4));
            var requester = r.getLong(2);
            return new Request(id,employee,r.getString(1),requester,r.getString(3),status,
                    r.getLong(5),instant(r,"submitted_at"),r.getObject(7,Long.class),r.getObject(8,Long.class),
                    instant(r,"decided_at"),r.getString(10),r.getString(11),r.getLong(12),r.getInt(13),r.getString(14),
                    details,issues,workflow.canCancelSelf(actor,employee,id,status,dates),
                    workflow.canReview(actor.withoutSelfGrants(),employee,id,requester,status,dates));
        },id,employee);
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
