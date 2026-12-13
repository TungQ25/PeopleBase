package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.service.CompensationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/compensation")
@RequiredArgsConstructor
public class CompensationController {
    private final CompensationService compensation;

    @PostMapping("/base-salaries")
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned assignBaseSalary(@Valid @RequestBody Assign input, Authentication actor) {
        return compensation.assignBaseSalary(input, actor.getName());
    }

    @PostMapping("/allowances/{code}")
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned assignAllowance(@PathVariable AllowanceCode code, @Valid @RequestBody Assign input,
                                    Authentication actor) {
        return compensation.assignAllowance(code, input, actor.getName());
    }
}
