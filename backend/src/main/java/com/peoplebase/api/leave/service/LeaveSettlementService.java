package com.peoplebase.api.leave.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Command;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.enums.LeaveBalanceTransactionType;
import com.peoplebase.api.leave.repository.LeaveBalanceTransactionRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

import static com.peoplebase.api.leave.enums.LeaveBalanceTransactionType.*;

@Component
@RequiredArgsConstructor
class LeaveSettlementService {
    enum Kind { CONSUME, RELEASE, REFUND }
    private record Reserve(long year, long number, BigDecimal amount, LocalDate date) {}
    private record Transfer(long target, BigDecimal remaining) {}
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final LeaveBalanceTransactionRepository ledger;
    private final CompensatoryLeaveService compensatory;

    @Transactional(propagation=Propagation.MANDATORY)
    public void settle(long request, long employee, long actor, Command input, Kind kind) {
        var reserves = jdbc.query("""
                select l.entitlement_id,l.entry_no,-l.days,l.business_date from leave_balance_transactions l
                join leave_entitlements y on y.id=l.entitlement_id
                where l.related_leave_request_id=? and l.employee_id=? and l.transaction_kind='RESERVE'
                order by y.year_start for update of y
                """,(rs,n) -> new Reserve(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3),
                rs.getObject(4,LocalDate.class)),request,employee);
        if (reserves.isEmpty()) {
            compensatory.settle(request,employee,actor,input,kind);
            return;
        }
        for (var reserve : reserves) {
            var amount = kind==Kind.CONSUME ? BigDecimal.ZERO : reserve.amount();
            long target = reserve.year();
            var type = kind==Kind.REFUND ? CANCELLATION_REFUND : RELEASE;
            if (amount.signum()>0) {
                var transfer = jdbc.query("""
                        select target_id,cap-transferred-coalesce((select sum(credited)
                            from leave_reservation_settlements s where s.source_id=t.source_id
                            and s.credit_id=t.target_id),0)-coalesce((select sum(days)
                            from leave_correction_carry_routes c where c.source_id=t.source_id),0)
                        from leave_year_transfers t where source_id=? for update
                        """,(rs,n) -> new Transfer(rs.getLong(1),rs.getBigDecimal(2)),reserve.year());
                if (!transfer.isEmpty()) {
                    var prior = transfer.getFirst();
                    target = prior.target();
                    amount = amount.min(prior.remaining());
                    type = PRIOR_YEAR_RELEASE;
                }
            }
            Long credit = amount.signum()==0 ? null :
                    credit(target,employee,request,reserve,amount,type,actor,input);
            jdbc.update("""
                    insert into leave_reservation_settlements(source_id,reserve_no,request_id,kind,request_key,
                        credit_id,credit_no,credited) values (?,?,?,?,?,?,?,?)
                    """,reserve.year(),reserve.number(),request,kind.name(),input.requestKey(),
                    credit==null ? null : target,credit,amount);
        }
    }

    private long credit(long target, long employee, long request, Reserve reserve, BigDecimal days,
                        LeaveBalanceTransactionType kind, long actor, Command input) {
        var start = jdbc.queryForObject("select year_start from leave_entitlements where id=? for update",
                LocalDate.class,target);
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from leave_year_transfers where source_id=?)",Boolean.class,target)))
            throw new ConflictException("Kỳ nhận đã chốt. Cần đối soát liên kỳ.");
        var rows = ledger.findByIdEntitlementIdOrderByIdEntryNoAsc(target);
        long number = rows.size()+1L;
        var row = new LeaveBalanceTransaction();
        row.setId(new LeaveBalanceTransactionId(target,number));
        row.setEmployeeId(employee);
        row.setLeaveTypeCode(LeavePolicyGuard.ANNUAL);
        row.setTransactionKind(kind);
        row.setBusinessDate(target==reserve.year() ? reserve.date() : start);
        row.setRelatedLeaveRequestId(request);
        row.setAvailableBefore(rows.isEmpty() ? BigDecimal.ZERO : rows.getLast().getAvailableAfter());
        row.setDays(days);
        row.setActorId(actor);
        row.setReason(input.reason().trim());
        row.setIdempotencyKey("leave:"+input.requestKey()+":"+reserve.year());
        em.persist(row);
        em.flush();
        return number;
    }
}
