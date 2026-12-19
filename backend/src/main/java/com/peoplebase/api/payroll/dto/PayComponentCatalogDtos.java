package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.time.Instant;

public final class PayComponentCatalogDtos {
    private PayComponentCatalogDtos() {}

    public record Display(String name, int revision, Instant changedAt, String reason) {
        public String tag() {
            return "\"" + revision + "\"";
        }
    }

    public record Entry(PayComponentResponse component, Display display) {}

    public record Rename(@NotBlank @Size(max=150) String name, @NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field,Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }
}
