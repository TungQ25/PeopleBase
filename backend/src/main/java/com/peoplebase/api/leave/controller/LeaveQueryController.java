package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.service.LeaveQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave/employees/{employeeId}/requests")
public class LeaveQueryController {
    private final LeaveQueryService queries;

    @GetMapping("/{id}/reconciliation")
    public Reconciliation reconciliation(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.reconciliation(employeeId,id,actor.getName());
    }

    @GetMapping
    public Page list(@PathVariable Long employeeId, @Valid @ModelAttribute Filter filter, Authentication actor) {
        return queries.list(employeeId,filter,actor.getName());
    }

    @GetMapping("/{id}")
    public History detail(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.detail(employeeId,id,actor.getName());
    }
}
