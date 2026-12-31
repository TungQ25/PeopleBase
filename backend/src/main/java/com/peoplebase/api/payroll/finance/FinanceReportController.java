package com.peoplebase.api.payroll.finance;

import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports/finance")
@RequiredArgsConstructor
class FinanceReportController {
    private final FinanceReportService reports;
    private final FinanceAdjustmentService adjustments;
    @GetMapping("/payments")
    ResponseEntity<FinanceReport> payments(@RequestParam long periodId,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.payments(periodId,page,size,actor));
    }
    @GetMapping("/adjustments")
    ResponseEntity<FinanceAdjustmentReport> adjustments(@RequestParam long periodId,@RequestParam FinanceAdjustmentReport.Basis basis,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(adjustments.report(periodId,basis,page,size,actor));
    }
}
