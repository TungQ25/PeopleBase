package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollKpiBonusDtos.*;
import com.peoplebase.api.payroll.service.PayrollKpiBonusQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}/kpi-bonus-sources")
@RequiredArgsConstructor
public class PayrollKpiBonusController {
    private final PayrollKpiBonusQueryService queries;

    @GetMapping
    public Sources sources(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.sources(actor.getName(), period, employee);
    }

    @GetMapping("/amounts")
    public Amounts amounts(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.amounts(actor.getName(), period, employee);
    }

    @GetMapping("/history")
    public History history(@PathVariable long period, @PathVariable long employee,
                           @RequestParam(required = false) Long cycleId,
                           @RequestParam(required = false) Long beforeId,
                           @RequestParam(defaultValue = "50") int limit, Authentication actor) {
        return queries.history(actor.getName(), period, employee, cycleId, beforeId, limit);
    }
}
