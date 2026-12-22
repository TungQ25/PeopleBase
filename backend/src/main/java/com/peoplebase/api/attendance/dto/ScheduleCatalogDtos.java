package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.enums.AttendanceSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Initial catalogs only: these contracts do not assign or materialize employee work. */
public final class ScheduleCatalogDtos {
    private ScheduleCatalogDtos() {}

    public record ShiftCreateRequest(
            @NotBlank @Size(max = 50) String code,
            @NotBlank @Size(max = 150) String name,
            @NotNull AttendanceSlot slot,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @NotNull LocalTime checkinFrom,
            @NotNull LocalTime checkinTo,
            @NotNull LocalTime checkoutFrom,
            @NotNull LocalTime checkoutTo,
            @NotNull @Min(0) @Max(1439) Short lateGraceMinutes,
            @NotNull @Min(0) @Max(1439) Short earlyGraceMinutes,
            @NotBlank @Size(max = 2000) String reason) {}

    public record ShiftRevisionResponse(
            Long id, Integer revisionNo, LocalDate effectiveFrom, LocalDate effectiveTo,
            LocalTime startTime, LocalTime endTime,
            LocalTime checkinFrom, LocalTime checkinTo, LocalTime checkoutFrom, LocalTime checkoutTo,
            Short lateGraceMinutes, Short earlyGraceMinutes, Long createdById, Instant createdAt) {}

    public record ShiftResponse(Long id, String code, String name, AttendanceSlot slot,
                                List<ShiftRevisionResponse> revisions) {}

    public record WorkScheduleDayRequest(
            @NotNull @Min(1) @Max(6) Short weekday,
            @NotNull AttendanceSlot slot,
            @NotNull @Positive Long shiftId) {}

    public record WorkScheduleCreateRequest(
            @NotBlank @Size(max = 50) String code,
            @NotBlank @Size(max = 150) String name,
            @NotNull @Size(max = 12) List<@NotNull @Valid WorkScheduleDayRequest> days,
            @NotBlank @Size(max = 2000) String reason) {}

    public record WorkScheduleDayResponse(Short weekday, AttendanceSlot slot, Long shiftId) {}

    public record WorkScheduleResponse(Long id, String code, Integer revisionNo, String name,
                                       List<WorkScheduleDayResponse> days, Long createdById, Instant createdAt, LocalDate availableFrom) {}
}
