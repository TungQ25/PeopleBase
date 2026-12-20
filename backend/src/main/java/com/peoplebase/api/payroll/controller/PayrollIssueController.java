package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollIssueDtos.*;
import com.peoplebase.api.payroll.service.PayrollIssueService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PayrollIssueController {
    private final PayrollIssueService service;
    @GetMapping("/api/payroll/periods/{period}/issues")
    public History list(@PathVariable long period,@RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,
                        @RequestParam(required=false) State state,@RequestParam(required=false) Gate gate,Authentication actor) {
        return service.list(period,beforeId,limit,state,gate,actor.getName());
    }
    @GetMapping("/api/payroll/periods/{period}/issues/{issue}")
    public Detail detail(@PathVariable long period,@PathVariable long issue,Authentication actor) { return service.detail(period,issue,actor.getName()); }
    @PostMapping("/api/payroll/periods/{period}/issues") @ResponseStatus(HttpStatus.CREATED)
    public Issue create(@PathVariable long period,@Valid @RequestBody Create input,Authentication actor) { return service.create(period,input,actor.getName()); }
    @PostMapping("/api/payroll/periods/{period}/issues/{issue}/resolve")
    public Issue resolve(@PathVariable long period,@PathVariable long issue,@Valid @RequestBody Resolve input,Authentication actor) { return service.resolve(period,issue,input,false,actor.getName()); }
    @PostMapping("/api/payroll/periods/{period}/issues/{issue}/waive")
    public Issue waive(@PathVariable long period,@PathVariable long issue,@Valid @RequestBody Resolve input,Authentication actor) { return service.resolve(period,issue,input,true,actor.getName()); }
    @GetMapping("/api/payroll/issue-waiver-policies")
    public List<Policy> policies(Authentication actor) { return service.policies(actor.getName()); }
    @PostMapping("/api/payroll/issue-waiver-policies") @ResponseStatus(HttpStatus.CREATED)
    public Policy register(@Valid @RequestBody PolicyRegister input,Authentication actor) { return service.register(input,actor.getName()); }
}
