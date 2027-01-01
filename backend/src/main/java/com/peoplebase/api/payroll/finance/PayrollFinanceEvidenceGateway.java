package com.peoplebase.api.payroll.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Security/Storage/payment evidence verification port; no production fake or bank transport.
 * Bind subject, exact source, purpose, asset/version/digest, external attempt/transaction identity
 * and actual chronology independently. Hold required canonical custody/correlation locks to commit.
 * Same real transaction cannot fund two slips/attempts. Storage keys and bank details stay private. */
public interface PayrollFinanceEvidenceGateway {
    record Candidate(long assetId,String label,String version) {}
    enum Purpose { BANK_DESTINATION, PAYMENT_ATTEMPT, PAYMENT_REVERSAL, PAYMENT_RECONCILIATION, ADJUSTMENT, CLOSE_EXCEPTION }
    record Context(Purpose purpose,long employeeId,long payslipId,long runId,long periodId,
                   Long instructionId,String method,String status,BigDecimal amount,LocalDate paymentDate,
                   String reference,Long assetId,Long previousPaymentId,Long originalSuccessId,String sourceVersion) {}
    record Proof(Context context,String evidenceVersion,String digest,Instant occurredAt,String sourceTimezone,
                 String correlationId,Long assetId,String assetVersion,String assetDigest) {}
    Proof verify(Context context,long actorId);
    /** Restricted verified metadata for this employee/purpose only; no storage keys or arbitrary assets. */
    default java.util.List<Candidate> candidates(Context context,long actorId){
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Evidence selection unavailable");
    }
}
