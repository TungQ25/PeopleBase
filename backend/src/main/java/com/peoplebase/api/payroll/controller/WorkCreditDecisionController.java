package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.WorkCreditDecisionDtos.*;
import com.peoplebase.api.payroll.service.WorkCreditDecisionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}/work-credit-decisions")
@RequiredArgsConstructor
public class WorkCreditDecisionController {
    private final WorkCreditDecisionService decisions;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Recorded resolve(@PathVariable long period, @PathVariable long employee,
                            @Valid @RequestBody Resolve input, Authentication actor) {
        return decisions.resolve(period, employee, input, actor.getName());
    }
}
