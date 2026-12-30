package com.peoplebase.api.payroll.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static com.peoplebase.api.payroll.finance.PayrollFinanceSourceGateway.*;

/** Business readiness only. Native CLOSED HOLD is absolute; this class never closes a Period.
 * Facts are server-resolved under locks, not a request/override API. Exception scope/evidence must
 * be independently verified from its immutable decision, never inferred from current title or FK. */
public final class FinanceCloseRules {
    private FinanceCloseRules() {}
    public record ExceptionProof(long payslipId,long runId,long periodId,long employeeId,LocalDate originalDueDate,
        LocalDate supplementaryExpectedDate,BigDecimal signedOutstanding,long makerAccountId,long approverAccountId,
        long approverEmployeeId,boolean roleScopeVerified,String evidenceVersion,String evidenceDigest) {}
    public record Obligation(long payslipId,long runId,long periodId,long employeeId,BigDecimal net,
        BigDecimal outstanding,LocalDate originalDueDate,long unreconciledActualEvents,ExceptionProof exception) {}
    public record Readiness(boolean businessReady,boolean operationalReady,List<String> blockers) {}
    public static Readiness evaluate(Close expected,CloseProof proof,List<Obligation> obligations){
        var blockers=new LinkedHashSet<String>();
        if(expected==null||proof==null||!expected.equals(proof.context())||!proof.complete()
                ||!FinanceProofs.stamp(proof.canonicalVersion(),proof.digest())||proof.blockers()==null)
            return new Readiness(false,false,List.of("CLOSE_SOURCE_PROOF_UNAVAILABLE"));
        blockers.addAll(proof.blockers());
        if(expected.payslipIds()==null||obligations==null)return new Readiness(false,false,List.of("CLOSE_ROSTER_INCOMPLETE"));
        var ids=new HashSet<>(expected.payslipIds());var found=new HashSet<Long>();
        if(ids.size()!=expected.payslipIds().size())blockers.add("CLOSE_ROSTER_INCOMPLETE");
        for(var debt:obligations){
            if(debt==null||!found.add(debt.payslipId())||!ids.contains(debt.payslipId())
                    ||debt.periodId()!=expected.periodId()||debt.runId()!=expected.selectedRunId()){
                blockers.add("CLOSE_ROSTER_INCOMPLETE");continue;
            }
            if(debt.net()==null||debt.outstanding()==null||debt.originalDueDate()==null){blockers.add("CLOSE_OBLIGATION_UNVERIFIED");continue;}
            BigDecimal net,outstanding;
            try{net=FinanceRules.vnd(debt.net(),true);outstanding=FinanceRules.vnd(debt.outstanding(),false);}
            catch(RuntimeException invalid){blockers.add("CLOSE_OBLIGATION_UNVERIFIED");continue;}
            if(net.signum()<0||outstanding.compareTo(net)>0){blockers.add("CLOSE_OBLIGATION_UNVERIFIED");continue;}
            if(debt.unreconciledActualEvents()!=0)blockers.add("CLOSE_RECONCILIATION_INCOMPLETE");
            if(outstanding.signum()==0)continue;
            var exception=debt.exception();
            if(exception!=null) {
                try { FinanceRules.vnd(exception.signedOutstanding(),false); }
                catch(com.peoplebase.api.common.exception.BusinessRuleException invalid) {
                    blockers.add("CLOSE_OUTSTANDING_EXCEPTION_REQUIRED");continue;
                }
            }
            if(exception==null||exception.payslipId()!=debt.payslipId()||exception.periodId()!=debt.periodId()
                    ||exception.runId()!=debt.runId()||exception.employeeId()!=debt.employeeId()
                    ||!Objects.equals(exception.originalDueDate(),debt.originalDueDate())||exception.supplementaryExpectedDate()==null
                    ||!exception.supplementaryExpectedDate().isAfter(debt.originalDueDate())||exception.signedOutstanding()==null
                    ||exception.signedOutstanding().compareTo(outstanding)<0||exception.signedOutstanding().compareTo(net)>0
                    ||exception.makerAccountId()<=0||exception.approverAccountId()<=0||exception.makerAccountId()==exception.approverAccountId()
                    ||exception.approverEmployeeId()<=0||exception.approverEmployeeId()==debt.employeeId()||!exception.roleScopeVerified()
                    ||!FinanceProofs.stamp(exception.evidenceVersion(),exception.evidenceDigest()))blockers.add("CLOSE_OUTSTANDING_EXCEPTION_REQUIRED");
        }
        if(!found.equals(ids))blockers.add("CLOSE_ROSTER_INCOMPLETE");
        return new Readiness(blockers.isEmpty(),false,List.copyOf(blockers));
    }
}
