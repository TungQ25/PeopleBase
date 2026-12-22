package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.leave.service.LeaveRequestService;
import com.peoplebase.api.leave.service.LeaveCorrectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/leave/employees/{employeeId}/requests")
@RequiredArgsConstructor
public class LeaveRequestController {
    private final LeaveRequestService service;
    private final LeaveCorrectionService corrections;

    @PostMapping("/{id}/corrections")
    public Revision correct(@PathVariable Long employeeId, @PathVariable Long id,
                            @Valid @RequestBody Correction input, Authentication actor) {
        return corrections.correct(employeeId,id,input,actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RequestView create(@PathVariable Long employeeId, @Valid @RequestBody Draft request, Authentication actor) {
        return service.save(employeeId, null, request, actor.getName());
    }

    @PutMapping("/{id}")
    public RequestView edit(@PathVariable Long employeeId, @PathVariable Long id, @Valid @RequestBody Draft request,
                            Authentication actor) {
        return service.save(employeeId, id, request, actor.getName());
    }

    @PostMapping("/{id}/submit")
    public RequestView submit(@PathVariable Long employeeId, @PathVariable Long id, @Valid @RequestBody Submit request,
                              Authentication actor) {
        return service.submit(employeeId, id, request, actor.getName());
    }
}
