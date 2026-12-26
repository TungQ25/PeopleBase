package com.peoplebase.api.contract.dto;

import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.contract.enums.ContractType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ContractEvents(List<Event> items, String nextCursor, List<String> warnings) {
    public record Filters(@Positive Long before, @Min(1) @Max(100) Integer size) {}
    // Audit IDs are strings so a JavaScript cursor never loses BIGINT precision.
    public record Event(String id, String action, String actor, Instant occurredAt,
                        Values before, Values after, String reason, List<String> warnings) {}
    public record Values(String code, ContractType type, ContractStatus status, LocalDate signedDate,
                         LocalDate startDate, LocalDate endDate, LocalDate terminationDate) {}
}
