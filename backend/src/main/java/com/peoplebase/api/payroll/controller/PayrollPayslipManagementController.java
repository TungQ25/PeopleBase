package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.ManagementDetail;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.ManagementPage;
import com.peoplebase.api.payroll.service.PayrollPayslipQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/payslips")
@RequiredArgsConstructor
public class PayrollPayslipManagementController {
    private final PayrollPayslipQueryService queries;

    @GetMapping
    public ManagementPage list(@PathVariable long period,@RequestParam(required=false) Long employeeId,
            @RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose,Authentication actor) {
        return queries.management(period,employeeId,beforeId,limit,purpose,actor.getName());
    }

    @GetMapping("/{employee}/versions/{version}")
    public ManagementDetail detail(@PathVariable long period,@PathVariable long employee,@PathVariable int version,
            @RequestParam String purpose,Authentication actor) {
        return queries.managementDetail(period,employee,version,purpose,actor.getName());
    }
}
