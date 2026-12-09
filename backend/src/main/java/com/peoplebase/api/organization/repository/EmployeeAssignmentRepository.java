package com.peoplebase.api.organization.repository;

import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface EmployeeAssignmentRepository extends JpaRepository<EmployeeAssignment, Long> {

    @Query("""
            select a from EmployeeAssignment a
            where a.employee.id = :employeeId and a.effectiveFrom <= :date
            and (a.effectiveTo is null or a.effectiveTo > :date)
            """)
    Optional<EmployeeAssignment> findEffective(Long employeeId, LocalDate date);

    @Query("""
            select a.employee.id as employeeId, team.id as teamId, department.id as departmentId
            from EmployeeAssignment a left join a.team team left join a.department department
            where a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)
            and (team.id = :teamId or department.id = :departmentId)
            """)
    List<EmployeeUnit> findEffectiveUnits(Long teamId, Long departmentId, LocalDate date);

    @Query("""
            select a from EmployeeAssignment a
            where a.managementLevel = :level and a.effectiveFrom <= :date
            and (a.effectiveTo is null or a.effectiveTo > :date)
            """)
    Optional<EmployeeAssignment> findEffectiveByLevel(ManagementLevel level, LocalDate date);

    interface EmployeeUnit {
        Long getEmployeeId();
        Long getTeamId();
        Long getDepartmentId();
    }
}
