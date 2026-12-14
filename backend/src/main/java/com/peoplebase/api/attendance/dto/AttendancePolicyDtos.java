package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import jakarta.validation.constraints.*;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.Instant;
import java.time.LocalDate;

public final class AttendancePolicyDtos {
    private AttendancePolicyDtos() {}

    public record PolicyWriteRequest(
            @Min(0) @JsonDeserialize(using = CutoffDaysDeserializer.class) Short missingCutoffDays,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @NotBlank @Size(max = 2000) String reason) {
        public PolicyWriteRequest {
            if (missingCutoffDays == null) missingCutoffDays = 3;
        }

        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record PolicyResponse(
            Long id,
            Integer revisionNo,
            Short missingCutoffDays,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            Long approvedById,
            Instant approvedAt) {}

    /** Calendar days must not be silently truncated from a fractional JSON number. */
    public static final class CutoffDaysDeserializer extends ValueDeserializer<Short> {
        @Override
        public Short deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT)
                return (Short) context.handleUnexpectedToken(Short.class, parser);
            return parser.getShortValue();
        }
    }
}
