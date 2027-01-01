package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.peoplebase.api.payroll.finance.PayrollFinanceEvidenceGateway.Purpose;
import static com.peoplebase.api.payroll.finance.PayrollFinanceOperationalGateway.Operation;

@Service
@RequiredArgsConstructor
@Transactional
class FinancePaymentService {
    private final FinanceCommand command;
    private final FinanceStore store;
    private final FinanceSettlementStore settlement;
    public Map<String,Object> instruction(long id,FinanceRequests.Instruction request,Authentication actor){
        return command.execute(id,FinanceAccess.PAY,"INSTRUCTION","payslips/"+id+"/instructions",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            flow.prove(Operation.INSTRUCTION);
            if("BANK_TRANSFER".equals(request.method())){
                if(request.destinationAssetId()==null)throw new BusinessRuleException("Cần chứng cứ điểm nhận đã xác minh.");
                flow.evidence(Purpose.BANK_DESTINATION,null,request.method(),null,null,null,null,request.destinationAssetId(),null,null);
            }else if(request.destinationAssetId()!=null)throw new BusinessRuleException("Chỉ dẫn tiền mặt không nhận điểm chuyển khoản.");
            var prior=store.instructions(id);int revision=prior.isEmpty()?0:Math.toIntExact(store.number(prior.getLast(),"version_no"));
            return FinanceCommand.Result.one(settlement.instruction(id,revision,request.method(),request.destinationAssetId(),flow.account(),command.now()),"RECORDED");
        });
    }
    public Map<String,Object> payment(long id,FinanceRequests.Payment request,Authentication actor){
        return command.execute(id,FinanceAccess.PAY,"PAYMENT","payslips/"+id+"/payments",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            flow.prove(Operation.PAYMENT);flow.chronology(request.paymentDate(),null);
            var instruction=store.instruction(request.instructionId());
            if(store.number(instruction,"payslip_id")!=id)throw new ConflictException("Chỉ dẫn không thuộc phiếu lương này.");
            java.time.Instant failedAt=null;
            if(request.retryOfFailedId()!=null){
                var failed=store.payment(request.retryOfFailedId());
                if(request.precedingAttemptId()!=null||!"FAILED".equals(failed.get("status"))||store.number(failed,"payslip_id")!=id
                        ||request.reference().equals(failed.get("reference")))throw new ConflictException("Retry cần FAILED gốc và reference mới.");
                failedAt=flow.existingPayment(failed).occurredAt();
            }
            if("SUCCESS".equals(request.status())&&request.evidenceAssetId()==null)throw new BusinessRuleException("SUCCESS cần chứng từ đã xác minh.");
            var proof=flow.evidence(Purpose.PAYMENT_ATTEMPT,request.instructionId(),(String)instruction.get("method"),request.status(),
                request.amount(),request.paymentDate(),request.reference(),request.evidenceAssetId(),
                request.precedingAttemptId()!=null?request.precedingAttemptId():request.retryOfFailedId(),null);
            if(failedAt!=null && proof.occurredAt().isBefore(failedAt))throw new ConflictException("Retry thực tế có trước kết quả FAILED gốc.");
            if(request.precedingAttemptId()!=null){
                var prior=store.payment(request.precedingAttemptId());
                if(store.number(prior,"payslip_id")!=id)throw new ConflictException("Attempt gốc khác phiếu.");
                var originalProof=flow.existingPayment(prior);
                if(!proof.correlationId().equals(originalProof.correlationId())||proof.occurredAt().isBefore(originalProof.occurredAt()))
                    throw new ConflictException("Kết quả không cùng giao dịch hoặc có trước attempt gốc.");
                flow.evidence=proof;
            }
            long payment=settlement.attempt(new FinanceSettlementStore.Attempt(id,request.instructionId(),request.status(),request.amount(),request.paymentDate(),request.reference(),
                request.evidenceAssetId(),request.partialReason(),request.precedingAttemptId(),request.idempotencyKey(),flow.account(),command.now()));
            var links=new ArrayList<String>();if(request.precedingAttemptId()!=null)links.add(request.precedingAttemptId().toString());
            if(request.retryOfFailedId()!=null)links.add(request.retryOfFailedId().toString());
            return new FinanceCommand.Result(List.of(Long.toString(payment)),links,request.status());
        });
    }
    public Map<String,Object> reverse(long paymentId,FinanceRequests.Reversal request,Authentication actor){
        command.operator(actor,FinanceAccess.REVERSE);
        var original=store.payment(paymentId);long id=store.number(original,"payslip_id");
        return command.execute(id,FinanceAccess.REVERSE,"REVERSE","payments/"+paymentId+"/reversals",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            if(!"SUCCESS".equals(original.get("status")))throw new ConflictException("Reversal cần SUCCESS gốc.");
            FinanceSoD.distinctAccount(flow.account(),store.number(original,"recorded_by_id"));
            flow.prove(Operation.PAYMENT_REVERSAL);flow.chronology(request.paymentDate(),store.day(original,"payment_date"));
            var prior=flow.existingPayment(original);
            var proof=flow.evidence(Purpose.PAYMENT_REVERSAL,store.number(original,"instruction_id"),(String)original.get("method"),"REVERSED",
                store.money(original,"amount"),request.paymentDate(),request.reference(),request.evidenceAssetId(),null,paymentId);
            if(proof.occurredAt().isBefore(prior.occurredAt()))throw new ConflictException("Reversal thực tế có trước giao dịch gốc.");
            long reversed=settlement.reverse(paymentId,request.paymentDate(),request.reference(),request.evidenceAssetId(),request.idempotencyKey(),flow.account(),command.now());
            return new FinanceCommand.Result(List.of(Long.toString(reversed)),List.of(Long.toString(paymentId)),"REVERSED");
        });
    }
    public Map<String,Object> reconcile(long paymentId,FinanceRequests.Reconciliation request,Authentication actor){
        command.operator(actor,FinanceAccess.RECONCILE);
        var payment=store.payment(paymentId);long id=store.number(payment,"payslip_id");
        return command.execute(id,FinanceAccess.RECONCILE,"RECONCILE","payments/"+paymentId+"/reconciliations",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            var success="REVERSED".equals(payment.get("status"))?store.payment(store.number(payment,"original_success_id")):payment;
            FinanceSoD.distinctAccount(flow.account(),store.number(success,"recorded_by_id"));
            if(!Set.of("SUCCESS","REVERSED").contains(payment.get("status")))throw new ConflictException("Chỉ đối soát SUCCESS hoặc REVERSED.");
            flow.prove(Operation.RECONCILIATION);
            flow.existingPayment(payment);
            flow.evidence(Purpose.PAYMENT_RECONCILIATION,store.number(payment,"instruction_id"),(String)payment.get("method"),(String)payment.get("status"),
                store.money(payment,"amount"),store.day(payment,"payment_date"),(String)payment.get("reference"),request.evidenceAssetId(),null,
                payment.get("original_success_id")==null?null:store.number(payment,"original_success_id"));
            settlement.reconcile(paymentId,request.evidenceAssetId(),flow.account(),command.now());
            return FinanceCommand.Result.one(paymentId,"RECONCILED");
        });
    }
}
