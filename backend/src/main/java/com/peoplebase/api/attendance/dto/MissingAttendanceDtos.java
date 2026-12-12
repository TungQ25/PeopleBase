package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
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
            @NotBlank @Size(max = 2000) String reason) {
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
}
