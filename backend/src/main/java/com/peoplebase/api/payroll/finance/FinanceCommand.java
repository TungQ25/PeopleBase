package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import static com.peoplebase.api.payroll.finance.PayrollFinanceEvidenceGateway.*;

/** One enlisted command transaction: lock -> live authority -> replay/version -> proofs -> effect ->
 * authority/time recheck -> immutable audit. No transfer, Core rewrite, Close or Posting operation. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceCommand {
    final FinanceStore store;
    final FinanceAccess access;
    final FinanceSettlementStore settlement;
    final FinanceBusinessTime business;
    final FinanceView view;
    final FinanceAuditStore audit;
    final FinanceDependencies dependencies;
    final Clock clock;
    public java.time.Instant now(){return clock.instant();}
    public Access operator(Authentication authentication,String permission){
        var actor=access.require(access.live(authentication),permission);access.require(actor,readPermission(permission));
        if(FinanceAccess.DELIVER.equals(permission))access.require(actor,"payroll.view_payslip");
        if(actor.owner()||actor.employeeId()==null)throw com.peoplebase.api.auth.service.AuthorizationService.denied();
        return actor;
    }
    private String readPermission(String permission){return Set.of(FinanceAccess.ADJUST,FinanceAccess.ADJ_APPROVE).contains(permission)?FinanceAccess.ADJ_VIEW:FinanceAccess.VIEW;}
    private List<FinanceAccess.Authority> rights(Access actor,String permission,Map<String,Object> slip,FinanceBusinessTime.Context time){
        var rights=new ArrayList<FinanceAccess.Authority>();
        rights.addAll(access.slip(actor,readPermission(permission),slip,time.date(),false));
        rights.addAll(access.slip(actor,permission,slip,time.date(),true));
        if(FinanceAccess.DELIVER.equals(permission))rights.addAll(access.slip(actor,"payroll.view_payslip",slip,time.date(),false));
        return rights;
    }
    @FunctionalInterface interface Effect { Result apply(Flow flow); }
    record Result(List<String> records,List<String> related,String state) {
        static Result one(long id,String state){return new Result(List.of(Long.toString(id)),List.of(),state);}
    }
    class Flow {
        final Map<String,Object> slip;
        final Access actor;
        final FinanceBusinessTime.Context time;
        PayrollFinanceSourceGateway.SelectedProof source;
        Proof evidence;
        PayrollFinanceOperationalGateway.Context operation;
        PayrollFinanceOperationalGateway.Permit permit;
        final Map<String,String> facts=new LinkedHashMap<>();
        final List<Extra> extras=new ArrayList<>();
        record Extra(String permission,long employee,List<LocalDate> dates,boolean write,List<FinanceAccess.Authority> proofs) {}
        Flow(Map<String,Object> slip,Access actor,FinanceBusinessTime.Context time){this.slip=slip;this.actor=actor;this.time=time;}
        long id(){return store.number(slip,"id");}
        long employee(){return store.number(slip,"employee_id");}
        long account(){return actor.accountId();}
        void extra(String permission,long employee,List<LocalDate> dates,boolean write){
            extras.add(new Extra(permission,employee,List.copyOf(dates),write,access.grant(actor,permission,employee,dates,write)));
        }
        String sourceVersion(){return view.selected(slip).sourceDigest();}
        void prove(PayrollFinanceOperationalGateway.Operation action){
            source=dependencies.selected(view.selected(slip));
            operation=new PayrollFinanceOperationalGateway.Context(action,employee(),store.number(slip,"period_id"),sourceVersion());
            permit=dependencies.operational(operation,clock.instant());
        }
        String assetDigest(Long asset){
            if(asset==null)return null;
            var row=store.one("select lower(sha256) as sha256,byte_size from document_assets where id=? for share",asset);
            if(store.number(row,"byte_size")<=0)throw new BusinessRuleException("Chứng từ chưa có nội dung hợp lệ.");
            return (String)row.get("sha256");
        }
        Proof evidence(Purpose purpose,Long instruction,String method,String status,BigDecimal amount,LocalDate date,
                String reference,Long asset,Long previous,Long original){
            var context=new PayrollFinanceEvidenceGateway.Context(purpose,employee(),id(),store.number(slip,"run_id"),store.number(slip,"period_id"),
                instruction,method,status,amount,date,reference,asset,previous,original,sourceVersion());
            var proof=dependencies.evidence(context,account(),assetDigest(asset),clock,ZoneId.of(time.timezone()));
            if(date!=null && proof.occurredAt().isBefore(store.instant(slip,"run_approved_at")))
                throw new ConflictException("Giao dịch thực tế có trước thời điểm duyệt nguồn lương.");
            evidence=proof;return proof;
        }
        Proof existingPayment(Map<String,Object> payment){
            return evidence("REVERSED".equals(payment.get("status"))?Purpose.PAYMENT_REVERSAL:Purpose.PAYMENT_ATTEMPT,store.number(payment,"instruction_id"),(String)payment.get("method"),
                (String)payment.get("status"),store.money(payment,"amount"),store.day(payment,"payment_date"),(String)payment.get("reference"),
                payment.get("evidence_asset_id")==null?null:store.number(payment,"evidence_asset_id"),
                payment.get("preceding_attempt_id")==null?null:store.number(payment,"preceding_attempt_id"),
                payment.get("original_success_id")==null?null:store.number(payment,"original_success_id"));
        }
        void chronology(LocalDate date,LocalDate original){
            FinanceRules.chronology(date,store.instant(slip,"run_approved_at").atZone(ZoneId.of(time.timezone())).toLocalDate(),time.date(),original);
        }
    }
    Map<String,Object> execute(long id,String permission,String action,String route,Object request,String version,String key,
            String reason,Authentication authentication,Effect effect){
        return execute(id,permission,action,route,request,version,key,reason,authentication,List.of(),flow->{},effect);
    }
    Map<String,Object> execute(long id,String permission,String action,String route,Object request,String version,String key,
            String reason,Authentication authentication,List<Long> periods,java.util.function.Consumer<Flow> beforeReplay,Effect effect){
        operator(authentication,permission);
        var initial=store.slip(id,false);var actor=access.lock(authentication,List.of(store.number(initial,"employee_id")));
        // All multi-period Finance commands use the same Owner reservation, then ascending period IDs.
        var lockedPeriods=new TreeSet<Long>(periods);lockedPeriods.add(store.number(initial,"period_id"));
        for(long period:lockedPeriods)store.period(period,true);
        var slip=settlement.lock(id,actor.accountId());var time=business.begin();
        var rights=rights(actor,permission,slip,time);
        var flow=new Flow(slip,actor,time);beforeReplay.accept(flow);
        var command=new FinanceAuditStore.Command("PAYROLL_FINANCE_"+action,id,actor.accountId(),key,
            audit.requestDigest(Map.of("route",route,"request",request)));
        var prior=audit.replay(command);
        if(prior!=null){business.recheck(time);recheck(authentication,slip,time,permission,rights);extraRights(flow,authentication);return response(prior);}
        view.expected(id,version);
        var result=effect.apply(flow);
        business.recheck(time);recheck(authentication,slip,time,permission,rights);
        rights.addAll(extraRights(flow,authentication));
        if(flow.permit!=null)FinanceProofs.operational(flow.operation,flow.permit,clock.instant());
        if(flow.evidence!=null){
            flow.facts.put("evidenceOccurredAt",flow.evidence.occurredAt().toString());
            flow.facts.put("evidenceTimezone",flow.evidence.sourceTimezone());
            flow.facts.put("evidenceCorrelation",flow.evidence.correlationId());
        }
        var receipt=audit.append(command,cursor->new FinanceAuditStore.Trail(version,view.version(id,cursor),result.records(),result.related(),result.state(),
            flow.source==null?null:new FinanceAuditStore.Stamp(flow.source.canonicalVersion(),flow.source.digest()),
            flow.evidence==null?null:new FinanceAuditStore.Stamp(flow.evidence.evidenceVersion(),flow.evidence.digest()),
            flow.permit==null?null:new FinanceAuditStore.Stamp(flow.permit.authorityVersion(),flow.permit.digest()),
            rights.stream().distinct().map(FinanceAccess.Authority::audit).toList(),time.date(),time.timezone(),time.lineage(),flow.facts),reason,clock.instant());
        return response(receipt);
    }
    private List<FinanceAccess.Authority> extraRights(Flow flow,Authentication authentication){
        var rights=new ArrayList<FinanceAccess.Authority>();
        for(var extra:flow.extras){
            if(!extra.proofs().equals(access.grant(access.live(authentication),extra.permission(),extra.employee(),extra.dates(),extra.write())))
                throw new ConflictException("Grant nguồn bổ sung đã thay đổi trong khi thực hiện.");
            rights.addAll(extra.proofs());
        }
        return rights;
    }
    private void recheck(Authentication authentication,Map<String,Object> slip,FinanceBusinessTime.Context time,String permission,List<FinanceAccess.Authority> before){
        var actor=access.live(authentication);var after=rights(actor,permission,slip,time);
        if(!before.equals(after))throw new ConflictException("Grant hoặc phạm vi đã thay đổi trong khi thực hiện.");
    }
    private Map<String,Object> response(FinanceAuditStore.Receipt receipt){
        return Map.of("auditId",Long.toString(receipt.auditId()),"recordIds",receipt.trail().recordIds(),
            "version",receipt.trail().afterVersion(),"state",receipt.trail().resultState());
    }
}
