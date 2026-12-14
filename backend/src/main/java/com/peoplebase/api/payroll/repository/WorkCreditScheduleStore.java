package com.peoplebase.api.payroll.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkCreditScheduleStore {
    private final JdbcTemplate jdbc;

    public record Slot(String slot, long shiftId, Long revisionId, Integer revisionNo,
                       LocalTime start, LocalTime end, Long scheduledShiftId) {}

    public record Row(LocalDate date, Long assignmentId, Long scheduleId, Long inclusionId,
                      Long settingsId, String timezone, Long calendarId, String calendarType,
                      int calendarRevision, Long correctionId, int correctionRevision,
                      boolean configurationIssue, boolean mismatch, Slot slot) {}

    // Resolve the whole payroll month, independently of join dates and generated attendance rows.
    public List<Row> read(long employee, LocalDate start, LocalDate endExclusive, Instant at) {
        return jdbc.query("""
                with dates as (
                    select ?::bigint employee_id, ?::date+n d
                    from generate_series(0,?::date-?::date-1) n
                ), days as (
                    select x.*,a.id assignment_id,coalesce(c.schedule_id,a.schedule_id) schedule_id,
                           c.id correction_id,coalesce(c.revision_no,0) correction_revision,
                           c.cycle_inclusion_id pinned_inclusion,o.id settings_id,o.business_timezone,
                           case when c.id is not null then c.calendar_day_id
                                when coalesce(adj.active,true) then h.id end calendar_id,
                           case when c.id is not null then c.calendar_type
                                when coalesce(adj.active,true) then coalesce(adj.day_type,h.day_type) end calendar_type,
                           coalesce(c.calendar_revision_no,adj.revision_no,0) calendar_revision,
                           exists(select from attendance_issues i where i.schedule_assignment_id=a.id
                               and i.code='ATTENDANCE_CYCLE_CONFIGURATION_ISSUE'
                               and i.blocking and i.state='OPEN') configuration_issue
                    from dates x
                    left join employee_schedule_assignments a on a.employee_id=x.employee_id and a.effective_period @> x.d
                    left join current_schedule_source_corrections c on c.employee_id=x.employee_id and c.work_date=x.d
                    left join organization_settings o on o.effective_period @> x.d and o.approved_at<=?
                        and (c.id is null or (o.id=c.organization_settings_id and o.business_timezone=c.business_timezone))
                    left join work_calendar_days h on h.calendar_date=x.d
                    left join lateral (select revision_no,active,day_type from work_calendar_adjustments
                        where calendar_day_id=h.id order by revision_no desc limit 1) adj on true
                )
                select d.*,i.id inclusion_id,s.slot,s.shift_id,r.id revision_id,r.revision_no,r.start_time,r.end_time,
                       b.id stored_id,
                       (b.id is not null and (b.schedule_assignment_id is distinct from d.assignment_id
                         or b.shift_revision_id is distinct from r.id or b.organization_settings_id is distinct from d.settings_id
                         or b.calendar_day_id is distinct from d.calendar_id or b.business_timezone is distinct from d.business_timezone))
                       or exists(select from scheduled_shifts extra where d.correction_id is null
                           and extra.employee_id=d.employee_id and extra.work_date=d.d
                           and not exists(select from work_schedule_days w where w.schedule_id=d.schedule_id
                               and w.weekday=extract(isodow from d.d) and w.slot=extra.slot)) mismatch
                from days d
                left join attendance_cycle_schedules i on i.schedule_id=d.schedule_id and i.effective_period @> d.d
                    and (d.correction_id is null or i.id=d.pinned_inclusion)
                left join lateral (
                    select w.slot,w.shift_id,null::bigint pinned_revision from work_schedule_days w
                    where d.correction_id is null and w.schedule_id=d.schedule_id and w.weekday=extract(isodow from d.d)
                    union all
                    select z.slot,z.shift_id,z.shift_revision_id from schedule_source_correction_slots z
                    where z.correction_id=d.correction_id
                ) s on true
                left join shift_revisions r on r.shift_id=s.shift_id and r.effective_period @> d.d
                    and (s.pinned_revision is null or r.id=s.pinned_revision)
                left join lateral (select * from scheduled_shifts b where d.correction_id is null
                    and b.employee_id=d.employee_id and b.work_date=d.d and b.slot=s.slot
                    order by b.revision_no desc limit 1) b on true
                order by d.d,r.start_time,s.slot
                """, (rs, n) -> new Row(rs.getObject("d", LocalDate.class),
                rs.getObject("assignment_id", Long.class), rs.getObject("schedule_id", Long.class),
                rs.getObject("inclusion_id", Long.class), rs.getObject("settings_id", Long.class),
                rs.getString("business_timezone"), rs.getObject("calendar_id", Long.class),
                rs.getString("calendar_type"), rs.getInt("calendar_revision"), rs.getObject("correction_id", Long.class),
                rs.getInt("correction_revision"), rs.getBoolean("configuration_issue"), rs.getBoolean("mismatch"),
                rs.getString("slot") == null ? null : new Slot(rs.getString("slot"), rs.getLong("shift_id"),
                        rs.getObject("revision_id", Long.class), rs.getObject("revision_no", Integer.class),
                        rs.getObject("start_time", LocalTime.class), rs.getObject("end_time", LocalTime.class),
                        rs.getObject("stored_id", Long.class))), employee, start, endExclusive, start, Timestamp.from(at));
    }
}
