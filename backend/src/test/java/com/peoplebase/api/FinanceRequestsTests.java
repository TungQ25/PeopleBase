package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.FinanceRequests.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceRequestsTests {
    final JsonMapper json=JsonMapper.builder().findAndAddModules().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    String payment(){return "{\"version\":\""+"a".repeat(64)+"\",\"instructionId\":1,\"status\":\"SUCCESS\",\"amount\":\"9007199254740993\",\"paymentDate\":\"2026-12-30\",\"reference\":\"External-transaction\",\"reason\":\"Verified evidence\",\"idempotencyKey\":\"fixture-key\"}";}
    @Test void preservesExactMoneyAndBusinessDateWithoutClientOwnedNetOrBalance(){
        var p=json.readValue(payment(),Payment.class);assertThat(p.amount()).isEqualByComparingTo("9007199254740993");assertThat(p.paymentDate()).isEqualTo(LocalDate.of(2026,12,30));
        try(var factory=Validation.buildDefaultValidatorFactory()){assertThat(factory.getValidator().validate(p)).isEmpty();}
    }
    @Test void strictCommandRejectsMassAssignmentEvenWhenGlobalMapperIgnoresUnknownFields(){
        for(String field:new String[]{"approvedBy","netAmount","balanceBefore","balanceAfter","originalDueDate","settlementStatus","actorId","@class"}){
            String input=payment().replaceFirst("\\{","{\""+field+"\":\"forged\",");
            assertThatThrownBy(()->json.readValue(input,Payment.class)).as(field).isInstanceOf(RuntimeException.class).hasMessageContaining(field);
        }
    }
    @Test void adjustmentDeltaAndApprovalFieldsCannotBeSuppliedByClient(){
        String draft="{\"handoverId\":1,\"quoteVersion\":\""+"b".repeat(64)+"\",\"evidenceAssetId\":1,\"reason\":\"Exact handover\",\"idempotencyKey\":\"fixture-key\"}";
        assertThat(json.readValue(draft,AdjustmentDraft.class).handoverId()).isEqualTo(1);
        for(String field:new String[]{"signedAmount","oldSourceId","newSourceId","approvedAt","postedRunId"})
            assertThatThrownBy(()->json.readValue(draft.replaceFirst("\\{","{\""+field+"\":1,"),AdjustmentDraft.class)).isInstanceOf(RuntimeException.class).hasMessageContaining(field);
    }
    @Test void validationRejectsMissingEvidenceBadVersionAndUnopenedPostingAction(){
        try(var factory=Validation.buildDefaultValidatorFactory()){
            var v=factory.getValidator();assertThat(v.validate(new Reconciliation("bad-version",0,"",""))).hasSize(4);
            assertThat(v.validate(new Decision("c".repeat(64),"POST","Not authorized by this lifecycle","fixture"))).hasSize(1);
            assertThat(v.validate(new Delivery("c".repeat(64),1,"","Verified recipient required","fixture"))).hasSize(1);
        }
    }
}
