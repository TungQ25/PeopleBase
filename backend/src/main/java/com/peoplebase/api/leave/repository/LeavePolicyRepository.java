package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeavePolicy;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LeavePolicyRepository extends JpaRepository<LeavePolicy, Long> {
    List<LeavePolicy> findAllByOrderByCodeAscRevisionNoDesc();
    Optional<LeavePolicy> findFirstByCodeOrderByRevisionNoDesc(String code);

    @Query("select count(p)>0 from LeavePolicy p where p.effectiveTo is null or p.effectiveTo > :date")
    boolean hasOpenPolicies(LocalDate date);
}
