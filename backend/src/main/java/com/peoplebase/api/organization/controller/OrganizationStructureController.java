package com.peoplebase.api.organization.controller;

import com.peoplebase.api.organization.dto.OrganizationStructure.*;
import com.peoplebase.api.organization.dto.DepartmentResponse;
import com.peoplebase.api.organization.dto.DepartmentUpdateRequest;
import com.peoplebase.api.organization.dto.PositionResponse;
import com.peoplebase.api.organization.dto.PositionUpdateRequest;
import com.peoplebase.api.organization.service.DepartmentService;
import com.peoplebase.api.organization.service.PositionService;
import com.peoplebase.api.organization.service.OrganizationStructureService;
import com.peoplebase.api.organization.service.ManagerAssignmentCheck;
import com.peoplebase.api.organization.service.TeamService;
import com.peoplebase.api.organization.service.OrganizationLifecycleService;
import com.peoplebase.api.organization.dto.OrganizationCommands.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/organization")
@RequiredArgsConstructor
public class OrganizationStructureController {
    private final OrganizationStructureService structure;
    private final ManagerAssignmentCheck managerCheck;
    private final DepartmentService departments;
    private final PositionService positions;
    private final TeamService teams;
    private final OrganizationLifecycleService lifecycle;

    @GetMapping("/leadership")
    public Leadership leadership(@RequestParam(required = false) LocalDate date, Authentication actor) {
        return structure.leadership(actor.getName(), date);
    }

    @GetMapping("/departments/{id}/manager")
    public Office manager(@PathVariable Long id, @RequestParam(required = false) Long teamId,
                          @RequestParam(required = false) LocalDate date, Authentication actor) {
        return structure.officeAt(actor.getName(), id, teamId, date);
    }

    @GetMapping("/departments/{id}/manager-check")
    public ManagerAssignmentCheck.Result checkManager(@PathVariable Long id, @RequestParam Long employeeId,
            @RequestParam(required = false) Long teamId, @RequestParam LocalDate effectiveFrom,
            @RequestParam(required = false) LocalDate effectiveTo, Authentication actor) {
        return managerCheck.check(actor.getName(), employeeId, id, teamId, effectiveFrom, effectiveTo);
    }

    @GetMapping("/departments")
    public List<DepartmentEntry> directory(Authentication actor) { return structure.directory(actor.getName()); }
    @GetMapping("/departments/{id}")
    public DepartmentDetail department(@PathVariable Long id, Authentication actor) { return structure.department(id, actor.getName()); }
    @GetMapping("/departments/{id}/teams/{teamId}")
    public TeamDetail team(@PathVariable Long id, @PathVariable Long teamId, Authentication actor) { return structure.team(id, teamId, actor.getName()); }

    @PutMapping("/departments/{id}")
    public DepartmentResponse updateDepartment(@PathVariable Long id, @Valid @RequestBody DepartmentUpdateRequest request,
            @RequestHeader(value="If-Match", required=false) String revision, Authentication actor) {
        return departments.update(id, request, actor.getName(), requireRevision(revision));
    }

    @PutMapping("/positions/{id}")
    public PositionResponse updatePosition(@PathVariable Long id, @Valid @RequestBody PositionUpdateRequest request,
            @RequestHeader(value="If-Match", required=false) String revision, Authentication actor) {
        return positions.update(id, request, actor.getName(), requireRevision(revision));
    }

    private String requireRevision(String revision) {
        return com.peoplebase.api.organization.dto.OrganizationCommands.requireRevision(revision);
    }

    @PostMapping("/departments/{departmentId}/teams")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public TeamResponse createTeam(@PathVariable Long departmentId,@Valid @RequestBody TeamCreate request,
            @RequestHeader(value="If-Match",required=false) String revision,Authentication actor) {
        return teams.create(departmentId,request,actor.getName(),revision);
    }
    @PutMapping("/departments/{departmentId}/teams/{id}")
    public TeamResponse updateTeam(@PathVariable Long departmentId,@PathVariable Long id,@Valid @RequestBody TeamUpdate request,
            @RequestHeader(value="If-Match",required=false) String revision,Authentication actor) {
        return teams.update(departmentId,id,request,actor.getName(),requireRevision(revision));
    }
    @GetMapping("/departments/{id}/deactivation-check")
    public DeactivationCheck checkDepartment(@PathVariable Long id,Authentication actor){return lifecycle.check(Kind.DEPARTMENT,id,null,actor.getName());}
    @GetMapping("/positions/{id}/deactivation-check")
    public DeactivationCheck checkPosition(@PathVariable Long id,Authentication actor){return lifecycle.check(Kind.POSITION,id,null,actor.getName());}
    @GetMapping("/departments/{departmentId}/teams/{id}/deactivation-check")
    public DeactivationCheck checkTeam(@PathVariable Long departmentId,@PathVariable Long id,Authentication actor){return lifecycle.check(Kind.TEAM,id,departmentId,actor.getName());}
    @PostMapping("/departments/{id}/deactivate")
    public Deactivated deactivateDepartment(@PathVariable Long id,@Valid @RequestBody Deactivate request,
            @RequestHeader(value="If-Match",required=false) String revision,Authentication actor){return lifecycle.deactivate(Kind.DEPARTMENT,id,null,request,actor.getName(),requireRevision(revision));}
    @PostMapping("/positions/{id}/deactivate")
    public Deactivated deactivatePosition(@PathVariable Long id,@Valid @RequestBody Deactivate request,
            @RequestHeader(value="If-Match",required=false) String revision,Authentication actor){return lifecycle.deactivate(Kind.POSITION,id,null,request,actor.getName(),requireRevision(revision));}
    @PostMapping("/departments/{departmentId}/teams/{id}/deactivate")
    public Deactivated deactivateTeam(@PathVariable Long departmentId,@PathVariable Long id,@Valid @RequestBody Deactivate request,
            @RequestHeader(value="If-Match",required=false) String revision,Authentication actor){return lifecycle.deactivate(Kind.TEAM,id,departmentId,request,actor.getName(),requireRevision(revision));}
}
