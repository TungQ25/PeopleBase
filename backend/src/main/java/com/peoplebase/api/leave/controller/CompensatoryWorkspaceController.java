package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import com.peoplebase.api.leave.service.CompensatoryWorkspaceService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave")
public class CompensatoryWorkspaceController {
    private final CompensatoryWorkspaceService service;

    @GetMapping("/compensatory-policies")
    public Policies policies(Authentication actor) {
        return service.policies(actor.getName());
    }

    @GetMapping("/compensatory-balances")
    public Roster roster(@RequestParam(required=false) Long departmentId, @RequestParam(required=false) String search,
                         @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="10") int size,
                         Authentication actor) {
        return service.roster(departmentId,search,page,size,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/compensatory-balance/workspace")
    public Workspace workspace(@PathVariable long employeeId, Authentication actor) {
        return service.workspace(employeeId,actor.getName());
    }

    @GetMapping("/employees/{employeeId}/compensatory-balance/ot-sources")
    public List<OtSource> sources(@PathVariable long employeeId, Authentication actor) {
        return service.sources(employeeId,actor.getName());
    }
}
