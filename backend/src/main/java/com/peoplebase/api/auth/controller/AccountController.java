package com.peoplebase.api.auth.controller;

import com.peoplebase.api.auth.dto.AccountResponse;
import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AccountService.LifecycleAction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
    public List<AccountResponse> list(Authentication actor) {
        return accounts.getAll(actor.getName());
    }

    @PostMapping("/{id}/lifecycle/{action}")
    public AccountResponse lifecycle(@PathVariable Long id, @PathVariable LifecycleAction action,
                                     @Valid @RequestBody Reason request, Authentication actor) {
        return accounts.lifecycle(id, action, request.reason().strip(), actor.getName());
    }

    @PostMapping("/{id}/resend-activation")
    public ActivationDelivery resend(@PathVariable Long id, Authentication actor) {
        return new ActivationDelivery(provisioning.resendActivation(id, actor.getName()));
    }

    public record Reason(@NotBlank @Size(max = 2000) String reason) {
    }

    public record ActivationDelivery(AccountProvisioningService.Delivery delivery) {
    }
}
