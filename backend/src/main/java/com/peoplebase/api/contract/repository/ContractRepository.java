package com.peoplebase.api.contract.repository;

import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ContractRepository extends JpaRepository<Contract, Long> {

    /** History includes drafts and future/closed contracts; newest start date does not imply effectiveness. */
    List<Contract> findByEmployeeIdOrderByStartDateDesc(Long employeeId);

    List<Contract> findByEmployeeIdAndStatusOrderByStartDateDesc(Long employeeId, ContractStatus status);

    /**
     * Finalized contractual coverage at a date, including historical/future dates.
     * SQL derives the inclusive end/termination boundary and excludes DRAFT/CANCELLED.
     * A PENDING_EFFECTIVE contract covers dates from its planned start, never dates before it.
     */
    @Query(value = """
            SELECT c.* FROM contracts c
            WHERE c.employee_id = :employeeId AND c.effective_period @> CAST(:asOf AS date)
            """, nativeQuery = true)
    Optional<Contract> findEffectiveByEmployeeIdAtDate(@Param("employeeId") Long employeeId,
                                                     @Param("asOf") LocalDate asOf);
}
