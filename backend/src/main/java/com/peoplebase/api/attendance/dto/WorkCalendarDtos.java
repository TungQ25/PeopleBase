package com.peoplebase.api.attendance.dto;

import com.peoplebase.api.attendance.enums.CalendarDayType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Min;

public final class WorkCalendarDtos {
    private WorkCalendarDtos() {}

    public record CreateCalendarDayRequest(
            @NotNull LocalDate date,
            @NotNull CalendarDayType dayType,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Size(max = 2000) String reason) {}

    public record CalendarDayResponse(Long id, LocalDate date, CalendarDayType dayType,
                                       String name, Long createdById, Instant createdAt, boolean active, int revisionNo) {}

    public record AdjustCalendarDayRequest(@NotNull @Min(0) Integer expectedRevisionNo,
            @NotNull Boolean active, @NotNull CalendarDayType dayType,
            @NotBlank @Size(max=150) String name, @NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void rejectUnknown(String field,Object value) { throw new IllegalArgumentException("Trường không được hỗ trợ: "+field); }
    }
}
