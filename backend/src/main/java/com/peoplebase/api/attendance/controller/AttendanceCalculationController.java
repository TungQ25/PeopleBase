package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.service.AttendanceCalculationService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}/calculations")
@RequiredArgsConstructor
public class AttendanceCalculationController {
    private final AttendanceCalculationService calculations;

    @PostMapping
    public Calculation calculate(
            @PathVariable Long employeeId,
            @RequestBody @Valid CalculateRequest request,
            Authentication actor) {
        return calculations.calculate(employeeId, request, actor.getName());
    }
}
