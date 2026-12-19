package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.service.LeaveQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import jakarta.validation.constraints.Size;
import com.peoplebase.api.leave.service.PersonalLeaveService;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave")
public class LeaveQueryController {
    private final LeaveQueryService queries;
    private final PersonalLeaveService workspace;

    @GetMapping("/management-requests")
    public ManagementPage management(@Valid @ModelAttribute ManagementFilter filter, Authentication actor) {
        return queries.management(filter,actor.getName());
    }

    @GetMapping("/request-targets")
    public List<EmployeeLabel> targets(@RequestParam(defaultValue="") @Size(max=150) String search, Authentication actor) {
        return queries.draftTargets(search,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/request-context")
    public PersonalLeaveService.DraftContext onBehalfContext(@PathVariable long employeeId, Authentication actor) {
        return workspace.onBehalfContext(employeeId,actor.getName());
    }

    @GetMapping("/approval-queue")
    public QueuePage queue(@RequestParam(defaultValue="false") boolean cancellations,
                           @RequestParam(required=false) QueueStage stage, @RequestParam(required=false) QueueMode mode,
                           @RequestParam(defaultValue="") @Size(max=150) String search,
                           @RequestParam(required=false) Long beforeId, Authentication actor) {
        return queries.queue(cancellations,stage,mode,beforeId,search,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests/{id}/reconciliation")
    public Reconciliation reconciliation(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.reconciliation(employeeId,id,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests")
    public Page list(@PathVariable Long employeeId, @Valid @ModelAttribute Filter filter, Authentication actor) {
        return queries.list(employeeId,filter,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/requests/{id}")
    public History detail(@PathVariable Long employeeId, @PathVariable Long id, Authentication actor) {
        return queries.detail(employeeId,id,actor.getName());
    }
}
