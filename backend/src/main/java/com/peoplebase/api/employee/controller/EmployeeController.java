package com.peoplebase.api.employee.controller;

import com.peoplebase.api.employee.dto.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeService;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/employees")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employees;
    private final EmployeeAssignmentService assignments;

    @GetMapping
    public EmployeeService.DirectoryPage getAll(@RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) @Positive Long teamId,
            @RequestParam(required = false) EmployeeStatus status,
            @RequestParam(required = false) @Size(max = 150) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size, Authentication actor) {
        return employees.getAll(departmentId, teamId, status, search, page, size, actor);
    }

    @GetMapping("/types")
    public List<EmployeeService.TypeOption> getTypes(Authentication actor) {
        return employees.getTypes(actor);
    }

    @GetMapping("/teams")
    public List<TeamOption> getTeams(@RequestParam Long departmentId, Authentication actor) {
        return assignments.listTeams(departmentId, actor.getName()).stream()
                .map(team -> new TeamOption(team.getId(), team.getName()))
                .toList();
    }

    @GetMapping("/me")
    public EmployeeResponse getMe(Authentication actor) {
        return employees.getMe(actor);
    }

    @PutMapping("/me")
    public EmployeeResponse updateMe(@Valid @RequestBody EmployeeSelfUpdateRequest request, Authentication actor) {
        return employees.updateMe(request, actor);
    }

    @GetMapping("/{id}")
    public EmployeeResponse getById(@PathVariable Long id, Authentication actor) {
        return employees.getById(id, actor);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EmployeeCreationResponse create(@Valid @RequestBody EmployeeCreateRequest request, Authentication actor) {
        return employees.create(request, actor);
    }

    @PutMapping("/{id}")
    public EmployeeResponse update(@PathVariable Long id, @Valid @RequestBody EmployeeUpdateRequest request,
                                   Authentication actor) {
        return employees.update(id, request, actor);
    }

    @PostMapping("/{id}/confirm-join")
    public EmployeeResponse confirmJoin(@PathVariable Long id, @Valid @RequestBody ConfirmJoin request,
                                        Authentication actor) {
        return employees.confirmJoin(id, request.actualJoinDate(), request.reason(), request.evidenceAssetId(), actor);
    }

    @PostMapping("/{id}/account")
    public EmployeeCreationResponse provision(@PathVariable Long id, Authentication actor) {
        return employees.retryProvision(id, actor);
    }

    @PostMapping("/{id}/cancel-onboarding")
    public EmployeeResponse cancelOnboarding(@PathVariable Long id, @Valid @RequestBody CancelOnboarding request,
                                              Authentication actor) {
        return employees.cancelOnboarding(id, request.reason(), request.evidenceAssetId(), actor);
    }

    public record ConfirmJoin(@NotNull LocalDate actualJoinDate, @Size(max = 2000) String reason,
                              @Positive Long evidenceAssetId) {
    }

    public record CancelOnboarding(@NotBlank @Size(max = 2000) String reason,
                                  @NotNull @Positive Long evidenceAssetId) {
    }

    public record TeamOption(Long id, String name) {
    }
}
