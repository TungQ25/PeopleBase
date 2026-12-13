package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.service.PayrollInputService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{periodId}/inputs")
@RequiredArgsConstructor
public class PayrollInputController {
    private final PayrollInputService inputs;

    @PostMapping("/deductions")
    @ResponseStatus(HttpStatus.CREATED)
    public DeductionReceipt enterDeductions(@PathVariable long periodId,
                                             @Valid @RequestBody EnterDeductions input, Authentication actor) {
        return inputs.enterDeductions(periodId, input, actor.getName());
    }
}
