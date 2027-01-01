package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
class FinanceReportService {
    static final List<String> READ=List.of(FinanceAccess.VIEW,"payroll.view_report","payroll.view","payroll.view_payslip");
    private final FinanceStore store;
    private final FinanceAccess access;
    private final FinanceBusinessTime time;
    private final FinanceView view;
    private final FinanceDependencies dependencies;
    private final Clock clock;

    private Access actor(Authentication authentication) {
        var actor=access.live(authentication);
        for(String permission:READ) access.require(actor,permission);
        return actor;
    }
    private void visible(Access actor,Map<String,Object> slip,FinanceBusinessTime.Context date) {
        for(String permission:READ) access.slip(actor,permission,slip,date.date(),false);
    }
    private List<Map<String,Object>> population(long period,Access actor,FinanceBusinessTime.Context date) {
        var visible=new ArrayList<Map<String,Object>>();
        for(var slip:store.selected(period)) try {
            visible(actor,slip,date);visible.add(slip);
        } catch(AccessDeniedException denied) { /* Filter before any fact, count, page or identity projection. */ }
        return visible;
    }
    public FinanceReport payments(long period,int page,int size,Authentication authentication) {
        var actor=actor(authentication);
        if(period<1||page<0||size<1||size>100) throw new BusinessRuleException("Bộ lọc báo cáo không hợp lệ.");
        // Reuse the accepted Finance reservation before Settings/canonical adapter calls.
        actor=access.lock(authentication,List.of());
        for(String permission:READ) access.require(actor,permission);
        var date=time.begin();var source=population(period,actor,date);
        boolean canonical=dependencies.availability().get("source");
        var rows=new ArrayList<FinanceReport.Row>();
        for(var slip:source) rows.add(row(slip,canonical));
        // Live grants/session and the authorized roster are checked again after every source read.
        var live=actor(authentication);
        for(var slip:source) visible(live,slip,date);
        var current=population(period,live,date);
        if(!source.equals(current)) throw changed();
        for(var row:rows) view.expected(Long.parseLong(row.payslipId()),row.nativeVersion());
        time.recheck(date);
        long offset=(long)page*size;
        var items=offset>=rows.size()?List.<FinanceReport.Row>of():List.copyOf(rows.subList((int)offset,(int)Math.min(offset+size,rows.size())));
        return new FinanceReport(Long.toString(period),clock.instant(),date.date().toString(),date.timezone(),date.lineage(),
                FinanceReport.summarize(rows,canonical),items,rows.size(),page,size);
    }
    private FinanceReport.Row row(Map<String,Object> slip,boolean canonical) {
        long id=store.number(slip,"id");String version=view.version(id);
        var attempts=store.payments(id);var ledger=store.ledger(id);
        var attemptCounts=new TreeMap<String,Long>();var ledgerCounts=new TreeMap<String,Long>();
        var exceptionCounts=new TreeMap<String,Long>();var deliveryCounts=new TreeMap<String,Long>();
        var reconciled=new HashSet<String>();BigDecimal incoming=BigDecimal.ZERO,reversed=BigDecimal.ZERO;
        for(var entry:ledger) {
            String status=entry.get("status").toString();ledgerCounts.merge(status,1L,Long::sum);
            reconciled.add(entry.get("payment_id").toString());
            if("SUCCESS".equals(status)) incoming=incoming.add(store.money(entry,"amount"));
            else if("REVERSED".equals(status)) reversed=reversed.add(store.money(entry,"amount"));
        }
        long unreconciled=0;
        for(var attempt:attempts) {
            String status=attempt.get("status").toString();attemptCounts.merge(status,1L,Long::sum);
            if("SUCCESS".equals(status)&&!reconciled.contains(attempt.get("id").toString())) unreconciled++;
        }
        for(var exception:store.exceptions(id)) {
            String state=exception.get("approved_at")!=null?"APPROVED":store.exceptionDecided(store.number(exception,"id"),id)?"DECIDED":"PROPOSED";
            exceptionCounts.merge(state,1L,Long::sum);
        }
        for(var event:store.events("PayrollFinance",id)) {
            if(!Set.of("PAYROLL_FINANCE_DELIVERY_PREPARE","PAYROLL_FINANCE_DELIVERY_RECEIPT").contains(event.get("action"))) continue;
            var trail=store.json().readTree((String)event.get("after_data")).required("trail");
            deliveryCounts.merge(trail.required("resultState").asString(),1L,Long::sum);
        }
        var outstanding=FinanceReport.Money.unavailable();
        if(canonical) {
            dependencies.selected(view.selected(slip));
            var balance=store.outstanding(id);if(balance==null) throw changed();
            outstanding=FinanceReport.Money.available(store.money(balance,"outstanding_amount"));
        }
        view.expected(id,version);
        return new FinanceReport.Row(Long.toString(id),slip.get("employee_id").toString(),(String)slip.get("employee_code"),
                (String)slip.get("employee_name"),slip.get("run_id").toString(),slip.get("run_version").toString(),
                slip.get("snapshot_id").toString(),slip.get("snapshot_version").toString(),version,
                store.instructions(id).size(),Map.copyOf(attemptCounts),Map.copyOf(ledgerCounts),incoming.toPlainString(),
                reversed.toPlainString(),unreconciled,Map.copyOf(exceptionCounts),Map.copyOf(deliveryCounts),outstanding);
    }
    private static ConflictException changed() { return new ConflictException("Nguồn báo cáo Tài chính đã thay đổi. Vui lòng tra cứu lại."); }
}
