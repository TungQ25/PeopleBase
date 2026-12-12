package com.peoplebase.api.leave.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.*;
import com.peoplebase.api.leave.service.LeaveRequestSources.Slot;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

import static com.peoplebase.api.leave.enums.LeaveBalanceTransactionType.RESERVE;

@Component
@RequiredArgsConstructor
class LeaveReservationService {
    private final LeaveEntitlementRepository years;
    private final LeaveBalanceTransactionRepository ledger;
    private final LeaveBalanceJournal journal;
    private final LeavePolicyAssignmentRepository assignments;
    private final LeaveAssignmentChecks checks;
    private final EntityManager em;

    @Transactional(propagation=Propagation.MANDATORY)
    public LeavePolicyAssignment reserve(long request, Long employee, Long actor, LocalDate today,
                                         List<Slot> slots, String reason) {
        var policy = assignments.findEffectiveAt(employee,today)
                .orElseThrow(() -> new ConflictException("Thiếu chính sách phép năm tại ngày gửi."));
        var check = checks.status(policy.getId());
        if (check.issue()!=null || "PENDING".equals(check.status()))
            throw new ConflictException("Chưa xác minh thay đổi chính sách phép năm.");
        // Dates are ordered. Lock each year once and charge exactly the half-days it covers.
        for (int i=0; i<slots.size();) {
            var date = slots.get(i).detail().date();
            var year = years.findCoveringDate(employee,date)
                    .orElseThrow(() -> new ConflictException("Chưa mở quỹ phép cho ngày "+date));
            em.refresh(year, LockModeType.PESSIMISTIC_WRITE);
            if (journal.closed(year.getId())) throw new ConflictException("Quỹ phép đã chốt chuyển năm.");
            int start = i;
            while (i<slots.size() && slots.get(i).detail().date().isBefore(year.getNextYearStart())) i++;
            var amount = BigDecimal.valueOf(i-start).divide(BigDecimal.TWO);
            var entries = ledger.findByIdEntitlementIdOrderByIdEntryNoAsc(year.getId());
            var available = entries.isEmpty() ? BigDecimal.ZERO : entries.getLast().getAvailableAfter();
            if (available.compareTo(amount)<0) throw new ConflictException("Không đủ quỹ phép tại kỳ "+year.getYearStart());
            var row = new LeaveBalanceTransaction();
            row.setId(new LeaveBalanceTransactionId(year.getId(),1L+entries.size()));
            row.setEmployeeId(employee);
            row.setLeaveTypeCode(LeavePolicyGuard.ANNUAL);
            row.setTransactionKind(RESERVE);
            row.setBusinessDate(date);
            row.setAvailableBefore(available);
            row.setDays(amount.negate());
            row.setActorId(actor);
            row.setReason(reason);
            row.setRelatedLeaveRequestId(request);
            row.setIdempotencyKey("leave:reserve:"+request+":"+year.getId());
            em.persist(row);
        }
        em.flush();
        return policy;
    }
}
