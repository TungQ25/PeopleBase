package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.EmployeeScheduleAssignment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reads authoritative source facts; does not apply or infer Lifecycle state. */
public interface AssignmentSourceRepository extends Repository<EmployeeScheduleAssignment, Long> {
    @Query(value = """
            select r.request_id AS "requestId", r.approved_last_working_date AS "lastWorkingDate"
            from resignation_requests r join workflow_requests w on w.id=r.request_id
            where r.target_employee_id=:employee and w.status in ('APPROVED','COMPLETED') order by r.request_id
            """, nativeQuery = true)
    List<LastWorkingDate> approvedLastWorkingDates(@Param("employee") Long employee);

    @Query(value = """
            select exists(select 1 from workflow_requests w where w.target_employee_id=:employee
                and w.status='APPROVED' and w.effective_date <= :date
                and (w.request_type='PERSONNEL_CHANGE' or (w.request_type='TEMPORARY_INACTIVE'
                    and not exists(select 1 from employee_status_periods p where p.source_request_id=w.id
                        and p.effective_from <= :date and (p.effective_to is null or p.effective_to > :date)))))
            """, nativeQuery = true)
    boolean hasUnpublishedPlan(@Param("employee") Long employee, @Param("date") LocalDate date);

    @Query(value = """
            select id AS "inclusionId", cycle_id AS "cycleId" from attendance_cycle_schedules
            where schedule_id=:schedule and effective_period @> cast(:date as date)
            """, nativeQuery = true)
    Optional<Coverage> coverageAt(@Param("schedule") Long schedule, @Param("date") LocalDate date);

    @Query(value = """
            select exists(select 1 from scheduled_shifts where employee_id=:employee and work_date >= :date)
                or exists(select 1 from schedule_source_corrections where (employee_id=:employee or schedule_id=:schedule) and work_date>=:date)
                or exists(select 1 from attendance_results where employee_id=:employee and work_date >= :date)
                or exists(select 1 from leave_request_days where employee_id=:employee and work_date >= :date)
                or exists(select 1 from overtime_request_details where employee_id=:employee and work_date >= :date)
                or exists(select 1 from payroll_work_credit_results where employee_id=:employee and work_date >= :date)
                or exists(select 1 from attendance_logs where employee_id=:employee and event_at >= :eventFrom)
                or exists(select 1 from attendance_log_revisions r join attendance_logs l on l.id=r.log_id
                    where l.employee_id=:employee and r.event_at >= :eventFrom)
                or exists(select 1 from attendance_periods p join attendance_period_versions v on v.period_id=p.id
                    join attendance_cycle_schedules s on s.cycle_id=p.cycle_id
                    where v.sealed and s.schedule_id=:schedule and p.period_span && s.effective_period
                        and p.period_span && daterange(cast(:date as date),null,'[)')
                        and s.effective_period && daterange(cast(:date as date),null,'[)'))
                or exists(select 1 from payroll_periods p where p.end_date >= :date
                    and (p.status <> 'OPEN' or exists(select 1 from payroll_source_snapshots s where s.period_id=p.id and s.sealed)))
            """, nativeQuery = true)
    boolean hasUsedOrLockedSource(@Param("employee") Long employee, @Param("schedule") Long schedule,
                                  @Param("date") LocalDate date, @Param("eventFrom") Instant eventFrom);

    interface LastWorkingDate { Long getRequestId(); LocalDate getLastWorkingDate(); }
    interface Coverage { Long getInclusionId(); Long getCycleId(); }
}
