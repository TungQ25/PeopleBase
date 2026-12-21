package com.peoplebase.api.payroll.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class PayrollOvertimeDtos {
    private PayrollOvertimeDtos() {}

    public record Sources(long periodId, long employeeId, String planCode, long policyId, int policyVersion,
                          long basisId, int basisVersion, List<String> blockers, List<Detail> details) {}

    public record Detail(long requestId, long detailId, LocalDate workDate, long overtimePolicyId,
                         int lastVersion, Long confirmationId, Integer version, String outcome,
                         BigDecimal confirmedSeconds, Long postingId, Long reversalId, String postingStatus,
                         boolean otherPlan, BigDecimal multiplier, String status, List<String> blockers) {}

    public record Version(long id, long requestId, long detailId, LocalDate workDate, int version,
                          Instant confirmedAt, String status, String outcome, BigDecimal confirmedSeconds,
                          boolean current, Instant reopenedAt, Long postingId, Long reversalId) {}

    public record History(long periodId, long employeeId, List<Version> items, Long nextBeforeId) {}

    public record Basis(long periodId, long employeeId, long basisId, int basisVersion, List<String> componentCodes,
                        BigDecimal actualSeconds, BigDecimal earnedAmount, BigDecimal hourlyRate, List<String> blockers) {}

    public record PreviewRow(long requestId, String requestStatus, long detailId, LocalDate workDate, String dayContext,
                             long overtimePolicyId, Integer policyRevision, Long windowId, Integer confirmationVersion,
                             String approvedSeconds, String confirmedSeconds, String outcome, String multiplier,
                             String status, String amount, List<String> blockers) {}

    public record PayPreview(long periodId, long employeeId, LocalDate startDate, LocalDate endDate, long basisId,
                             int basisVersion, List<String> componentCodes, String actualSeconds, String earnedAmount,
                             String hourlyRate, String amount, List<PreviewRow> rows, List<String> blockers) {}
}
