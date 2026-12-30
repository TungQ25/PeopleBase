package com.peoplebase.api.payroll.finance;

import java.time.Instant;
import java.util.List;

/** Verified secure delivery integration. Ordinary email and account reactivation are unsupported.
 * Existing authenticated Payslip publication/SELF endpoints remain the internal channel.
 * prepare must enlist any lease/outbox in the same DB transaction, with no remote send before commit.
 * Tokens/addresses/identity documents never belong in V6 audit; only immutable opaque references.
 * deliveryReference is a non-bearer [A-Za-z0-9:_-]{1,160} identifier. Receipt statuses describe
 * verified channel observations (DELIVERED/FAILED/EXPIRED/REVOKED), never financial settlement.
 * Production remains unavailable until identity, restricted Storage, expiry/revocation and atomicity are approved. */
public interface PayrollFinanceDeliveryGateway {
    record Artifact(long payslipId,long runId,long periodId,long employeeId,int documentRevision,long assetId,
                    String artifactDigest,String sourceVersion) {}
    record Recipient(String reference,String maskedLabel) {}
    record Context(Artifact artifact,String recipientReference,long operatorId,String purpose,String requestKey) {}
    record Prepared(Context context,String deliveryReference,String verifiedRecipientReference,
                    String channel,String identityProofVersion,String identityProofDigest,
                    String artifactDigest,String policyVersion,Instant expiresAt) {}
    record Receipt(String deliveryReference,String verifiedRecipientReference,String artifactDigest,
                   String status,Instant occurredAt,String evidenceVersion,String evidenceDigest) {}
    List<Recipient> recipients(Artifact artifact,long operatorId);
    Prepared prepare(Context context);
    Receipt verifyReceipt(String deliveryReference,String receiptReference,long operatorId);
}
