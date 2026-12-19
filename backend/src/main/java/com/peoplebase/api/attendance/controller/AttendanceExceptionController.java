package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.service.AttendanceReadService;
import com.peoplebase.api.attendance.service.AttendanceExceptionService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceExceptionController {
    private final AttendanceExceptionService service;
    private final AttendanceReadService reader;

    @GetMapping("/api/attendance/exceptions")
    public DailyExceptions daily(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
            @RequestParam(required = false) Code code, @RequestParam(required = false) Boolean blocking,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size, Authentication actor) {
        return reader.dailyExceptions(workDate,code,blocking,page,size,actor.getName());
    }

    @GetMapping("/api/attendance/employees/{employeeId}/exceptions/{issueId}/review-context")
    public ReviewContext context(@PathVariable long employeeId, @PathVariable long issueId, Authentication actor,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate) {
        return service.preview(employeeId,issueId,workDate,actor.getName());
    }

    @PostMapping("/api/attendance/employees/{employeeId}/exceptions/{issueId}/review")
    public ReviewReceipt review(@PathVariable long employeeId, @PathVariable long issueId,
                                @Valid @RequestBody ReviewRequest request, Authentication actor) {
        return service.review(employeeId, issueId, request, actor.getName());
    }
}
