package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.dto.AttendanceOverviewDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AttendanceOverviewRepository {
    private final NamedParameterJdbcTemplate sql;

    public List<EmployeeRef> employees(Map<String, Object> args) {
        return sql.query("""
                select e.id,e.employee_code,e.first_name || ' ' || e.last_name name,d.id department_id,d.name department_name
                from employees e left join employee_assignments a on a.employee_id=e.id
                    and a.effective_from<=:day and (a.effective_to is null or a.effective_to>:day)
                left join departments d on d.id=a.department_id
                where e.id in (:employees)
                order by name,e.employee_code,e.id
                """, args, (rs,n) -> new EmployeeRef(rs.getLong("id"),rs.getString("employee_code"),rs.getString("name"),
                rs.getObject("department_id",Long.class),rs.getString("department_name")));
    }

    public record Slot(long employeeId, AttendanceSlot slot, String timezone, Instant in, Instant out,
                       Completion completion, Presence presence, boolean late, boolean early, ResultSource source) {}

    public List<Slot> shifts(Map<String, Object> args) {
        return sql.query("""
                with sealed as (
                    select d.* from attendance_finalized_days d
                    join attendance_period_versions v on v.id=d.period_version_id and v.sealed
                    join attendance_periods p on p.id=d.period_id and p.state='FINALIZED' and p.current_finalized_version_no=v.version_no
                    where d.work_date=:day and d.employee_id in (:employees)
                ), live as (
                    select s.*,exists(select from attendance_cycle_schedules cs
                        join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> cast(:day as date)
                        where cs.id=s.cycle_inclusion_id and p.state='FINALIZED') sealed_without_snapshot
                    from effective_schedule_source_slots s
                    where s.work_date=:day and s.employee_id in (:employees)
                      and not exists(select from sealed d where d.employee_id=s.employee_id)
                ), sources as (
                    select s.employee_id,s.slot,s.business_timezone,s.scheduled_shift_id,s.source_correction_id,
                        false sealed,b.id base_run_id,c.id corrected_run_id
                    from live s
                    left join current_attendance_calculations b on not s.sealed_without_snapshot and s.source_correction_id is null
                        and b.employee_id=s.employee_id and b.work_date=:day
                    left join current_schedule_source_reconciliations c on not s.sealed_without_snapshot
                        and c.correction_id=s.source_correction_id
                    union all
                    select d.employee_id,s.slot,r.business_timezone,s.scheduled_shift_id,null,true,d.base_run_id,null
                    from sealed d join attendance_calculation_runs r on r.id=d.base_run_id
                    join attendance_calculation_results s on s.run_id=r.id
                    union all
                    select d.employee_id,s.slot,o.business_timezone,null,d.correction_id,true,null,d.corrected_run_id
                    from sealed d join schedule_source_correction_slots s on s.correction_id=d.correction_id
                    join organization_settings o on o.id=d.settings_id
                )
                select s.employee_id,s.slot,s.business_timezone,s.sealed,
                    coalesce(b.completion,c.completion) completion,
                    coalesce(l.presence,b.presence,c.presence) presence,
                    coalesce(b.effective_check_in,c.effective_check_in) effective_in,
                    coalesce(b.effective_check_out,c.effective_check_out) effective_out,
                    coalesce(b.late_violation,c.late_violation,false) late,
                    coalesce(b.early_leave_violation,c.early_leave_violation,false) early
                from sources s
                left join attendance_calculation_results b on b.run_id=s.base_run_id and b.scheduled_shift_id=s.scheduled_shift_id
                left join current_attendance_leave_results l on not s.sealed and l.result_id=b.id
                left join schedule_source_reconciliation_results c on c.run_id=s.corrected_run_id and c.slot=s.slot
                order by s.employee_id,case s.slot when 'MORNING_SHIFT' then 0 else 1 end
                """, args, (rs,n) -> {
            var completion = rs.getString("completion");
            var presence = rs.getString("presence");
            var in = rs.getTimestamp("effective_in");
            var out = rs.getTimestamp("effective_out");
            return new Slot(rs.getLong("employee_id"),AttendanceSlot.valueOf(rs.getString("slot")),
                    rs.getString("business_timezone"),in == null ? null : in.toInstant(),out == null ? null : out.toInstant(),
                    completion == null ? Completion.UNAVAILABLE : Completion.valueOf(completion),
                    presence == null || "INCOMPLETE".equals(presence) ? Presence.UNAVAILABLE : Presence.valueOf(presence),
                    rs.getBoolean("late"),rs.getBoolean("early"),completion == null ? ResultSource.UNAVAILABLE
                            : rs.getBoolean("sealed") ? ResultSource.FINALIZED : ResultSource.CURRENT);
        });
    }
}
