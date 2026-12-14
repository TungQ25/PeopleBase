package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.service.LeaveQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave")
public class LeaveQueryController {
    private final LeaveQueryService queries;

    @GetMapping("/approval-queue")
    public QueuePage queue(@RequestParam(defaultValue="false") boolean cancellations,
                           @RequestParam(required=false) Long beforeId, Authentication actor) {
        return queries.queue(cancellations,beforeId,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests/{id}/reconciliation")
    public Reconciliation reconciliation(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.reconciliation(employeeId,id,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests")
    public Page list(@PathVariable Long employeeId, @Valid @ModelAttribute Filter filter, Authentication actor) {
        return queries.list(employeeId,filter,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests/{id}")
    public History detail(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.detail(employeeId,id,actor.getName());
    }
}
