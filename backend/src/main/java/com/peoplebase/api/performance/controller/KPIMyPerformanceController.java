package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.service.KPIMyPerformanceService;
import com.peoplebase.api.performance.dto.KPIAssignmentRequests.Progress;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/my-performance")
public class KPIMyPerformanceController {
    private final KPIMyPerformanceService service;
    @GetMapping("/cycles") public Object cycles(Authentication actor){return service.cycles(actor);}
    @GetMapping("/reviews") public Object reviews(Authentication actor){return service.reviews(actor);}
    @GetMapping("/assignments") public Object list(@RequestParam long cycleId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String status,Authentication actor){return service.list(cycleId,page,size,search,status,actor);}
    @GetMapping("/assignments/{id}") public Object detail(@PathVariable long id,Authentication actor){return service.detail(id,actor);}
    @PostMapping("/assignments/{id}/progress") @ResponseStatus(HttpStatus.NO_CONTENT) public void report(@PathVariable long id,@Valid @RequestBody Progress body,Authentication actor){service.report(id,body,actor);}
}
