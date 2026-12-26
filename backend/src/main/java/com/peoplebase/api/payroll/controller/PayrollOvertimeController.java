package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollOvertimeDtos.*;
import com.peoplebase.api.payroll.service.PayrollOvertimeQueryService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}/overtime-sources")
@RequiredArgsConstructor
public class PayrollOvertimeController {
    private final PayrollOvertimeQueryService queries;

    @GetMapping
    public Sources sources(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.sources(period, employee, actor.getName());
    }

    @GetMapping("/basis")
    public Basis basis(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.basis(period, employee, actor.getName());
    }

    @GetMapping("/pay-preview")
    public PayPreview payPreview(@PathVariable long period, @PathVariable long employee, Authentication actor) {
        return queries.payPreview(period, employee, actor.getName());
    }

    @GetMapping("/history")
    public History history(@PathVariable long period, @PathVariable long employee,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
                           @RequestParam(required = false) Long beforeId,
                           @RequestParam(defaultValue = "50") int limit, Authentication actor) {
        return queries.history(period, employee, workDate, beforeId, limit, actor.getName());
    }
}
