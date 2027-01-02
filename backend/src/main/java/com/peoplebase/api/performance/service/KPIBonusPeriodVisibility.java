package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import java.util.*;

/** Apply the existing Bonus read grant to financial dates before native eligibility is queried. */
@Component
@RequiredArgsConstructor
public class KPIBonusPeriodVisibility {
    private final KPIBonusSupport b;
    public Access access(Authentication actor){if(actor==null)throw AuthorizationService.denied();return b.access(actor,KPIBonusSupport.VIEW);}
    public boolean visible(Access actor,long employee,KPIBonusPayoutGateway.Period period){
        if(actor==null || Objects.equals(actor.employeeId(),employee) || period.start()==null || period.end()==null || period.payoutTarget()==null
                || period.start().getDayOfMonth()!=1 || !java.time.YearMonth.from(period.start()).atEndOfMonth().equals(period.end()))return false;
        var dates=new TreeSet<>(period.start().datesUntil(period.end().plusDays(1)).toList());dates.add(period.payoutTarget());
        try{b.authority(actor,KPIBonusSupport.VIEW,employee,List.copyOf(dates),false);return true;}
        catch(org.springframework.security.access.AccessDeniedException denied){return false;}
    }
}
