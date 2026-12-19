package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeaveEntitlement;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeaveEntitlementRepository extends JpaRepository<LeaveEntitlement, Long> {
    Optional<LeaveEntitlement> findByEmployeeIdAndYearStart(Long employeeId, LocalDate yearStart);

    boolean existsByEmployeeIdAndYearStartLessThanAndNextYearStartGreaterThan(
            Long employeeId, LocalDate nextYearStart, LocalDate yearStart);

    /** Leave Year is a stored date interval, not a fabricated calendar-year integer or balance bucket. */
    @Query(value = "SELECT e.* FROM leave_entitlements e WHERE e.employee_id=:employee AND e.leave_year @> CAST(:date AS date)", nativeQuery = true)
    Optional<LeaveEntitlement> findCoveringDate(@Param("employee") Long employeeId, @Param("date") LocalDate businessDate);
}
