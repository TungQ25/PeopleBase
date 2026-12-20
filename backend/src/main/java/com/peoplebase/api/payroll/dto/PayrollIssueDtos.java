package com.peoplebase.api.payroll.dto;

import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class PayrollIssueDtos {
    private PayrollIssueDtos() {}
    public enum Code {
        CALCULATION_BLOCKED("CALCULATION",true,true),SOURCE_STALE("CALCULATION",true,true),
        NEGATIVE_NET("APPROVAL",true,true),ZERO_NET_REVIEW_REQUIRED("APPROVAL",true,true),NO_ELIGIBLE_APPROVER("APPROVAL",true,true),
        PAYMENT_REVIEW_REQUIRED("PAYMENT",false,false),REVIEW_NOTE("WARNING",false,false);
        public final String stage; public final boolean blocking; public final boolean system;
        Code(String stage,boolean blocking,boolean system) { this.stage=stage; this.blocking=blocking; this.system=system; }
    }
    public enum State { OPEN, RESOLVED, WAIVED }
    public enum Gate { CALCULATION, APPROVAL, PAYMENT }
    public record Create(@NotNull UUID requestKey,@Positive Long runId,@Positive Long employeeId,
                         @NotNull Code code,@NotBlank @Size(max=2000) String details,@Positive Long sourceReferenceId,
                         @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Resolve(@NotNull UUID requestKey,@NotBlank @Size(max=2000) String reason,
                          @Positive Long evidenceAssetId) implements PayrollRunDtos.Input {}
    public record Issue(long id,Long runId,Long employeeId,String code,String stage,String origin,String state,boolean active,
                        boolean calculationBlocking,boolean approvalBlocking,boolean paymentBlocking,
                        String details,Long sourceReferenceId,Instant recordedAt,Long resolvedById,Instant resolvedAt) {}
    public record History(long periodId,List<Issue> items,Long nextBeforeId,String periodStatus,Long currentRunId) {}
    public record Event(long id,String action,long actorId,Instant occurredAt,String reason,Long evidenceAssetId) {}
    public record Source(long snapshotId,int snapshotVersion,String kind) {}
    public record Detail(long periodId,Issue issue,List<Event> events,Source source) {}
    public record PolicyRegister(@NotNull @PositiveOrZero Integer expectedLastVersion,@NotNull LocalDate effectiveFrom,
                                 LocalDate effectiveTo,@NotNull @Positive Long decisionAssetId,
                                 @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Policy(long id,int version,LocalDate effectiveFrom,LocalDate effectiveTo,long decisionAssetId,
                         long approvedById,Instant approvedAt) {}
}
