package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

/** Prepares immutable signed calculations for Finance. It never approves or posts an adjustment. */
@Service
@Validated
@RequiredArgsConstructor
public class PayrollApprovedReconciliationService {
    private final PayrollRunStore runs;
    private final PayrollRunFoundation access;
    private final PayrollCalculationStore snapshots;
    private final PayrollCorrectionProjection projection;
    private final PayrollPolicyDecision decisions;
    private final CompensationFoundation compensation;
    private final PayrollFoundation audit;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final java.time.Clock clock;
    private final PayrollContractEquivalence contractEquivalence;
    private final com.peoplebase.api.payroll.repository.PayrollContractStore contractSources;
    private record Item(long id,String component,String direction,BigDecimal amount) {}

    @Transactional(propagation=Propagation.MANDATORY)
    public void verifyCurrent(long id) {
        var row=jdbc.queryForMap("select period_id,origin_run_id,source_fingerprint,payload from payroll_source_reconciliations where id=?",id);
        var input=json.readValue(row.get("payload").toString(),Reconcile.class);
        var captured=snapshots.loadApproved(((Number)row.get("period_id")).longValue(),((Number)row.get("origin_run_id")).longValue());
        verifyContracts(captured,input.employeeId());
        var computed=projection.compute(captured.source(),input,0,clock.instant());
        if(!fingerprint(captured,input,computed).equals(row.get("source_fingerprint")))
            throw new ConflictException("Nguồn đối soát đã thay đổi, cần phiên bản đối soát mới.");
    }

    private void verifyContracts(PayrollCalculationStore.Captured captured,long employee) {
        for (var day:captured.source().employees().stream().filter(d->d.employeeId()==employee).toList()) {
            var matches=contractSources.intersecting(captured.source().policy().periodId(),day.employeeId()).stream()
                    .filter(c->c.id()==day.contract().id()).toList();
            if (matches.size()!=1 || !contractEquivalence.equivalent(captured.snapshotId(),day.employeeId(),day.date(),day.contract(),matches.getFirst()))
                throw new ConflictException("Contract source lineage changed after capture.");
        }
    }

    private String fingerprint(PayrollCalculationStore.Captured captured,Reconcile input,PayrollCorrectionProjection.Computed computed) {
        var candidate=computed.candidate();
        String basis=json.writeValueAsString(Map.of("origin",HexFormat.of().formatHex(captured.fingerprint()),"employee",input.employeeId(),
                "basis",computed.basis(),"ot",candidate.overtime(),"kpi",candidate.bonuses()));
        return jdbc.queryForObject("select encode(sha256(convert_to(cast(? as jsonb)::text,'UTF8')),'hex')",String.class,basis);
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Reconciliation reconcile(@Positive long period,@NotNull @Valid Reconcile input,String username) {
        runs.reserve();long actor=access.begin(username,Action.RECONCILE,true);
        var header=runs.period(period,true);var authority=access.authorize(username,header,Action.RECONCILE);
        var target=runs.period(input.targetPeriodId(),true);
        access.authorize(username,target,Action.RECONCILE);
        access.authorizeEmployee(username,period,input.employeeId(),Action.RECONCILE);
        access.authorizeEmployee(username,input.targetPeriodId(),input.employeeId(),Action.RECONCILE);
        var payload=json.writeValueAsString(input);
        var old=jdbc.query("select result,period_id=? and actor_id=? and payload=cast(? as jsonb) from payroll_source_reconciliations where request_key=?",
                (r,n)->{
            if(!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Reconciliation.class);
        },period,actor,payload,input.requestKey());
        if(!old.isEmpty()) return old.getFirst();
        var run=runs.run(period,input.originRunVersion());
        if(!Objects.equals(header.selectedRunId(),run.id()) || !"APPROVED".equals(run.status()) || run.workflowVersion()!=1)
            throw new ConflictException("Chỉ đối soát selected APPROVED Run đầy đủ.");
        if(input.targetPeriodId()==period || !"OPEN".equals(target.status())
                || !Boolean.TRUE.equals(jdbc.queryForObject("select first_input_locked_at is null and start_date>(select end_date from payroll_periods where id=?) from payroll_periods where id=?",
                    Boolean.class,period,input.targetPeriodId()))) throw new ConflictException("Kỳ nhận phải ở sau kỳ nguồn và chưa từng khóa input.");
        if(!decisions.lockDecision(input.evidenceAssetId(),actor,clock.instant())) throw new BusinessRuleException("Cần chứng từ quyết định hợp lệ thuộc người lập.");
        var captured=snapshots.loadApproved(period,run.id());
        verifyContracts(captured,input.employeeId());
        for(var rate:input.rates()) compensation.lockAssignment(username,new CompensationFoundation.Target(input.employeeId(),rate.from(),rate.toExclusive()));
        int previous=jdbc.queryForObject("select coalesce(max(revision_no),0) from payroll_source_reconciliations where origin_run_id=? and employee_id=?",Integer.class,run.id(),input.employeeId());
        if(previous!=input.expectedPreviousRevision()) throw new ConflictException("Phiên bản đối soát đã đổi.");
        var computed=projection.compute(captured.source(),input,actor,clock.instant());
        var items=jdbc.query("select id,component_code,direction,amount from payroll_items where run_id=? and employee_id=? order by id",
                (r,n)->new Item(r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4)),run.id(),input.employeeId());
        var originalNet=jdbc.queryForObject("select net_amount from payroll_payslips where run_id=? and employee_id=?",BigDecimal.class,run.id(),input.employeeId());
        if(originalNet==null || originalNet.compareTo(computed.original().net())!=0) throw new ConflictException("Engine không khớp phiếu gốc, cần đối soát legacy trước.");
        var deltas=new ArrayList<Delta>();
        var keys=new TreeSet<String>();items.forEach(i->keys.add(i.component()+"/"+i.direction()));
        computed.corrected().items().forEach(i->keys.add(i.component()+"/"+i.direction()));
        for(String key:keys) {
            String[] parts=key.split("/");
            var originals=items.stream().filter(i->i.component().equals(parts[0]) && i.direction().equals(parts[1])).toList();
            var amount=originals.stream().map(Item::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var verified=computed.original().items().stream().filter(i->i.component().equals(parts[0]) && i.direction().equals(parts[1])).map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            if(amount.compareTo(verified)!=0) throw new ConflictException("Thành phần tính lại không khớp nguồn gốc.");
            var corrected=computed.corrected().items().stream().filter(i->i.component().equals(parts[0]) && i.direction().equals(parts[1])).map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            deltas.add(new Delta(deltas.size()+1,parts[0],parts[1],originals.stream().map(Item::id).toList(),amount,corrected,corrected.subtract(amount)));
        }
        String fingerprint=fingerprint(captured,input,computed);
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_source_reconciliations where origin_run_id=? and employee_id=? and source_fingerprint=?)",Boolean.class,run.id(),input.employeeId(),fingerprint)))
            throw new ConflictException("Phiên bản nguồn đã có đối soát, không lập lại ở kỳ khác.");
        var blockers=new ArrayList<String>();blockers.add("FINANCE_APPROVAL_AND_POSTING_REQUIRED");
        if(computed.corrected().gross().compareTo(computed.original().gross())!=0) blockers.add("TAX_INSURANCE_REVIEW_REQUIRED");
        blockers.addAll(computed.corrected().reviewIssues());
        long id=jdbc.queryForObject("select nextval(pg_get_serial_sequence('payroll_source_reconciliations','id'))",Long.class);
        var result=new Reconciliation(id,period,run.id(),input.employeeId(),input.targetPeriodId(),previous+1,"VND",fingerprint,originalNet,
                computed.corrected().net(),computed.corrected().net().subtract(originalNet),List.copyOf(deltas),computed.basis(),List.copyOf(blockers));
        jdbc.update("""
                insert into payroll_source_reconciliations(id,request_key,period_id,origin_run_id,origin_snapshot_id,employee_id,target_period_id,
                    revision_no,actor_id,evidence_asset_id,payload,source_fingerprint,candidate_bytes,original_net,corrected_net,reason,result)
                values (?,?,?,?,?,?,?,?,?,?,cast(? as jsonb),?,?,?,?,?,cast(? as jsonb))
                """,id,input.requestKey(),period,run.id(),captured.snapshotId(),input.employeeId(),input.targetPeriodId(),previous+1,
                actor,input.evidenceAssetId(),payload,fingerprint,json.writeValueAsBytes(computed.candidate()),originalNet,computed.corrected().net(),input.reason().strip(),json.writeValueAsString(result));
        for(var d:deltas) {
            jdbc.update("insert into payroll_source_reconciliation_items(reconciliation_id,line_no,component,direction,original_amount,corrected_amount) values (?,?,?,?,?,?)",
                    id,d.number(),d.component(),d.direction(),d.originalAmount(),d.correctedAmount());
            for(long item:d.originalItemIds()) jdbc.update("insert into payroll_source_reconciliation_origins(reconciliation_id,line_no,item_id) values (?,?,?)",id,d.number(),item);
        }
        if(!authority.equals(access.authorize(username,header,Action.RECONCILE))) throw AuthorizationService.denied();
        audit.recordAudit(actor,"PAYROLL_APPROVED_SOURCE_RECONCILED","PayrollPeriod",period,input.reason(),Map.of("runId",Long.toString(run.id())),
                Map.of("requestKey",input.requestKey().toString(),"reconciliationId",Long.toString(id),"sourceFingerprint",fingerprint,"targetPeriodId",Long.toString(input.targetPeriodId())));
        return result;
    }
}
