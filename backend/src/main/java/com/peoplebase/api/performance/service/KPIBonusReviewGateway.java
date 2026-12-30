package com.peoplebase.api.performance.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Integration port, no production fallback. Provider must verify canonical locked evidence/approval lineage
 * independently in the caller transaction, under its source locks. A FK/status/Progress row is not proof. */
public interface KPIBonusReviewGateway {
    record Context(long employeeId,long cycleId,long reviewId,long reviewVersionId,int reviewVersion,
                   long scoringPolicyId,long ratingPolicyId,BigDecimal finalScore,String rating,
                   LocalDate cycleStart,LocalDate cycleEnd,String sourceDigest) {}
    record Proof(long reviewVersionId,String sourceDigest,String lineageVersion,String digest) {}
    Proof verify(Context context);
}
