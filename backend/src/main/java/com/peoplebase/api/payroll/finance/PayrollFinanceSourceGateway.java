package com.peoplebase.api.payroll.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Dev2 integration, read-only and enlisted in the caller transaction/source locks.
 * A producer digest is an optimistic binding, never independent canonical proof.
 * Implementations must verify exact complete approved sources, totals, policy and identity.
 * No calculation writer, capture, source creation, claim, posting or latest-version substitution. */
public interface PayrollFinanceSourceGateway {
    record Selected(long payslipId,long runId,long periodId,long snapshotId,long employeeId,
                    int runVersion,int snapshotVersion,BigDecimal net,LocalDate originalDueDate,String sourceDigest) {
        public Selected { net=FinanceRules.vnd(net,true); }
    }
    record SelectedProof(Selected context,String canonicalVersion,String digest) {}
    record Handover(long id,long reconciliationId,int revision,long originPeriodId,long originRunId,long originSnapshotId,
                    long payslipId,long employeeId,long targetPeriodId,String fingerprint,String packetDigest) {}
    record Line(long originItemId,long oldSourceId,long newSourceId,String sourceKind,String component,String direction,
                BigDecimal originalAmount,BigDecimal correctedAmount,BigDecimal recognizedDelta,BigDecimal signedDelta,
                String oldSourceIdentity,String newSourceIdentity,String policyVersion) {}
    record Calculation(Handover context,List<Line> lines,List<String> blockers,String canonicalVersion,String digest) {
        public Calculation {
            lines=lines==null?null:List.copyOf(lines);
            blockers=blockers==null?null:List.copyOf(blockers);
        }
    }
    record Close(long periodId,long selectedRunId,long snapshotId,List<Long> payslipIds,String sourceDigest) {
        public Close { payslipIds=payslipIds==null?null:List.copyOf(payslipIds); }
    }
    record CloseProof(Close context,boolean complete,List<String> blockers,String canonicalVersion,String digest) {
        public CloseProof { blockers=blockers==null?null:List.copyOf(blockers); }
    }
    record Receipt(Handover context,List<Long> adjustmentIds,long actorId,String reason,String requestKey,String calculationVersion,String calculationDigest) {
        public Receipt { adjustmentIds=List.copyOf(adjustmentIds); }
    }
    SelectedProof verifySelected(Selected context);
    Calculation verifyAdjustment(Handover context);
    CloseProof verifyClose(Close context);
    /** Delegated acknowledgement only, NOT a source/calculation/posting writer. A Dev2-owned bridge must
     * independently verify the exact immutable packet, complete native rows and delegated Finance authority,
     * and enlist the existing receipt+links in THIS transaction. No remote/asynchronous acknowledgement.
     * Missing bridge must roll back every draft, receipt, link and audit. */
    default void acknowledge(Receipt receipt){throw new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Atomic Finance handover acknowledgement unavailable");}
}
