package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.enums.AttendanceEventType;

import jakarta.validation.constraints.*;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ManualAttendanceDtos {
    private ManualAttendanceDtos() {}

    public record CreateManualLogRequest(
            @NotNull LocalDate workDate,
            @NotNull @JsonDeserialize(using = EventTypeDeserializer.class)
                    AttendanceEventType eventType,
            @NotNull @JsonDeserialize(using = InstantDeserializer.class) Instant eventAt,
            @NotBlank @Size(max = 2000) String reason,
            @NotBlank @Size(max = 150) String idempotencyKey,
            @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long evidenceAssetId) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record CalculationOutcome(
            String status,
            String sourceType,
            Long runId,
            Long sourceCorrectionId,
            boolean current,
            String pendingCode,
            Long pendingIssueId,
            boolean pendingIssueOpen) {}

    public record EditManualLogRequest(
            @NotNull @Min(0) @JsonDeserialize(using = RevisionNoDeserializer.class)
                    Integer expectedRevisionNo,
            @NotNull LocalDate expectedWorkDate,
            @NotNull LocalDate workDate,
            @NotNull @JsonDeserialize(using = InstantDeserializer.class) Instant eventAt,
            @NotBlank @Size(max = 2000) String reason,
            @NotBlank @Size(max = 150) String idempotencyKey,
            @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long evidenceAssetId) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record VoidManualLogRequest(
            @NotNull @Min(0) @JsonDeserialize(using = RevisionNoDeserializer.class)
                    Integer expectedRevisionNo,
            @NotNull LocalDate workDate,
            @NotBlank @Size(max = 2000) String reason,
            @NotBlank @Size(max = 150) String idempotencyKey,
            @Positive @JsonDeserialize(using = AssetIdDeserializer.class) Long evidenceAssetId) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record DayCalculation(
            LocalDate workDate, Long settingsId, String timezone, CalculationOutcome calculation) {}

    public record ManualRevisionResponse(
            Long id,
            Long logId,
            Long employeeId,
            int revisionNo,
            String action,
            LocalDate previousWorkDate,
            LocalDate workDate,
            Instant previousEventAt,
            Instant eventAt,
            boolean voided,
            Long actorId,
            Instant recordedAt,
            String reason,
            Long evidenceAssetId,
            boolean replayed,
            List<DayCalculation> calculations) {}

    /** Creation receipt, including original immutable raw data; not an effective-log reader. */
    public record ManualLogResponse(
            Long id,
            Long employeeId,
            String source,
            AttendanceEventType eventType,
            Instant eventAt,
            LocalDate workDate,
            Long settingsId,
            String timezone,
            Long actorId,
            Instant recordedAt,
            String reason,
            Long evidenceAssetId,
            boolean replayed,
            CalculationOutcome calculation) {}

    public static final class EventTypeDeserializer extends ValueDeserializer<AttendanceEventType> {
        @Override
        public AttendanceEventType deserialize(JsonParser p, DeserializationContext c) {
            if (p.currentToken() != JsonToken.VALUE_STRING)
                return (AttendanceEventType) c.handleUnexpectedToken(AttendanceEventType.class, p);
            return AttendanceEventType.valueOf(p.getString());
        }
    }

    public static final class InstantDeserializer extends ValueDeserializer<Instant> {
        @Override
        public Instant deserialize(JsonParser p, DeserializationContext c) {
            if (p.currentToken() != JsonToken.VALUE_STRING)
                return (Instant) c.handleUnexpectedToken(Instant.class, p);
            return Instant.parse(p.getString());
        }
    }

    public static final class AssetIdDeserializer extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext c) {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT)
                return (Long) c.handleUnexpectedToken(Long.class, p);
            return p.getLongValue();
        }
    }

    public static final class RevisionNoDeserializer extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser p, DeserializationContext c) {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT)
                return (Integer) c.handleUnexpectedToken(Integer.class, p);
            return p.getIntValue();
        }
    }
}
