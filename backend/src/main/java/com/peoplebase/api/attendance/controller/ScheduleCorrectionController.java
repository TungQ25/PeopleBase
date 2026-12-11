package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.service.ScheduleSourceCorrectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class ScheduleCorrectionController {
    private final ScheduleSourceCorrectionService corrections;

    @PostMapping("/employees/{employeeId}/scheduled-shifts/corrections")
    public SourceCorrectionResponse correct(
            @PathVariable Long employeeId,
            @RequestBody @Valid CorrectSourceRequest request,
            Authentication actor) {
        return corrections.correct(employeeId, request, actor.getName());
    }

    @PostMapping("/calendar-days/corrections")
    public CalendarCorrectionResponse calendar(
            @RequestBody @Valid CorrectCalendarRequest request, Authentication actor) {
        return corrections.correctCalendar(request, actor.getName());
    }
}
