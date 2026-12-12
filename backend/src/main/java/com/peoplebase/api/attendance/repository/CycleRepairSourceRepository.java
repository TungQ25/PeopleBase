package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceIssue;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Repair impact includes assignments without issues and theoretical sources without assignments. */
public interface CycleRepairSourceRepository extends Repository<AttendanceIssue, Long> {
    @Query(value = """
            select exists(select 1 from audit_logs where action in ('EMPLOYEE_SCHEDULE_ASSIGNED','EMPLOYEE_SCHEDULE_CHANGED')
                and entity_type='EmployeeScheduleAssignment' and entity_id=:assignment
                and actor_id=:creator
                and after_data->'values'->>'configurationIssueId'=cast(:issue as text)
                and after_data->'values'->>'employeeId'=cast(:employee as text)
                and after_data->'values'->>'scheduleId'=cast(:schedule as text)
                and after_data->'values'->>'coverageCheckedOn'=to_char(cast(:from as date),'YYYY-MM-DD'))
            """, nativeQuery = true)
    boolean hasOrigin(@Param("issue") Long issue, @Param("assignment") Long assignment,
                      @Param("employee") Long employee, @Param("schedule") Long schedule,
                      @Param("creator") Long creator, @Param("from") LocalDate from);

    @Query(value = """
            select id as "assignmentId",employee_id as "employeeId",effective_from as "effectiveFrom",effective_to as "effectiveTo"
            from employee_schedule_assignments where schedule_id=:schedule
                and effective_period && daterange(cast(:from as date),cast(:to as date),'[)') order by id
            """, nativeQuery = true)
    List<Impact> impacts(@Param("schedule") Long schedule, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select id,cycle_id as "cycleId",effective_from as "effectiveFrom",effective_to as "effectiveTo"
            from attendance_cycle_schedules where schedule_id=:schedule
                and effective_period && daterange(cast(:from as date),cast(:to as date),'[)') order by id
            """, nativeQuery = true)
    List<Coverage> coverage(@Param("schedule") Long schedule, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select distinct d from (
                select effective_from d from employee_assignments where employee_id=:employee
                union select effective_to from employee_assignments where employee_id=:employee
                union select effective_from from manager_assignments where manager_id=:employee
                union select effective_to from manager_assignments where manager_id=:employee
                union select actual_join_date from employees where id=:employee
                union select termination_date+1 from employees where id=:employee
            ) dates where d > :from and d < :to order by d
            """, nativeQuery = true)
    List<LocalDate> authorityDates(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select distinct d from (select effective_from d from organization_settings
                union select effective_to from organization_settings) dates
            where d > :from and d < :to order by d
            """, nativeQuery = true)
    List<LocalDate> settingsDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select exists(select 1 from workflow_requests w where w.target_employee_id=:employee and w.status='APPROVED'
                and w.request_type in ('PERSONNEL_CHANGE','TEMPORARY_INACTIVE')
                and (w.effective_date is null or (w.effective_date < :to and (w.request_type='PERSONNEL_CHANGE'
                or not exists(select 1 from temporary_inactive_requests t where t.request_id=w.id)
                or exists(select 1 from temporary_inactive_requests t
                    where t.request_id=w.id and daterange(t.start_date,t.end_date+1,'[)') && daterange(cast(:from as date),cast(:to as date),'[)')
                        and not exists(select 1 from employee_status_periods p where p.source_request_id=w.id
                            and p.employee_id=:employee and p.status='TEMPORARILY_INACTIVE'
                            and daterange(p.effective_from,p.effective_to,'[)') @> daterange(
                                greatest(t.start_date,cast(:from as date)),least(t.end_date+1,cast(:to as date)),'[)')))))))
            """, nativeQuery = true)
    boolean hasUnpublishedPlan(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select exists(select 1 from scheduled_shifts where (schedule_id=:schedule or employee_id in (:employees)) and work_date>=:from and work_date<:to)
                or exists(select 1 from schedule_source_corrections where (schedule_id=:schedule or employee_id in (:employees)) and work_date>=:from and work_date<:to)
                or exists(select 1 from attendance_results where (schedule_id=:schedule or employee_id in (:employees)) and work_date>=:from and work_date<:to)
                or exists(select 1 from overtime_request_details where (schedule_id=:schedule or employee_id in (:employees)) and work_date>=:from and work_date<:to)
                or exists(select 1 from leave_schedule_dependencies where employee_id in (:employees) and work_date>=:from and work_date<:to)
                or exists(select 1 from payroll_work_credit_results where (schedule_id=:schedule or employee_id in (:employees)) and work_date>=:from and work_date<:to)
            """, nativeQuery = true)
    boolean hasUsage(@Param("schedule") Long schedule, @Param("employees") Collection<Long> employees,
                     @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select exists(select 1 from attendance_logs where employee_id in (:employees) and event_at>=:from and event_at<:to)
                or exists(select 1 from attendance_log_revisions r join attendance_logs l on l.id=r.log_id
                    where l.employee_id in (:employees) and r.event_at>=:from and r.event_at<:to)
            """, nativeQuery = true)
    boolean hasEvidence(@Param("employees") Collection<Long> employees, @Param("from") Instant from, @Param("to") Instant to);

    @Query(value = "select exists(select 1 from attendance_periods where cycle_id=:cycle and period_span && daterange(cast(:from as date),cast(:to as date),'[)'))", nativeQuery = true)
    boolean hasPeriod(@Param("cycle") Long cycle, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select exists(select 1 from payroll_periods p where p.period_span && daterange(cast(:from as date),cast(:to as date),'[)')
                and (p.status<>'OPEN' or exists(select 1 from payroll_source_snapshots s where s.period_id=p.id and s.sealed)))
            """, nativeQuery = true)
    boolean hasLockedPayroll(@Param("from") LocalDate from, @Param("to") LocalDate to);

    interface Impact { Long getAssignmentId(); Long getEmployeeId(); LocalDate getEffectiveFrom(); LocalDate getEffectiveTo(); }
    interface Coverage { Long getId(); Long getCycleId(); LocalDate getEffectiveFrom(); LocalDate getEffectiveTo(); }
}
