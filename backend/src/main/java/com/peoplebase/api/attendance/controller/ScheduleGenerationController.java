package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.service.ScheduleGenerationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}/scheduled-shifts")
@RequiredArgsConstructor
public class ScheduleGenerationController {
    private final ScheduleGenerationService generation;

    @PostMapping("/generate")
    public GenerationResponse generate(
            @PathVariable Long employeeId,
            @RequestBody @Valid GenerateRequest request,
            Authentication actor) {
        return generation.generate(employeeId, request, actor.getName());
    }
}
