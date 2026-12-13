package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.service.PayrollRunQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/runs")
@RequiredArgsConstructor
public class PayrollRunController {
    private final PayrollRunQueryService queries;
    @GetMapping
    public History history(@PathVariable long period,@RequestParam(required=false) Integer beforeVersion,
                           @RequestParam(defaultValue="20") int limit,Authentication actor) {
        return queries.history(period,beforeVersion,limit,actor.getName());
    }
    @GetMapping("/{version}")
    public Detail detail(@PathVariable long period,@PathVariable int version,Authentication actor) {
        return queries.detail(period,version,actor.getName());
    }
}
