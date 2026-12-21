package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.service.PayrollEmployeePayslipService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/me/payslips")
@RequiredArgsConstructor
public class PayrollEmployeePayslipController {
    private final PayrollEmployeePayslipService service;
    @GetMapping public ResponseEntity<SelfHistory> history(@RequestParam(required=false) Long beforeId,
            @RequestParam(defaultValue="20") int limit,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.history(beforeId,limit,actor.getName()));
    }
    @GetMapping("/overview") public ResponseEntity<SelfOverview> overview(@RequestParam(defaultValue="") String q,
            @RequestParam(required=false) Integer year,@RequestParam(required=false) SelfSettlementFilter settlement,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="4") int limit,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.overview(q,year,settlement,page,limit,actor.getName()));
    }
    @GetMapping("/{id}") public ResponseEntity<SelfDetail> detail(@PathVariable long id,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.detail(id,actor.getName()));
    }
    @GetMapping("/{id}/document") public ResponseEntity<byte[]> document(@PathVariable long id,
            @RequestParam(required=false) Integer expectedRevision,Authentication actor) {
        return PayrollPayslipController.documentResponse(service.download(id,expectedRevision,actor.getName()));
    }
}
