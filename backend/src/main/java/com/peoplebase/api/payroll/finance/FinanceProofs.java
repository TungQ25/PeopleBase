package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.BusinessRuleException;
import java.time.*;
import java.util.*;
import static com.peoplebase.api.payroll.finance.PayrollFinanceSourceGateway.*;

/** Structural verifier at integration boundaries, after the provider independently verifies canonical truth.
 * This validates returned bindings/chronology; a correctly shaped digest alone is never source authority. */
public final class FinanceProofs {
    private FinanceProofs() {}
    public static boolean stamp(String version,String digest){return !FinanceRules.blank(version)&&digest!=null&&digest.matches("[a-f0-9]{64}");}
    public static void selected(Selected expected,SelectedProof proof){
        if(proof==null||!expected.equals(proof.context())||!stamp(proof.canonicalVersion(),proof.digest()))
            throw new ConflictException("Thiếu canonical proof hoặc proof không cùng exact Run/Payslip/nguồn.");
    }
    public static void calculation(Handover expected,Calculation proof){
        if(proof==null||!expected.equals(proof.context())||!stamp(proof.canonicalVersion(),proof.digest())||proof.lines()==null||proof.blockers()==null)
            throw new ConflictException("Thiếu proof chênh lệch đúng Handover/revision/nguồn gốc và kỳ đích.");
        if(!proof.blockers().isEmpty())throw new ConflictException("Nguồn điều chỉnh còn điều kiện chưa được xác minh, không tự bỏ qua.");
        var items=new HashSet<Long>();
        for(var line:proof.lines()){
            if(line==null||line.originItemId()<=0||!items.add(line.originItemId())||line.oldSourceId()<=0||line.newSourceId()<=0||line.oldSourceId()==line.newSourceId()
                    ||line.sourceKind()==null||!Set.of("COMPENSATION","ATTENDANCE","LEAVE","PAID_OT","KPI_BONUS","MANUAL","DEDUCTION").contains(line.sourceKind())
                    ||line.component()==null||!line.component().matches("[A-Z][A-Z0-9_]{0,29}")||line.direction()==null||!Set.of("EARNING","DEDUCTION").contains(line.direction())
                    ||FinanceRules.blank(line.oldSourceIdentity())||FinanceRules.blank(line.newSourceIdentity())||line.oldSourceIdentity().equals(line.newSourceIdentity())||FinanceRules.blank(line.policyVersion()))
                throw new ConflictException("Lineage Item/source/identity/policy của điều chỉnh không hợp lệ.");
            try{
                var delta=FinanceRules.delta(line.originalAmount(),line.correctedAmount()).subtract(FinanceRules.vnd(line.recognizedDelta(),true));
                if(delta.compareTo(FinanceRules.vnd(line.signedDelta(),true))!=0)
                    throw new ConflictException("Signed delta chưa trừ đúng các điều chỉnh đã được ghi nhận.");
            }catch(BusinessRuleException invalid){throw new ConflictException("Số tiền trong calculation proof không đúng nguồn VND đã xác minh.");}
        }
    }
    public static void operational(PayrollFinanceOperationalGateway.Context expected,PayrollFinanceOperationalGateway.Permit permit,Instant now){
        if(permit==null||!expected.equals(permit.context())||FinanceRules.blank(permit.authorityReference())||!stamp(permit.authorityVersion(),permit.digest())
                ||permit.validUntil()==null||!permit.validUntil().isAfter(now))
            throw new ConflictException("Chưa đủ thẩm quyền vận hành đã được phê duyệt hoặc bằng chứng đã hết hiệu lực.");
    }
    public static void evidence(PayrollFinanceEvidenceGateway.Context expected,PayrollFinanceEvidenceGateway.Proof proof,String nativeAssetDigest,Instant now,ZoneId businessZone){
        if(proof==null||!expected.equals(proof.context())||!stamp(proof.evidenceVersion(),proof.digest())||FinanceRules.blank(proof.correlationId())
                ||!Objects.equals(expected.assetId(),proof.assetId())||expected.assetId()!=null&&(!stamp(proof.assetVersion(),proof.assetDigest())||!Objects.equals(nativeAssetDigest,proof.assetDigest())))
            throw new ConflictException("Chứng cứ không đúng target/purpose/asset/version hoặc correlation thực tế.");
        FinanceRules.evidenceTime(proof.occurredAt(),now);
        try{ZoneId.of(proof.sourceTimezone());}catch(RuntimeException invalid){throw new ConflictException("Thiếu múi giờ nguồn có căn cứ cho chứng cứ.");}
        if(expected.paymentDate()!=null&&(businessZone==null||!proof.occurredAt().atZone(businessZone).toLocalDate().equals(expected.paymentDate())))
            throw new ConflictException("Ngày giao dịch không cùng actual instant theo ngày nghiệp vụ đã được phê duyệt.");
    }
    public static void delivery(PayrollFinanceDeliveryGateway.Context expected,PayrollFinanceDeliveryGateway.Prepared proof,Instant now){
        if(proof==null||!expected.equals(proof.context())||proof.deliveryReference()==null||!proof.deliveryReference().matches("[A-Za-z0-9:_-]{1,160}")||FinanceRules.blank(proof.verifiedRecipientReference())
                ||!expected.recipientReference().equals(proof.verifiedRecipientReference())||!expected.artifact().artifactDigest().equals(proof.artifactDigest())
                ||proof.channel()==null||!Set.of("AUTHENTICATED_PORTAL","VERIFIED_SECURE_CHANNEL").contains(proof.channel())||!stamp(proof.identityProofVersion(),proof.identityProofDigest())
                ||FinanceRules.blank(proof.policyVersion())||proof.expiresAt()==null||!proof.expiresAt().isAfter(now))
            throw new ConflictException("Chưa có người nhận/kênh bảo mật/đúng artifact và expiry đã được xác minh.");
    }
}
