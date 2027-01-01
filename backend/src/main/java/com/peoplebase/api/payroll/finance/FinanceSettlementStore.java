package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

/** Native append operations, not an authorization or operational entry point.
 * The command service must verify grants, source/evidence, business date, operational permit and
 * request replay, and append V6 audit in this SAME transaction. No controller calls this store.
 * Reuses the Core Owner reservation before Period/Payslip locks. No Core data is written here.
 */
@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceSettlementStore {
    private final FinanceStore store;
    private final PayrollRunStore runStore;

    Map<String,Object> lock(long payslipId,long actorId) {
        runStore.reserve();
        var initial=store.slip(payslipId,false);
        FinanceSoD.operational(store.actor(actorId),store.number(initial,"employee_id"));
        store.period(store.number(initial,"period_id"),true);
        var slip=store.slip(payslipId,true);
        if(!"APPROVED".equals(slip.get("run_status")) || slip.get("selected_run_id")==null
                ||store.number(slip,"selected_run_id")!=store.number(slip,"run_id"))
            throw new ConflictException("Phiếu lương không còn thuộc Run đã duyệt đang được chọn.");
        return slip;
    }

    long instruction(long payslipId,int expectedRevision,String method,Long destinationAssetId,long actor,Instant recordedAt) {
        var slip=lock(payslipId,actor);
        if(!Set.of("CASH","BANK_TRANSFER").contains(method)
                ||("BANK_TRANSFER".equals(method)!=(destinationAssetId!=null)))
            throw new BusinessRuleException("Phương thức và chứng cứ điểm nhận không khớp.");
        int latest=store.jdbc().queryForObject("select coalesce(max(version_no),0) from payroll_payment_instructions where payslip_id=?",Integer.class,payslipId);
        if(latest!=expectedRevision || latest==Integer.MAX_VALUE)
            throw new ConflictException("Phiên bản chỉ dẫn thanh toán đã thay đổi.");
        return store.jdbc().queryForObject("""
            insert into payroll_payment_instructions(payslip_id,run_id,period_id,employee_id,version_no,method,
                destination_asset_id,recorded_by_id,recorded_at) values(?,?,?,?,?,?,?,?,?) returning id
            """,Long.class,payslipId,store.number(slip,"run_id"),store.number(slip,"period_id"),
            store.number(slip,"employee_id"),latest+1,method,destinationAssetId,actor,Timestamp.from(recordedAt));
    }

    record Attempt(long payslipId,long instructionId,String status,BigDecimal amount,LocalDate paymentDate,
        String reference,Long evidenceAssetId,String partialReason,Long precedingAttemptId,
        String idempotencyKey,long actor,Instant recordedAt) {}

    long attempt(Attempt request) {
        var slip=lock(request.payslipId(),request.actor());
        var instruction=store.instruction(request.instructionId());
        if(store.number(instruction,"payslip_id")!=request.payslipId())
            throw new ConflictException("Chỉ dẫn không thuộc phiếu lương này.");
        var amount=FinanceRules.payment(store.money(slip,"net_amount"),request.amount(),request.partialReason());
        Map<String,Object> previous=request.precedingAttemptId()==null?null:store.payment(request.precedingAttemptId());
        boolean resolved=previous!=null && Boolean.TRUE.equals(store.jdbc().queryForObject(
            "select exists(select 1 from payroll_payment_records where preceding_attempt_id=?)",Boolean.class,request.precedingAttemptId()));
        FinanceRules.attempt(request.status(),previous==null?null:(String)previous.get("status"),resolved,false);
        if(previous!=null && (store.number(previous,"payslip_id")!=request.payslipId()
                ||store.number(previous,"instruction_id")!=request.instructionId()
                ||store.money(previous,"amount").compareTo(amount)!=0))
            throw new ConflictException("Kết quả phải giữ đúng chỉ dẫn và số tiền của attempt gốc.");
        if(!"FAILED".equals(request.status())) {
            var totals=store.one("""
                select coalesce(sum(p.amount) filter(where p.status='SUCCESS' and not exists(
                    select 1 from payroll_payment_reconciliations r where r.payment_id=p.id)),0) as success,
                    coalesce(sum(p.amount) filter(where p.status='PENDING' and not exists(
                    select 1 from payroll_payment_records child where child.preceding_attempt_id=p.id)),0) as pending
                from payroll_payment_records p where p.payslip_id=?
                """,request.payslipId());
            var balance=store.money(store.outstanding(request.payslipId()),"outstanding_amount");
            FinanceRules.reserve(amount,FinanceRules.capacity(balance,store.money(totals,"success"),
                store.money(totals,"pending"),previous==null?BigDecimal.ZERO:amount));
        }
        return append(slip,instruction,request.status(),amount,request.paymentDate(),request.reference(),
            request.evidenceAssetId(),request.partialReason(),request.precedingAttemptId(),null,null,
            request.idempotencyKey(),request.actor(),request.recordedAt());
    }

    long reverse(long originalSuccessId,LocalDate date,String reference,long evidenceAssetId,
                 String idempotencyKey,long actor,Instant recordedAt) {
        var original=store.payment(originalSuccessId);
        var slip=lock(store.number(original,"payslip_id"),actor);
        if(!"SUCCESS".equals(original.get("status")))
            throw new ConflictException("Reversal chỉ liên kết SUCCESS gốc.");
        FinanceSoD.distinctAccount(actor,store.number(original,"recorded_by_id"));
        // Original amount/date/instruction are always derived from immutable persistence.
        var instruction=store.instruction(store.number(original,"instruction_id"));
        return append(slip,instruction,"REVERSED",store.money(original,"amount"),date,reference,evidenceAssetId,
            (String)original.get("partial_reason"),null,originalSuccessId,store.day(original,"payment_date"),
            idempotencyKey,actor,recordedAt);
    }

    private long append(Map<String,Object> slip,Map<String,Object> instruction,String status,BigDecimal amount,
            LocalDate date,String reference,Long evidenceAssetId,String partialReason,Long preceding,
            Long originalSuccess,LocalDate originalDate,String key,long actor,Instant recordedAt) {
        return store.jdbc().queryForObject("""
            insert into payroll_payment_records(instruction_id,payslip_id,period_id,run_id,employee_id,net_amount,
                amount,method,status,payment_date,reference,partial_reason,recorded_by_id,recorded_at,
                evidence_asset_id,preceding_attempt_id,original_success_id,original_payment_date,idempotency_key)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
            """,Long.class,store.number(instruction,"id"),store.number(slip,"id"),store.number(slip,"period_id"),
            store.number(slip,"run_id"),store.number(slip,"employee_id"),store.money(slip,"net_amount"),amount,
            instruction.get("method"),status,date,reference,partialReason,actor,Timestamp.from(recordedAt),
            evidenceAssetId,preceding,originalSuccess,originalDate,key);
    }

    Map<String,Object> reconcile(long paymentId,long evidenceAssetId,long actor,Instant recordedAt) {
        var payment=store.payment(paymentId);
        long payslipId=store.number(payment,"payslip_id");
        var slip=lock(payslipId,actor);
        var success="REVERSED".equals(payment.get("status"))?store.payment(store.number(payment,"original_success_id")):payment;
        FinanceSoD.distinctAccount(actor,store.number(success,"recorded_by_id"));
        if(store.optional("select payment_id from payroll_payment_reconciliations where payment_id=?",paymentId)!=null)
            throw new ConflictException("Giao dịch đã được đối soát; cần kiểm tra idempotency của lệnh gốc.");
        var latest=store.optional("select entry_no,balance_after from payroll_payment_reconciliations where payslip_id=? order by entry_no desc limit 1",payslipId);
        int previous=latest==null?0:Math.toIntExact(store.number(latest,"entry_no"));
        if(previous==Integer.MAX_VALUE)throw new ConflictException("Không thể tăng phiên bản sổ đối soát.");
        var balance=latest==null?store.money(slip,"net_amount"):store.money(latest,"balance_after");
        var after=FinanceRules.reconcile((String)payment.get("status"),balance,store.money(payment,"amount"));
        if(after.compareTo(store.money(slip,"net_amount"))>0)
            throw new ConflictException("Reversal vượt nghĩa vụ đã duyệt.");
        Long original=payment.get("original_success_id")==null?null:store.number(payment,"original_success_id");
        Integer originalEntry=null;
        if(original!=null) {
            var entry=store.optional("select entry_no from payroll_payment_reconciliations where payment_id=? and payslip_id=? and status='SUCCESS'",original,payslipId);
            if(entry==null)throw new ConflictException("Cần đối soát SUCCESS gốc trước reversal.");
            originalEntry=Math.toIntExact(store.number(entry,"entry_no"));
        }
        store.jdbc().update("""
            insert into payroll_payment_reconciliations(payment_id,payslip_id,status,net_amount,amount,entry_no,
                balance_before,balance_after,original_success_id,original_entry_no,reconciled_by_id,reconciled_at,evidence_asset_id)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,paymentId,payslipId,payment.get("status"),store.money(slip,"net_amount"),store.money(payment,"amount"),
            previous+1,balance,after,original,originalEntry,actor,Timestamp.from(recordedAt),evidenceAssetId);
        return store.one("select * from payroll_payment_reconciliations where payment_id=?",paymentId);
    }
}
