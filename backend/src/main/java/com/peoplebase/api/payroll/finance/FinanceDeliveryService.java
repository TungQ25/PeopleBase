package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import static com.peoplebase.api.payroll.finance.PayrollFinanceDeliveryGateway.*;

@Service
@RequiredArgsConstructor
@Transactional
class FinanceDeliveryService {
    private final FinanceStore store;
    private final FinanceCommand command;
    private final FinanceAccess access;
    private final FinanceBusinessTime time;
    private final FinanceDependencies dependencies;
    private final FinanceView view;
    private final Clock clock;
    private Artifact artifact(Map<String,Object> slip){
        var doc=store.currentDocument(store.number(slip,"id"));
        if(doc==null||!Set.of("PUBLISH","REPLACE").contains(doc.get("operation"))||doc.get("artifact_asset_id")==null
                ||doc.get("sha256")==null||store.number(doc,"byte_size")<=0)
            throw new ConflictException("Phiếu chưa có bản công bố hiện hành đủ điều kiện cung cấp.");
        return new Artifact(store.number(slip,"id"),store.number(slip,"run_id"),store.number(slip,"period_id"),store.number(slip,"employee_id"),
            Math.toIntExact(store.number(doc,"revision_no")),store.number(doc,"artifact_asset_id"),(String)doc.get("sha256"),view.selected(slip).sourceDigest());
    }
    public Map<String,Object> recipients(long id,Authentication authentication){
        var actor=command.operator(authentication,FinanceAccess.DELIVER);var date=time.begin();var slip=store.slip(id,false);
        access.slip(actor,FinanceAccess.VIEW,slip,date.date(),false);access.slip(actor,FinanceAccess.DELIVER,slip,date.date(),true);
        access.slip(actor,"payroll.view_payslip",slip,date.date(),false);
        String version=view.version(id);var artifact=artifact(slip);var candidates=dependencies.recipients(artifact,actor.accountId());
        var live=access.live(authentication);access.slip(live,FinanceAccess.VIEW,slip,date.date(),false);
        access.slip(live,FinanceAccess.DELIVER,slip,date.date(),true);access.slip(live,"payroll.view_payslip",slip,date.date(),false);
        view.expected(id,version);time.recheck(date);
        return Map.of("version",version,"documentRevision",artifact.documentRevision(),"recipients",candidates);
    }
    public Map<String,Object> prepare(long id,FinanceRequests.Delivery request,Authentication actor){
        return command.execute(id,FinanceAccess.DELIVER,"DELIVERY_PREPARE","payslips/"+id+"/deliveries",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            flow.prove(PayrollFinanceOperationalGateway.Operation.SECURE_DELIVERY);var artifact=artifact(flow.slip);
            if(artifact.documentRevision()!=request.documentRevision())throw new ConflictException("Bản công bố đã thay đổi.");
            var recipients=dependencies.recipients(artifact,flow.account());
            if(recipients.stream().noneMatch(r->r.reference().equals(request.recipientReference())))throw com.peoplebase.api.auth.service.AuthorizationService.denied();
            var context=new PayrollFinanceDeliveryGateway.Context(artifact,request.recipientReference(),flow.account(),request.reason(),request.idempotencyKey());
            var prepared=dependencies.prepareDelivery(context,clock);
            flow.facts.putAll(Map.of("deliveryReference",prepared.deliveryReference(),"recipientReference",prepared.verifiedRecipientReference(),
                "artifactDigest",prepared.artifactDigest(),"identityProofVersion",prepared.identityProofVersion(),"identityProofDigest",prepared.identityProofDigest(),
                "channel",prepared.channel(),"policyVersion",prepared.policyVersion(),"expiresAt",prepared.expiresAt().toString(),
                "preparedAt",clock.instant().toString(),"documentRevision",Integer.toString(artifact.documentRevision())));
            flow.facts.put("artifactAssetId",Long.toString(artifact.assetId()));
            flow.facts.put("recipientLabel",recipients.stream().filter(r->r.reference().equals(request.recipientReference())).findFirst().orElseThrow().maskedLabel());
            return new FinanceCommand.Result(List.of(prepared.deliveryReference()),List.of(),"PREPARED");
        });
    }
    private JsonNode delivery(String reference){
        var row=store.optional("""
            select after_data::text as data from audit_logs where entity_type='PayrollFinance' and action='PAYROLL_FINANCE_DELIVERY_PREPARE'
                and after_data->'trail'->'facts'->>'deliveryReference'=? order by id desc limit 1
            """,reference);
        if(row==null)throw new ResourceNotFoundException("Không tìm thấy lần cung cấp phiếu.");
        return store.json().readTree((String)row.get("data"));
    }
    public Map<String,Object> receipt(String reference,FinanceRequests.DeliveryReceipt request,Authentication actor){
        command.operator(actor,FinanceAccess.DELIVER);var original=delivery(reference);
        long id=original.required("command").required("payslipId").asLong();var facts=original.required("trail").required("facts");
        return command.execute(id,FinanceAccess.DELIVER,"DELIVERY_RECEIPT","deliveries/"+reference+"/receipts",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            if(Boolean.TRUE.equals(store.jdbc().queryForObject("""
                select exists(select 1 from audit_logs where entity_type='PayrollFinance' and entity_id=?
                    and action='PAYROLL_FINANCE_DELIVERY_RECEIPT' and after_data->'trail'->'facts'->>'deliveryReference'=?
                    and after_data->'trail'->'facts'->>'receiptReference'=?)
                """,Boolean.class,id,reference,request.receiptReference())))throw new ConflictException("Receipt này đã được ghi nhận.");
            flow.prove(PayrollFinanceOperationalGateway.Operation.SECURE_DELIVERY);
            var proof=dependencies.receipt(reference,request.receiptReference(),flow.account());
            if(proof==null||!reference.equals(proof.deliveryReference())||!facts.required("recipientReference").asString().equals(proof.verifiedRecipientReference())
                    ||!facts.required("artifactDigest").asString().equals(proof.artifactDigest())||!FinanceProofs.stamp(proof.evidenceVersion(),proof.evidenceDigest())
                    ||proof.occurredAt()==null||proof.occurredAt().isAfter(clock.instant())||proof.occurredAt().isBefore(Instant.parse(facts.required("preparedAt").asString()))
                    ||!Set.of("DELIVERED","FAILED","EXPIRED","REVOKED").contains(Objects.toString(proof.status(),""))
                    ||"DELIVERED".equals(proof.status())&&proof.occurredAt().isAfter(Instant.parse(facts.required("expiresAt").asString())))
                throw new ConflictException("Receipt chưa xác minh đúng người nhận, artifact, thời gian và policy cung cấp.");
            flow.facts.putAll(Map.of("deliveryReference",reference,"receiptReference",request.receiptReference(),"recipientReference",proof.verifiedRecipientReference(),
                "artifactDigest",proof.artifactDigest(),"receiptOccurredAt",proof.occurredAt().toString(),"evidenceVersion",proof.evidenceVersion(),"evidenceDigest",proof.evidenceDigest()));
            return new FinanceCommand.Result(List.of(reference),List.of(Long.toString(original.required("auditId").asLong())),proof.status());
        });
    }
    public List<Map<String,Object>> history(long id,Authentication authentication){
        var actor=access.require(access.live(authentication),FinanceAccess.VIEW);var date=time.begin();var slip=store.slip(id,false);
        access.slip(actor,FinanceAccess.VIEW,slip,date.date(),false);access.slip(actor,"payroll.view_payslip",slip,date.date(),false);
        String version=view.version(id);var results=new ArrayList<Map<String,Object>>();
        for(var event:store.events("PayrollFinance",id)){
            if(!Set.of("PAYROLL_FINANCE_DELIVERY_PREPARE","PAYROLL_FINANCE_DELIVERY_RECEIPT").contains(event.get("action")))continue;
            var trail=store.json().readTree((String)event.get("after_data")).required("trail");var facts=trail.required("facts");
            var value=new LinkedHashMap<String,Object>();value.put("auditId",event.get("id"));value.put("state",trail.required("resultState").asString());
            value.put("recordedAt",event.get("occurred_at"));value.put("actor",event.get("actor_username"));
            for(String key:List.of("deliveryReference","recipientLabel","documentRevision","channel","expiresAt","receiptOccurredAt"))
                if(facts.hasNonNull(key))value.put(key,facts.required(key).asString());
            results.add(value);
        }
        var live=access.live(authentication);access.slip(live,FinanceAccess.VIEW,slip,date.date(),false);access.slip(live,"payroll.view_payslip",slip,date.date(),false);
        view.expected(id,version);time.recheck(date);return List.copyOf(results);
    }
}
