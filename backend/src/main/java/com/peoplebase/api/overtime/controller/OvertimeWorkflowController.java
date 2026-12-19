package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.*;
import com.peoplebase.api.overtime.service.OvertimeWorkflowService;
import com.peoplebase.api.overtime.service.OvertimeCalculationService;
import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos;
import com.peoplebase.api.overtime.service.OvertimeConfirmationService;
import com.peoplebase.api.overtime.service.OvertimeActualQuery;
import com.peoplebase.api.overtime.dto.OvertimeCompensationDtos;
import com.peoplebase.api.overtime.service.OvertimeCompensationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/overtime/employees/{employeeId}/requests/{id}")
@RequiredArgsConstructor
public class OvertimeWorkflowController {
    private final OvertimeWorkflowService workflow;
    private final OvertimeCalculationService calculations;
    private final OvertimeConfirmationService confirmations;
    private final OvertimeCompensationService compensation;
    private final OvertimeActualQuery actual;

    @GetMapping("/details/{detailId}/actual")
    public OvertimeConfirmationDtos.Actual actual(@PathVariable long employeeId,@PathVariable long id,
            @PathVariable long detailId,Authentication actor) {
        return actual.detail(employeeId,id,detailId,actor.getName());
    }

    @GetMapping("/compensation")
    public OvertimeCompensationDtos.Result benefits(@PathVariable long employeeId, @PathVariable long id,
            Authentication actor) {
        return compensation.read(employeeId,id,actor.getName());
    }

    @PostMapping("/compensation")
    public OvertimeCompensationDtos.Result apply(@PathVariable long employeeId, @PathVariable long id,
            @Valid @RequestBody OvertimeCompensationDtos.Command input, Authentication actor) {
        return compensation.act(employeeId,id,input,actor.getName());
    }

    @PostMapping("/details/{detailId}/confirmations")
    public OvertimeConfirmationDtos.Result confirm(@PathVariable long employeeId, @PathVariable long id,
            @PathVariable long detailId, @Valid @RequestBody OvertimeConfirmationDtos.Command input, Authentication actor) {
        return confirmations.act(employeeId,id,detailId,input,actor.getName());
    }

    @PostMapping("/details/{detailId}/calculate")
    public OvertimeCalculationService.Result calculate(@PathVariable long employeeId, @PathVariable long id,
            @PathVariable long detailId, Authentication actor) {
        return calculations.calculate(employeeId,id,detailId,actor.getName());
    }

    @PostMapping("/actions")
    public Result act(@PathVariable Long employeeId, @PathVariable Long id, @Valid @RequestBody Command input,
                      Authentication actor) {
        return workflow.act(employeeId,id,input,actor.getName());
    }
}
