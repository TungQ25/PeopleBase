package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.EmployeeScheduleAssignment;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeScheduleAssignmentRepository extends JpaRepository<EmployeeScheduleAssignment, Long> {
    boolean existsByEmployeeId(Long employeeId);
    List<EmployeeScheduleAssignment> findByEmployeeIdOrderByEffectiveFromAscIdAsc(Long employeeId);
    /** Half-open assignment coverage; the referenced schedule is an exact immutable business revision. */
    @Query(value = "SELECT a.* FROM employee_schedule_assignments a WHERE a.employee_id=:employee AND a.effective_period @> CAST(:date AS date)", nativeQuery = true)
    Optional<EmployeeScheduleAssignment> findEffectiveAt(@Param("employee") Long employeeId, @Param("date") LocalDate date);

    @Query("""
            select a from EmployeeScheduleAssignment a
            where a.employeeId in :employeeIds and a.effectiveFrom <= :day
            and (a.effectiveTo is null or a.effectiveTo > :day)
            """)
    List<EmployeeScheduleAssignment> findEffectiveForEmployees(@Param("employeeIds") List<Long> employeeIds,
                                                               @Param("day") LocalDate day);
}
