package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.service.PayrollFinanceHandoverService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payroll/periods/{period}/finance-handover")
public class PayrollFinanceHandoverController {
    private final PayrollFinanceHandoverService service;
    @PostMapping public Delivery prepare(@PathVariable long period,@Valid @RequestBody Handover input,Authentication actor) {
        return service.prepare(period,input,actor.getName());
    }
    @GetMapping("/candidates/{reconciliation}")
    public HandoverCandidate candidate(@PathVariable long period,@PathVariable long reconciliation,Authentication actor) {
        return service.candidate(period,reconciliation,actor.getName());
    }
    @GetMapping("/{id}") public Delivery read(@PathVariable long period,@PathVariable long id,Authentication actor) {
        return service.read(period,id,actor.getName());
    }
    @PostMapping("/{id}/receipts") public Delivery receive(@PathVariable long period,@PathVariable long id,@Valid @RequestBody FinanceReceipt input,Authentication actor) {
        return service.receive(period,id,input,actor.getName());
    }
}
