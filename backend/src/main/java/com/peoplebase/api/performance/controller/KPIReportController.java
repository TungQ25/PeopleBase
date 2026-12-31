package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.service.KPIReportService;
import com.peoplebase.api.reports.ReportReadAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports/kpi")
@RequiredArgsConstructor
public class KPIReportController {
    private final KPIReportService reports;
    @GetMapping("/cycles") public ResponseEntity<ReportReadAccess.Page> cycles(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.cycles(page,size,actor));
    }
    @GetMapping public ResponseEntity<ReportReadAccess.Page> report(@RequestParam long cycleId,@RequestParam(defaultValue="ASSIGNMENTS") String section,
            @RequestParam(defaultValue="") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.report(cycleId,section,status,page,size,actor));
    }
}
