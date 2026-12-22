package com.peoplebase.api.auth.controller;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.auth.service.ManagementLevelQuery;
import com.peoplebase.api.auth.service.RoleConfigurationQuery;
import com.peoplebase.api.auth.service.RoleAdministrationService.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/access")
@RequiredArgsConstructor
public class RoleAdministrationController {
    private final RoleAdministrationService policies;
    private final ManagementLevelQuery levels;
    private final RoleConfigurationQuery roleQuery;

    @GetMapping("/roles")
    public RoleConfigurationQuery.Directory roles(@RequestParam(required=false) String search,@RequestParam(required=false) Boolean active,
            @RequestParam(required=false) DataScopeType scope,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return roleQuery.directory(search,active,scope,page,size,actor.getName());
    }
    @GetMapping("/roles/workspace")
    public RoleConfigurationQuery.Workspace roleWorkspace(Authentication actor) {return roleQuery.workspace(actor.getName());}
    @GetMapping("/roles/audit")
    public RoleConfigurationQuery.Page<RoleConfigurationQuery.AuditEntry> roleAudit(@RequestParam(required=false) Long roleId,@RequestParam(required=false) String action,
            @RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return roleQuery.audit(roleId,action,from,to,page,size,actor.getName());
    }
    @GetMapping("/roles/{id}")
    public RoleConfigurationQuery.RoleView roleDetail(@PathVariable Long id,Authentication actor){return roleQuery.detail(id,actor.getName());}
    @GetMapping("/roles/{id}/members")
    public RoleConfigurationQuery.Page<RoleConfigurationQuery.Member> roleMembers(@PathVariable Long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return roleQuery.members(id,page,size,actor.getName());}
    @GetMapping("/roles/{id}/history")
    public RoleConfigurationQuery.Page<RoleConfigurationQuery.GrantHistory> roleHistory(@PathVariable Long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return roleQuery.history(id,page,size,actor.getName());}
    @PutMapping("/roles/{id}/configuration")
    public RoleEntry roleConfiguration(@PathVariable Long id,@Valid @RequestBody RoleConfigurationRequest request,Authentication actor){var r=request.role();return policies.saveRole(id,r.code(),r.name(),r.description(),r.scope(),r.active(),r.permissions(),r.version(),r.reason(),actor.getName(),request.revision());}
    public record RoleConfigurationRequest(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,@NotNull @Valid RoleRequest role) {}

    @GetMapping("/levels")
    public ManagementLevelQuery.Directory levels(Authentication actor) { return levels.directory(actor.getName()); }

    @GetMapping("/levels/audit")
    public ManagementLevelQuery.AuditPage levelAudit(@RequestParam(required=false) ManagementLevel level,
            @RequestParam(required=false) ManagementLevelQuery.ChangeType change,
            @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size, Authentication actor) {
        return levels.audit(level,change,from,to,page,size,actor.getName());
    }

    @GetMapping("/levels/{level}")
    public ManagementLevelQuery.Level level(@PathVariable ManagementLevel level, Authentication actor) { return levels.detail(level,actor.getName()); }

    @GetMapping("/levels/{level}/members")
    public ManagementLevelQuery.Members levelMembers(@PathVariable ManagementLevel level,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return levels.members(level,page,size,actor.getName());
    }

    @PutMapping("/levels/{level}/configuration")
    public LevelSaved configureLevel(@PathVariable ManagementLevel level,@Valid @RequestBody LevelConfigurationRequest request,Authentication actor) {
        return policies.configureLevel(level,request.revision(),request.changes().stream().map(c->new LevelChange(c.permission(),c.scope())).toList(),request.reason(),actor.getName());
    }

    public record LevelChangeRequest(@NotBlank @Size(max=100) String permission,DataScopeType scope) {}
    public record LevelConfigurationRequest(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,
            @NotNull @Size(min=1,max=200) List<@NotNull @Valid LevelChangeRequest> changes,@NotBlank @Size(max=2000) String reason) {}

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
