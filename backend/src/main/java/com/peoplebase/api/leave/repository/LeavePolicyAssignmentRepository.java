package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeavePolicyAssignment;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeavePolicyAssignmentRepository extends JpaRepository<LeavePolicyAssignment, Long> {
    @Query(value = """
            SELECT a.* FROM leave_policy_assignments a WHERE a.employee_id=:employee
                AND a.leave_type_code='ANNUAL_LEAVE' AND a.effective_period @> CAST(:date AS date)
            """, nativeQuery = true)
    Optional<LeavePolicyAssignment> findEffectiveAt(@Param("employee") Long employeeId, @Param("date") LocalDate businessDate);
}
