package com.peoplebase.api.performance.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Shared integration boundary. No production implementation is installed by the KPI module.
 * Implementations must lock/revalidate canonical sources in the caller's database transaction.
 * An evidence FK or a Progress value alone never constitutes a verification proof.
 */
public interface KPIReviewEvidenceGateway {
    record Context(long employeeId,long cycleId,long reviewVersionId,long scoringPolicyId,long ratingPolicyId,
                   LocalDate cycleStart,LocalDate cycleEnd) {}
    record Source(long assessmentId,long assignmentId,int assignmentRevision,long definitionId,
                  String method,String systemSource,BigDecimal target,BigDecimal weight,
                  BigDecimal verifiedActual,Long verifiedEvidenceId,BigDecimal computedScore,
                  BigDecimal reviewedScore,Long overrideEvidenceId,String overrideReason,long assessorId,
                  List<Long> attachedEvidenceIds) {}
    /** Immutable source identities and security/lineage attestation, not a client supplied verified flag. */
    record MetricProof(long assessmentId,long assignmentId,int assignmentRevision,Boolean achieved,
                       String lineageVersion,String digest) {}
    record Proof(List<MetricProof> metrics) {}
    record VerificationInput(long assignmentId,int assignmentRevision,long evidenceId,BigDecimal proposedActual,Boolean proposedAchieved) {}
    record ActualProof(long evidenceId,BigDecimal verifiedActual,Boolean achieved,String lineageVersion,String digest) {}
    /** Verify a proposed human actual or resolve the canonical system actual. Never derive it from Progress. */
    ActualProof verifyActual(Context context,VerificationInput input,long verifierAccountId);
    Proof verify(Context context,List<Source> sources);
}
