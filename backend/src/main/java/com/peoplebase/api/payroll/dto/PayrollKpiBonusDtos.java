package com.peoplebase.api.payroll.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PayrollKpiBonusDtos {
    private PayrollKpiBonusDtos() {}

    public record Sources(long periodId, long employeeId, String payoutPeriodCode, String periodStatus,
                          Instant firstLockedAt, boolean historyUnknown, List<Entry> entries, List<String> blockers) {}
    public record Entry(long awardId, long proposalId, int version, String timing, String status, List<String> blockers) {}

    public record Amounts(long periodId, long employeeId, List<Amount> entries) {}
    public record Amount(long proposalId, int version, BigDecimal approvedAmount, BigDecimal previewVnd,
                         List<String> blockers) {}

    public record History(long periodId, long employeeId, List<Version> items, Long nextBeforeId) {}
    public record Version(long proposalId, int version, long awardId, long cycleId, long reviewId,
                          long reviewVersionId, int reviewVersion, long bonusPolicyId, int bonusPolicyRevision,
                          long tierId, long approvalDecisionId, Instant approvedAt, boolean published,
                          boolean currentReview, boolean claimed) {}
}
