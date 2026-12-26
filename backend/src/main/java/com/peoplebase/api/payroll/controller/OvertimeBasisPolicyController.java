package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.OvertimeBasisPolicyDtos.*;
import com.peoplebase.api.payroll.service.OvertimeBasisPolicyService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/overtime-basis-policies")
@RequiredArgsConstructor
public class OvertimeBasisPolicyController {
    private final OvertimeBasisPolicyService policies;

    @GetMapping
    public List<Policy> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            Authentication actor) {
        return policies.list(effectiveOn, actor.getName());
    }

    @GetMapping("/{id}")
    public Policy detail(@PathVariable long id, Authentication actor) {
        return policies.detail(id, actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Policy register(@Valid @RequestBody Register request, Authentication actor) {
        return policies.register(request, actor.getName());
    }
}
