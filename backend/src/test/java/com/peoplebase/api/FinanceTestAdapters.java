package com.peoplebase.api;

import com.peoplebase.api.payroll.finance.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Test-only attestation protocol fixture. Legacy native tuples are NOT modern Payroll integration proof.
 * No bank transfer, scanner or production storage. Never packaged in the runtime artifact. */
@TestConfiguration(proxyBeanMethods=false)
class FinanceTestAdapters {
    static final String HASH="a".repeat(64);
    boolean available=true,expireGrant=false,receiptAvailable=true;
    volatile java.util.concurrent.CountDownLatch selectedRead,selectedContinue;
    String calculationVersion="TEST_ONLY_CALCULATION:1";
    final Map<String,Instant> occurred=new HashMap<>();
    final Map<String,PayrollFinanceDeliveryGateway.Prepared> deliveries=new HashMap<>();
    void reset(){available=true;expireGrant=false;receiptAvailable=true;selectedRead=null;selectedContinue=null;calculationVersion="TEST_ONLY_CALCULATION:1";occurred.clear();deliveries.clear();}
    void ready(){if(!available)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"test-only unavailable");}
    @Bean PayrollFinanceSourceGateway financeTestSource(JdbcTemplate jdbc){return new PayrollFinanceSourceGateway(){
        public SelectedProof verifySelected(Selected context){
            ready();var row=jdbc.queryForMap("select run_id,period_id,snapshot_id,employee_id,net_amount from payroll_payslips where id=?",context.payslipId());
            if(((Number)row.get("run_id")).longValue()!=context.runId()||((Number)row.get("period_id")).longValue()!=context.periodId()
                    ||((Number)row.get("snapshot_id")).longValue()!=context.snapshotId()||((Number)row.get("employee_id")).longValue()!=context.employeeId()
                    ||((java.math.BigDecimal)row.get("net_amount")).compareTo(context.net())!=0)throw new IllegalStateException("test tuple mismatch");
            var reached=selectedRead;var resume=selectedContinue;
            if(reached!=null&&resume!=null){reached.countDown();try{
                if(!resume.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Isolated report barrier timed out");
            }catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}}
            return new SelectedProof(context,"TEST_ONLY_LEGACY_TUPLE",HASH);
        }
        public Calculation verifyAdjustment(Handover context){
            ready();var row=jdbc.queryForMap("""
                select i.id,i.source_reference_id as old_id,o.source_identity as old_identity,n.id as new_id,n.source_identity as new_identity
                from payroll_items i join payroll_source_references o on o.id=i.source_reference_id
                join payroll_source_references n on n.employee_id=i.employee_id and n.period_id=? and n.source_kind='MANUAL'
                where i.payslip_id=? and i.component_code='OTHER_EARNINGS'
                """,context.targetPeriodId(),context.payslipId());
            var line=new Line(((Number)row.get("id")).longValue(),((Number)row.get("old_id")).longValue(),((Number)row.get("new_id")).longValue(),"MANUAL","OTHER_EARNINGS","EARNING",
                new java.math.BigDecimal("100"),new java.math.BigDecimal("120"),java.math.BigDecimal.ZERO,new java.math.BigDecimal("20"),(String)row.get("old_identity"),(String)row.get("new_identity"),"TEST_ONLY_POLICY:1");
            return new Calculation(context,List.of(line),List.of(),calculationVersion,HASH);
        }
        public void acknowledge(PayrollFinanceSourceGateway.Receipt receipt){
            ready();if(!receiptAvailable)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            var payload=jdbc.queryForObject("select jsonb_build_object('sourceFingerprint',packet->>'sourceFingerprint')::text from payroll_finance_handovers where id=?",String.class,receipt.context().id());
            jdbc.update("insert into payroll_finance_receipts(request_key,handover_id,actor_id,payload) values(?,?,?,cast(? as jsonb))",UUID.nameUUIDFromBytes(receipt.requestKey().getBytes(java.nio.charset.StandardCharsets.UTF_8)),receipt.context().id(),receipt.actorId(),payload);
            for(long id:receipt.adjustmentIds())jdbc.update("insert into payroll_finance_adjustment_links(handover_id,adjustment_id) values(?,?)",receipt.context().id(),id);
        }
        public CloseProof verifyClose(Close context){
            ready();var ids=jdbc.queryForList("select id from payroll_payslips where run_id=? and period_id=? order by id desc",Long.class,context.selectedRunId(),context.periodId());
            if(!ids.equals(context.payslipIds()))throw new IllegalStateException("test roster mismatch");
            return new CloseProof(context,true,List.of(),"TEST_ONLY_COMPLETE_ROSTER",HASH);
        }
    };}
    @Bean PayrollFinanceOperationalGateway financeTestOperational(Clock clock){return context->{ready();
        return new PayrollFinanceOperationalGateway.Permit(context,"TEST_ONLY_NO_HOLD_RELEASE","test:1",HASH,clock.instant().plusSeconds(60));};}
    @Bean PayrollFinanceEvidenceGateway financeTestEvidence(JdbcTemplate jdbc,Clock clock){return new PayrollFinanceEvidenceGateway(){
      public java.util.List<Candidate> candidates(Context context,long actor){ready();return List.of(new Candidate(601,"Test-only verified evidence","fixture:1"));}
      public Proof verify(Context context,long actor){
        ready();String correlation=context.reference()==null?"fixture-asset-"+context.assetId():context.reference();
        if(context.previousPaymentId()!=null)correlation=jdbc.queryForObject("select reference from payroll_payment_records where id=?",String.class,context.previousPaymentId());
        String key=Objects.toString(context.reference(),context.purpose().name());
        Instant at=occurred.computeIfAbsent(key,ignored->clock.instant());
        if(expireGrant){expireGrant=false;jdbc.update("update account_roles set valid_to=clock_timestamp()-interval '1 second' where account_id=? and role_id=970",actor);}
        return new PayrollFinanceEvidenceGateway.Proof(context,"TEST_ONLY_EVIDENCE:1",HASH,at,"UTC",correlation,context.assetId(),
            context.assetId()==null?null:"asset:1",context.assetId()==null?null:jdbc.queryForObject("select sha256 from document_assets where id=?",String.class,context.assetId()));
      }
    };}
    @Bean PayrollFinanceDeliveryGateway financeTestDelivery(Clock clock){return new PayrollFinanceDeliveryGateway(){
        public List<Recipient> recipients(Artifact artifact,long operator){ready();return List.of(new Recipient("person-"+artifact.employeeId(),"Người nhận đã xác minh •••"+artifact.employeeId()));}
        public Prepared prepare(Context context){
            ready();var value=new Prepared(context,"delivery-"+UUID.randomUUID(),context.recipientReference(),"VERIFIED_SECURE_CHANNEL",
                "TEST_ONLY_IDENTITY",HASH,context.artifact().artifactDigest(),"TEST_ONLY_POLICY",clock.instant().plusSeconds(60));
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){
                @Override public void afterCommit(){deliveries.put(value.deliveryReference(),value);}
            });
            return value;
        }
        public Receipt verifyReceipt(String deliveryReference,String receiptReference,long operator){
            ready();var value=deliveries.get(deliveryReference);if(value==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            return new Receipt(deliveryReference,value.verifiedRecipientReference(),value.artifactDigest(),"DELIVERED",clock.instant(),"TEST_ONLY_RECEIPT",HASH);
        }
    };}
}
