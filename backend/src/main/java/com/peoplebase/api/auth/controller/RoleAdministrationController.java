package com.peoplebase.api.auth.controller;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.auth.service.RoleAdministrationService.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/access")
@RequiredArgsConstructor
public class RoleAdministrationController {
    private final RoleAdministrationService policies;

    @GetMapping("/catalog")
    public Catalog catalog(Authentication actor) {
        return policies.catalog(actor.getName());
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleEntry create(@Valid @RequestBody RoleRequest request, Authentication actor) {
        return save(null, request, actor);
    }

    @PutMapping("/roles/{id}")
    public RoleEntry update(@PathVariable Long id, @Valid @RequestBody RoleRequest request, Authentication actor) {
        return save(id, request, actor);
    }

    private RoleEntry save(Long id, RoleRequest r, Authentication actor) {
        return policies.saveRole(id, r.code(), r.name(), r.description(), r.scope(), r.active(),
                r.permissions(), r.version(), r.reason().strip(), actor.getName());
    }

    @PutMapping("/levels/{level}/permissions/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setLevel(@PathVariable ManagementLevel level, @PathVariable String code,
                         @Valid @RequestBody LevelRequest request, Authentication actor) {
        policies.setLevelPermission(level, code, request.scope(), request.reason().strip(), actor.getName());
    }

    @GetMapping("/accounts/{id}/grants")
    public List<GrantEntry> grants(@PathVariable Long id, Authentication actor) {
        return policies.grants(id, actor.getName());
    }

    @GetMapping("/accounts/{id}/grant-options")
    public GrantOptions grantOptions(@PathVariable Long id, @RequestParam(required = false) Instant effectiveFrom,
                                     @RequestParam(required = false) Instant effectiveTo, Authentication actor) {
        return policies.grantOptions(id, effectiveFrom, effectiveTo, actor.getName());
    }

    @PostMapping("/accounts/{id}/grants")
    @ResponseStatus(HttpStatus.CREATED)
    public GrantEntry grant(@PathVariable Long id, @Valid @RequestBody GrantRequest request, Authentication actor) {
        return policies.grant(id, request.roleId(), request.effectiveFrom(), request.effectiveTo(),
                request.reason().strip(), actor.getName());
    }

    @PostMapping("/accounts/{id}/grants/{grantId}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long id, @PathVariable Long grantId, @Valid @RequestBody Reason request, Authentication actor) {
        policies.revoke(id, grantId, request.reason().strip(), actor.getName());
    }

    public record RoleRequest(@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,49}$") String code,
            @NotBlank @Size(max = 150) String name, @Size(max = 2000) String description,
            @NotNull DataScopeType scope, @NotNull Boolean active, @NotNull @Size(max = 200) Set<@NotBlank String> permissions,
            @PositiveOrZero Long version, @NotBlank @Size(max = 2000) String reason) {
    }

    public record LevelRequest(DataScopeType scope, @NotBlank @Size(max = 2000) String reason) {
    }

    public record GrantRequest(@NotNull @Positive Long roleId, Instant effectiveFrom, Instant effectiveTo,
                               @NotBlank @Size(max = 2000) String reason) {
    }

    public record Reason(@NotBlank @Size(max = 2000) String reason) {
    }
}
