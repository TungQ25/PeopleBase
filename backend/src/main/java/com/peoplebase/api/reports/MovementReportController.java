package com.peoplebase.api.reports;

import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/reports/people/movements")
@RequiredArgsConstructor
public class MovementReportController {
    private final MovementReportService reports;
    @GetMapping
    public ResponseEntity<ReportReadAccess.Page> report(@RequestParam LocalDate from,@RequestParam LocalDate to,
            @RequestParam(required=false) Long departmentId,@RequestParam(required=false) Long teamId,@RequestParam(defaultValue="") String kind,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.report(from,to,departmentId,teamId,kind,page,size,actor));
    }
}
