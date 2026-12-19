package com.peoplebase.api.overtime.dto;

import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Input;
import com.peoplebase.api.overtime.enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class OvertimeRequestDtos {
    private OvertimeRequestDtos() {}

    public record Detail(@NotNull LocalDate workDate, @NotNull LocalTime startTime,
                         @NotNull LocalTime endTime) implements Input {}
    public record Draft(@NotNull UUID requestKey, @PositiveOrZero Long expectedVersion,
                        @NotNull OvertimeCompensationType compensationType,
                        @NotBlank @Size(max=2000) String reason,
                        @NotEmpty List<@NotNull @Valid Detail> details) implements Input {}
    public record Submit(@NotNull UUID requestKey, @NotNull @PositiveOrZero Long expectedVersion) implements Input {}
    public record EditorWindow(OvertimeCompensationType compensationType, LocalTime startTime, LocalTime endTime) {}
    public record EditorDay(LocalDate workDate, OvertimeDayContext dayContext, long policyId, int maxDetails,
                            LocalDate earliestDate, Integer minDetailMinutes, List<EditorWindow> windows) {}
    public record Line(long id, int detailNo, Detail requested, OvertimeDayContext dayContext,
                       long scheduleId, long windowId) {}
    public record RequestView(long id, String requestCode, long employeeId, long version, String status,
                              long policyId, OvertimeCompensationType compensationType, String reason,
                              List<Line> details, List<String> warnings) {}
}
