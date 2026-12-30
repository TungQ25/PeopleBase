package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.*;
import com.peoplebase.api.common.exception.ConflictException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.finance.PayrollFinanceSourceGateway.*;

@Tag("unit")
class FinanceProofsTests {
    final String digest="a".repeat(64);final Instant now=Instant.parse("2026-12-30T01:00:00Z");
    BigDecimal n(String v){return new BigDecimal(v);}
    Selected selected(long run){return new Selected(1,run,2,3,102,1,1,n("100"),LocalDate.of(2026,12,30),digest);}
    Handover handover(){return new Handover(1,2,1,3,4,5,6,102,7,digest,digest);}
    Line line(String recognized,String delta){return new Line(1,2,3,"MANUAL","ARREARS","EARNING",n("100"),n("125"),n(recognized),n(delta),"old:1","new:2","policy:1");}
    @Test void selectedProofCannotSubstituteRunOrUseUnversionedDigest(){
        FinanceProofs.selected(selected(4),new SelectedProof(selected(4),"canonical:1",digest));
        assertThatThrownBy(()->FinanceProofs.selected(selected(4),new SelectedProof(selected(5),"canonical:1",digest))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->FinanceProofs.selected(selected(4),new SelectedProof(selected(4),"",digest))).isInstanceOf(ConflictException.class);
    }
    @Test void adjustmentSubtractsPriorRecognizedDeltaAndRejectsDuplicateItems(){
        FinanceProofs.calculation(handover(),new Calculation(handover(),List.of(line("10","15")),List.of(),"canonical:1",digest));
        assertThatThrownBy(()->FinanceProofs.calculation(handover(),new Calculation(handover(),List.of(line("10","25")),List.of(),"canonical:1",digest))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->FinanceProofs.calculation(handover(),new Calculation(handover(),List.of(line("10","15"),line("10","15")),List.of(),"canonical:1",digest))).isInstanceOf(ConflictException.class);
    }
    @Test void unresolvedCalculationReviewNeverBecomesReadyFromAWellFormedHash(){
        assertThatThrownBy(()->FinanceProofs.calculation(handover(),new Calculation(handover(),List.of(line("0","25")),List.of("TAX_REVIEW_REQUIRED"),"canonical:1",digest))).isInstanceOf(ConflictException.class);
        var other=new Handover(1,2,2,3,4,5,6,102,7,digest,digest);
        assertThatThrownBy(()->FinanceProofs.calculation(handover(),new Calculation(other,List.of(line("0","25")),List.of(),"canonical:1",digest))).isInstanceOf(ConflictException.class);
    }
    @Test void installingEvidenceDoesNotProduceAnOperationalPermitOrExtendExpiredAuthority(){
        var context=new PayrollFinanceOperationalGateway.Context(PayrollFinanceOperationalGateway.Operation.PAYMENT,102,1,digest);
        assertThatThrownBy(()->FinanceProofs.operational(context,null,now)).isInstanceOf(ConflictException.class);
        var expired=new PayrollFinanceOperationalGateway.Permit(context,"owner-decision","v1",digest,now);
        assertThatThrownBy(()->FinanceProofs.operational(context,expired,now)).isInstanceOf(ConflictException.class);
        FinanceProofs.operational(context,new PayrollFinanceOperationalGateway.Permit(context,"isolated-owner-fixture","v1",digest,now.plusSeconds(1)),now);
    }
    @Test void evidenceBindsPurposeAssetAndActualInstantToExplicitBusinessDate(){
        var context=new PayrollFinanceEvidenceGateway.Context(PayrollFinanceEvidenceGateway.Purpose.PAYMENT_ATTEMPT,102,1,2,3,4L,"CASH","SUCCESS",n("100"),LocalDate.of(2026,12,30),"verified-reference",5L,null,null,digest);
        var proof=new PayrollFinanceEvidenceGateway.Proof(context,"evidence:1",digest,now.minusSeconds(1),"UTC","isolated-correlation",5L,"asset:1",digest);
        FinanceProofs.evidence(context,proof,digest,now,ZoneId.of("Asia/Ho_Chi_Minh"));
        assertThatThrownBy(()->FinanceProofs.evidence(context,proof,"b".repeat(64),now,ZoneId.of("Asia/Ho_Chi_Minh"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->FinanceProofs.evidence(context,proof,digest,now,null)).isInstanceOf(ConflictException.class);
    }
    @Test void secureDeliveryRejectsOrdinaryEmailAndWrongRecipientEvenWithExactArtifact(){
        var artifact=new PayrollFinanceDeliveryGateway.Artifact(1,2,3,102,1,5,digest,digest);
        var context=new PayrollFinanceDeliveryGateway.Context(artifact,"recipient-102",101,"Verified identity","fixture-key");
        FinanceProofs.delivery(context,new PayrollFinanceDeliveryGateway.Prepared(context,"delivery-1","recipient-102","VERIFIED_SECURE_CHANNEL","identity:1",digest,digest,"policy:1",now.plusSeconds(60)),now);
        assertThatThrownBy(()->FinanceProofs.delivery(context,new PayrollFinanceDeliveryGateway.Prepared(context,"delivery-1","recipient-102","EMAIL","identity:1",digest,digest,"policy:1",now.plusSeconds(60)),now)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->FinanceProofs.delivery(context,new PayrollFinanceDeliveryGateway.Prepared(context,"delivery-1","recipient-103","VERIFIED_SECURE_CHANNEL","identity:1",digest,digest,"policy:1",now.plusSeconds(60)),now)).isInstanceOf(ConflictException.class);
    }
    @Test void sourceProofRosterAndBlockersCannotChangeThroughMutableCallerCollections(){
        var ids=new java.util.ArrayList<Long>(java.util.List.of(1L));
        var context=new PayrollFinanceSourceGateway.Close(2,3,4,ids,digest);
        var blockers=new java.util.ArrayList<String>(java.util.List.of("SOURCE_REVIEW_REQUIRED"));
        var proof=new PayrollFinanceSourceGateway.CloseProof(context,true,blockers,"canonical:1",digest);
        ids.clear();blockers.clear();
        assertThat(context.payslipIds()).containsExactly(1L);
        assertThat(proof.blockers()).containsExactly("SOURCE_REVIEW_REQUIRED");
        assertThatThrownBy(()->proof.blockers().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
