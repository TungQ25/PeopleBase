package com.peoplebase.api.organization.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class SettingsCommands {
    private SettingsCommands() {}

    public interface StrictInput {
        @JsonAnySetter
        default void rejectUnknown(String key, Object value) {
            throw new IllegalArgumentException("Unexpected Settings field");
        }
    }

    public record CodeFormat(@NotBlank @Size(max = 29) String prefix,
                             @NotNull @Min(1) @Max(19) Integer minimumDigits) implements StrictInput {}
    public record EmailRule(@NotBlank String pattern) implements StrictInput {}

    public record Draft(@NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                        @NotBlank @Size(max = 80) String businessTimezone,
                        @NotBlank @Size(max = 150) String emailDomain,
                        @NotNull @Valid EmailRule emailNamingRule,
                        @NotNull @Valid CodeFormat employeeCodeFormat,
                        @NotBlank @Size(max = 2000) String reason) implements StrictInput {}

    public record Approval(@AssertTrue @NotNull Boolean confirmed,
                           @NotBlank @Size(max = 2000) String reason) implements StrictInput {}

    public record Successor(@AssertTrue @NotNull Boolean confirmClosure,
                            @NotNull @Valid Draft draft) implements StrictInput {}

    public record Revision(long id, int revision, long version, Instant createdAt, Long createdById,
                           Instant approvedAt, Long approvedById, LocalDate effectiveFrom, LocalDate effectiveTo,
                           String businessTimezone, String emailDomain, EmailRule emailNamingRule,
                           CodeFormat employeeCodeFormat, short maxAdvanceMonths,
                           LocalTime morningCutoff, LocalTime afternoonCutoff, LocalTime dayCutoff) {}

    public record Directory(String revisionToken, List<Revision> revisions) {}
}
