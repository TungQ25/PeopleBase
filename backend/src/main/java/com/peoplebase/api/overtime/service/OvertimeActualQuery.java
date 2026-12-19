package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.EmployeeLabel;
import com.peoplebase.api.overtime.enums.OvertimeCompensationType;
import com.peoplebase.api.overtime.service.OvertimeRequestService.Header;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import static com.peoplebase.api.overtime.service.OvertimeManagementQuery.normalized;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class OvertimeActualQuery {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final OvertimeManagementQuery management;
    private final OvertimeApprovalAuthority authority;
    private final OvertimeCalculationService calculations;
    private final OvertimeConfirmationService confirmations;
    private final Clock clock;

    private static final String LINES = """
            select d.id,d.detail_no,d.work_date,d.business_timezone,d.employee_id,d.request_id,
                w.request_code,w.status request_status,w.requester_id,w.reason,w.version,o.compensation_type,o.policy_id,
                lower(d.approved_span) approved_start,upper(d.approved_span) approved_end,
                upper(d.approved_span)+make_interval(mins=>p.confirmation_deadline_minutes) deadline,
                coalesce(v.outcome_status,t.effective_status,d.confirmation_status) detail_status,
                d.current_confirmation_no,d.last_confirmation_no,
                c.id calculation_id,c.attendance_run_id,lower(c.calculated_span) calculated_start,
                upper(c.calculated_span) calculated_end,c.exception_code,
                extract(epoch from upper(c.calculated_span)-lower(c.calculated_span)) calculated_seconds,
                c.id is not null and not overtime_live_calculation(c.id) stale,
                mi.event_at evidence_start,mo.event_at evidence_end,
                extract(epoch from (mo.event_at-mi.event_at)-(upper(c.calculated_span)-lower(c.calculated_span))) outside_seconds,
                array(select distinct line.work_date from overtime_request_details line where line.request_id=d.request_id
                      order by line.work_date) dates
            from overtime_request_details d join workflow_requests w on w.id=d.request_id
            join overtime_requests o on o.request_id=w.id join overtime_policies p on p.id=d.policy_id
            left join overtime_confirmation_deadlines t on t.detail_id=d.id
            left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
            left join lateral (
                select x.* from overtime_calculations x where x.detail_id=d.id and (v.id is null or x.id=v.calculation_id)
                order by overtime_live_calculation(x.id) desc,x.id desc limit 1
            ) c on true
            left join attendance_log_matches mi on mi.id=c.in_match_id
            left join attendance_log_matches mo on mo.id=c.out_match_id
            where d.approved_span is not null and w.status in ('APPROVED','COMPLETED')
            """;
    private record Candidate(long employee,Header header,ActualLine line,Long attendanceRun,List<LocalDate> dates) {}

    public QueuePage queue(QueueFilter filter,String username) {
        var actor = management.viewer(username);
        var people = new HashMap<Long,EmployeeLabel>();
        var requests = new HashMap<Long,Boolean>();
        int limit = filter.limit()==null ? 20 : filter.limit();
        var term = normalized(filter.search());
        var cursor = filter.beforeId();
        var items = new ArrayList<QueueRow>();
        while (true) {
            var batch = jdbc.query(LINES + """
                    and d.id < coalesce(cast(? as bigint),9223372036854775807)
                    and d.work_date=coalesce(cast(? as date),d.work_date)
                    and (cast(? as text) is null or coalesce(v.outcome_status,t.effective_status,d.confirmation_status)=?)
                    order by d.id desc limit 100
                    """,this::candidate,cursor,filter.workDate(),Objects.toString(filter.confirmation(),null),
                    Objects.toString(filter.confirmation(),null));
            for (var row : batch) {
                cursor = row.line().detailId();
                if (!requests.computeIfAbsent(row.line().requestId(),
                        id -> allowed(() -> authority.view(actor,row.employee(),row.dates())))) continue;
                var person = people.computeIfAbsent(row.employee(),id -> management.label(actor,id));
                if (!normalized(row.line().requestCode()).contains(term) && !normalized(person.code()).contains(term)
                        && !normalized(person.name()).contains(term)) continue;
                if (items.size()==limit) return new QueuePage(items,items.getLast().line().detailId());
                items.add(view(row,person,actor));
            }
            if (batch.size()<100) return new QueuePage(items,null);
        }
    }

    public Actual detail(long employee,long request,long detail,String username) {
        var actor = management.viewer(username);
        authority.view(actor,employee,List.of());
        var candidate = jdbc.query(LINES+" and d.employee_id=? and d.request_id=? and d.id=?",
                this::candidate,employee,request,detail).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khoảng tăng ca đã duyệt."));
        authority.view(actor,employee,candidate.dates());
        var line = candidate.line();
        var current = line.currentVersion();
        var source = line.calculation();
        var now = clock.instant();
        var periods = jdbc.queryForList("""
                select p.state from attendance_periods p join attendance_cycle_schedules s on s.cycle_id=p.cycle_id
                join overtime_request_details d on d.schedule_id=s.schedule_id and s.effective_period @> d.work_date
                where d.id=? and p.period_span @> d.work_date
                """,String.class,detail);
        var periodState = periods.size()==1 ? periods.getFirst() : null;
        boolean openPeriod = periodState!=null && !"FINALIZED".equals(periodState);
        boolean closed = periods.contains("FINALIZED");
        boolean started = "APPROVED".equals(candidate.header().status()) && !now.isBefore(line.approved().end());
        boolean reviewable = started && current==null;
        Long run = reviewable && !closed ? currentRun(detail) : null;
        boolean canCalculate = run!=null && (source==null || !run.equals(candidate.attendanceRun()))
                && allowed(() -> authority.calculate(actor,employee,line.workDate()));
        boolean canConfirm = reviewable && openPeriod && source!=null && run!=null && run.equals(candidate.attendanceRun())
                && !source.stale() && allowed(() -> authority.confirm(actor,employee,candidate.header(),line.workDate(),false));
        boolean blocked = current!=null && (source==null || !confirmations.canReopenSource(detail,current,source.id()));
        boolean canUnconfirm = "APPROVED".equals(candidate.header().status()) && current!=null && openPeriod && !blocked
                && allowed(() -> authority.confirm(actor,employee,candidate.header(),line.workDate(),true));
        boolean credit = Boolean.TRUE.equals(jdbc.queryForObject(
                "select overtime_credit_net(?)<>0",Boolean.class,detail));
        return new Actual(view(candidate,management.label(actor,employee),actor),now,periodState,blocked,credit,
                canCalculate,canConfirm,canUnconfirm,versions(detail));
    }

    private QueueRow view(Candidate candidate,EmployeeLabel person,Access actor) {
        var line = candidate.line();
        var calculation = line.calculation();
        if (calculation!=null && calculation.evidence()!=null &&
                !(auth.canEmployee(actor,"attendance.view","attendance.view_protected",person.id(),actor.date())
                  && auth.canEmployee(actor,"attendance.view","attendance.view_protected",person.id(),line.workDate()))) {
            calculation = new Calculation(calculation.id(),calculation.interval(),calculation.seconds(),calculation.stale(),
                    calculation.evidenceMatched(),null,null,calculation.exceptionCode());
            line = new ActualLine(line.requestId(),line.requestCode(),line.detailId(),line.detailNo(),line.workDate(),line.timezone(),
                    line.status(),line.approved(),calculation,line.deadline(),line.lastVersion(),line.currentVersion());
        }
        return new QueueRow(person,line);
    }

    private Candidate candidate(ResultSet row,int ignored) throws SQLException {
        var refs = Arrays.stream((java.sql.Date[])row.getArray("dates").getArray()).map(java.sql.Date::toLocalDate).toList();
        var header = new Header(row.getString("request_code"),row.getString("reason"),
                OvertimeCompensationType.valueOf(row.getString("compensation_type")),row.getLong("policy_id"),
                row.getLong("requester_id"),row.getLong("version"),row.getString("request_status"));
        var evidence = interval(row,"evidence_start","evidence_end");
        var calculationId = row.getObject("calculation_id",Long.class);
        var calculation = calculationId==null ? null : new Calculation(calculationId,interval(row,"calculated_start","calculated_end"),
                row.getBigDecimal("calculated_seconds"),row.getBoolean("stale"),evidence!=null,evidence,
                row.getBigDecimal("outside_seconds"),row.getString("exception_code"));
        var line = new ActualLine(row.getLong("request_id"),header.code(),row.getLong("id"),row.getInt("detail_no"),
                row.getObject("work_date",LocalDate.class),row.getString("business_timezone"),row.getString("detail_status"),
                interval(row,"approved_start","approved_end"),calculation,instant(row,"deadline"),row.getInt("last_confirmation_no"),
                row.getObject("current_confirmation_no",Integer.class));
        return new Candidate(row.getLong("employee_id"),header,line,row.getObject("attendance_run_id",Long.class),refs);
    }

    private List<Version> versions(long detail) {
        return jdbc.query("""
                select v.version_no,v.outcome_status,lower(v.approved_period) approved_start,upper(v.approved_period) approved_end,
                    lower(v.calculated_period) calculated_start,upper(v.calculated_period) calculated_end,
                    extract(epoch from upper(v.calculated_period)-lower(v.calculated_period)) calculated_seconds,
                    v.confirmed_start,v.confirmed_end,v.confirmed_seconds,v.calculation_id,v.adjustment_asset_id is not null adjusted,
                    v.confirmed_by_id,v.confirmed_at,v.reason,u.actor_id reopened_by,u.occurred_at,u.reason reopen_reason
                from overtime_confirmation_versions v left join overtime_unconfirmation_events u
                    on u.detail_id=v.detail_id and u.confirmation_no=v.version_no
                where v.detail_id=? order by v.version_no desc
                """,(r,n)->new Version(r.getInt("version_no"),r.getString("outcome_status"),interval(r,"approved_start","approved_end"),
                interval(r,"calculated_start","calculated_end"),r.getBigDecimal("calculated_seconds"),interval(r,"confirmed_start","confirmed_end"),
                r.getBigDecimal("confirmed_seconds"),r.getObject("calculation_id",Long.class),r.getBoolean("adjusted"),
                r.getLong("confirmed_by_id"),instant(r,"confirmed_at"),r.getString("reason"),r.getObject("reopened_by",Long.class),
                instant(r,"occurred_at"),r.getString("reopen_reason")),detail);
    }

    private Long currentRun(long detail) {
        try {
            return calculations.current(detail);
        } catch (ConflictException unavailable) {
            return null;
        }
    }

    private boolean allowed(Runnable check) {
        try {
            check.run();
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private static Interval interval(ResultSet row,String start,String end) throws SQLException {
        var first = instant(row,start);
        var last = instant(row,end);
        return first==null || last==null ? null : new Interval(first,last);
    }

    private static Instant instant(ResultSet row,String name) throws SQLException {
        var value = row.getTimestamp(name);
        return value==null ? null : value.toInstant();
    }
}
