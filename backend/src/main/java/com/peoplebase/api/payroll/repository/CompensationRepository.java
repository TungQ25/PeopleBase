package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.entity.*;
import com.peoplebase.api.payroll.enums.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Exact V11 Core readers; no capture/calculation/approval or settlement writer. */
public interface CompensationRepository extends Repository<CompensationAssignment, Long> {
    Optional<CompensationAssignment> findById(Long id);
    boolean existsByIdAndEmployeeId(Long id, Long employeeId);

    @Query("select c from CompensationAssignment c where c.employeeId=:employee and c.componentCode=:component and c.effectiveFrom<=:date and (c.effectiveTo is null or :date<c.effectiveTo)")
    Optional<CompensationAssignment> findEffectiveAt(@Param("employee") Long employeeId, @Param("component") String componentCode, @Param("date") LocalDate date);

    List<CompensationAssignment> findByEmployeeIdAndComponentCodeOrderByEffectiveFrom(Long employeeId, String componentCode);
}
