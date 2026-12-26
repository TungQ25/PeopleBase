package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.service.LeaveAssignmentQuery;
import com.peoplebase.api.leave.service.LeaveAssignmentService;
import com.peoplebase.api.leave.service.LeavePolicyService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/leave")
@RequiredArgsConstructor
public class LeavePolicyController {
    private final LeavePolicyService catalog;
    private final LeaveAssignmentService assignments;
    private final LeaveAssignmentQuery assignmentQuery;

    @GetMapping("/types")
    public List<TypeView> types(Authentication actor) {
        return catalog.types(actor.getName());
    }

    @PutMapping("/types/{code}")
    public TypeView update(@PathVariable String code, @Valid @RequestBody TypeChange request, Authentication actor) {
        return catalog.changeType(code, request, actor.getName());
    }

    @GetMapping("/policies")
    public List<PolicyView> policies(Authentication actor) {
        return catalog.policies(actor.getName());
    }

    @GetMapping("/policies/workspace")
    public PolicyWorkspace workspace(Authentication actor) {
        return catalog.workspace(actor.getName());
    }

    @PostMapping("/policies")
    @ResponseStatus(HttpStatus.CREATED)
    public PolicyView create(@Valid @RequestBody PolicyCreate request, Authentication actor) {
        return catalog.create(request, actor.getName());
    }

    @PostMapping("/policies/{id}/close")
    public PolicyView close(@PathVariable Long id, @Valid @RequestBody Close request, Authentication actor) {
        return catalog.close(id, request, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/policy-assignments")
    public List<AssignmentView> list(@PathVariable Long employeeId,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
                                     Authentication actor) {
        return assignments.list(employeeId, effectiveOn, actor.getName());
    }

    @GetMapping("/policy-assignments")
    public AssignmentRoster roster(@RequestParam(required=false) String search,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
                                   @RequestParam(required=false) AssignmentStatus status,
                                   @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="10") int size,
                                   Authentication actor) {
        return assignmentQuery.roster(search, effectiveOn, status, page, size, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/policy-assignments/workspace")
    public AssignmentWorkspace assignmentWorkspace(@PathVariable Long employeeId, Authentication actor) {
        return assignmentQuery.workspace(employeeId, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/policy-assignments/{id}/deactivation-review")
    public AssignmentCloseReview reviewClose(@PathVariable Long employeeId, @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveTo, Authentication actor) {
        return assignments.reviewClose(employeeId, id, effectiveTo, actor.getName());
    }

    @PostMapping("/employees/{employeeId}/policy-assignments")
    @ResponseStatus(HttpStatus.CREATED)
    public AssignmentView assign(@PathVariable Long employeeId, @Valid @RequestBody Assign request, Authentication actor) {
        return assignments.assign(employeeId, request, actor.getName());
    }

    @PostMapping("/employees/{employeeId}/policy-assignments/{id}/close")
    public AssignmentView closeAssignment(@PathVariable Long employeeId, @PathVariable Long id,
                                            @Valid @RequestBody Close request, Authentication actor) {
        return assignments.close(employeeId, id, request, actor.getName());
    }
}
