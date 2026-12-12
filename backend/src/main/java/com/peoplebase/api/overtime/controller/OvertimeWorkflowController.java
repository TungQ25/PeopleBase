package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.*;
import com.peoplebase.api.overtime.service.OvertimeWorkflowService;
import com.peoplebase.api.overtime.service.OvertimeCalculationService;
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
