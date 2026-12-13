package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.service.PayrollPayslipQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}/payslips")
@RequiredArgsConstructor
public class PayrollPayslipController {
    private final PayrollPayslipQueryService queries;
    @GetMapping public History history(@PathVariable long period,@PathVariable long employee,
            @RequestParam(required=false) Integer beforeRunVersion,@RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose,Authentication actor) {
        return queries.history(period,employee,beforeRunVersion,limit,purpose,actor.getName());
    }
    @GetMapping("/{version}") public Detail detail(@PathVariable long period,@PathVariable long employee,@PathVariable int version,
            @RequestParam String purpose,Authentication actor) { return queries.detail(period,employee,version,purpose,actor.getName()); }
    @GetMapping("/{version}/sources/{reference}") public Source source(@PathVariable long period,@PathVariable long employee,
            @PathVariable int version,@PathVariable long reference,@RequestParam String purpose,Authentication actor) {
        return queries.source(period,employee,version,reference,purpose,actor.getName());
    }
}
