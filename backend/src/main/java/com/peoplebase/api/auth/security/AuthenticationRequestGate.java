package com.peoplebase.api.auth.security;

import com.peoplebase.api.common.util.TextNormalizer;
import org.springframework.stereotype.Component;
import static com.peoplebase.api.auth.security.AuthenticationRateLimiter.Rule.*;

@Component
public class AuthenticationRequestGate {
    private final AuthenticationRateLimiter limiter;
    public AuthenticationRequestGate(AuthenticationRateLimiter limiter) { this.limiter = limiter; }
    public void login(String username) { limiter.admit(LOGIN_IDENTIFIER, TextNormalizer.username(username)); }
}
