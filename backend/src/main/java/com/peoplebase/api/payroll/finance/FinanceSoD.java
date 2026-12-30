package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.auth.service.AuthorizationService;

/** Owner-approved Finance SoD, 30/12/2026. Orthogonal to Role action/scope/protected grants.
 * Identity must be resolved from current locked accounts, never request fields or an override role.
 */
public final class FinanceSoD {
    private FinanceSoD() {}
    public record Actor(long accountId,Long employeeId,String accountType,String status) {}
    public static void operational(Actor actor,long employeeId) {
        if(actor==null||actor.accountId()<=0||actor.employeeId()==null||actor.employeeId()<=0
                ||!"MEMBER".equals(actor.accountType())||!"ACTIVE".equals(actor.status())
                ||employeeId<=0||actor.employeeId()==employeeId)
            throw AuthorizationService.denied();
    }
    public static void distinctAccount(long operatorId,long originalRecorderOrMakerId) {
        if(operatorId<=0||originalRecorderOrMakerId<=0||operatorId==originalRecorderOrMakerId)
            throw AuthorizationService.denied();
    }
}
