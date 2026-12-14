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
    @GetMapping public Detection read(@PathVariable long period,Authentication actor) {
        return sources.read(period,actor.getName());
    }
    @PostMapping("/observations") public Detection detect(@PathVariable long period,@Valid @RequestBody Detect input,Authentication actor) {
        return sources.detect(period,input,actor.getName());
    }
}
