package com.peoplebase.api.payroll.finance;

import java.time.Instant;

/** Separate owner-approved operational release. Installing a Storage/source adapter cannot lift HOLD.
 * No production implementation in this candidate. Test permits belong only in isolated test configuration.
 * Native CLOSED/POSTED CHECK constraints stay absolute even when this port returns a permit. */
public interface PayrollFinanceOperationalGateway {
    enum Operation { INSTRUCTION, PAYMENT, PAYMENT_REVERSAL, RECONCILIATION, ADJUSTMENT_CALCULATION,
        ADJUSTMENT_SOURCE, ADJUSTMENT_APPROVAL, CLOSE_EXCEPTION, CLOSE_EXCEPTION_APPROVAL, SECURE_DELIVERY }
    record Context(Operation operation,long employeeId,long periodId,String sourceVersion) {}
    record Permit(Context context,String authorityReference,String authorityVersion,String digest,Instant validUntil) {}
    Permit verify(Context context);
}
