package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.service.PayrollInputService;
import com.peoplebase.api.payroll.service.PayrollImportService;
import com.peoplebase.api.payroll.service.PayrollInputConfirmationService;
import com.peoplebase.api.payroll.service.PayrollInputQueryService;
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
    private final PayrollInputConfirmationService confirmations;
    private final PayrollInputQueryService queries;

    @GetMapping
    public Current current(@PathVariable long periodId, @RequestParam long employeeId, Authentication actor) {
        return queries.current(periodId, employeeId, actor.getName());
    }

    @GetMapping("/history")
    public History history(@PathVariable long periodId, @RequestParam long employeeId, Authentication actor) {
        return queries.history(periodId, employeeId, actor.getName());
    }

    @GetMapping("/deductions")
    public DeductionRegister deductions(@PathVariable long periodId, @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) Boolean confirmed, @RequestParam(required = false) Long afterEmployeeId,
            @RequestParam(defaultValue = "25") int limit, Authentication actor) {
        return queries.deductions(periodId, employeeId, confirmed, afterEmployeeId, limit, actor.getName());
    }

    @GetMapping("/deductions/batches")
    public BatchHistory batches(@PathVariable long periodId, @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) Long beforeBatchId,
            @RequestParam(defaultValue = "25") int limit, Authentication actor) {
        return queries.batches(periodId, employeeId, beforeBatchId, limit, actor.getName());
    }

    @PostMapping("/manual/{id}/confirm")
    public ManualReceipt confirmManual(@PathVariable long periodId, @PathVariable long id,
                                       @Valid @RequestBody ConfirmInput input, Authentication actor) {
        return confirmations.manual(periodId, id, input, actor.getName());
    }

    @PostMapping("/deductions/{version}/confirm")
    public DeductionReceipt confirmDeductions(@PathVariable long periodId, @PathVariable int version,
                                              @Valid @RequestBody ConfirmInput input, Authentication actor) {
        return confirmations.deductions(periodId, version, input, actor.getName());
    }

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
