package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.ManagementShift;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.SourceType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/** Read projections only; table names below come exclusively from the fixed SourceType enum. */
@Repository
public class AttendanceReadRepository {
    private final NamedParameterJdbcTemplate sql;

    public AttendanceReadRepository(JdbcTemplate jdbc) {
        sql = new NamedParameterJdbcTemplate(jdbc);
    }

    private static final String INPUTS =
            """
with days as (select cast(d as date) work_date from generate_series(cast(:from as date),cast(:to as date)-1,interval '1 day') d),
inputs as (select d.work_date,s.id settings_id,s.business_timezone,i.* from days d
    join organization_settings s on s.effective_period @> d.work_date and s.approved_at<=:now
    cross join lateral attendance_day_inputs(:employee,d.work_date,s.business_timezone) i)
""";
    private static final String LOG_FIELDS =
            """
select i.*,l.source,l.missing_request_id,coalesce(v.revision_no,0) revision_no,coalesce(v.actor_id,l.actor_id) actor_id,
    coalesce(v.recorded_at,l.recorded_at) recorded_at,case when v.id is null then l.reason else v.reason end reason,
    case when v.id is null then l.evidence_asset_id else v.evidence_asset_id end evidence_asset_id,
    coalesce(c.work_date,case when v.id is null then coalesce(receipt.work_date,self.work_date) end) pin_date,
    coalesce(pd.organization_settings_id,case when v.id is null then coalesce(receipt.organization_settings_id,self.organization_settings_id) end) pin_settings_id,
    coalesce(pd.business_timezone,case when v.id is null then coalesce(receipt.business_timezone,self.business_timezone) end) pin_timezone
from inputs i join attendance_logs l on l.id=i.log_id left join attendance_log_revisions v on v.id=i.log_revision_id
    left join attendance_manual_revision_commands c on c.revision_id=v.id
    left join attendance_manual_revision_days pd on pd.revision_id=c.revision_id and pd.work_date=c.work_date
    left join attendance_manual_log_receipts receipt on receipt.log_id=l.id
    left join attendance_self_log_receipts self on self.log_id=l.id
""";

    public List<Map<String, Object>> settings(LocalDate date, Instant now) {
        return sql.queryForList(
                "select id,business_timezone from organization_settings where effective_period @>"
                        + " cast(:date as date) and approved_at<=:now",
                Map.of("date", date, "now", Timestamp.from(now)));
    }

    public List<LocalDate> datesFor(Instant at, Instant now) {
        return sql.queryForList(
                """
select distinct (cast(:at as timestamptz) at time zone business_timezone)::date from organization_settings
where effective_period @> (cast(:at as timestamptz) at time zone business_timezone)::date and approved_at<=:now order by 1
""",
                Map.of("at", Timestamp.from(at), "now", Timestamp.from(now)),
                LocalDate.class);
    }

    public long logCount(Map<String, Object> args) {
        return sql.queryForObject(INPUTS + "select count(*) from inputs", args, Long.class);
    }

    public List<LocalDate> logDates(Map<String, Object> args) {
        return sql.queryForList(
                INPUTS
                        + """
select distinct (i.event_at at time zone i.business_timezone)::date from inputs i
union select c.work_date from inputs i join attendance_manual_revision_commands c on c.revision_id=i.log_revision_id
""",
                args,
                LocalDate.class);
    }

    public List<Map<String, Object>> logs(Map<String, Object> args) {
        return sql.queryForList(
                INPUTS
                        + LOG_FIELDS
                        + " order by i.work_date,i.event_at,i.log_id limit :limit offset :offset",
                args);
    }

    public Map<String, Object> raw(Long employee, Long log) {
        var rows =
                sql.queryForList(
                        """
select l.id,l.employee_id,l.source,l.event_type,l.event_at,l.actor_id,l.recorded_at,l.reason,l.evidence_asset_id,l.missing_request_id,
    coalesce(r.work_date,s.work_date) pin_date,coalesce(r.organization_settings_id,s.organization_settings_id) pin_settings_id,coalesce(r.business_timezone,s.business_timezone) pin_timezone,
    exists(select 1 from attendance_issues i where i.log_id=l.id and i.state='RESOLVED' and i.resolution='ATTENDANCE_CORRECTION') excluded
from attendance_logs l left join attendance_manual_log_receipts r on r.log_id=l.id
 left join attendance_self_log_receipts s on s.log_id=l.id where l.id=:log and l.employee_id=:employee
""",
                        Map.of("employee", employee, "log", log));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static final String REVISIONS =
            """
select v.*,coalesce(c.previous_event_at,prev.event_at,raw.event_at) previous_event_at,
    c.work_date pin_date,d.organization_settings_id pin_settings_id,d.business_timezone pin_timezone
from attendance_log_revisions v left join attendance_manual_revision_commands c on c.revision_id=v.id
    join attendance_logs raw on raw.id=v.log_id
    left join attendance_log_revisions prev on prev.log_id=v.log_id and prev.revision_no=v.revision_no-1
    left join attendance_manual_revision_days d on d.revision_id=c.revision_id and d.work_date=c.work_date where v.log_id=:log
""";

    public List<Map<String, Object>> revisions(Long log, int size, long offset) {
        return sql.queryForList(
                REVISIONS + " order by v.revision_no limit :limit offset :offset",
                Map.of("log", log, "limit", size, "offset", offset));
    }

    public Map<String, Object> latestRevision(Long log) {
        var rows =
                sql.queryForList(
                        REVISIONS + " order by v.revision_no desc limit 1", Map.of("log", log));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public long revisionCount(Long log) {
        return sql.queryForObject(
                "select count(*) from attendance_log_revisions where log_id=:log",
                Map.of("log", log),
                Long.class);
    }

    public List<Map<String, Object>> publishedDay(Long employee, LocalDate day) {
        return sql.queryForList("""
                select p.id period_id,p.state,v.version_no,d.schedule_id,d.base_run_id,d.corrected_run_id
                from attendance_finalized_days d
                join attendance_period_versions v on v.id=d.period_version_id and v.sealed
                join attendance_periods p on p.id=d.period_id and p.state='FINALIZED' and p.current_finalized_version_no=v.version_no
                where d.employee_id=:employee and d.work_date=:day
                """, Map.of("employee",employee,"day",day));
    }

    public Map<String, Object> managementPeriod(long cycle, LocalDate day) {
        var rows = sql.queryForList("""
                select id period_id,state,current_finalized_version_no version_no
                from attendance_periods where cycle_id=:cycle and period_span @> cast(:day as date)
                """, Map.of("cycle",cycle,"day",day));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public String scheduleName(Long schedule) {
        return sql.queryForObject("select name from work_schedules where id=:id", Map.of("id",schedule), String.class);
    }

    public ManagementShift managementShift(String slot, Long revision) {
        return sql.queryForObject("""
                select start_time,end_time,late_grace_minutes,early_grace_minutes from shift_revisions where id=:id
                """, Map.of("id",revision), (rs,n) -> new ManagementShift(slot,rs.getObject(1,LocalTime.class),
                rs.getObject(2,LocalTime.class),rs.getObject(3,Short.class),rs.getObject(4,Short.class)));
    }

    public List<LocalDate> logHistoryDates(Long log, Instant now) {
        return sql.queryForList(
                """
select work_date from attendance_manual_revision_required_days(:log,null::date,null::date) where work_date is not null
union select (v.event_at at time zone s.business_timezone)::date from attendance_log_revisions v join organization_settings s
    on s.effective_period @> (v.event_at at time zone s.business_timezone)::date and s.approved_at<=:now where v.log_id=:log
union select c.from_work_date from attendance_manual_revision_commands c where c.log_id=:log
""",
                Map.of("log", log, "now", Timestamp.from(now)),
                LocalDate.class);
    }

    private static final String RUNS =
            """
select 'BASE' source_type,id,work_date,0 source_revision_no,revision_no run_revision_no from attendance_calculation_runs where employee_id=:employee and work_date>=:from and work_date<:to
union all select 'CORRECTED' source_type,r.id,r.work_date,c.revision_no source_revision_no,r.revision_no run_revision_no
from schedule_source_reconciliations r join schedule_source_corrections c on c.id=r.correction_id where r.employee_id=:employee and r.work_date>=:from and r.work_date<:to
""";

    public long runCount(Map<String, Object> args) {
        return sql.queryForObject("select count(*) from (" + RUNS + ") r", args, Long.class);
    }

    public List<Map<String, Object>> runs(Map<String, Object> args) {
        return sql.queryForList(
                "select * from ("
                        + RUNS
                        + ") r order by work_date desc,source_revision_no desc,run_revision_no"
                        + " desc,source_type,id desc limit :limit offset :offset",
                args);
    }

    public List<Map<String, Object>> current(Long employee, LocalDate date) {
        return sql.queryForList(
                """
select 'BASE' source_type,id from current_attendance_calculations where employee_id=:employee and work_date=:date
union all select 'CORRECTED' source_type,id from current_schedule_source_reconciliations where employee_id=:employee and work_date=:date
""",
                Map.of("employee", employee, "date", date));
    }

    public Map<String, Object> run(Long employee, SourceType source, Long id) {
        String query =
                source == SourceType.BASE
                        ? """
select r.id,r.employee_id,r.work_date,r.revision_no,r.organization_settings_id,r.business_timezone,r.schedule_id,r.policy_id,r.actor_id,r.reason,
    r.created_at,r.evaluated_at,null::bigint correction_id,0 source_revision_no from attendance_calculation_runs r where r.employee_id=:employee and r.id=:id
"""
                        : """
select r.id,r.employee_id,r.work_date,r.revision_no,c.organization_settings_id,c.business_timezone,c.schedule_id,r.policy_id,r.actor_id,r.reason,
    r.created_at,r.created_at evaluated_at,r.correction_id,c.revision_no source_revision_no from schedule_source_reconciliations r join schedule_source_corrections c on c.id=r.correction_id
where r.employee_id=:employee and r.id=:id
""";
        var rows = sql.queryForList(query, Map.of("employee", employee, "id", id));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Long currentCorrection(Long employee, LocalDate date) {
        var rows =
                sql.queryForList(
                        "select id from current_schedule_source_corrections where"
                                + " employee_id=:employee and work_date=:date",
                        Map.of("employee", employee, "date", date),
                        Long.class);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<Map<String, Object>> runIssues(SourceType source, Long id) {
        return sql.queryForList(
                "select id,code,blocking,state,log_id,details from attendance_issues where "
                        + (source == SourceType.BASE
                                ? "calculation_run_id"
                                : "source_reconciliation_run_id")
                        + "=:id order by id",
                Map.of("id", id));
    }

    public List<Long> resolutions(SourceType source, Long id) {
        return sql.queryForList(
                "select issue_id from "
                        + (source == SourceType.BASE
                                ? "attendance_calculation_resolutions"
                                : "schedule_source_reconciliation_resolutions")
                        + " where run_id=:id order by issue_id",
                Map.of("id", id),
                Long.class);
    }

    public Map<String, Object> lastAttempt(Long employee, LocalDate date) {
        var rows =
                sql.queryForList(
                        """
select * from (
    select r.log_id,null::bigint revision_id,r.status,r.pending_code,l.recorded_at from attendance_manual_log_receipts r join attendance_logs l on l.id=r.log_id
        where r.employee_id=:employee and r.work_date=:date
    union all select v.log_id,v.id revision_id,d.status,d.pending_code,v.recorded_at from attendance_manual_revision_days d
        join attendance_log_revisions v on v.id=d.revision_id where d.employee_id=:employee and d.work_date=:date
    union all select r.log_id,null::bigint,r.status,r.pending_code,l.recorded_at from attendance_self_calculation_receipts r
        join attendance_logs l on l.id=r.log_id where r.employee_id=:employee and r.work_date=:date
) attempts order by recorded_at desc,revision_id desc nulls last,log_id desc limit 1
""",
                        Map.of("employee", employee, "date", date));
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
