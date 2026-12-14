package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.ScheduledShift;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Usage is bounded by the exact interval being changed, including sources without a stored shift.
 */
public interface ScheduleMutationSourceRepository extends Repository<ScheduledShift, Long> {
    @Query(
            value =
                    """
select exists(select 1 from scheduled_shifts where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from schedule_source_corrections where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from attendance_results where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from leave_schedule_dependencies where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from overtime_request_details where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from payroll_work_credit_results where employee_id=:employee and work_date>=:from and work_date<:to)
    or exists(select 1 from attendance_logs where employee_id=:employee and event_at>=:eventFrom and event_at<:eventTo)
    or exists(select 1 from attendance_log_revisions r join attendance_logs l on l.id=r.log_id
        where l.employee_id=:employee and r.event_at>=:eventFrom and r.event_at<:eventTo)
""",
            nativeQuery = true)
    boolean employeeUsage(
            @Param("employee") Long employee,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("eventFrom") Instant eventFrom,
            @Param("eventTo") Instant eventTo);

    @Query(
            value =
                    """
select exists(select 1 from scheduled_shifts where schedule_id in (:schedules) and work_date>=:from and work_date<:to)
    or exists(select 1 from schedule_source_corrections where schedule_id in (:schedules) and work_date>=:from and work_date<:to)
    or exists(select 1 from attendance_results where schedule_id in (:schedules) and work_date>=:from and work_date<:to)
    or exists(select 1 from overtime_request_details where schedule_id in (:schedules) and work_date>=:from and work_date<:to)
    or exists(select 1 from payroll_work_credit_results where schedule_id in (:schedules) and work_date>=:from and work_date<:to)
    or exists(select 1 from attendance_periods p join attendance_period_versions v on v.period_id=p.id
        join attendance_cycle_schedules s on s.cycle_id=p.cycle_id where v.sealed and s.schedule_id in (:schedules)
        and not isempty(p.period_span * s.effective_period * daterange(cast(:from as date),cast(:to as date),'[)')))
""",
            nativeQuery = true)
    boolean scheduleUsage(
            @Param("schedules") Collection<Long> schedules,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query(
            value =
                    """
select exists(select 1 from attendance_periods p join attendance_period_versions v on v.period_id=p.id
    join attendance_cycle_schedules s on s.cycle_id=p.cycle_id where v.sealed and s.schedule_id in (:schedules)
    and not isempty(p.period_span * s.effective_period * daterange(cast(:from as date),cast(:to as date),'[)')))
""",
            nativeQuery = true)
    boolean sealedScheduleUsage(
            @Param("schedules") Collection<Long> schedules,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);
}
