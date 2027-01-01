package com.peoplebase.api.performance.service;

import java.time.*;
import java.util.List;

/** Read-only payout integration. No Capture/Posting, claim creation, hidden compensation or default eligibility.
 * Mutations call lockAndVerify inside the M08 transaction: enlist the canonical period/context/claim locks after
 * Award table reservation and Owner/Employee/Account/Cycle locks. Proof dates cover all eligible financial days.
 * Production publication stays closed until provider authority and shared concurrency have been verified. */
public interface KPIBonusPayoutGateway {
    record Context(long employeeId,long cycleId,long reviewVersionId,String periodCode) {}
    record Period(long id,String code,LocalDate start,LocalDate end,LocalDate payoutTarget,String status) {}
    record Proof(Context context,Period period,Instant firstInputLockedAt,boolean historyUnknown,
                 boolean eligible,boolean claimed,boolean frozenDependency,List<LocalDate> scopeDates,
                 String lineageVersion,String digest) {}
    List<Period> periods(long employeeId,long cycleId,long reviewVersionId);
    Proof lockAndVerify(Context context);
}
