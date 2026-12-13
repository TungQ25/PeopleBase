package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.service.PayrollInputService;
import com.peoplebase.api.payroll.service.PayrollImportService;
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
    private final PayrollImportService imports;

    @PostMapping("/manual")
    @ResponseStatus(HttpStatus.CREATED)
    public ManualReceipt enterManual(@PathVariable long periodId, @Valid @RequestBody EnterManual input,
                                     Authentication actor) {
        return inputs.enterManual(periodId, input, actor.getName());
    }

    @PostMapping("/deductions/import")
    public ImportResult importDeductions(@PathVariable long periodId,
                                         @Valid @RequestBody ImportRequest input, Authentication actor) {
        return imports.importDeductions(periodId, input, actor.getName());
    }

    @PostMapping("/deductions")
    @ResponseStatus(HttpStatus.CREATED)
    public DeductionReceipt enterDeductions(@PathVariable long periodId,
                                             @Valid @RequestBody EnterDeductions input, Authentication actor) {
        return inputs.enterDeductions(periodId, input, actor.getName());
    }
}
