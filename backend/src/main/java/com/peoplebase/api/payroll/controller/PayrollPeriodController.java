package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import com.peoplebase.api.payroll.service.PayrollPeriodService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods")
@RequiredArgsConstructor
public class PayrollPeriodController {
    private final PayrollPeriodService periods;

    @GetMapping("/{id}/metadata")
    public Metadata metadata(@PathVariable long id, Authentication actor) {
        return periods.metadata(id, actor.getName());
    }

    @PutMapping("/{id}/metadata")
    public Metadata updateMetadata(@PathVariable long id, @Valid @RequestBody UpdateMetadata request,
                                   Authentication actor) {
        return periods.updateMetadata(id, request, actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@Valid @RequestBody Create request, Authentication actor) {
        return periods.create(request, actor.getName());
    }
}
