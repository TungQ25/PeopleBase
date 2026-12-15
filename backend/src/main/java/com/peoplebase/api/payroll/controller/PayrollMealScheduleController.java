package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.*;
import com.peoplebase.api.payroll.service.PayrollMealScheduleService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/work-credit-policies/{policy}/meal-schedules")
@RequiredArgsConstructor
public class PayrollMealScheduleController {
    private final PayrollMealScheduleService service;

    @GetMapping
    public List<Policy> list(@PathVariable long policy, Authentication actor) {
        return service.list(policy,actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Policy register(@PathVariable long policy, @Valid @RequestBody Register request, Authentication actor) {
        return service.register(policy,request,actor.getName());
    }
}
