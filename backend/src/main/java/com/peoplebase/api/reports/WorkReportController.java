package com.peoplebase.api.reports;

import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports/employees/{employee}")
@RequiredArgsConstructor
public class WorkReportController {
    private final WorkReportService reports;

    @GetMapping("/leave")
    public ResponseEntity<WorkReportService.LeaveReport> leave(@PathVariable long employee,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reports.leave(employee,from,to,actor.getName()));
    }

    @GetMapping("/overtime")
    public ResponseEntity<WorkReportService.OvertimeReport> overtime(@PathVariable long employee,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reports.overtime(employee,from,to,actor.getName()));
    }
}
