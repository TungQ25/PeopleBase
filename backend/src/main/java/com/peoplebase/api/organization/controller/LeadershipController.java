package com.peoplebase.api.organization.controller;

import com.peoplebase.api.employee.dto.EmployeeCreationResponse;
import com.peoplebase.api.employee.service.EmployeeService;
import com.peoplebase.api.organization.dto.LeadershipCommands.Appoint;
import com.peoplebase.api.organization.dto.LeadershipCommands.DesignateHr;
import com.peoplebase.api.organization.dto.LeadershipCommands.InitializeCeo;
import com.peoplebase.api.organization.dto.LeadershipCommands.OfficeDecision;
import com.peoplebase.api.organization.dto.LeadershipCommands.Revision;
import com.peoplebase.api.organization.dto.LeadershipCommands.Terminate;
import com.peoplebase.api.organization.service.LeadershipGuard;
import com.peoplebase.api.organization.service.LeadershipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/organization")
@RequiredArgsConstructor
public class LeadershipController {
    private final LeadershipGuard guard;
    private final LeadershipService leadership;
    private final EmployeeService employees;

    @GetMapping("/leadership/revision")
    public Revision revision(@RequestParam(required = false) Long departmentId,
                             @RequestParam(required = false) Long employeeId, Authentication actor) {
        return guard.revision(actor.getName(), departmentId, employeeId);
    }

    @PostMapping("/leadership/ceo")
    @ResponseStatus(HttpStatus.CREATED)
    public EmployeeCreationResponse initialize(@Valid @RequestBody InitializeCeo input,
            @RequestHeader(value = "If-Match", required = false) String revision, Authentication actor) {
        return employees.initializeCeo(input, revision, actor);
    }

    @PostMapping("/departments/{id}/designate-hr")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void designate(@PathVariable Long id, @Valid @RequestBody DesignateHr input,
            @RequestHeader(value = "If-Match", required = false) String revision, Authentication actor) {
        leadership.designate(id, input, revision, actor.getName());
    }

    @PostMapping("/departments/{id}/manager-assignments")
    @ResponseStatus(HttpStatus.CREATED)
    public OfficeDecision appoint(@PathVariable Long id, @Valid @RequestBody Appoint input,
            @RequestHeader(value = "If-Match", required = false) String revision, Authentication actor) {
        return leadership.appoint(id, input, revision, actor.getName());
    }

    @PostMapping("/departments/{id}/manager-assignments/{appointmentId}/terminate")
    public OfficeDecision terminate(@PathVariable Long id, @PathVariable Long appointmentId,
            @Valid @RequestBody Terminate input, @RequestHeader(value = "If-Match", required = false) String revision,
            Authentication actor) {
        return leadership.terminate(id, appointmentId, input, revision, actor.getName());
    }
}
