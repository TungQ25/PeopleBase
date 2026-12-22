package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleChangeDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.service.ScheduleChangeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class ScheduleChangeController {
    private final ScheduleChangeService changes;

    @PostMapping("/shifts/{id}/revisions")
    public ShiftResponse shift(
            @PathVariable Long id,
            @RequestBody @Valid ShiftChangeRequest request,
            Authentication actor) {
        return changes.changeShift(id, request, actor.getName());
    }

    @PostMapping("/work-schedules/{id}/revisions")
    public WorkScheduleResponse schedule(
            @PathVariable Long id,
            @RequestBody @Valid ScheduleRevisionRequest request,
            Authentication actor) {
        return changes.reviseSchedule(id, request, actor.getName());
    }

    @PostMapping("/employees/{employeeId}/schedule-assignments/change")
    public AssignmentResponse assignment(
            @PathVariable Long employeeId,
            @RequestBody @Valid AssignmentChangeRequest request,
            Authentication actor) {
        return changes.changeAssignment(employeeId, request, actor.getName());
    }
}
