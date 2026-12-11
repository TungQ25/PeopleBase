package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.*;
import com.peoplebase.api.organization.entity.OrganizationSettings;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Batched facts for a read-only preview; deliberately exposes no mutation methods. */
public interface SchedulePreviewSourceRepository extends Repository<ScheduledShift, Long> {
    @Query("select a from EmployeeScheduleAssignment a where a.employeeId=:employee and a.effectiveFrom<:to and (a.effectiveTo is null or a.effectiveTo>:from) order by a.effectiveFrom,a.id")
    List<EmployeeScheduleAssignment> assignments(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select s from ScheduledShift s where s.employeeId=:employee and s.workDate>=:from and s.workDate<:to order by s.workDate,s.slot,s.revisionNo")
    List<ScheduledShift> stored(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select s from OrganizationSettings s where s.effectiveFrom<:to and (s.effectiveTo is null or s.effectiveTo>:from) order by s.effectiveFrom,s.id")
    List<OrganizationSettings> settings(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select s from AttendanceCycleSchedule s where s.scheduleId in :schedules and s.effectiveFrom<:to and (s.effectiveTo is null or s.effectiveTo>:from) order by s.scheduleId,s.effectiveFrom,s.id")
    List<AttendanceCycleSchedule> inclusions(@Param("schedules") Collection<Long> schedules, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select id,status,effective_from as "effectiveFrom",effective_to as "effectiveTo",source_request_id as "requestId"
            from employee_status_periods where employee_id=:employee and effective_from<:to
                and (effective_to is null or effective_to>:from) order by effective_from,id
            """, nativeQuery = true)
    List<StatusSource> statuses(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            select w.id,w.request_type as "type",w.status as "state",w.effective_date as "effectiveDate",
                t.start_date as "startDate",t.end_date as "endDate",t.actual_end_date as "actualEndDate",t.return_date as "returnDate",
                r.approved_last_working_date as "lastWorkingDate"
            from workflow_requests w left join temporary_inactive_requests t on t.request_id=w.id
                left join resignation_requests r on r.request_id=w.id
            where w.target_employee_id=:employee and w.request_type in ('PERSONNEL_CHANGE','TEMPORARY_INACTIVE','RESIGNATION')
                and w.status in ('APPROVED','APPLIED','COMPLETED') order by w.id
            """, nativeQuery = true)
    List<PlanSource> plans(@Param("employee") Long employee);

    @Query(value = "select id from employee_history where employee_id=:employee and action='JOIN_CONFIRMED' order by id", nativeQuery = true)
    List<Long> joinHistory(@Param("employee") Long employee);

    @Query(value = """
            select distinct d from (
                select effective_from d from employee_assignments where employee_id=:employee
                union select effective_to from employee_assignments where employee_id=:employee
                union select effective_from from manager_assignments where manager_id=:employee
                union select effective_to from manager_assignments where manager_id=:employee
                union select actual_join_date from employees where id=:employee
                union select termination_date+1 from employees where id=:employee
            ) dates where d>:from and d<:to order by d
            """, nativeQuery = true)
    List<LocalDate> authorityDates(@Param("employee") Long employee, @Param("from") LocalDate from, @Param("to") LocalDate to);

    interface StatusSource { Long getId(); String getStatus(); LocalDate getEffectiveFrom(); LocalDate getEffectiveTo(); Long getRequestId(); }
    interface PlanSource {
        Long getId(); String getType(); String getState(); LocalDate getEffectiveDate();
        LocalDate getStartDate(); LocalDate getEndDate(); LocalDate getActualEndDate(); LocalDate getReturnDate(); LocalDate getLastWorkingDate();
    }
}
