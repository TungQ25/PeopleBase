package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ConflictException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Enlisted, fail-closed integration boundary. Availability never grants action permission or lifts HOLD.
 * No production provider is installed by this candidate. Command authorization belongs before this gate.
 */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceDependencies {
    private final ObjectProvider<PayrollFinanceSourceGateway> sources;
    private final ObjectProvider<PayrollFinanceEvidenceGateway> evidence;
    private final ObjectProvider<PayrollFinanceOperationalGateway> operations;
    private final ObjectProvider<PayrollFinanceDeliveryGateway> delivery;
    Map<String,Boolean> availability(){return Map.of("source",sources.stream().limit(2).count()==1,
        "evidence",evidence.stream().limit(2).count()==1,"operational",operations.stream().limit(2).count()==1,
        "delivery",delivery.stream().limit(2).count()==1);}

    private static <T> T required(ObjectProvider<T> providers) {
        // Do not silently choose @Primary or an arbitrary provider when integration is ambiguous.
        var available=providers.stream().limit(2).toList();
        if(available.size()!=1)throw unavailable();
        return available.getFirst();
    }
    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Dịch vụ xác minh Tài chính chưa đủ điều kiện.");
    }
    public PayrollFinanceSourceGateway.SelectedProof selected(PayrollFinanceSourceGateway.Selected context) {
        var proof=required(sources).verifySelected(context);
        FinanceProofs.selected(context,proof);
        return proof;
    }
    public PayrollFinanceSourceGateway.Calculation calculation(PayrollFinanceSourceGateway.Handover context) {
        var proof=required(sources).verifyAdjustment(context);
        FinanceProofs.calculation(context,proof);
        return proof;
    }
    public void acknowledge(PayrollFinanceSourceGateway.Receipt receipt){required(sources).acknowledge(receipt);}
    public PayrollFinanceSourceGateway.CloseProof close(PayrollFinanceSourceGateway.Close context) {
        var proof=required(sources).verifyClose(context);
        if(proof==null||!context.equals(proof.context())||proof.blockers()==null
                ||!FinanceProofs.stamp(proof.canonicalVersion(),proof.digest()))
            throw new ConflictException("Thiếu proof Close đúng kỳ, roster và selected source.");
        // Incomplete sources/blockers are returned to the readiness evaluator, never treated as ready.
        return proof;
    }
    public PayrollFinanceEvidenceGateway.Proof evidence(PayrollFinanceEvidenceGateway.Context context,long actor,
            String nativeAssetDigest,Instant now,ZoneId approvedBusinessZone) {
        var proof=required(evidence).verify(context,actor);
        FinanceProofs.evidence(context,proof,nativeAssetDigest,now,approvedBusinessZone);
        return proof;
    }
    public PayrollFinanceEvidenceGateway.Proof evidence(PayrollFinanceEvidenceGateway.Context context,long actor,
            String nativeAssetDigest,Clock clock,ZoneId approvedBusinessZone) {
        var proof=required(evidence).verify(context,actor);
        // Verification can complete after entry; compare actual time to the clock AFTER the provider.
        FinanceProofs.evidence(context,proof,nativeAssetDigest,clock.instant(),approvedBusinessZone);
        return proof;
    }
    public PayrollFinanceOperationalGateway.Permit operational(PayrollFinanceOperationalGateway.Context context,Instant now) {
        var proof=required(operations).verify(context);
        FinanceProofs.operational(context,proof,now);
        return proof;
    }
    public List<PayrollFinanceEvidenceGateway.Candidate> candidates(PayrollFinanceEvidenceGateway.Context context,long actor){
        var values=required(evidence).candidates(context,actor);if(values==null)throw unavailable();
        var ids=new HashSet<Long>();
        for(var value:values)if(value==null||value.assetId()<=0||!ids.add(value.assetId())||FinanceRules.blank(value.label())||FinanceRules.blank(value.version()))throw unavailable();
        return List.copyOf(values);
    }
    public List<PayrollFinanceDeliveryGateway.Recipient> recipients(PayrollFinanceDeliveryGateway.Artifact artifact,long operator) {
        var candidates=required(delivery).recipients(artifact,operator);
        if(candidates==null)throw unavailable();
        var ids=new HashSet<String>();
        for(var candidate:candidates) {
            if(candidate==null||FinanceRules.blank(candidate.reference())||FinanceRules.blank(candidate.maskedLabel())||!ids.add(candidate.reference()))
                throw unavailable();
        }
        return List.copyOf(candidates);
    }
    public PayrollFinanceDeliveryGateway.Prepared prepareDelivery(PayrollFinanceDeliveryGateway.Context context,Instant now) {
        var artifact=context.artifact();
        operational(new PayrollFinanceOperationalGateway.Context(PayrollFinanceOperationalGateway.Operation.SECURE_DELIVERY,
            artifact.employeeId(),artifact.periodId(),artifact.sourceVersion()),now);
        var proof=required(delivery).prepare(context);
        FinanceProofs.delivery(context,proof,now);
        return proof;
    }
    public PayrollFinanceDeliveryGateway.Prepared prepareDelivery(PayrollFinanceDeliveryGateway.Context context,Clock clock){
        var artifact=context.artifact();
        operational(new PayrollFinanceOperationalGateway.Context(PayrollFinanceOperationalGateway.Operation.SECURE_DELIVERY,
            artifact.employeeId(),artifact.periodId(),artifact.sourceVersion()),clock.instant());
        var proof=required(delivery).prepare(context);FinanceProofs.delivery(context,proof,clock.instant());return proof;
    }
    public PayrollFinanceDeliveryGateway.Receipt receipt(String deliveryReference,String receiptReference,long operator){
        return required(delivery).verifyReceipt(deliveryReference,receiptReference,operator);
    }
}
