package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.service.ScheduleAssignmentService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}/schedule-assignments")
@RequiredArgsConstructor
public class ScheduleAssignmentController {
    private final ScheduleAssignmentService assignments;

    @GetMapping
    public List<AssignmentResponse> list(@PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn, Authentication actor) {
        return assignments.list(employeeId, effectiveOn, actor.getName());
    }

    @PostMapping
    public ResponseEntity<AssignmentResponse> create(@PathVariable Long employeeId,
            @RequestBody @Valid AssignmentCreateRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(assignments.create(employeeId, request, actor.getName()));
    }
}
