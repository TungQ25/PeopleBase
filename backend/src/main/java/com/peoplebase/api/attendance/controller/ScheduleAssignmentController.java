package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.service.ScheduleAssignmentService;
import com.peoplebase.api.common.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class ScheduleAssignmentController {
    private final ScheduleAssignmentService assignments;

    @GetMapping("/schedule-assignments")
    public RosterPage roster(@RequestParam(required = false) @Size(max = 150) String search,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long scheduleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size, Authentication actor) {
        return assignments.roster(search, departmentId, scheduleId, effectiveOn, page, size, actor.getName());
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidRosterParameters(HandlerMethodValidationException error, HttpServletRequest request) {
        return new ApiError(LocalDateTime.now(), 400, HttpStatus.BAD_REQUEST.name(),
                "Bộ lọc hoặc tham số phân trang không hợp lệ.", request.getRequestURI(), Map.of());
    }

    @GetMapping("/employees/{employeeId}/schedule-assignments")
    public List<AssignmentResponse> list(@PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn, Authentication actor) {
        return assignments.list(employeeId, effectiveOn, actor.getName());
    }

    @PostMapping("/employees/{employeeId}/schedule-assignments")
    public ResponseEntity<AssignmentResponse> create(@PathVariable Long employeeId,
            @RequestBody @Valid AssignmentCreateRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(assignments.create(employeeId, request, actor.getName()));
    }
}
