package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.service.PayrollCalculationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/calculation-preview")
@RequiredArgsConstructor
public class PayrollCalculationController {
    private final PayrollCalculationService calculations;

    @GetMapping
    public PayrollCalculationService.Preview preview(@PathVariable long period,@RequestParam int expectedSnapshotVersion,
                                                     Authentication actor) {
        return calculations.preview(period,expectedSnapshotVersion,actor.getName());
    }
}
