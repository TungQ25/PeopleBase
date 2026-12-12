package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.service.ManualAttendanceRevisionService;
import com.peoplebase.api.attendance.service.ManualAttendanceService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}/manual-logs")
@RequiredArgsConstructor
public class ManualAttendanceController {
    private final ManualAttendanceService logs;
    private final ManualAttendanceRevisionService revisions;

    @PostMapping
    public ResponseEntity<ManualLogResponse> create(
            @PathVariable Long employeeId,
            @RequestBody @Valid CreateManualLogRequest request,
            Authentication actor) {
        var response = logs.create(employeeId, request, actor.getName());
        return ResponseEntity.status(response.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/{logId}/revisions")
    public ResponseEntity<ManualRevisionResponse> edit(
            @PathVariable Long employeeId,
            @PathVariable Long logId,
            @RequestBody @Valid EditManualLogRequest request,
            Authentication actor) {
        var response = revisions.edit(employeeId, logId, request, actor.getName());
        return ResponseEntity.status(response.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/{logId}/void")
    public ResponseEntity<ManualRevisionResponse> voidLog(
            @PathVariable Long employeeId,
            @PathVariable Long logId,
            @RequestBody @Valid VoidManualLogRequest request,
            Authentication actor) {
        var response = revisions.voidLog(employeeId, logId, request, actor.getName());
        return ResponseEntity.status(response.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(response);
    }
}
