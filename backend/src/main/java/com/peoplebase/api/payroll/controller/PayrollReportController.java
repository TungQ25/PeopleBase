package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollReportDtos.Report;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.ExportGroup;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.ExportPreview;
import com.peoplebase.api.payroll.service.PayrollReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/report")
@RequiredArgsConstructor
public class PayrollReportController {
    private final PayrollReportService service;
    @GetMapping public ResponseEntity<Report> report(@PathVariable long period,@RequestParam(required=false) Long employeeId,
            @RequestParam(required=false) Long afterEmployeeId,@RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.report(period,employeeId,afterEmployeeId,limit,purpose,actor.getName()));
    }
    @GetMapping("/export/preview") public ResponseEntity<ExportPreview> preview(@PathVariable long period,
            @RequestParam(required=false) Long employeeId,@RequestParam int expectedRunVersion,@RequestParam long expectedRunId,
            @RequestParam int expectedSnapshotVersion,@RequestParam ExportGroup group,@RequestParam String purpose,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.previewExport(period,employeeId,
                expectedRunVersion,expectedRunId,expectedSnapshotVersion,group,purpose,actor.getName()));
    }
    @GetMapping("/export") public ResponseEntity<byte[]> export(@PathVariable long period,@RequestParam(required=false) Long employeeId,
            @RequestParam int expectedRunVersion,@RequestParam(required=false) Long expectedRunId,
            @RequestParam(required=false) Integer expectedSnapshotVersion,@RequestParam(required=false) ExportGroup group,
            @RequestParam String purpose,Authentication actor) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"payroll-report.xlsx\"")
                .header("X-Content-Type-Options","nosniff").body(service.export(period,employeeId,expectedRunVersion,
                        expectedRunId,expectedSnapshotVersion,group,purpose,actor.getName()));
    }
}
