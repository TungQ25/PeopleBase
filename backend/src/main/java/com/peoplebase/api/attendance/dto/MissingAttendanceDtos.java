package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import com.peoplebase.api.attendance.entity.MissingAttendanceRequest.IntakeSource;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public final class MissingAttendanceDtos {
    private MissingAttendanceDtos() {}

    public record SelfRequest(
            @NotNull UUID requestKey,
            @NotNull @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long scheduledShiftId,
            @NotNull @JsonDeserialize(using = EventTypeDeserializer.class) AttendanceEventType eventType,
            @NotNull @JsonDeserialize(using = InstantDeserializer.class) Instant proposedEventAt,
            @NotBlank @Size(max = 2000) String reason,
            @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long sourceCorrectionId) {
        public SelfRequest(UUID requestKey,Long scheduledShiftId,AttendanceEventType eventType,Instant proposedEventAt,String reason) {
            this(requestKey,scheduledShiftId,eventType,proposedEventAt,reason,null);
        }
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record OnBehalfRequest(
            @NotNull @Valid SelfRequest request,
            @NotNull @JsonDeserialize(using = InstantDeserializer.class) Instant receivedAt,
            @NotNull @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long evidenceAssetId) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Receipt(long requestId, String status, long version, Instant receivedAt, boolean replayed) {}

    public enum Operation { APPROVE, REJECT, WITHDRAW, APPLY }

    public static final class OperationDeserializer extends ValueDeserializer<Operation> {
        @Override
        public Operation deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_STRING)
                return (Operation) context.handleUnexpectedToken(Operation.class, parser);
            return Operation.valueOf(parser.getString());
        }
    }

    public record WorkflowCommand(
            @NotNull UUID requestKey,
            @NotNull @PositiveOrZero @JsonDeserialize(using = AssetIdDeserializer.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = OperationDeserializer.class) Operation operation,
            @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record WorkflowResult(long requestId, String status, long version, Long decisionId) {}

    public record Summary(long requestId, long employeeId, LocalDate workDate, long scheduledShiftId,
                          AttendanceEventType eventType, Instant proposedEventAt, IntakeSource intakeSource,
                          Instant receivedAt, Instant submittedAt, WorkflowRequestStatus status, long version,Long sourceCorrectionId) {}

    public record Detail(Summary request, long requesterId, String reason, Long evidenceAssetId,
                         Long pendingTaskId, Long assignedToId, Long decisionId, Long logId, Long runId,String sourceType) {}

    public record Event(String action, Instant occurredAt, Long actorId, String reason,
                        Long decisionId, Long logId, Long runId,String sourceType) {
        public Event(String action,Instant occurredAt,Long actorId,String reason,Long decisionId,Long logId,Long runId) {
            this(action,occurredAt,actorId,reason,decisionId,logId,runId,runId==null?null:"BASE");
        }
    }

    public record History(long requestId, long version, List<Event> events) {}

    public record ManagementReview(Detail detail, History history, String timezone, LocalDate cutoffDate,
                                   Long periodId, String periodState, String applicationBlocker, List<Operation> actions) {}
}
