package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.*;
import com.peoplebase.api.leave.service.LeaveWorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/leave/employees/{employeeId}/requests/{workflowId}")
@RequiredArgsConstructor
public class LeaveWorkflowController {
    private final LeaveWorkflowService workflow;

    @PostMapping("/actions")
    public Result act(@PathVariable Long employeeId, @PathVariable Long workflowId,
                      @Valid @RequestBody Command request, Authentication actor) {
        return workflow.act(employeeId,workflowId,request,actor.getName());
    }
}
