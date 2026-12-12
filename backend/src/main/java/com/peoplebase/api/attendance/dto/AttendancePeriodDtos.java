package com.peoplebase.api.attendance.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.entity.AttendancePeriod.State;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class AttendancePeriodDtos {
    private AttendancePeriodDtos() {}

    public record CreateRequest(@NotNull @Positive Long cycleId, @NotNull LocalDate startDate,
                                @NotBlank @Size(max = 2000) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record Created(long id, long cycleId, LocalDate startDate, LocalDate endDate,
                          State state, long version, int employeeCount, int employeeDayCount) {}
}
