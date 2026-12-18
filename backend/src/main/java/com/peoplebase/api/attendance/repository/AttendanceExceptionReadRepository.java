package com.peoplebase.api.attendance.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AttendanceExceptionReadRepository {
    private final NamedParameterJdbcTemplate sql;

    // Prefer the evidence as it existed on the original run, even if the log later moved.
    private static final String ISSUES = """
            with anchored as (
                select i.*,coalesce(b.work_date,c.work_date,receipt.work_date,rev.work_date,
                        s.work_date,old.work_date,missing.work_date,inv.work_date,raw.work_date) work_date,
                       coalesce(a.effective_period,p.period_span) scope
                from attendance_issues i
                left join attendance_calculation_runs b on b.id=i.calculation_run_id
                left join schedule_source_reconciliations c on c.id=i.source_reconciliation_run_id
                left join attendance_manual_log_receipts receipt on receipt.pending_issue_id=i.id
                left join attendance_manual_revision_days rev on rev.pending_issue_id=i.id
                left join scheduled_shifts s on s.id=i.scheduled_shift_id
                left join attendance_results old on old.id=i.result_id
                left join missing_attendance_requests m on m.request_id=i.missing_request_id
                left join scheduled_shifts missing on missing.id=m.scheduled_shift_id
                left join lateral (select min(v.work_date) work_date from schedule_source_invalidations v
                                   where v.issue_id=i.id) inv on true
                left join employee_schedule_assignments a on a.id=i.schedule_assignment_id
                left join attendance_periods p on p.id=i.period_id
                left join lateral (
                    select (l.event_at at time zone o.business_timezone)::date work_date
                    from attendance_logs l join organization_settings o
                      on o.effective_period @> (l.event_at at time zone o.business_timezone)::date
                    where l.id=i.log_id and o.approved_at<=:now order by o.id desc limit 1
                ) raw on b.id is null and c.id is null
                where %s
            ), scoped as (
                select *,case when work_date is not null then daterange(work_date,work_date,'[]')
                              else scope end as affected
                from anchored
            )
            """;

    private static final String EMPLOYEE_ISSUES = ISSUES.formatted("i.employee_id=:employee");
    private static final String DAILY_ISSUES = ISSUES.formatted("i.employee_id in (:employees)");
    private static final String DAILY_FILTER = """
            where i.affected @> cast(:day as date)
                and (cast(:code as text) is null or i.code=:code)
                and (cast(:blocking as boolean) is null or (i.state='OPEN' and i.blocking)=:blocking)
            """;

    public long dailyCount(Map<String,Object> args) {
        return sql.queryForObject(DAILY_ISSUES + "select count(*) from scoped i " + DAILY_FILTER,args,Long.class);
    }

    public List<Map<String,Object>> dailySearch(Map<String,Object> args) {
        return sql.queryForList(DAILY_ISSUES + """
                select i.*,cast(:day as date) anchor,e.employee_code,e.first_name || ' ' || e.last_name employee_name,
                    coalesce(s.slot,b.slot,c.slot,miss.slot) slot
                from scoped i join employees e on e.id=i.employee_id
                left join scheduled_shifts s on s.id=i.scheduled_shift_id
                left join attendance_calculation_results b on b.id=i.calculation_result_id
                left join schedule_source_reconciliation_results c on c.id=i.source_reconciliation_result_id
                left join missing_attendance_requests m on m.request_id=i.missing_request_id
                left join scheduled_shifts miss on miss.id=m.scheduled_shift_id
                """ + DAILY_FILTER + " order by i.created_at desc,i.id desc limit :limit offset :offset",args);
    }

    public boolean pendingAcceptanceSource(long employee, LocalDate day, java.time.Instant now) {
        return Boolean.TRUE.equals(sql.queryForObject(EMPLOYEE_ISSUES + """
                select exists(select from scoped i where i.affected @> cast(:day as date) and i.state='OPEN' and i.blocking
                    and i.code in ('PENDING_MISSING_ATTENDANCE','PENDING_CORRECTION','LEAVE_ATTENDANCE_CONFLICT',
                        'ATTENDANCE_CYCLE_CONFIGURATION_ISSUE','ATTENDANCE_CALCULATION_PENDING'))
                """,Map.of("employee",employee,"day",day,"now",java.sql.Timestamp.from(now)),Boolean.class));
    }

    public Map<String,Long> incompleteIssues(long employee, LocalDate day) {
        return sql.query("""
                select v.issue_id,coalesce(b.slot,c.slot) slot
                from reviewable_attendance_issues v
                left join attendance_calculation_results b on v.source_type='BASE' and b.id=v.result_id
                left join schedule_source_reconciliation_results c on v.source_type='CORRECTED' and c.id=v.result_id
                where v.employee_id=:employee and v.work_date=:day and v.code='INCOMPLETE'
                order by v.issue_id
                """,Map.of("employee",employee,"day",day),rs -> {
            Map<String,Long> result = new java.util.HashMap<>();
            while (rs.next()) result.put(rs.getString("slot"),rs.getLong("issue_id"));
            return Map.copyOf(result);
        });
    }

    public record DailyIssue(long id, long employeeId, String slot, String state, boolean blocking) {}

    public List<DailyIssue> dailyIssues(Map<String,Object> args) {
        return sql.query(DAILY_ISSUES + """
                select i.id,i.employee_id,i.state,i.blocking,coalesce(s.slot,b.slot,c.slot) slot
                from scoped i
                left join scheduled_shifts s on s.id=i.scheduled_shift_id
                left join attendance_calculation_results b on b.id=i.calculation_result_id
                left join schedule_source_reconciliation_results c on c.id=i.source_reconciliation_result_id
                where i.affected @> cast(:day as date)
                order by i.id
                """, args, (rs,n) -> new DailyIssue(rs.getLong("id"),rs.getLong("employee_id"),rs.getString("slot"),
                        rs.getString("state"),rs.getBoolean("blocking")));
    }

    private static final String FILTER = """
            from scoped where affected && daterange(:from,:to,'[)')
              and (cast(:code as text) is null or code=:code)
              and (cast(:state as text) is null or state=:state)
            """;

    public List<Map<String,Object>> openIssues(Map<String,Object> args) {
        return sql.queryForList(EMPLOYEE_ISSUES + """
                select id,code,blocking,state,log_id,details,
                       greatest(lower(affected),:from) first_day,least(upper(affected),:to) until_day from scoped
                where state='OPEN' and blocking and affected && daterange(:from,:to,'[)') order by id
                """, args);
    }

    public long count(Map<String,Object> args) {
        return sql.queryForObject(EMPLOYEE_ISSUES + "select count(*) " + FILTER, args, Long.class);
    }

    public List<Map<String,Object>> search(Map<String,Object> args) {
        return sql.queryForList(EMPLOYEE_ISSUES + "select *,greatest(lower(affected),:from) as anchor " + FILTER
                + " order by anchor desc,id desc limit :limit offset :offset", args);
    }

    public Map<String,Object> history(Map<String,Object> args) {
        var rows = sql.queryForList(EMPLOYEE_ISSUES + """
                select i.*,coalesce(cast(:day as date),lower(i.affected)) anchor,
                       b.run_id resolved_base,c.run_id resolved_corrected,
                       coalesce(i.period_id,review.period_id) review_period
                from scoped i
                left join attendance_calculation_resolutions b on b.issue_id=i.id
                left join schedule_source_reconciliation_resolutions c on c.issue_id=i.id
                left join lateral (
                    select p.id period_id from audit_logs a join attendance_periods p
                        on p.id::text=a.after_data->'values'->>'periodId'
                    where a.entity_type='AttendanceIssue' and a.entity_id=i.id and a.action=i.resolution
                      and a.actor_id=i.resolved_by_id and a.occurred_at=i.resolved_at at time zone 'UTC'
                    order by a.id desc limit 1
                ) review on true
                where i.id=:issue and i.affected @> coalesce(cast(:day as date),lower(i.affected))
                """, args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String,Object> period(long id) {
        var rows = sql.queryForList("""
                select state,start_date,end_date,cycle_id from attendance_periods where id=:period
                """, Map.of("period", id));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<Map<String,Object>> days(Map<String,Object> args) {
        return sql.queryForList(EMPLOYEE_ISSUES + """
                , days as (
                    select cast(:from as date)+n work_date
                    from generate_series(0,cast(:to as date)-cast(:from as date)-1) n
                ), scheduled as (
                    select d.work_date,coalesce(c.schedule_id,a.schedule_id) schedule_id
                    from days d
                    left join employee_schedule_assignments a on a.employee_id=:employee and a.effective_period @> d.work_date
                    left join current_schedule_source_corrections c on c.employee_id=:employee and c.work_date=d.work_date
                )
                select d.work_date,cs.cycle_id,
                    (select count(*) from current_attendance_calculations b
                        where b.employee_id=:employee and b.work_date=d.work_date)
                    + (select count(*) from current_schedule_source_reconciliations c
                        where c.employee_id=:employee and c.work_date=d.work_date) current_count,
                    (exists(select from attendance_calculation_runs b
                        where b.employee_id=:employee and b.work_date=d.work_date)
                     or exists(select from schedule_source_reconciliations c
                        where c.employee_id=:employee and c.work_date=d.work_date)) has_history,
                    exists(select from work_schedule_days w where w.schedule_id=d.schedule_id
                        and w.weekday=extract(isodow from d.work_date)) as expected,
                    exists(select from overtime_period_blockers b join overtime_request_details ot on ot.id=b.detail_id
                        where b.period_id=:period and ot.employee_id=:employee and ot.work_date=d.work_date) as ot_blocked,
                    exists(select from attendance_leave_matches l where l.employee_id=:employee and l.work_date=d.work_date)
                        as leave_conflict,
                    (select string_agg(i.id::text,',' order by i.id) from scoped i where i.state='OPEN' and i.blocking
                        and i.affected @> d.work_date and (i.period_id is null or i.period_id=:period)) issue_ids
                from scheduled d left join attendance_cycle_schedules cs on cs.schedule_id=d.schedule_id
                    and cs.effective_period @> d.work_date
                where cs.cycle_id=:cycle or (cs.id is null and (d.schedule_id is not null
                        or exists(select from scoped i where i.state='OPEN' and i.blocking and i.period_id is null
                            and i.affected @> d.work_date)))
                    or exists(select from scoped i where i.period_id=:period and i.affected @> d.work_date)
                order by d.work_date
                """, args);
    }

    public boolean hasEvidence(long employee, LocalDate day, String zone) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from attendance_day_inputs(:employee,:day,:zone))
                    or exists(select from scheduled_shifts where employee_id=:employee and work_date=:day)
                """, Map.of("employee",employee,"day",day,"zone",zone), Boolean.class));
    }
}
