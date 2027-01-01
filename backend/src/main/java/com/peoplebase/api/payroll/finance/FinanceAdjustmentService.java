package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Packet;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.peoplebase.api.payroll.finance.PayrollFinanceSourceGateway.*;

/** Native adjustments only. No source creation, approved Payslip rewrite or Posting operation. */
@Service
@RequiredArgsConstructor
@Transactional
class FinanceAdjustmentService {
    private final FinanceStore store;
    private final FinanceAccess access;
    private final FinanceCommand command;
    private final FinanceView view;
    private final FinanceBusinessTime time;
    private final FinanceDependencies dependencies;
    record Basis(Packet packet,Handover context,Map<String,Object> target) {}
    record Quote(Calculation proof,String version) {}
    private Basis basis(long id){
        var row=store.handover(id);var p=store.json().readValue((String)row.get("packet"),Packet.class);
        String digest=store.jdbc().queryForObject("select encode(packet_hash,'hex') from payroll_finance_handovers where id=?",String.class,id);
        if(p.id()!=id||p.reconciliationId()!=store.number(row,"reconciliation_id")||p.originPeriodId()!=store.number(row,"period_id"))
            throw new ConflictException("Gói bàn giao không cùng nguồn bất biến.");
        return new Basis(p,new Handover(id,p.reconciliationId(),p.revision(),p.originPeriodId(),p.originRunId(),p.originSnapshotId(),
            p.payslipId(),p.employeeId(),p.targetPeriodId(),p.sourceFingerprint(),digest),store.period(p.targetPeriodId(),false));
    }
    private Basis origin(long adjustment){
        var row=store.one("select handover_id from payroll_finance_adjustment_links where adjustment_id=?",adjustment);
        return basis(store.number(row,"handover_id"));
    }
    private void scopes(com.peoplebase.api.auth.service.AuthorizationService.Access actor,Basis b,FinanceBusinessTime.Context date,String action,boolean write){
        var dates=dates(b,date.date());
        access.grant(actor,FinanceAccess.ADJ_VIEW,b.packet().employeeId(),dates,false);
        if(action!=null){
            if(write)FinanceSoD.operational(new FinanceSoD.Actor(actor.accountId(),actor.employeeId(),actor.owner()?"SYSTEM_OWNER":"MEMBER","ACTIVE"),b.packet().employeeId());
            access.grant(actor,action,b.packet().employeeId(),dates,write);
        }
    }
    private List<java.time.LocalDate> dates(Basis b,java.time.LocalDate today){
        var dates=new TreeSet<>(access.dates(store.slip(b.packet().payslipId(),false),today));
        dates.addAll(access.dates(store.period(b.packet().targetPeriodId(),false),today));return List.copyOf(dates);
    }
    private void targetRights(FinanceCommand.Flow flow,Basis b,String action){
        // One grant for each permission must cover the UNION, not one Role per period.
        flow.extra(FinanceAccess.ADJ_VIEW,b.packet().employeeId(),dates(b,flow.time.date()),false);
        flow.extra(action,b.packet().employeeId(),dates(b,flow.time.date()),true);
    }
    private Quote calculate(Basis b){
        var p=b.packet();
        var target=store.period(p.targetPeriodId(),false);
        if(!"OPEN".equals(target.get("status")))throw new ConflictException("Kỳ đích chưa mở hoặc đã khóa.");
        var current=store.one("select revision_no,source_fingerprint from payroll_source_reconciliations where origin_run_id=? and employee_id=? order by revision_no desc limit 1",p.originRunId(),p.employeeId());
        if(store.number(current,"revision_no")!=p.revision()||!p.sourceFingerprint().equals(current.get("source_fingerprint")))
            throw new ConflictException("Đối soát đã có phiên bản thay thế.");
        var proof=dependencies.calculation(b.context());
        if(proof.lines().stream().allMatch(l->l.signedDelta().signum()==0))throw new ConflictException("Không có chênh lệch để lập điều chỉnh.");
        var groups=new HashMap<String,BigDecimal>();
        var nativeRows=new ArrayList<Map<String,Object>>();
        for(var line:proof.lines()){
            if(line.signedDelta().signum()==0)continue;
            var item=store.one("select * from payroll_items where id=? for share",line.originItemId());
            var old=store.source(line.oldSourceId());var fresh=store.source(line.newSourceId());
            boolean belongs=p.items().stream().anyMatch(l->l.component().equals(line.component())&&l.direction().equals(line.direction())&&l.originalItemIds().contains(line.originItemId()));
            if(!belongs||store.number(item,"run_id")!=p.originRunId()||store.number(item,"employee_id")!=p.employeeId()
                ||store.number(item,"payslip_id")!=p.payslipId()||store.number(item,"snapshot_id")!=p.originSnapshotId()
                ||store.number(item,"source_reference_id")!=line.oldSourceId()||!line.component().equals(item.get("component_code"))
                ||!line.direction().equals(item.get("direction"))||!line.sourceKind().equals(item.get("source_kind"))
                ||store.money(item,"amount").compareTo(line.originalAmount())!=0
                ||store.number(old,"snapshot_id")!=p.originSnapshotId()||store.number(old,"employee_id")!=p.employeeId()
                ||store.number(fresh,"employee_id")!=p.employeeId()||!line.sourceKind().equals(old.get("source_kind"))
                ||!line.sourceKind().equals(fresh.get("source_kind"))||!line.oldSourceIdentity().equals(old.get("source_identity"))
                ||!line.newSourceIdentity().equals(fresh.get("source_identity")))throw new ConflictException("Item/source/identity không khớp gói bàn giao.");
            // Recognition is exclusively POSTED linked component delta; no DRAFT/APPROVED debt reduction.
            var recognized=store.jdbc().queryForObject("""
                select coalesce(sum(a.signed_amount),0) from payroll_adjustments a join payroll_finance_adjustment_links l on l.adjustment_id=a.id
                where a.origin_item_id=? and a.status='POSTED'
                """,BigDecimal.class,line.originItemId());
            if(recognized.compareTo(line.recognizedDelta())!=0)throw new ConflictException("Delta đã ghi nhận không còn cùng nguồn.");
            groups.merge(line.component()+":"+line.direction(),line.signedDelta(),BigDecimal::add);
            nativeRows.add(Map.of("item",item,"old",old,"new",fresh));
        }
        for(var item:p.items())if(groups.getOrDefault(item.component()+":"+item.direction(),BigDecimal.ZERO).compareTo(item.remainingDelta())!=0)
            throw new ConflictException("Calculation không phủ đủ các component của Handover.");
        BigDecimal net=proof.lines().stream().map(l->"EARNING".equals(l.direction())?l.signedDelta():l.signedDelta().negate()).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(net.compareTo(p.remainingNetDelta())!=0)throw new ConflictException("Calculation không đúng net delta bàn giao.");
        return new Quote(proof,view.hash(Map.of("packet",b.context(),"proof",proof,"target",target,"native",nativeRows)));
    }
    public List<Map<String,Object>> handovers(Authentication authentication){
        var actor=access.require(access.live(authentication),FinanceAccess.ADJ_VIEW);var date=time.begin();
        var result=new ArrayList<Map<String,Object>>();var visible=new ArrayList<Basis>();
        for(var row:store.rows("select id from payroll_finance_handovers order by id desc")){
            var b=basis(store.number(row,"id"));
            try{scopes(actor,b,date,null,false);}catch(AccessDeniedException outside){continue;}
            var p=b.packet();var slip=store.slip(p.payslipId(),false);var value=new LinkedHashMap<String,Object>();
            value.put("id",Long.toString(p.id()));value.put("payslipId",Long.toString(p.payslipId()));value.put("employeeName",slip.get("employee_name"));
            value.put("originPeriod",slip.get("period_code"));value.put("targetPeriod",b.target().get("code"));value.put("revision",p.revision());
            value.put("remainingNetDelta",p.remainingNetDelta().toPlainString());value.put("version",view.version(p.payslipId()));
            value.put("received",Boolean.TRUE.equals(store.jdbc().queryForObject("select exists(select 1 from payroll_finance_receipts where handover_id=?)",Boolean.class,p.id())));
            result.add(value);visible.add(b);
        }
        var live=access.live(authentication);for(var b:visible)scopes(live,b,date,null,false);time.recheck(date);return List.copyOf(result);
    }
    public Map<String,Object> quote(long handover,Authentication authentication){
        var actor=command.operator(authentication,FinanceAccess.ADJUST);var b=basis(handover);var date=time.begin();scopes(actor,b,date,FinanceAccess.ADJUST,true);
        String version=view.version(b.packet().payslipId());var quote=calculate(b);
        var operation=new PayrollFinanceOperationalGateway.Context(PayrollFinanceOperationalGateway.Operation.ADJUSTMENT_CALCULATION,b.packet().employeeId(),b.packet().targetPeriodId(),quote.version());
        var permit=dependencies.operational(operation,command.now());
        scopes(access.live(authentication),b,date,FinanceAccess.ADJUST,true);view.expected(b.packet().payslipId(),version);time.recheck(date);
        FinanceProofs.operational(operation,permit,command.now());
        return Map.of("handoverId",Long.toString(handover),"payslipId",Long.toString(b.packet().payslipId()),"version",version,"quoteVersion",quote.version(),
            "remainingNetDelta",b.packet().remainingNetDelta().toPlainString(),"lines",quote.proof().lines().stream().filter(l->l.signedDelta().signum()!=0).map(l->Map.of(
                "originItemId",Long.toString(l.originItemId()),"component",l.component(),"direction",l.direction(),"signedAmount",l.signedDelta().toPlainString(),"policyVersion",l.policyVersion())).toList());
    }
    public List<Map<String,Object>> list(Authentication authentication){
        var actor=access.require(access.live(authentication),FinanceAccess.ADJ_VIEW);var date=time.begin();var results=new ArrayList<Map<String,Object>>();var visible=new ArrayList<Basis>();
        for(var row:store.rows("select a.* from payroll_adjustments a join payroll_finance_adjustment_links l on l.adjustment_id=a.id order by a.id desc")){
            var b=origin(store.number(row,"id"));try{scopes(actor,b,date,null,false);}catch(AccessDeniedException outside){continue;}
            var value=new LinkedHashMap<String,Object>(row);value.put("handoverId",Long.toString(b.packet().id()));value.put("payslipId",Long.toString(b.packet().payslipId()));
            value.put("employeeName",store.slip(b.packet().payslipId(),false).get("employee_name"));value.put("originPeriod",store.period(b.packet().originPeriodId(),false).get("code"));value.put("targetPeriod",b.target().get("code"));
            value.put("version",view.version(b.packet().payslipId()));var allowed=new ArrayList<String>();
            for(String action:List.of("EDIT","SUBMIT","APPROVE","REJECT"))try{
                FinanceRules.adjustmentStep((String)row.get("status"),action);
                String permission=Set.of("APPROVE","REJECT").contains(action)?FinanceAccess.ADJ_APPROVE:FinanceAccess.ADJUST;
                scopes(actor,b,date,permission,true);if(Set.of("APPROVE","REJECT").contains(action))independent(actor.accountId(),row,b.packet().payslipId());
                allowed.add(action);
            }catch(AccessDeniedException|ConflictException outside){/* Exact row eligibility; no exception grant. */}
            value.put("allowedActions",allowed);results.add(value);visible.add(b);
        }
        var live=access.live(authentication);for(var b:visible)scopes(live,b,date,null,false);time.recheck(date);return List.copyOf(results);
    }
    private static final List<String> REPORT_READ=List.of(FinanceAccess.ADJ_VIEW,"payroll.view_report","payroll.view","payroll.view_payslip");
    private void reportRights(com.peoplebase.api.auth.service.AuthorizationService.Access actor,Map<String,Object> row,FinanceBusinessTime.Context date){
        var days=new TreeSet<>(access.dates(store.period(store.number(row,"origin_period_id"),false),date.date()));
        days.addAll(access.dates(store.period(store.number(row,"target_period_id"),false),date.date()));
        for(String permission:REPORT_READ) access.grant(actor,permission,store.number(row,"employee_id"),days,false);
    }
    private List<Map<String,Object>> reportPopulation(long period,FinanceAdjustmentReport.Basis basis,
            com.peoplebase.api.auth.service.AuthorizationService.Access actor,FinanceBusinessTime.Context date){
        var visible=new ArrayList<Map<String,Object>>();
        String column=basis==FinanceAdjustmentReport.Basis.ORIGIN?"origin_period_id":"target_period_id";
        for(var row:store.rows("select a.* from payroll_adjustments a join payroll_finance_adjustment_links l on l.adjustment_id=a.id where a."+column+"=? order by a.id desc",period))
            try{reportRights(actor,row,date);visible.add(row);}catch(AccessDeniedException denied){/* Before parsing private handover content or counting. */}
        return visible;
    }
    public FinanceAdjustmentReport report(long period,FinanceAdjustmentReport.Basis basis,int page,int size,Authentication authentication){
        var actor=access.live(authentication);for(String permission:REPORT_READ)access.require(actor,permission);
        if(period<1||basis==null||page<0||size<1||size>100)throw new BusinessRuleException("Bộ lọc báo cáo không hợp lệ.");
        var date=time.begin();var source=reportPopulation(period,basis,actor,date);
        var rows=new ArrayList<FinanceAdjustmentReport.Row>();var counts=new TreeMap<String,Long>();
        var versions=new LinkedHashMap<Long,String>();
        for(var row:source){
            var b=origin(store.number(row,"id"));scopes(actor,b,date,null,false);
            String version=view.version(b.packet().payslipId());versions.put(b.packet().payslipId(),version);
            String status=(String)row.get("status");counts.merge(status,1L,Long::sum);
            rows.add(new FinanceAdjustmentReport.Row(row.get("id").toString(),row.get("employee_id").toString(),row.get("origin_period_id").toString(),
                row.get("target_period_id").toString(),row.get("origin_run_id").toString(),row.get("origin_item_id").toString(),
                (String)row.get("source_kind"),row.get("old_source_id").toString(),row.get("new_source_id").toString(),
                row.get("signed_amount").toString(),status,Long.toString(b.packet().id()),b.packet().revision(),b.packet().sourceFingerprint(),version));
        }
        var live=access.live(authentication);for(String permission:REPORT_READ)access.require(live,permission);
        for(var row:source)reportRights(live,row,date);
        if(!source.equals(reportPopulation(period,basis,live,date)))throw new ConflictException("Nguồn báo cáo Điều chỉnh đã thay đổi. Vui lòng tra cứu lại.");
        versions.forEach(view::expected);time.recheck(date);
        long offset=(long)page*size;
        var items=offset>=rows.size()?List.<FinanceAdjustmentReport.Row>of():List.copyOf(rows.subList((int)offset,(int)Math.min(offset+size,rows.size())));
        return new FinanceAdjustmentReport(Long.toString(period),basis,date.date().toString(),date.timezone(),date.lineage(),Map.copyOf(counts),items,rows.size(),page,size);
    }
    private Quote prove(FinanceCommand.Flow flow,Basis b,String expected,PayrollFinanceOperationalGateway.Operation operation){
        var quote=calculate(b);if(!quote.version().equals(expected))throw new ConflictException("Quote đã thay đổi; cần tính lại đúng gói và kỳ đích.");
        flow.operation=new PayrollFinanceOperationalGateway.Context(operation,b.packet().employeeId(),b.packet().targetPeriodId(),quote.version());
        flow.permit=dependencies.operational(flow.operation,command.now());
        flow.facts.put("handoverId",Long.toString(b.packet().id()));flow.facts.put("quoteVersion",quote.version());
        flow.facts.put("calculationVersion",quote.proof().canonicalVersion());flow.facts.put("calculationDigest",quote.proof().digest());
        return quote;
    }
    private void evidence(FinanceCommand.Flow flow,Basis b,Quote quote,long asset){
        flow.evidence(PayrollFinanceEvidenceGateway.Purpose.ADJUSTMENT,null,null,"ADJUSTMENT",b.packet().remainingNetDelta(),null,
            store.json().writeValueAsString(Map.of("handoverId",Long.toString(b.packet().id()),"quoteVersion",quote.version(),"targetPeriodId",Long.toString(b.packet().targetPeriodId()))),asset,null,null);
    }
    public Map<String,Object> create(FinanceRequests.AdjustmentDraft request,Authentication actor){
        command.operator(actor,FinanceAccess.ADJUST);var b=basis(request.handoverId());
        return command.execute(b.packet().payslipId(),FinanceAccess.ADJUST,"ADJUSTMENT_DRAFT","adjustments",request,request.version(),request.idempotencyKey(),request.reason(),actor,List.of(b.packet().targetPeriodId()),
            flow->targetRights(flow,b,FinanceAccess.ADJUST),flow->{
                if(Boolean.TRUE.equals(store.jdbc().queryForObject("select exists(select 1 from payroll_finance_receipts where handover_id=?)",Boolean.class,b.packet().id())))throw new ConflictException("Gói đã được tiếp nhận; không tạo lại Adjustment.");
                var quote=prove(flow,b,request.quoteVersion(),PayrollFinanceOperationalGateway.Operation.ADJUSTMENT_SOURCE);evidence(flow,b,quote,request.evidenceAssetId());
                var ids=new ArrayList<Long>();int index=0;
                for(var line:quote.proof().lines())if(line.signedDelta().signum()!=0){
                    long id=store.jdbc().queryForObject("""
                        insert into payroll_adjustments(employee_id,origin_period_id,origin_run_id,origin_snapshot_id,origin_item_id,target_period_id,
                            source_kind,old_source_id,new_source_id,old_source_identity,new_source_identity,signed_amount,reason,evidence_asset_id,made_by_id,made_at,status,idempotency_key)
                        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'DRAFT',?) returning id
                        """,Long.class,b.packet().employeeId(),b.packet().originPeriodId(),b.packet().originRunId(),b.packet().originSnapshotId(),line.originItemId(),b.packet().targetPeriodId(),
                        line.sourceKind(),line.oldSourceId(),line.newSourceId(),line.oldSourceIdentity(),line.newSourceIdentity(),line.signedDelta(),request.reason(),request.evidenceAssetId(),flow.account(),Timestamp.from(command.now()),"finance:"+request.idempotencyKey()+":"+(++index));
                    ids.add(id);
                }
                dependencies.acknowledge(new Receipt(b.context(),ids,flow.account(),request.reason(),request.idempotencyKey(),quote.proof().canonicalVersion(),quote.proof().digest()));
                var links=store.jdbc().queryForList("select adjustment_id from payroll_finance_adjustment_links where handover_id=? order by adjustment_id",Long.class,b.packet().id());
                if(!new TreeSet<>(links).equals(new TreeSet<>(ids))||!Boolean.TRUE.equals(store.jdbc().queryForObject("select exists(select 1 from payroll_finance_receipts where handover_id=?)",Boolean.class,b.packet().id())))
                    throw new ConflictException("Chưa tiếp nhận atomically đủ Adjustment đúng gói.");
                return new FinanceCommand.Result(ids.stream().map(Object::toString).toList(),List.of(Long.toString(b.packet().id())),"DRAFT");
            });
    }
    public Map<String,Object> edit(long id,FinanceRequests.AdjustmentDraft request,Authentication actor){
        command.operator(actor,FinanceAccess.ADJUST);var b=origin(id);
        if(request.handoverId()!=b.packet().id())throw new ConflictException("Không đổi gói nguồn hoặc kỳ đích của Adjustment đã tiếp nhận.");
        return command.execute(b.packet().payslipId(),FinanceAccess.ADJUST,"ADJUSTMENT_EDIT","adjustments/"+id,request,request.version(),request.idempotencyKey(),request.reason(),actor,List.of(b.packet().targetPeriodId()),
            flow->targetRights(flow,b,FinanceAccess.ADJUST),flow->{
                var row=store.adjustment(id,true);FinanceRules.adjustmentStep((String)row.get("status"),"EDIT");
                var quote=prove(flow,b,request.quoteVersion(),PayrollFinanceOperationalGateway.Operation.ADJUSTMENT_SOURCE);exact(row,quote);evidence(flow,b,quote,request.evidenceAssetId());
                store.jdbc().update("update payroll_adjustments set reason=?,evidence_asset_id=? where id=?",request.reason(),request.evidenceAssetId(),id);
                return FinanceCommand.Result.one(id,"DRAFT");
            });
    }
    private void exact(Map<String,Object> row,Quote quote){
        var line=quote.proof().lines().stream().filter(l->l.originItemId()==store.number(row,"origin_item_id")).findFirst().orElseThrow(()->new ConflictException("Calculation không còn item nguồn."));
        if(line.oldSourceId()!=store.number(row,"old_source_id")||line.newSourceId()!=store.number(row,"new_source_id")
            ||!line.oldSourceIdentity().equals(row.get("old_source_identity"))||!line.newSourceIdentity().equals(row.get("new_source_identity"))
            ||line.signedDelta().compareTo(store.money(row,"signed_amount"))!=0)throw new ConflictException("Calculation đã khác Adjustment; cần từ chối bản cũ, không đổi lineage đã tiếp nhận.");
    }
    private void independent(long actor,Map<String,Object> row,long slip){
        FinanceSoD.distinctAccount(actor,store.number(row,"made_by_id"));
        // A person who revised this draft is also a maker for SoD; native original-maker history stays intact.
        if(Boolean.TRUE.equals(store.jdbc().queryForObject("""
            select exists(select 1 from audit_logs where entity_type='PayrollFinance' and entity_id=? and actor_id=?
              and action in ('PAYROLL_FINANCE_ADJUSTMENT_DRAFT','PAYROLL_FINANCE_ADJUSTMENT_EDIT')
              and jsonb_exists(after_data->'trail'->'recordIds',cast(? as text)))
            """,Boolean.class,slip,actor,Long.toString(store.number(row,"id")))))throw com.peoplebase.api.auth.service.AuthorizationService.denied();
    }
    private String signedQuote(long id,long slip){
        var row=store.optional("""
            select after_data->'trail'->'facts'->>'quoteVersion' as quote from audit_logs where entity_type='PayrollFinance' and entity_id=?
              and action in ('PAYROLL_FINANCE_ADJUSTMENT_DRAFT','PAYROLL_FINANCE_ADJUSTMENT_EDIT','PAYROLL_FINANCE_ADJUSTMENT_SUBMIT')
              and jsonb_exists(after_data->'trail'->'recordIds',cast(? as text)) order by id desc limit 1
            """,slip,Long.toString(id));
        if(row==null||row.get("quote")==null)throw new ConflictException("Thiếu calculation/version lineage đã ký của Adjustment.");
        return (String)row.get("quote");
    }
    public Map<String,Object> decide(long id,FinanceRequests.Decision request,Authentication actor){
        String permission="SUBMIT".equals(request.action())?FinanceAccess.ADJUST:FinanceAccess.ADJ_APPROVE;
        command.operator(actor,permission);var b=origin(id);
        return command.execute(b.packet().payslipId(),permission,"ADJUSTMENT_"+request.action(),"adjustments/"+id+"/decision",request,request.version(),request.idempotencyKey(),request.reason(),actor,List.of(b.packet().targetPeriodId()),
            flow->targetRights(flow,b,permission),flow->{
                var row=store.adjustment(id,true);FinanceRules.adjustmentStep((String)row.get("status"),request.action());
                if(!"SUBMIT".equals(request.action()))independent(flow.account(),row,b.packet().payslipId());
                // Reject stale DRAFT/PENDING independently: no source, evidence or operational gate.
                if("REJECT".equals(request.action())){store.jdbc().update("update payroll_adjustments set status='REJECTED' where id=?",id);return FinanceCommand.Result.one(id,"REJECTED");}
                var quote=prove(flow,b,signedQuote(id,b.packet().payslipId()),"SUBMIT".equals(request.action())?PayrollFinanceOperationalGateway.Operation.ADJUSTMENT_SOURCE:PayrollFinanceOperationalGateway.Operation.ADJUSTMENT_APPROVAL);
                exact(row,quote);evidence(flow,b,quote,store.number(row,"evidence_asset_id"));
                if("SUBMIT".equals(request.action()))store.jdbc().update("update payroll_adjustments set status='PENDING_APPROVAL' where id=?",id);
                else{
                    var grant=access.grant(flow.actor,permission,b.packet().employeeId(),dates(b,flow.time.date()),true).stream().filter(g->g.permission().equals(permission)).findFirst().orElseThrow().proof();
                    long permissionId=store.jdbc().queryForObject("select id from permissions where code=? and active",Long.class,permission);
                    store.jdbc().update("update payroll_adjustments set status='APPROVED',approved_by_id=?,approved_at=?,approval_role_grant_id=?,approval_role_id=?,approval_permission_id=? where id=?",
                        flow.account(),Timestamp.from(command.now()),grant.grantId(),grant.roleId(),permissionId,id);
                }
                return FinanceCommand.Result.one(id,"SUBMIT".equals(request.action())?"PENDING_APPROVAL":"APPROVED");
            });
    }
}
