package com.peoplebase.api.payroll.dto;

import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import java.time.Instant;
import java.util.List;

public final class PayrollSnapshotDtos {
    private PayrollSnapshotDtos() {}

    public record Version(long snapshotId, int version, boolean current, boolean sealed,
                          Instant preparedAt, Instant sealedAt, long policyId, long workCreditPolicyId,
                          long overtimeBasisPolicyId, Integer formatVersion, String fingerprint,
                          Integer referenceCount, Integer dayCount) {}

    public record History(long periodId, PayrollPeriodStatus status, Instant firstLockedAt,
                          boolean historyUnknown, Integer latestVersion, Long currentSnapshotId,
                          List<Version> items, Integer nextBeforeVersion, InputState inputState) {}

    public record InputState(boolean historyComplete, boolean reopened, boolean blockingRun,
                             boolean currentSnapshotUsed) {}

    public record Event(String action, long actorId, Instant occurredAt) {}
    public record Count(String kind, long count) {}
    public record Attendance(long attendancePeriodId, long finalizedVersionId, int version, long employeeDays) {}
    public record Detail(long periodId, Version snapshot, List<Count> sources,
                         List<Attendance> attendance, List<Event> events) {}
}
