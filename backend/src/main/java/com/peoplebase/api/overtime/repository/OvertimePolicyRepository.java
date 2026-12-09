package com.peoplebase.api.overtime.repository;

import com.peoplebase.api.overtime.entity.*;
import com.peoplebase.api.overtime.enums.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OvertimePolicyRepository extends JpaRepository<OvertimePolicy, Long> {
    @Query(value = "SELECT p.* FROM overtime_policies p WHERE p.code=:code AND p.effective_period @> CAST(:date AS date)", nativeQuery = true)
    Optional<OvertimePolicy> findEffectiveAt(@Param("code") String code, @Param("date") LocalDate date);

    @Query("select p from CompensatoryPolicy p where p.code=:code and p.dayContext=:context and p.effectiveFrom<=:date and (p.effectiveTo is null or :date<p.effectiveTo)")
    Optional<CompensatoryPolicy> findCompensatoryAt(@Param("code") String code, @Param("context") OvertimeDayContext context, @Param("date") LocalDate date);

    @Query("select w from OvertimeWindow w where w.policyId=:policy and w.scheduleId=:schedule and w.dayContext=:context and w.compensationType=:type order by w.startTime")
    List<OvertimeWindow> findWindows(@Param("policy") Long policyId, @Param("schedule") Long scheduleId,
                                    @Param("context") OvertimeDayContext context, @Param("type") OvertimeCompensationType type);
}
