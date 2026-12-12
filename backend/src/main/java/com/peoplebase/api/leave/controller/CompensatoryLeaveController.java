package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import com.peoplebase.api.leave.service.CompensatoryLeaveService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/leave/employees/{employeeId}/compensatory-balance")
@RequiredArgsConstructor
public class CompensatoryLeaveController {
    private final CompensatoryLeaveService service;

    @PostMapping("/adjustments")
    public AdjustmentReceipt adjust(@PathVariable Long employeeId, @Valid @RequestBody Adjustment input,
                                    Authentication actor) {
        return service.adjust(employeeId,input,actor.getName());
    }

    @GetMapping
    public Balance balance(@PathVariable Long employeeId, Authentication actor) {
        return service.balance(employeeId,actor.getName());
    }

    @PostMapping("/credits")
    public Receipt credit(@PathVariable Long employeeId, @Valid @RequestBody Credit input, Authentication actor) {
        return service.credit(employeeId,input,actor.getName());
    }
}
