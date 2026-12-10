package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeaveBalanceTransaction;
import com.peoplebase.api.leave.entity.LeaveBalanceTransactionId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveBalanceTransactionRepository extends JpaRepository<LeaveBalanceTransaction, LeaveBalanceTransactionId> {
    List<LeaveBalanceTransaction> findByIdEntitlementIdOrderByIdEntryNoAsc(Long entitlementId);
}
