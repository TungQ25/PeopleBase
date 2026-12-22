package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.service.ScheduledShiftPreviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}/scheduled-shifts")
@RequiredArgsConstructor
public class ScheduledShiftPreviewController {
    private final ScheduledShiftPreviewService previews;

    @GetMapping("/effective")
    public SchedulePreview effective(@PathVariable Long employeeId,
            @RequestParam java.time.LocalDate from,@RequestParam java.time.LocalDate to,Authentication actor) {
        return previews.effective(employeeId,new PreviewRequest(from,to),actor.getName());
    }

    @PostMapping("/preview")
    public SchedulePreview preview(@PathVariable Long employeeId, @RequestBody @Valid PreviewRequest request, Authentication actor) {
        return previews.preview(employeeId, request, actor.getName());
    }
}
