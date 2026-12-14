package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.ReviewReceipt;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.ReviewRequest;
import com.peoplebase.api.attendance.service.AttendanceExceptionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceExceptionController {
    private final AttendanceExceptionService service;

    @PostMapping("/api/attendance/employees/{employeeId}/exceptions/{issueId}/review")
    public ReviewReceipt review(@PathVariable long employeeId, @PathVariable long issueId,
                                @Valid @RequestBody ReviewRequest request, Authentication actor) {
        return service.review(employeeId, issueId, request, actor.getName());
    }
}
