package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.peoplebase.api.payroll.finance.FinanceCloseRules.*;

/** Business readiness with complete roster; native operational Close HOLD is never bypassed. */
@Service
@RequiredArgsConstructor
@Transactional
class FinanceCloseService {
    private final FinanceStore store;
    private final FinanceAccess access;
    private final FinanceBusinessTime time;
    private final FinanceDependencies dependencies;
    private final FinanceView view;
    private final PayrollRunStore runs;
    private final Clock clock;
    public Map<String,Object> readiness(long periodId,Authentication authentication){
        var actor=access.require(access.live(authentication),FinanceAccess.CLOSE);runs.reserve();
        var period=store.period(periodId,true);var date=time.begin();
        if(period.get("selected_run_id")==null)throw new ConflictException("Kỳ chưa có Run đã duyệt được chọn.");
        var slips=store.selected(periodId);
        if(slips.isEmpty())throw new ConflictException("Thiếu roster đã duyệt đầy đủ.");
        var rights=new ArrayList<FinanceAccess.Authority>();
        for(var slip:slips){
            rights.addAll(access.slip(actor,FinanceAccess.VIEW,slip,date.date(),false));
            rights.addAll(access.grant(actor,FinanceAccess.CLOSE,store.number(slip,"employee_id"),access.dates(slip,date.date()),false));
        }
        long run=store.number(period,"selected_run_id"),snapshot=store.number(slips.getFirst(),"snapshot_id");
        String version=view.hash(Map.of("period",period,"slips",slips.stream().map(s->view.summary(s)).toList()));
        var context=new PayrollFinanceSourceGateway.Close(periodId,run,snapshot,slips.stream().map(s->store.number(s,"id")).toList(),version);
        var proof=dependencies.close(context);var debts=new ArrayList<Obligation>();
        for(var slip:slips){
            long id=store.number(slip,"id");var balance=store.outstanding(id);
            if(balance==null)throw new ConflictException("Nguồn công nợ không đầy đủ.");
            ExceptionProof exception=null;
            if(balance.get("close_exception_id")!=null){
                var row=store.exception(store.number(balance,"close_exception_id"),false);
                var approver=store.optional("select employee_id from user_accounts where id=?",store.number(row,"approved_by_id"));
                // The verifier must attest historical grant/Scope/SoD and exact immutable approval/evidence,
                // not infer authority from the approver's current Role or this FK tuple.
                String reference=store.json().writeValueAsString(new TreeMap<>(row));
                var evidenceContext=new PayrollFinanceEvidenceGateway.Context(PayrollFinanceEvidenceGateway.Purpose.CLOSE_EXCEPTION,
                    store.number(slip,"employee_id"),id,run,periodId,null,null,"SIGNED_APPROVAL",store.money(row,"outstanding_amount"),
                    null,reference,store.number(row,"evidence_asset_id"),null,null,version);
                String assetDigest=store.jdbc().queryForObject("select lower(sha256) from document_assets where id=?",String.class,evidenceContext.assetId());
                var evidence=dependencies.evidence(evidenceContext,actor.accountId(),assetDigest,clock,ZoneId.of(date.timezone()));
                exception=new ExceptionProof(id,run,periodId,store.number(slip,"employee_id"),store.day(row,"original_due_date"),
                    store.day(row,"supplementary_expected_date"),store.money(row,"outstanding_amount"),store.number(row,"made_by_id"),
                    store.number(row,"approved_by_id"),approver==null||approver.get("employee_id")==null?0:store.number(approver,"employee_id"),
                    true,evidence.evidenceVersion(),evidence.digest());
            }
            long unmatched=store.payments(id).stream().filter(p->Set.of("SUCCESS","REVERSED").contains(p.get("status")))
                .filter(p->store.ledger(id).stream().noneMatch(l->store.number(l,"payment_id")==store.number(p,"id"))).count();
            debts.add(new Obligation(id,store.number(slip,"run_id"),periodId,store.number(slip,"employee_id"),store.money(slip,"net_amount"),
                store.money(balance,"outstanding_amount"),store.day(slip,"original_due_date"),unmatched,exception));
        }
        var ready=FinanceCloseRules.evaluate(context,proof,debts);
        var live=access.live(authentication);var after=new ArrayList<FinanceAccess.Authority>();
        for(var slip:slips){after.addAll(access.slip(live,FinanceAccess.VIEW,slip,date.date(),false));
            after.addAll(access.grant(live,FinanceAccess.CLOSE,store.number(slip,"employee_id"),access.dates(slip,date.date()),false));}
        if(!rights.equals(after))throw AuthorizationService.denied();time.recheck(date);
        return Map.of("period",period,"version",version,"readiness",ready,"obligations",debts.stream().map(d->Map.of(
            "payslipId",Long.toString(d.payslipId()),"outstanding",d.outstanding().toPlainString(),"originalDueDate",d.originalDueDate().toString(),
            "approvedException",d.exception()!=null)).toList(),"businessDate",date.date().toString(),"timezone",date.timezone());
    }
    public void close(long periodId,FinanceRequests.Close request,Authentication actor){
        var operator=access.live(actor);
        if(operator.owner()||operator.employeeId()==null)throw AuthorizationService.denied();
        var result=readiness(periodId,actor);
        if(!result.get("version").equals(request.version()))throw new ConflictException("Readiness đã đổi; cần kiểm tra lại.");
        // No UPDATE Period exists in Dev1 while payroll_close_operational_hold remains in force.
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Đóng kỳ chưa đủ điều kiện vận hành.");
    }
}
