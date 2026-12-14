package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.service.PayrollSourceChangeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payroll/periods/{period}/source-reconciliation")
public class PayrollCorrectionController {
    private final PayrollSourceChangeService sources;
    private final com.peoplebase.api.payroll.service.PayrollCorrectionWorkflowService corrections;
    private final com.peoplebase.api.payroll.service.PayrollApprovedReconciliationService approved;
    @PostMapping("/approved") public Reconciliation reconcile(@PathVariable long period,@Valid @RequestBody Reconcile input,Authentication actor) {
        return approved.reconcile(period,input,actor.getName());
    }
    @PostMapping("/openings") public Opening open(@PathVariable long period,@Valid @RequestBody Open input,Authentication actor) {
        return corrections.open(period,input,actor.getName());
    }
    @GetMapping public Detection read(@PathVariable long period,Authentication actor) {
        return sources.read(period,actor.getName());
    }
    @PostMapping("/observations") public Detection detect(@PathVariable long period,@Valid @RequestBody Detect input,Authentication actor) {
        return sources.detect(period,input,actor.getName());
    }
}
