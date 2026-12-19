package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveBalanceDtos.CarryReview;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.MonthlyReview;
import com.peoplebase.api.leave.service.LeaveBalanceService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave/employees/{employeeId}")
public class LeaveReconciliationController {
    private final LeaveBalanceService balances;

    @GetMapping("/annual-accruals/{month}")
    public MonthlyReview monthly(@PathVariable Long employeeId, @PathVariable LocalDate month, Authentication actor) {
        return balances.monthlyReview(employeeId, month, actor.getName());
    }

    @GetMapping("/annual-balances/{yearStart}/carry-review")
    public CarryReview carry(@PathVariable Long employeeId, @PathVariable LocalDate yearStart, Authentication actor) {
        return balances.carryReview(employeeId, yearStart, actor.getName());
    }
}
