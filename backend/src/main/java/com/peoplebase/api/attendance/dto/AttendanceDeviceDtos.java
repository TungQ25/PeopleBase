package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AttendanceDeviceDtos {
 private AttendanceDeviceDtos() {}
 public interface Input {
  @JsonAnySetter default void rejectUnknown(String name,Object value){throw new IllegalArgumentException("Trường không được hỗ trợ: "+name);}
 }
 public record Register(@NotNull UUID requestKey,@NotBlank @Size(max=120) String label,@NotBlank @Size(max=60) String deviceKey) implements Input {}
 public enum DeviceAction { ACTIVATE,REVOKE }
 public record Manage(@NotNull UUID requestKey,@NotNull DeviceAction action,@NotBlank @Size(max=2000) String reason) implements Input {}
 public record Network(@NotNull UUID requestKey,@NotBlank @Size(max=50) String code,@NotNull @PositiveOrZero Integer expectedRevision,
   @NotBlank @Size(max=64) String cidr,@NotNull Instant effectiveFrom,Instant effectiveTo,@NotNull @Positive Long decisionAssetId,
   @NotBlank @Size(max=2000) String reason) implements Input {}
 public record Device(long id,long employeeId,String label,String status,Instant createdAt,Instant activatedAt,Instant revokedAt,boolean proofReady) {}
 public record AllowedNetwork(long id,String code,int revision,String cidr,Instant effectiveFrom,Instant effectiveTo) {}
 public record CloseNetwork(@NotNull UUID requestKey,@NotNull @Positive Integer expectedRevision,@NotNull Instant effectiveTo,
   @NotBlank @Size(max=2000) String reason) implements Input {}
 public record Readiness(boolean enabled,boolean auditKeyReady,String transport,String proofProtocol) {}
 public record ChangeDraft(@NotNull UUID requestKey,@NotNull @Positive Long newDeviceId,@NotBlank @Size(max=2000) String reason) implements Input {}
 public enum ChangeAction { SUBMIT,APPROVE,REJECT,CANCEL }
 public record ChangeCommand(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedVersion,@NotNull ChangeAction action,
   @NotBlank @Size(max=2000) String reason) implements Input {}
 public record ChangeReview(Change request, String reason, String decisionReason, boolean applied,
   Long decisionActorId, Instant appliedAt, List<ChangeAction> actions, String approvalBlocker) {}
 public record Change(long id,long employeeId,long requesterId,Long oldDeviceId,long newDeviceId,String status,long version,
   Instant submittedAt,Instant decidedAt) {}
 public record Checkin(@NotNull UUID requestKey,@NotNull com.peoplebase.api.attendance.enums.AttendanceEventType eventType,
   @NotNull @Positive Long deviceId) implements Input {}
 public record SelfLog(long logId,long employeeId,String source,String eventType,Instant eventAt,java.time.LocalDate workDate,String status) {}
}
