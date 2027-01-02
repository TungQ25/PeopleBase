package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.PeriodEvent;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ScheduleRef;

import java.time.LocalDate;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AttendancePeriodCoverageRepository {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;

    public List<PeriodEvent> events(long id) {
        return jdbc.query("""
                select action,actor_id,occurred_at,reason,(after_data->'values'->>'periodVersionId')::bigint,
                    after_data->'values'->>'previousState',after_data->'values'->>'state',
                    after_data->'values'->>'previousVersion',after_data->'values'->>'version'
                from audit_logs where entity_type='AttendancePeriod' and entity_id=?
                and action in ('ATTENDANCE_PERIOD_CREATED','ATTENDANCE_PERIOD_REVIEW_STARTED',
                               'ATTENDANCE_PERIOD_FINALIZED','ATTENDANCE_PERIOD_REOPENED','ATTENDANCE_PERIOD_RECONCILIATION_QUEUED')
                order by id
                """, (rs, i) -> new PeriodEvent(rs.getString(1), rs.getLong(2),
                rs.getObject(3, java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC),
                rs.getString(4), rs.getObject(5, Long.class),rs.getString(6),rs.getString(7),
                rs.getString(8),rs.getString(9)), id);
    }

    public record Day(long employeeId, LocalDate date, long scheduleId, Long assignmentId,
                      Long correctionId, Long inclusionId) {}

    // A correction owns the entire date, including an off-day. Do not require generated shifts.
    public List<Day> days(long cycle, LocalDate start, LocalDate end) {
        return jdbc.query("""
                with bounds as (select ?::bigint cycle, ?::date first_day, ?::date last_day),
                dates as (select first_day+n d from bounds, generate_series(0,last_day-first_day) n),
                base as (
                    select a.employee_id, d work_date, a.id assignment_id, a.schedule_id
                    from dates join employee_schedule_assignments a on a.effective_period @> d
                ), corrected as (
                    select c.* from current_schedule_source_corrections c, bounds
                    where c.work_date between first_day and last_day
                ), resolved as (
                    select employee_id, work_date, assignment_id, c.id correction_id,
                           coalesce(c.schedule_id,a.schedule_id) schedule_id
                    from base a full join corrected c using(employee_id,work_date)
                ), membership as (
                    select r.*, i.id inclusion_id, i.cycle_id
                    from resolved r left join attendance_cycle_schedules i
                      on i.schedule_id=r.schedule_id and i.effective_period @> r.work_date
                )
                select m.* from membership m, bounds b
                where m.cycle_id=b.cycle or (m.cycle_id is null and (
                    exists(select from membership x where x.employee_id=m.employee_id and x.cycle_id=b.cycle)
                    or exists(select from attendance_cycle_schedules s where s.cycle_id=b.cycle
                        and s.schedule_id=m.schedule_id and s.effective_period && daterange(first_day,last_day,'[]'))
                ))
                order by m.employee_id,m.work_date
                """, (rs, i) -> new Day(rs.getLong("employee_id"), rs.getObject("work_date", LocalDate.class),
                rs.getLong("schedule_id"), rs.getObject("assignment_id", Long.class),
                rs.getObject("correction_id", Long.class), rs.getObject("inclusion_id", Long.class)),
                cycle, start, end);
    }

    public void lockCycle(long cycle) {
        jdbc.queryForObject("select id from attendance_cycles where id=? for update", Long.class, cycle);
    }

    // A schedule change must not remove previously published employees or period issues from authorization.
    public List<Long> linkedEmployees(long period) {
        return jdbc.queryForList("""
                select employee_id from attendance_issues where period_id=?
                union
                select employee_id from attendance_version_results where period_id=?
                union
                select employee_id from attendance_finalized_days where period_id=?
                order by employee_id
                """, Long.class, period, period, period);
    }

    public void lockPublicationSources(long period) {
        jdbc.queryForList("""
                select v.id from attendance_period_versions v where v.period_id=? and not v.sealed
                order by v.id for update
                """, Long.class, period);
        jdbc.queryForList("""
                select w.id from payroll_periods w join attendance_periods p on p.period_span && w.period_span
                where p.id=? order by w.id for share of w
                """, Long.class, period);
    }

    public int capture(long period, long version) {
        return jdbc.update("""
                insert into attendance_finalized_days(period_version_id,period_id,cycle_id,employee_id,work_date,
                    schedule_id,inclusion_id,assignment_id,correction_id,settings_id,base_run_id,corrected_run_id)
                select ?,p.id,p.cycle_id,s.* from attendance_periods p
                cross join lateral attendance_publication_sources(p.id) s where p.id=?
                """, version, period);
    }

    public void lockReopenSources(long period) {
        jdbc.queryForList("""
                select v.id from attendance_period_versions v join attendance_periods p on p.id=v.period_id
                where p.id=? and v.version_no=p.current_finalized_version_no for update of v
                """, Long.class, period);
        jdbc.queryForList("""
                select w.id from payroll_periods w join attendance_periods p on w.period_span && p.period_span
                where p.id=? order by w.id for update of w
                """, Long.class, period);
        jdbc.queryForList("""
                select s.id from payroll_source_snapshots s join payroll_periods w on w.id=s.period_id
                join attendance_periods p on w.period_span && p.period_span
                where p.id=? order by s.id for update of s
                """, Long.class, period);
    }

    public boolean reopenBlocked(long period, long version) {
        // Migration fixtures may run legacy schema writers before applying V51; keep their conservative gate.
        boolean protocol=Boolean.TRUE.equals(jdbc.queryForObject("select to_regprocedure('payroll_snapshot_is_binding(bigint)') is not null",Boolean.class));
        String sql="""
                select not exists(select from attendance_finalized_days where period_version_id=?)
                    or exists(select from payroll_source_references where attendance_version_id=? and payroll_snapshot_is_binding(snapshot_id))
                    or %s
                    or exists(select from overtime_benefit_sources where period_id=?
                              and posting_id is not null and reversal_id is null)
                    or exists(select from payroll_periods w join attendance_periods p on w.period_span && p.period_span
                              where p.id=? and (w.status<>'OPEN' or exists(
                                  select from payroll_source_snapshots s where s.period_id=w.id and payroll_snapshot_is_binding(s.id))))
                """.formatted(kpiReferences.attendance("?"));
        if(!protocol) sql=sql.replace(" and payroll_snapshot_is_binding(snapshot_id)","").replace("payroll_snapshot_is_binding(s.id)","s.sealed");
        return Boolean.TRUE.equals(jdbc.queryForObject(sql,Boolean.class,version,version,version,period,period));
    }

    public void recordReopen(long period, int number, long actor, Instant at, String reason) {
        jdbc.update("""
                insert into attendance_period_reopens(period_id,version_no,reopened_by_id,reopened_at,reason)
                values (?,?,?,?,?)
                """, period, number, actor, Timestamp.from(at), reason);
    }

    public record ReopenedDay(long periodId, long versionId, long cycleId) {}

    // Called under the command's authority, employee and schedule locks. Never infer an
    // exception to the seal from the calendar date alone.
    public List<ReopenedDay> lockReopenedDay(long employee, LocalDate date) {
        return jdbc.query("""
                select p.id,v.id,p.cycle_id from attendance_finalized_days d
                join attendance_period_versions v on v.id=d.period_version_id and v.sealed
                join attendance_periods p on p.id=d.period_id and p.current_finalized_version_no=v.version_no
                join attendance_period_reopens r on r.period_id=p.id and r.version_no=v.version_no
                    and r.reopened_at>=v.finalized_at
                left join employee_schedule_assignments a on a.employee_id=d.employee_id
                    and a.effective_period @> d.work_date
                left join current_schedule_source_corrections c on c.employee_id=d.employee_id and c.work_date=d.work_date
                join attendance_cycle_schedules s on s.schedule_id=coalesce(c.schedule_id,a.schedule_id)
                    and s.cycle_id=p.cycle_id and s.effective_period @> d.work_date
                where d.employee_id=? and d.work_date=? and p.state in ('REOPENED','REVIEWING')
                order by p.id for update of p for share of s
                """, (rs, n) -> new ReopenedDay(rs.getLong(1), rs.getLong(2), rs.getLong(3)), employee, date);
    }

    public record OvertimeBlocker(long employeeId, LocalDate date) {}

    public List<OvertimeBlocker> overtimeBlockers(long period) {
        return jdbc.query("""
                select distinct d.employee_id, d.work_date from overtime_period_blockers b
                join overtime_request_details d on d.id=b.detail_id
                where b.period_id=? order by d.employee_id,d.work_date
                """, (rs, n) -> new OvertimeBlocker(rs.getLong(1), rs.getObject(2, LocalDate.class)), period);
    }

    public List<Long> blockingIssueIds(long period) {
        return jdbc.queryForList("""
                select id from attendance_issues where period_id=? and state='OPEN' and blocking order by id
                """, Long.class, period);
    }

    public List<ScheduleRef> schedules(Collection<Long> ids) {
        return jdbc.query("select id,name from work_schedules where id=any(cast(? as bigint[])) order by name,id",
                (rs,n)->new ScheduleRef(rs.getLong(1),rs.getString(2)),array(ids));
    }

    public Map<String,Long> blockingIssuesByCode(long period,Collection<Long> ids) {
        return jdbc.query("""
                select code,count(*) total from attendance_issues
                where state='OPEN' and blocking and (period_id=? or id=any(cast(? as bigint[])))
                group by code
                """,rs -> {
            var counts = new java.util.HashMap<String,Long>();
            while (rs.next()) counts.put(rs.getString("code"),rs.getLong("total"));
            return Map.copyOf(counts);
        },period,array(ids));
    }

    private String array(Collection<Long> ids) {
        return ids.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(",","{","}"));
    }
}
