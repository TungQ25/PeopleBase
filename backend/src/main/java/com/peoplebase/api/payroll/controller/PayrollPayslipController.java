package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.service.PayrollPayslipQueryService;
import com.peoplebase.api.payroll.service.PayrollPayslipPublicationService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/employees/{employee}/payslips")
@RequiredArgsConstructor
public class PayrollPayslipController {
    private final PayrollPayslipQueryService queries;
    private final PayrollPayslipPublicationService publications;
    @GetMapping public History history(@PathVariable long period,@PathVariable long employee,
            @RequestParam(required=false) Integer beforeRunVersion,@RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose,Authentication actor) {
        return queries.history(period,employee,beforeRunVersion,limit,purpose,actor.getName());
    }
    @GetMapping("/{version}") public Detail detail(@PathVariable long period,@PathVariable long employee,@PathVariable int version,
            @RequestParam String purpose,Authentication actor) { return queries.detail(period,employee,version,purpose,actor.getName()); }
    @GetMapping("/published-history") public PublishedHistory publishedHistory(@PathVariable long period, @PathVariable long employee,
            @RequestParam(required=false) Integer beforeRunVersion, @RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose, Authentication actor) {
        return queries.publishedHistory(period, employee, beforeRunVersion, limit, purpose, actor.getName());
    }
    @GetMapping("/published-history/{version}") public PublishedDetail publishedDetail(@PathVariable long period, @PathVariable long employee,
            @PathVariable int version, @RequestParam(required=false) Integer beforeDocumentRevision,
            @RequestParam String purpose, Authentication actor) {
        return queries.publishedDetail(period, employee, version, beforeDocumentRevision, purpose, actor.getName());
    }
    @GetMapping("/{version}/sources/{reference}") public Source source(@PathVariable long period,@PathVariable long employee,
            @PathVariable int version,@PathVariable long reference,@RequestParam String purpose,Authentication actor) {
        return queries.source(period,employee,version,reference,purpose,actor.getName());
    }
    @PostMapping("/{version}/publication") public Publication publish(@PathVariable long period,@PathVariable long employee,
            @PathVariable int version,@Valid @RequestBody Publish input,Authentication actor) {
        return publications.change(period,employee,version,input,actor.getName());
    }
    @GetMapping("/{version}/documents") public List<Document> documents(@PathVariable long period,@PathVariable long employee,
            @PathVariable int version,@RequestParam(required=false) Integer beforeRevision,@RequestParam(defaultValue="20") int limit,
            @RequestParam String purpose,Authentication actor) {
        return publications.history(period,employee,version,beforeRevision,limit,purpose,actor.getName());
    }
    @GetMapping("/{version}/documents/{revision}") public ResponseEntity<byte[]> download(@PathVariable long period,@PathVariable long employee,
            @PathVariable int version,@PathVariable int revision,@RequestParam String purpose,Authentication actor) {
        return documentResponse(publications.download(period,employee,version,revision,purpose,actor.getName()));
    }
    public static ResponseEntity<byte[]> documentResponse(byte[] bytes) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/html; charset=utf-8"))
                .cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"payslip.html\"")
                .header("Content-Security-Policy","sandbox; default-src 'none'; base-uri 'none'; form-action 'none'")
                .header("X-Content-Type-Options","nosniff").body(bytes);
    }
}
