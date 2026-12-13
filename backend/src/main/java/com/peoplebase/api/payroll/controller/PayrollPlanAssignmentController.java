package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPlanDtos.*;
import com.peoplebase.api.payroll.service.PayrollPlanAssignmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/plan-assignments")
@RequiredArgsConstructor
public class PayrollPlanAssignmentController {
    private final PayrollPlanAssignmentService assignments;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned assign(@Valid @RequestBody Assign input, Authentication actor) {
        return assignments.assign(input, actor.getName());
    }

    @PostMapping("/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable long id, @Valid @RequestBody End input, Authentication actor) {
        assignments.end(id, input, actor.getName());
    }
}
