package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.dto.KPIReviewRequests.*;
import com.peoplebase.api.performance.service.KPIReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kpi-reviews")
public class KPIReviewController {
    private final KPIReviewService service;
    @GetMapping public Object list(@RequestParam long cycleId,@RequestParam(required=false) Long employeeId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.list(cycleId,employeeId,page,size,actor);}
    @GetMapping("/{id}") public Object get(@PathVariable long id,Authentication actor){return service.detail(id,actor);}
    @GetMapping("/{id}/reviewers") public Object reviewers(@PathVariable long id,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,Authentication actor){return service.reviewers(id,search,page,actor);}
    @PostMapping @ResponseStatus(HttpStatus.NO_CONTENT) public void create(@Valid @RequestBody Draft body,Authentication actor){service.create(body,actor);}
    @PutMapping("/{id}/narrative") @ResponseStatus(HttpStatus.NO_CONTENT) public void narrative(@PathVariable long id,@Valid @RequestBody Narrative body,Authentication actor){service.narrative(id,body,actor);}
    @PutMapping("/{id}/results") @ResponseStatus(HttpStatus.NO_CONTENT) public void results(@PathVariable long id,@Valid @RequestBody Results body,Authentication actor){service.results(id,body,actor);}
    @PostMapping("/{id}/assessments") @ResponseStatus(HttpStatus.NO_CONTENT) public void assess(@PathVariable long id,@Valid @RequestBody Assessment body,Authentication actor){service.assess(id,body,actor);}
    @PostMapping("/{id}/actions") @ResponseStatus(HttpStatus.NO_CONTENT) public void action(@PathVariable long id,@Valid @RequestBody Action body,Authentication actor){service.action(id,body,actor);}
}
