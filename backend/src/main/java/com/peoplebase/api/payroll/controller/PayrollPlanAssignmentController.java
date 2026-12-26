package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPlanDtos.*;
import com.peoplebase.api.payroll.service.PayrollPlanAssignmentService;
import com.peoplebase.api.payroll.service.PayrollPlanQueryService;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/plan-assignments")
@RequiredArgsConstructor
public class PayrollPlanAssignmentController {
    private final PayrollPlanAssignmentService assignments;
    private final PayrollPlanQueryService queries;

    @GetMapping
    public List<Assignment> list(@RequestParam long employeeId, @RequestParam(required = false) String planCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            Authentication actor) {
        return queries.list(employeeId, planCode, effectiveOn, actor.getName());
    }

    @GetMapping("/{id}/history")
    public History history(@PathVariable long id, @RequestParam long employeeId, Authentication actor) {
        return queries.history(employeeId, id, actor.getName());
    }

    @GetMapping("/eligibility")
    public Eligibility eligibility(@RequestParam long periodId, @RequestParam long employeeId, Authentication actor) {
        return queries.eligibility(employeeId, periodId, actor.getName());
    }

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
