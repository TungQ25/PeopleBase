package com.peoplebase.api.auth.controller;

import com.peoplebase.api.auth.dto.*;
import com.peoplebase.api.auth.security.JwtTokenService;
import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.security.AuthenticationRequestGate;
import com.peoplebase.api.auth.security.ForgotPasswordDispatcher;
import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.common.exception.UnauthorizedException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AccountService accounts;
    private final AccountProvisioningService provisioning;
    private final JwtTokenService tokens;
    private final AuthenticationRequestGate rateGate;
    private final ForgotPasswordDispatcher forgotDispatcher;

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        rateGate.login(request.username());
        var account = accounts.authenticate(request.username(), request.password());
        var token = tokens.issue(account);
        return new LoginResponse(token.value(), "Bearer", token.expiresAt(), accounts.getCurrentAccount(account.getUsername()));
    }

    @GetMapping("/me")
    public AccountResponse me(Authentication actor) {
        return accounts.getCurrentAccount(session(actor));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(Authentication actor) {
        accounts.logout(session(actor));
    }

    @PostMapping("/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody PasswordChange request, Authentication actor) {
        accounts.changePassword(session(actor), request.currentPassword(), request.password());
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@Valid @RequestBody TokenPassword request) {
        provisioning.activate(request.token(), request.password());
    }

    @PostMapping("/password/reset/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@Valid @RequestBody ResetRequest request) {
        forgotDispatcher.submit(request.username());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody TokenPassword request) {
        provisioning.resetPassword(request.token(), request.password());
    }

    private TokenIdentity session(Authentication actor) {
        if (actor != null && actor.getDetails() instanceof TokenIdentity token) return token;
        throw new UnauthorizedException("Xác thực không hợp lệ hoặc đã hết hạn.");
    }

    public record TokenPassword(@NotBlank @Size(max = 64) String token, @NotEmpty @Size(max = 72) String password) {
    }

    public record ResetRequest(@NotBlank @Size(max = 100) String username) {
    }

    public record PasswordChange(@NotEmpty @Size(max = 72) String currentPassword,
                                 @NotEmpty @Size(max = 72) String password) {
    }
}
