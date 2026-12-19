package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.BalanceEntry;

import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.service.LeaveBalanceService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave/employees/{employeeId}/annual-balances/{yearStart}")
public class LeaveBalanceController {
    private final LeaveBalanceService balances;

    @GetMapping
    public Balance get(@PathVariable Long employeeId, @PathVariable LocalDate yearStart, Authentication actor) {
        return balances.balance(employeeId, yearStart, actor.getName());
    }

    @GetMapping("/workspace")
    public AnnualWorkspace workspace(@PathVariable Long employeeId, @PathVariable LocalDate yearStart, Authentication actor) {
        return balances.workspace(employeeId, yearStart, actor.getName());
    }

    @PostMapping("/initialize")
    public Decision initialize(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                               @Valid @RequestBody Open request, Authentication actor) {
        return balances.initialize(employeeId, yearStart, request, actor.getName());
    }

    @PostMapping("/open")
    public Decision open(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                           @Valid @RequestBody Open request, Authentication actor) {
        return balances.execute(employeeId, yearStart, request, actor.getName());
    }

    @PostMapping("/accruals")
    public Decision accrue(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                           @Valid @RequestBody Accrue request, Authentication actor) {
        return balances.execute(employeeId, yearStart, request, actor.getName());
    }

    @PostMapping("/adjustments")
    public Decision adjust(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                           @Valid @RequestBody Adjust request, Authentication actor) {
        return balances.execute(employeeId, yearStart, request, actor.getName());
    }

    @PostMapping("/reversals")
    public Decision reverse(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                           @Valid @RequestBody Reverse request, Authentication actor) {
        return balances.execute(employeeId, yearStart, request, actor.getName());
    }

    @PostMapping("/carry-forward")
    public Decision carry(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                           @Valid @RequestBody Carry request, Authentication actor) {
        return balances.execute(employeeId, yearStart, request, actor.getName());
    }

    @GetMapping("/history")
    public java.util.List<BalanceEntry> history(@PathVariable Long employeeId, @PathVariable LocalDate yearStart,
                                                Authentication actor) {
        return balances.history(employeeId, yearStart, actor.getName());
    }
}
