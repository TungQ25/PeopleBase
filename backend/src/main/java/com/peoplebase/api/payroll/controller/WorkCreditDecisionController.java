package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.WorkCreditDecisionDtos.*;
import com.peoplebase.api.payroll.service.WorkCreditDecisionService;
import com.peoplebase.api.payroll.dto.WorkCreditQueryDtos.*;
import com.peoplebase.api.payroll.service.WorkCreditQueryService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}")
@RequiredArgsConstructor
public class WorkCreditDecisionController {
    private final WorkCreditDecisionService decisions;
    private final WorkCreditQueryService queries;

    @GetMapping("/work-credit")
    public Preview preview(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.preview(period, employee, actor.getName());
    }

    @GetMapping("/work-credit-decisions")
    public History history(@PathVariable long period, @PathVariable long employee,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
                           @RequestParam(required = false) Long beforeId,
                           @RequestParam(defaultValue = "50") int limit, Authentication actor) {
        return queries.history(period, employee, workDate, beforeId, limit, actor.getName());
    }

    @PostMapping("/work-credit-decisions")
    @ResponseStatus(HttpStatus.CREATED)
    public Recorded resolve(@PathVariable long period, @PathVariable long employee,
                            @Valid @RequestBody Resolve input, Authentication actor) {
        return decisions.resolve(period, employee, input, actor.getName());
    }
}
