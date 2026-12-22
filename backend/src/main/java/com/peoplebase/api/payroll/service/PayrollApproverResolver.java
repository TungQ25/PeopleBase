package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class PayrollApproverResolver {
    private final PlatformTransactionManager transactions;
    private final PayrollRunStore store;
    private final PayrollRunFoundation access;

    public boolean available(Period period,Run run,long reviewer) {
        for(var candidate:store.approvers()) {
            if(candidate.id()==reviewer || !store.independent(run.id(),candidate.id())) continue;
            // A denied candidate must not mark the review transaction rollback-only.
            var read=new TransactionTemplate(transactions);
            read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ); read.setReadOnly(true);
            try {
                read.execute(s->{
                    access.begin(candidate.username(),PayrollRunFoundation.Action.APPROVE,false);
                    return access.authorize(candidate.username(),period,PayrollRunFoundation.Action.APPROVE);
                });
                return true;
            } catch(AccessDeniedException denied) { /* Check the next live grant; never widen one. */ }
        }
        return false;
    }
}
