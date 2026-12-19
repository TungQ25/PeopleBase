package com.peoplebase.api.overtime.dto;

import jakarta.validation.constraints.*;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.ConfirmationFilter;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.EmployeeLabel;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.UUID;

public final class OvertimeConfirmationDtos {
    private OvertimeConfirmationDtos() {}

    public enum Operation { CONFIRM, CONFIRM_NO_OVERTIME, UNCONFIRM }

    public record Command(@NotNull UUID requestKey, @NotNull Operation operation,
                          @NotNull @PositiveOrZero Integer expectedVersion, @NotNull @Positive Long calculationId,
                          Instant start, Instant end, @Positive Long evidenceAssetId,
                          @NotBlank @Size(max=2000) String reason) implements OvertimePolicyDtos.Input {}

    public record Result(long detailId, int version, String status, boolean overdue, Long limitIssueId) {}

    public record QueueFilter(LocalDate workDate, @Size(max=150) String search, ConfirmationFilter confirmation,
                              @Positive Long beforeId, @Min(1) @Max(100) Integer limit) {}
    public record Interval(Instant start, Instant end) {}
    public record Calculation(long id, Interval interval, BigDecimal seconds, boolean stale, boolean evidenceMatched,
                              Interval evidence, BigDecimal outsideSeconds, String exceptionCode) {}
    public record ActualLine(long requestId, String requestCode, long detailId, int detailNo, LocalDate workDate,
                             String timezone, String status, Interval approved, Calculation calculation,
                             Instant deadline, int lastVersion, Integer currentVersion) {}
    public record QueueRow(EmployeeLabel employee, ActualLine line) {}
    public record QueuePage(List<QueueRow> items, Long nextBeforeId) {}
    public record Version(int version, String outcome, Interval approved, Interval calculated, BigDecimal calculatedSeconds, Interval confirmed,
                          BigDecimal seconds, Long calculationId, boolean adjustmentEvidence,
                          long actorId, Instant at, String reason, Long reopenedBy, Instant reopenedAt, String reopenReason) {}
    public record Actual(QueueRow row, Instant checkedAt, String periodState, boolean downstreamBlocked,
                         boolean compensatoryCredit, boolean canCalculate, boolean canConfirm, boolean canUnconfirm,
                         List<Version> versions) {}
}
