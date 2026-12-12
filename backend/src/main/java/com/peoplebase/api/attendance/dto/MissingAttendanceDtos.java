package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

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
}
