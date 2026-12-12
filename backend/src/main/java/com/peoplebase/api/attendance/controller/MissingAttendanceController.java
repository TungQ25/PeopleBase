package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.service.MissingAttendanceService;
import com.peoplebase.api.attendance.service.MissingAttendanceWorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/missing-requests")
@RequiredArgsConstructor
public class MissingAttendanceController {
    private final MissingAttendanceService service;
    private final MissingAttendanceWorkflowService workflow;

    @PostMapping("/{requestId}/workflow")
    public WorkflowResult act(@PathVariable Long requestId, @RequestBody @Valid WorkflowCommand command,
                              Authentication actor) {
        return workflow.act(requestId, command, actor.getName());
    }

    @PostMapping("/employees/{employeeId}")
    public ResponseEntity<Receipt> submitOnBehalf(@PathVariable Long employeeId,
            @RequestBody @Valid OnBehalfRequest request, Authentication actor) {
        var receipt = service.submitOnBehalf(employeeId, request, actor.getName());
        return ResponseEntity.status(receipt.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(receipt);
    }

    @PostMapping
    public ResponseEntity<Receipt> submit(@RequestBody @Valid SelfRequest request, Authentication actor) {
        var receipt = service.submitSelf(request, actor.getName());
        return ResponseEntity.status(receipt.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(receipt);
    }
}
