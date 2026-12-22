package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import com.peoplebase.api.leave.repository.*;
import com.peoplebase.api.leave.repository.CompensatoryJournal.Entry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class CompensatoryReconciliationService {
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final LeaveBalanceJournal evidence;
    private final CompensatoryJournal journal;
    private final CompensatoryLeaveService credits;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public ReconciliationSource source(long employee,long confirmation,String username) {
        var actor=guard.access(username,"leave.view_compensatory");
        var date=journal.workDate(employee,confirmation);
        if(!auth.canEmployee(actor,"leave.view_compensatory",LeaveBalanceService.PROTECTED,employee,date)
                || !auth.canEmployee(actor,"leave.view_compensatory",LeaveBalanceService.PROTECTED,employee,actor.date()))
            throw AuthorizationService.denied();
        var balance=journal.balance(employee);
        return jdbc.query("select expected_seconds,net_seconds from compensatory_reconciliation_sources where confirmation_id=? and employee_id=?",
                (r,n)->new ReconciliationSource(confirmation,r.getBigDecimal(1),r.getBigDecimal(2),
                        r.getBigDecimal(1).subtract(r.getBigDecimal(2)),balance.availableSeconds(),balance.usedSeconds()),confirmation,employee)
                .stream().findFirst().orElseThrow(()->new ConflictException("OT chưa có phiên bản hiện hành đủ điều kiện đối soát."));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Reconciliation reconcile(long employee, @Valid @NotNull Reconcile input, String username) {
        String permission=input.deltaSeconds().signum()>0 ? "leave.credit_compensatory" : "leave.adjust_compensatory";
        var actor=guard.access(username,permission);
        if (Objects.equals(actor.employeeId(),employee)
                || !auth.canEmployee(actor,permission,LeaveBalanceService.PROTECTED,employee,actor.date()))
            throw AuthorizationService.denied();
        var date=journal.workDate(employee,input.confirmationId());
        var ctx=guard.begin(username,"COMPENSATORY_LEAVE",employee,date,permission,LeaveBalanceService.PROTECTED,true);
        long user=ctx.actor().accountId();
        var old=jdbc.query("""
                select entry_no,delta_seconds,available_after,actor_id=? and confirmation_id=? and employee_id=?
                  and net_before=? and delta_seconds=? and evidence_asset_id=? and reason=? matches
                from compensatory_reconciliations where request_key=?
                """,(r,n)->{
            if(!r.getBoolean("matches")) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return new Reconciliation(input.requestKey(),input.confirmationId(),r.getObject(1,Long.class),r.getBigDecimal(2),r.getBigDecimal(3));
        },user,input.confirmationId(),employee,input.expectedNetSeconds(),input.deltaSeconds(),input.evidenceAssetId(),input.reason().trim(),input.requestKey());
        if(!old.isEmpty()) return old.getFirst();
        if(!evidence.evidence(input.evidenceAssetId(),user)) throw new BusinessRuleException("Thiếu chứng từ đối soát.");
        long detail=jdbc.queryForObject("select detail_id from overtime_confirmation_versions where id=?",Long.class,input.confirmationId());
        jdbc.queryForObject("select id from overtime_request_details where id=? for update",Long.class,detail);
        if(jdbc.queryForList("""
                select p.id from attendance_periods p join overtime_confirmation_versions v on v.period_id=p.id
                where v.id=? and p.state<>'FINALIZED' for share of p
                """,Long.class,input.confirmationId()).size()!=1) throw new ConflictException("Cần mở lại kỳ công trước đối soát.");
        var source=jdbc.query("select expected_seconds,net_seconds from compensatory_reconciliation_sources where confirmation_id=? and employee_id=?",
                (r,n)->List.of(r.getBigDecimal(1),r.getBigDecimal(2)),input.confirmationId(),employee).stream().findFirst()
                .orElseThrow(()->new ConflictException("Cần phiên bản OT hiện hành, đã xác nhận và không bị khóa đối soát."));
        var expected=source.getFirst(); var net=source.getLast(); var delta=expected.subtract(net);
        if(net.compareTo(input.expectedNetSeconds())!=0 || delta.compareTo(input.deltaSeconds())!=0)
            throw new ConflictException("Chênh lệch nguồn đã thay đổi. Cần đọc và đối soát lại.");
        if(delta.signum()>0) credits.requireEligible(employee,date,ctx);
        if (Boolean.TRUE.equals(jdbc.queryForObject("select confirmed_at>? from overtime_confirmation_versions where id=?",
                Boolean.class,Timestamp.from(clock.instant()),input.confirmationId()))) throw new ConflictException("Chưa tới thời điểm xác nhận.");
        var head=journal.lock(employee,user);
        Long entry=null;
        if(delta.signum()!=0) {
            var roots=jdbc.query("""
                    select l.entry_no from compensatory_leave_ledger l join overtime_postings p on p.id=l.posting_id
                    where p.detail_id=? and l.entry_kind='CREDIT' order by l.entry_no limit 1
                    """,(r,n)->r.getLong(1),detail);
            String key="leave:comp:reconcile:"+input.requestKey();
            if(roots.isEmpty()) {
                if(delta.signum()<0 || net.signum()!=0) throw new ConflictException("Thiếu nguồn CREDIT gốc.");
                var current=journal.lockSource(employee,input.confirmationId());
                var credit=new Credit(input.requestKey(),input.confirmationId(),input.evidenceAssetId(),input.reason());
                long posting=journal.grant(current,employee,user,credit,key,clock.instant());
                journal.append(head,new Entry(employee,user,"CREDIT",delta,input.reason().trim(),clock.instant(),key,null,null,input.evidenceAssetId(),current,posting));
            } else journal.append(head,new Entry(employee,user,"ADJUSTMENT",delta,input.reason().trim(),clock.instant(),key,
                    null,null,input.evidenceAssetId(),null,null),roots.getFirst(),null);
            entry=head.number()+1;
        }
        var available=head.seconds().add(delta);
        jdbc.update("""
                insert into compensatory_reconciliations(request_key,employee_id,confirmation_id,detail_id,actor_id,
                  net_before,expected_seconds,delta_seconds,entry_no,available_after,evidence_asset_id,reason,recorded_at)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,input.requestKey(),employee,input.confirmationId(),detail,user,net,expected,delta,entry,available,
                input.evidenceAssetId(),input.reason().trim(),Timestamp.from(clock.instant()));
        guard.audit(ctx,"LEAVE_COMPENSATORY_RECONCILE","OvertimeDetail",detail,input.reason(),
                Map.of("netSeconds",net.toPlainString(),"availableSeconds",head.seconds().toPlainString()),
                Map.of("confirmationId",input.confirmationId().toString(),"expectedSeconds",expected.toPlainString(),
                        "deltaSeconds",delta.toPlainString(),"availableSeconds",available.toPlainString(),"requestKey",input.requestKey().toString()));
        var fresh=guard.access(username,permission);
        if(!auth.canEmployee(fresh,permission,LeaveBalanceService.PROTECTED,employee,fresh.date())) throw AuthorizationService.denied();
        return new Reconciliation(input.requestKey(),input.confirmationId(),entry,delta,available);
    }
}
