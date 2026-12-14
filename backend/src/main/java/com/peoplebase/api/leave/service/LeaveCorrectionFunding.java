package com.peoplebase.api.leave.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Correction;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** A correction moves effective usage; the approved reservation and rollover stay immutable. */
@Component
@RequiredArgsConstructor
class LeaveCorrectionFunding {
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private final JdbcTemplate jdbc;
    private final com.peoplebase.api.leave.repository.CompensatoryJournal compensatory;

    void moveCompensatory(long employee,long actor,long before,long after,Correction input,java.time.Instant at) {
        var amounts=jdbc.queryForMap("""
                select extract(epoch from (br.end_time-br.start_time)) old_seconds,
                    extract(epoch from (ar.end_time-ar.start_time)) new_seconds
                from scheduled_shifts b join shift_revisions br on br.id=b.shift_revision_id
                join scheduled_shifts a on a.id=? join shift_revisions ar on ar.id=a.shift_revision_id where b.id=?
                """,after,before);
        var oldSeconds=(BigDecimal)amounts.get("old_seconds");
        var newSeconds=(BigDecimal)amounts.get("new_seconds");
        var delta=oldSeconds.subtract(newSeconds);
        var head=compensatory.lock(employee,null);
        Long entry=null;
        if(delta.signum()!=0) {
            compensatory.append(head,new com.peoplebase.api.leave.repository.CompensatoryJournal.Entry(employee,actor,"ADJUSTMENT",
                    delta,input.reason().trim(),at,"leave:comp:correction:"+input.requestKey(),null,null,input.evidenceAssetId(),null,null));
            entry=head.number()+1;
        }
        jdbc.update("""
                insert into leave_compensatory_corrections(request_key,employee_id,old_seconds,new_seconds,entry_no)
                values (?,?,?,?,?)
                """,input.requestKey(),employee,oldSeconds,newSeconds,entry);
    }

    void move(long employee, long request, LocalDate before, LocalDate after, long actor, Correction input) {
        jdbc.queryForList("""
                select id from leave_entitlements where employee_id=?
                  and (leave_year @> cast(? as date) or leave_year @> cast(? as date))
                order by year_start for update
                """,Long.class,employee,before,after);
        var source = covering(employee,before);
        var destination = covering(employee,after);
        if (source==destination) return;
        if (closed(destination)) throw new ConflictException("Kỳ phép nhận đã chốt. Cần đối soát kỳ nhận trước.");
        long creditYear = source;
        BigDecimal amount = HALF;
        // Each rollover has its own frozen cap, including amounts already used in its target.
        while (closed(creditYear)) {
            long current = creditYear;
            var transfer = jdbc.queryForMap("""
                    select target_id,greatest(0,cap-transferred
                      -coalesce((select sum(credited) from leave_reservation_settlements where source_id=t.source_id),0)
                      -coalesce((select sum(days) from leave_correction_carry_routes where source_id=t.source_id),0)) remaining
                    from leave_year_transfers t where source_id=? for update
                    """,current);
            long next = ((Number)transfer.get("target_id")).longValue();
            amount = amount.min((BigDecimal)transfer.get("remaining"));
            jdbc.update("insert into leave_correction_carry_routes(request_key,source_id,target_id,days) values (?,?,?,?)",
                    input.requestKey(),current,next,amount);
            creditYear = next;
        }
        Long credit = amount.signum()==0 ? null : append(creditYear,employee,request,actor,amount,input,"credit");
        long debit = append(destination,employee,request,actor,HALF.negate(),input,"debit");
        jdbc.update("""
                insert into leave_correction_funding(request_key,source_id,target_id,credit_id,credit_no,debit_no,credited)
                values (?,?,?,?,?,?,?)
                """,input.requestKey(),source,destination,creditYear,credit,debit,amount);
    }

    private long covering(long employee, LocalDate date) {
        return jdbc.query("select id from leave_entitlements where employee_id=? and leave_year @> cast(? as date)",
                (r,n)->r.getLong(1),employee,date).stream().findFirst()
                .orElseThrow(()->new ConflictException("Thiếu kỳ phép cho ngày hiệu chỉnh."));
    }

    private boolean closed(long year) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from leave_year_transfers where source_id=?)",Boolean.class,year));
    }

    private long append(long year,long employee,long request,long actor,BigDecimal days,Correction input,String side) {
        jdbc.queryForObject("select id from leave_entitlements where id=? for update",Long.class,year);
        var head = jdbc.queryForMap("""
                select coalesce(max(entry_no),0)+1 number,coalesce((select available_after
                  from leave_balance_transactions where entitlement_id=? order by entry_no desc limit 1),0) available
                from leave_balance_transactions where entitlement_id=?
                """,year,year);
        var available = (BigDecimal)head.get("available");
        if (available.add(days).signum()<0) throw new ConflictException("Hiệu chỉnh làm âm quỹ phép kỳ nhận.");
        long number = ((Number)head.get("number")).longValue();
        jdbc.update("""
                insert into leave_balance_transactions(entitlement_id,entry_no,employee_id,transaction_kind,days,
                  available_before,business_date,related_leave_request_id,actor_id,reason,evidence_asset_id,idempotency_key,correction_key)
                select ?,?,?,'ADJUSTMENT',?,?,year_start,?,?,?,?,?,? from leave_entitlements where id=?
                """,year,number,employee,days,available,request,actor,input.reason().trim(),input.evidenceAssetId(),
                "leave:correction:"+input.requestKey()+":"+side,input.requestKey(),year);
        return number;
    }
}
