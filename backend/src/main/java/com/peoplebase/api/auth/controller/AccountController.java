package com.peoplebase.api.auth.controller;

import com.peoplebase.api.auth.dto.AccountResponse;
import com.peoplebase.api.auth.dto.AccountDetailResponse;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AccountService.LifecycleAction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {
    private final AccountService accounts;
    private final AccountProvisioningService provisioning;

    @GetMapping
    public Object list(Authentication actor, @RequestParam(required = false) String search,
            @RequestParam(required = false) AccountType accountType, @RequestParam(required = false) AccountStatus status,
            @RequestParam(required = false) ManagementLevel managementLevel, @RequestParam(required = false) String role,
            @RequestParam(required = false) Long departmentId, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (page == null && size == null) return accounts.getAll(actor.getName());
        return accounts.directory(actor.getName(), search, accountType, status, managementLevel, role, departmentId,
                page == null ? 0 : page, size == null ? 20 : size);
    }

    @GetMapping("/{id}")
    public AccountDetailResponse detail(@PathVariable Long id, Authentication actor) {
        return accounts.getById(id, actor.getName());
    }

    @PostMapping("/{id}/lifecycle/{action}")
    public AccountResponse lifecycle(@PathVariable Long id, @PathVariable LifecycleAction action,
                                     @Valid @RequestBody Reason request, Authentication actor) {
        return accounts.lifecycle(id, action, request.reason().strip(), request.version(), actor.getName());
    }

    @PostMapping("/{id}/resend-activation")
    public ActivationDelivery resend(@PathVariable Long id, @Valid @RequestBody(required = false) ActivationRequest request, Authentication actor) {
        return new ActivationDelivery(provisioning.resendActivation(id, actor.getName(), request == null ? null : request.reason()));
    }

    @GetMapping("/{id}/activation-options")
    public AccountProvisioningService.ActivationOptions activationOptions(@PathVariable Long id, Authentication actor) {
        return provisioning.activationOptions(id, actor.getName());
    }

    @GetMapping("/{id}/password-reset-options")
    public AccountProvisioningService.ActivationOptions passwordResetOptions(@PathVariable Long id, Authentication actor) {
        return provisioning.passwordResetOptions(id, actor.getName());
    }

    @PostMapping("/{id}/reset-password")
    public ActivationDelivery adminResetPassword(@PathVariable Long id, @Valid @RequestBody ResetRequest request, Authentication actor) {
        return new ActivationDelivery(provisioning.adminResetPassword(id, actor.getName(), request.reason()));
    }

    public record ResetRequest(@NotBlank @Size(max = 2000) String reason) {}

    public record ActivationRequest(@Size(max = 2000) String reason) {}

    public record Reason(@NotBlank @Size(max = 2000) String reason, @PositiveOrZero Long version) {
    }

    public record ActivationDelivery(AccountProvisioningService.Delivery delivery) {
    }
}
