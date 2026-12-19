package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayComponentResponse;
import com.peoplebase.api.payroll.enums.*;
import com.peoplebase.api.payroll.service.PayComponentService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/pay-components")
@RequiredArgsConstructor
public class PayComponentController {
    private final PayComponentService components;

    @GetMapping
    public List<PayComponentResponse> list(@RequestParam(required = false) PayComponentType direction,
                                           @RequestParam(required = false) PayCalculationMethod calculationMethod,
                                           @RequestParam(required = false) Boolean rateBased,
                                           Authentication actor) {
        return components.list(direction, calculationMethod, rateBased, actor.getName());
    }

    @GetMapping("/{code}")
    public PayComponentResponse detail(@PathVariable String code, Authentication actor) {
        return components.detail(code, actor.getName());
    }
}
