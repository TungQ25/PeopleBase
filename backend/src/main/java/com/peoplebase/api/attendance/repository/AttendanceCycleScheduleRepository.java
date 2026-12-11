package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceCycleSchedule;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendanceCycleScheduleRepository extends JpaRepository<AttendanceCycleSchedule, Long> {
    List<AttendanceCycleSchedule> findByCycleIdInOrderByCycleIdAscEffectiveFromAscScheduleIdAscIdAsc(Collection<Long> ids);

    @Query(value = """
            SELECT EXISTS(SELECT 1 FROM attendance_cycle_schedules WHERE schedule_id=:schedule
                AND effective_period && daterange(CAST(:from AS date), CAST(:to AS date), '[)'))
            """, nativeQuery = true)
    boolean overlaps(@Param("schedule") Long schedule, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** Includes theoretical Payroll rows with no materialized shift or assignment. */
    @Query(value = """
            SELECT EXISTS(SELECT 1 FROM employee_schedule_assignments WHERE schedule_id=:schedule
                AND effective_period && daterange(CAST(:from AS date), CAST(:to AS date), '[)'))
                OR EXISTS(SELECT 1 FROM scheduled_shifts WHERE schedule_id=:schedule
                    AND daterange(CAST(:from AS date), CAST(:to AS date), '[)') @> work_date)
                OR EXISTS(SELECT 1 FROM schedule_source_corrections WHERE schedule_id=:schedule
                    AND daterange(CAST(:from AS date), CAST(:to AS date), '[)') @> work_date)
                OR EXISTS(SELECT 1 FROM attendance_results WHERE schedule_id=:schedule
                    AND daterange(CAST(:from AS date), CAST(:to AS date), '[)') @> work_date)
                OR EXISTS(SELECT 1 FROM overtime_request_details WHERE schedule_id=:schedule
                    AND daterange(CAST(:from AS date), CAST(:to AS date), '[)') @> work_date)
                OR EXISTS(SELECT 1 FROM payroll_work_credit_results WHERE schedule_id=:schedule
                    AND daterange(CAST(:from AS date), CAST(:to AS date), '[)') @> work_date)
            """, nativeQuery = true)
    boolean hasUsage(@Param("schedule") Long schedule, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
