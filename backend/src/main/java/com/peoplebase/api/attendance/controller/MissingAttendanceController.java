package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.service.MissingAttendanceQueryService;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import java.time.LocalDate;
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
    private final MissingAttendanceQueryService queries;

    @GetMapping("/employees/{employeeId}")
    public Page<Summary> list(@PathVariable Long employeeId, @RequestParam LocalDate from,
            @RequestParam LocalDate to, @RequestParam(required = false) WorkflowRequestStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
            Authentication actor) {
        return queries.list(employeeId, from, to, status, page, size, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/{requestId}")
    public Detail detail(@PathVariable Long employeeId, @PathVariable Long requestId, Authentication actor) {
        return queries.detail(employeeId, requestId, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/{requestId}/history")
    public History history(@PathVariable Long employeeId, @PathVariable Long requestId, Authentication actor) {
        return queries.history(employeeId, requestId, actor.getName());
    }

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
