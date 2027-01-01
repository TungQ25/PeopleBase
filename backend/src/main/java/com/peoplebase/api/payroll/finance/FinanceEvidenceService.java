package com.peoplebase.api.payroll.finance;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.peoplebase.api.payroll.finance.PayrollFinanceEvidenceGateway.*;

@Service
@RequiredArgsConstructor
@Transactional
class FinanceEvidenceService {
    private final FinanceCommand command;
    private final FinanceAccess access;
    private final FinanceStore store;
    private final FinanceView view;
    private final FinanceBusinessTime business;
    private final FinanceDependencies dependencies;
    public List<Map<String,String>> candidates(long id,Purpose purpose,Authentication authentication){
        String permission=switch(purpose){case BANK_DESTINATION,PAYMENT_ATTEMPT->FinanceAccess.PAY;case PAYMENT_REVERSAL->FinanceAccess.REVERSE;
            case PAYMENT_RECONCILIATION->FinanceAccess.RECONCILE;case ADJUSTMENT->FinanceAccess.ADJUST;case CLOSE_EXCEPTION->FinanceAccess.EXCEPTION;};
        var actor=command.operator(authentication,permission);var date=business.begin();var slip=store.slip(id,false);
        String read=purpose==Purpose.ADJUSTMENT?FinanceAccess.ADJ_VIEW:FinanceAccess.VIEW;
        access.slip(actor,read,slip,date.date(),false);access.slip(actor,permission,slip,date.date(),true);
        var context=new PayrollFinanceEvidenceGateway.Context(purpose,store.number(slip,"employee_id"),id,store.number(slip,"run_id"),
            store.number(slip,"period_id"),null,null,null,null,null,null,null,null,null,view.selected(slip).sourceDigest());
        var candidates=dependencies.candidates(context,actor.accountId());
        var live=access.live(authentication);access.slip(live,read,slip,date.date(),false);access.slip(live,permission,slip,date.date(),true);business.recheck(date);
        return candidates.stream().map(c->Map.of("assetId",Long.toString(c.assetId()),"label",c.label(),"version",c.version())).toList();
    }
}
