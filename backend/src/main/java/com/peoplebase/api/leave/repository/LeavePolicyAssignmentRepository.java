package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeavePolicyAssignment;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeavePolicyAssignmentRepository extends JpaRepository<LeavePolicyAssignment, Long> {
    List<LeavePolicyAssignment> findByEmployeeIdOrderByEffectiveFromAsc(Long employeeId);

    @Query("select count(a)>0 from LeavePolicyAssignment a where a.policyId=:policy and (a.effectiveTo is null or a.effectiveTo>:end)")
    boolean extendsBeyond(Long policy, LocalDate end);

    @Query(value = """
            select exists(select 1 from leave_requests r join workflow_requests w on w.id=r.request_id
                join leave_request_days d on d.request_id=r.request_id
                where r.policy_assignment_id=:assignment and d.work_date>=:end
                and w.status in ('PENDING','APPROVED'))
            """, nativeQuery = true)
    boolean hasFutureRequests(Long assignment, LocalDate end);

    @Query(value = """
            SELECT a.* FROM leave_policy_assignments a WHERE a.employee_id=:employee
                AND a.leave_type_code='ANNUAL_LEAVE' AND a.effective_period @> CAST(:date AS date)
            """, nativeQuery = true)
    Optional<LeavePolicyAssignment> findEffectiveAt(@Param("employee") Long employeeId, @Param("date") LocalDate businessDate);

    @Query("""
            select a from LeavePolicyAssignment a where a.employeeId in :employees and a.leaveTypeCode = 'ANNUAL_LEAVE'
            and a.effectiveFrom <= :day and (a.effectiveTo is null or a.effectiveTo > :day)
            """)
    List<LeavePolicyAssignment> findEffectiveForEmployees(Collection<Long> employees, LocalDate day);
}
