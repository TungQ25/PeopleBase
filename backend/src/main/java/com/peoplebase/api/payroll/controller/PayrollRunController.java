package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.service.PayrollRunQueryService;
import com.peoplebase.api.payroll.service.PayrollRunService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods/{period}/runs")
@RequiredArgsConstructor
public class PayrollRunController {
    private final PayrollRunQueryService queries;
    private final PayrollRunService commands;
    @PostMapping
    public Receipt execute(@PathVariable long period,@Valid @RequestBody Execute input,Authentication actor) {
        var result=commands.execute(period,input,actor.getName());
        if(!result.accepted()) throw new com.peoplebase.api.common.exception.ConflictException("Không thể chạy lương: "+result.blocker());
        return result;
    }
    @PostMapping("/recalculation")
    public Receipt recalculate(@PathVariable long period,@Valid @RequestBody Change input,Authentication actor) {
        return commands.recalculate(period,input,actor.getName());
    }
    @PostMapping("/review")
    public Receipt review(@PathVariable long period,@Valid @RequestBody Change input,Authentication actor) {
        var result=commands.review(period,input,actor.getName());
        if(!result.accepted()) throw new com.peoplebase.api.common.exception.ConflictException("Không thể review: "+result.blocker());
        return result;
    }
    @PostMapping("/reject")
    public Receipt reject(@PathVariable long period,@Valid @RequestBody Change input,Authentication actor) {
        return commands.reject(period,input,actor.getName());
    }
    @PostMapping("/approve")
    public Receipt approve(@PathVariable long period,@Valid @RequestBody Change input,Authentication actor) {
        var result=commands.approve(period,input,actor.getName());
        if(!result.accepted()) throw new com.peoplebase.api.common.exception.ConflictException("Không thể duyệt: "+result.blocker());
        return result;
    }
    @GetMapping
    public History history(@PathVariable long period,@RequestParam(required=false) Integer beforeVersion,
                           @RequestParam(defaultValue="20") int limit,Authentication actor) {
        return queries.history(period,beforeVersion,limit,actor.getName());
    }
    @GetMapping("/{version}")
    public Detail detail(@PathVariable long period,@PathVariable int version,Authentication actor) {
        return queries.detail(period,version,actor.getName());
    }
    @GetMapping("/{version}/decision-check")
    public Decision decision(@PathVariable long period,@PathVariable int version,@RequestParam DecisionAction action,Authentication actor) {
        return commands.decision(period,version,action,actor.getName());
    }
    @GetMapping("/{version}/employees/{employee}")
    public EmployeeDetail employee(@PathVariable long period, @PathVariable int version,
                                   @PathVariable long employee, Authentication actor) {
        return queries.employee(period, version, employee, actor.getName());
    }
}
