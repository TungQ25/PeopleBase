package com.peoplebase.api.organization.repository;

import com.peoplebase.api.organization.entity.ManagerAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;
import java.util.List;

public interface ManagerAssignmentRepository extends JpaRepository<ManagerAssignment, Long> {

    @Query("""
            select a from ManagerAssignment a left join a.department d left join a.team t
            where ((:departmentId is not null and d.id = :departmentId)
                or (:teamId is not null and t.id = :teamId))
            and a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)
            """)
    Optional<ManagerAssignment> findEffectiveForUnit(Long departmentId, Long teamId, LocalDate date);

    @Query("""
            select a from ManagerAssignment a where a.manager.id = :managerId and a.effectiveFrom <= :date
            and (a.effectiveTo is null or a.effectiveTo > :date)
            """)
    Optional<ManagerAssignment> findEffectiveForManager(Long managerId, LocalDate date);

    @Query("""
            select a.manager.id from ManagerAssignment a where a.department.hrDepartment = true
            and a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)
            and a.manager.actualJoinDate <= :date and (a.manager.terminationDate is null or a.manager.terminationDate >= :date)
            """)
    List<Long> findEffectiveHrHeads(LocalDate date);

    @Query("""
            select a from ManagerAssignment a where a.manager.id = :managerId and a.department.hrDepartment = true
            and a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)
            and a.manager.actualJoinDate <= :date and (a.manager.terminationDate is null or a.manager.terminationDate >= :date)
            """)
    Optional<ManagerAssignment> findEffectiveHrHeadAppointment(Long managerId, LocalDate date);
}
