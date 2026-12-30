package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.ConflictException;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

/** Native financial read model, exact string IDs/money. Optimistic hashes are not canonical proof. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceView {
    private final FinanceStore store;
    private final FinanceAccess access;
    private final FinanceDependencies dependencies;
    String hash(Object value){
        return store.jdbc().queryForObject("select encode(sha256(convert_to(cast(? as jsonb)::text,'UTF8')),'hex')",String.class,store.json().writeValueAsString(value));
    }
    String version(long id){
        return version(id,store.cursor("PayrollFinance",id));
    }
    String version(long id,long cursor){
        return hash(Map.of("slip",new TreeMap<>(store.slip(id,false)),"instructions",store.instructions(id),"payments",store.payments(id),
            "ledger",store.ledger(id),"exceptions",store.exceptions(id),"financeCursor",cursor,
            "document",Optional.ofNullable(store.currentDocument(id)).orElse(Map.of("available",false)),
            "adjustments",store.rows("select a.* from payroll_adjustments a join payroll_items i on i.id=a.origin_item_id where i.payslip_id=? order by a.id",id)));
    }
    void expected(long id,String version){if(!version(id).equals(version))throw new ConflictException("Nguồn Tài chính đã thay đổi. Hãy tải lại trước khi tiếp tục.");}
    PayrollFinanceSourceGateway.Selected selected(Map<String,Object> slip){
        return new PayrollFinanceSourceGateway.Selected(store.number(slip,"id"),store.number(slip,"run_id"),store.number(slip,"period_id"),
            store.number(slip,"snapshot_id"),store.number(slip,"employee_id"),Math.toIntExact(store.number(slip,"run_version")),
            Math.toIntExact(store.number(slip,"snapshot_version")),store.money(slip,"net_amount"),store.day(slip,"original_due_date"),hash(new TreeMap<>(slip)));
    }
    Map<String,Object> summary(Map<String,Object> slip){
        var result=new LinkedHashMap<String,Object>(slip);
        long id=store.number(slip,"id");
        result.put("outstanding",store.outstanding(id));result.put("version",version(id));return result;
    }
    List<String> actions(Access actor,Map<String,Object> slip,FinanceBusinessTime.Context time){
        if(actor.owner()||actor.employeeId()==null||actor.employeeId()==store.number(slip,"employee_id"))return List.of();
        var actions=new ArrayList<String>();
        var checks=access.checks(actor,store.number(slip,"employee_id"),access.dates(slip,time.date()));
        for(var entry:Map.of("INSTRUCTION",FinanceAccess.PAY,"PAYMENT",FinanceAccess.PAY,"RECONCILE",FinanceAccess.RECONCILE,
            "REVERSE",FinanceAccess.REVERSE,"EXCEPTION",FinanceAccess.EXCEPTION,"EXCEPTION_APPROVE",FinanceAccess.EXCEPTION_APPROVE,
            "DELIVER",FinanceAccess.DELIVER).entrySet()){
            try{access.grantChecks(actor,entry.getValue(),checks,true);actions.add(entry.getKey());}
            catch(AccessDeniedException denied){/* No action exposed outside its own effective grant. */}
        }
        Collections.sort(actions);return List.copyOf(actions);
    }
    Map<String,Object> detail(Access actor,Map<String,Object> slip,FinanceBusinessTime.Context time){
        long id=store.number(slip,"id");
        var result=new LinkedHashMap<String,Object>(summary(slip));
        result.put("instructions",store.instructions(id));result.put("payments",store.payments(id));result.put("ledger",store.ledger(id));
        var exceptions=store.exceptions(id);var parentActions=actions(actor,slip,time);
        result.put("exceptions",exceptions.stream().map(row->{
            var value=new LinkedHashMap<String,Object>(row);long proposal=store.number(row,"id");
            boolean decided=store.exceptionDecided(proposal,id);
            boolean open=row.get("approved_at")==null&&!decided&&store.number(exceptions.getLast(),"id")==proposal;
            value.put("decisionState",row.get("approved_at")!=null?"APPROVED":decided?"DECIDED":open?"PROPOSED":"SUPERSEDED");
            value.put("allowedDecisions",open&&parentActions.contains("EXCEPTION_APPROVE")&&actor.accountId()!=store.number(row,"made_by_id")?List.of("APPROVE","REJECT"):List.of());
            return value;
        }).toList());result.put("decisions",store.events("PayrollFinance",id).stream().filter(event->
            Set.of("PAYROLL_FINANCE_INSTRUCTION","PAYROLL_FINANCE_PAYMENT","PAYROLL_FINANCE_RECONCILE","PAYROLL_FINANCE_REVERSE",
                "PAYROLL_FINANCE_EXCEPTION","PAYROLL_FINANCE_EXCEPTION_APPROVE","PAYROLL_FINANCE_EXCEPTION_REJECT").contains(event.get("action"))).map(event->{
            // Audit payload can contain grant/proof/recipient lineage; expose decision summary only.
            var safe=new LinkedHashMap<String,Object>();for(String key:List.of("id","action","actor_id","actor_username","reason","occurred_at"))safe.put(key,event.get(key));return safe;
        }).toList());
        result.put("allowedActions",parentActions);result.put("dependencies",dependencies.availability());
        result.put("businessDate",time.date().toString());result.put("timezone",time.timezone());result.put("settingsRevision",time.lineage());
        return result;
    }
}
