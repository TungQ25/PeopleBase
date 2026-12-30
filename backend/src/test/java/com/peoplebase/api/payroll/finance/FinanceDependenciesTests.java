package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.support.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceDependenciesTests {
    final DefaultListableBeanFactory beans=new DefaultListableBeanFactory();
    final Instant now=Instant.parse("2026-12-30T08:00:00Z");
    final String hash="a".repeat(64);
    FinanceDependencies gate(){return new FinanceDependencies(beans.getBeanProvider(PayrollFinanceSourceGateway.class),
        beans.getBeanProvider(PayrollFinanceEvidenceGateway.class),beans.getBeanProvider(PayrollFinanceOperationalGateway.class),
        beans.getBeanProvider(PayrollFinanceDeliveryGateway.class));}
    PayrollFinanceSourceGateway.Selected selected(long slip){return new PayrollFinanceSourceGateway.Selected(slip,2,3,4,102,1,1,new BigDecimal("100"),LocalDate.of(2026,12,30),hash);}
    PayrollFinanceSourceGateway.Handover handover(){return new PayrollFinanceSourceGateway.Handover(1,2,1,3,4,5,6,102,7,hash,hash);}
    PayrollFinanceSourceGateway.Close close(){return new PayrollFinanceSourceGateway.Close(3,2,4,List.of(1L),hash);}
    PayrollFinanceOperationalGateway.Context operation(){return new PayrollFinanceOperationalGateway.Context(PayrollFinanceOperationalGateway.Operation.PAYMENT,102,3,hash);}
    PayrollFinanceDeliveryGateway.Artifact artifact(){return new PayrollFinanceDeliveryGateway.Artifact(1,2,3,102,1,5,hash,hash);}
    PayrollFinanceDeliveryGateway.Context delivery(){return new PayrollFinanceDeliveryGateway.Context(artifact(),"verified-person-102",101,"Payslip delivery","isolated-test");}
    PayrollFinanceEvidenceGateway.Context evidence(){return new PayrollFinanceEvidenceGateway.Context(PayrollFinanceEvidenceGateway.Purpose.PAYMENT_ATTEMPT,
        102,1,2,3,4L,"CASH","SUCCESS",new BigDecimal("100"),LocalDate.of(2026,12,30),"transaction-1",5L,null,null,hash);}
    void unavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call){
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(503));
    }
    PayrollFinanceSourceGateway source(AtomicInteger calls,long actualSlip){return new PayrollFinanceSourceGateway(){
        public SelectedProof verifySelected(Selected context){calls.incrementAndGet();return new SelectedProof(selected(actualSlip),"canonical:1",hash);}
        public Calculation verifyAdjustment(Handover context){throw new UnsupportedOperationException();}
        public CloseProof verifyClose(Close context){calls.incrementAndGet();return new CloseProof(context,false,List.of("CALCULATION_BLOCKER"),"canonical:1",hash);}
    };}
    PayrollFinanceDeliveryGateway deliveryProvider(AtomicInteger calls){return new PayrollFinanceDeliveryGateway(){
        public List<Recipient> recipients(Artifact a,long operator){return List.of(new Recipient("verified-person-102","Người nhận đã xác minh •••102"));}
        public Prepared prepare(Context context){calls.incrementAndGet();return new Prepared(context,"delivery-1",context.recipientReference(),
            "VERIFIED_SECURE_CHANNEL","identity:1",hash,hash,"approved-policy:1",now.plusSeconds(60));}
        public Receipt verifyReceipt(String delivery,String receipt,long operator){throw new UnsupportedOperationException();}
    };}
    @Test void noProviderCannotProduceSourceEvidenceOperationalOrDeliveryReadiness(){
        var gate=gate();
        unavailable(()->gate.selected(selected(1)));unavailable(()->gate.calculation(handover()));unavailable(()->gate.close(close()));
        unavailable(()->gate.evidence(evidence(),101,hash,now,ZoneOffset.UTC));unavailable(()->gate.operational(operation(),now));
        unavailable(()->gate.recipients(artifact(),101));unavailable(()->gate.prepareDelivery(delivery(),now));
    }
    @Test void ambiguousSourceFailsClosedEvenWhenOneProviderIsPrimary(){
        var calls=new AtomicInteger();var primary=new RootBeanDefinition();primary.setBeanClass(PayrollFinanceSourceGateway.class);
        primary.setInstanceSupplier(()->source(calls,1));primary.setPrimary(true);beans.registerBeanDefinition("primary",primary);
        beans.registerSingleton("other",source(calls,1));
        unavailable(()->gate().selected(selected(1)));assertThat(calls).hasValue(0);
    }
    @Test void independentlyReturnedSourceStillMustMatchExactTupleAndBlockedCloseStaysBlocked(){
        var calls=new AtomicInteger();beans.registerSingleton("source",source(calls,1));
        assertThat(gate().selected(selected(1)).context()).isEqualTo(selected(1));
        assertThatThrownBy(()->gate().selected(selected(2))).isInstanceOf(ConflictException.class);
        var proof=gate().close(close());assertThat(proof.complete()).isFalse();assertThat(proof.blockers()).containsExactly("CALCULATION_BLOCKER");
    }
    @Test void installingEvidenceNeverCreatesOperationalAuthority(){
        beans.registerSingleton("evidence",(PayrollFinanceEvidenceGateway)(context,actor)->new PayrollFinanceEvidenceGateway.Proof(context,
            "evidence:1",hash,now.minusSeconds(1),"UTC","transaction-1",5L,"asset:1",hash));
        assertThat(gate().evidence(evidence(),101,hash,now,ZoneOffset.UTC).evidenceVersion()).isEqualTo("evidence:1");
        unavailable(()->gate().operational(operation(),now));
    }
    @Test void expiredOperationalAuthorityCannotBeUsedAsRelease(){
        beans.registerSingleton("operations",(PayrollFinanceOperationalGateway)context->new PayrollFinanceOperationalGateway.Permit(context,
            "isolated-owner-fixture","authority:1",hash,now));
        assertThatThrownBy(()->gate().operational(operation(),now)).isInstanceOf(ConflictException.class);
    }
    @Test void secureDeliveryProviderCannotPrepareLeaseWithoutIndependentOperationalPermit(){
        var calls=new AtomicInteger();beans.registerSingleton("delivery",deliveryProvider(calls));
        unavailable(()->gate().prepareDelivery(delivery(),now));assertThat(calls).hasValue(0);
        beans.registerSingleton("operations",(PayrollFinanceOperationalGateway)context->new PayrollFinanceOperationalGateway.Permit(context,
            "isolated-owner-fixture","authority:1",hash,now.plusSeconds(60)));
        var prepared=gate().prepareDelivery(delivery(),now);
        assertThat(prepared.verifiedRecipientReference()).isEqualTo(delivery().recipientReference());assertThat(calls).hasValue(1);
    }
    @Test void recipientResultsAreImmutableAndOnlyContainProviderVerifiedOpaqueReferenceAndMaskedLabel(){
        beans.registerSingleton("delivery",deliveryProvider(new AtomicInteger()));
        var recipients=gate().recipients(artifact(),101);
        assertThat(recipients).hasSize(1);assertThat(recipients.getFirst().reference()).isEqualTo("verified-person-102");
        assertThatThrownBy(()->recipients.clear()).isInstanceOf(UnsupportedOperationException.class);
    }
    @Test void transactionInterceptorRejectsCallsBeforeAnyProviderWhenNoCallerTransactionExists(){
        var calls=new AtomicInteger();beans.registerSingleton("source",source(calls,1));
        var advice=new TransactionInterceptor();advice.setTransactionManager(new DataSourceTransactionManager(new DriverManagerDataSource()));
        advice.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var factory=new ProxyFactory(gate());factory.setProxyTargetClass(true);factory.addAdvice(advice);
        var proxy=(FinanceDependencies)factory.getProxy();
        assertThatThrownBy(()->proxy.selected(selected(1))).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(calls).hasValue(0);
    }
    @Test void evidenceUsesClockAfterProviderHasFinishedVerification(){
        var actual=new java.util.concurrent.atomic.AtomicReference<>(now);
        Clock moving=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return actual.get();}};
        beans.registerSingleton("evidence",(PayrollFinanceEvidenceGateway)(context,actor)->{
            actual.set(now.plusSeconds(1));
            return new PayrollFinanceEvidenceGateway.Proof(context,"evidence:1",hash,actual.get(),"UTC","transaction-1",5L,"asset:1",hash);
        });
        assertThat(gate().evidence(evidence(),101,hash,moving,ZoneOffset.UTC).occurredAt()).isEqualTo(now.plusSeconds(1));
    }
}
