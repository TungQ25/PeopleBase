package com.peoplebase.api.auth.security;

import com.peoplebase.api.common.web.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import static com.peoplebase.api.auth.security.AuthenticationRateLimiter.Rule.*;

public final class AuthenticationRateFilter extends OncePerRequestFilter {
    private final AuthenticationRateLimiter limiter;
    private final TransportPeerResolver peers;
    private final ObjectMapper mapper;
    public AuthenticationRateFilter(AuthenticationRateLimiter limiter, TransportPeerResolver peers, ObjectMapper mapper) {
        this.limiter = limiter; this.peers = peers; this.mapper = mapper;
    }
    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        var rule = rule(req);
        if (rule != null) {
            try { limiter.admit(rule, peers.resolve(req)); }
            catch (AuthenticationThrottleException failure) {
                if (rule == FORGOT_IP && failure.isUnavailable()) { res.setStatus(202); return; }
                int status = failure.isUnavailable() ? 503 : 429;
                res.setStatus(status); res.setContentType("application/json"); res.setCharacterEncoding("UTF-8");
                if (!failure.isUnavailable()) res.setHeader("Retry-After", Long.toString(failure.retryAfterSeconds()));
                mapper.writeValue(res.getOutputStream(), new ApiError(LocalDateTime.now(), status,
                        status == 429 ? "TOO_MANY_REQUESTS" : "SERVICE_UNAVAILABLE", failure.getMessage(), req.getRequestURI(), Map.of()));
                return;
            }
        }
        chain.doFilter(req, res);
    }
    private AuthenticationRateLimiter.Rule rule(HttpServletRequest req) {
        if (!"POST".equals(req.getMethod())) return null;
        String path = req.getServletPath();
        if (path == null || path.isEmpty()) {
            try { path = UriUtils.decode(req.getRequestURI().substring(req.getContextPath().length()), StandardCharsets.UTF_8); }
            catch (IllegalArgumentException invalidPath) { return null; }
        }
        if (path.equals("/api/auth/login")) return LOGIN_IP;
        if (path.equals("/api/auth/password/reset/request")) return FORGOT_IP;
        if (path.matches("/api/accounts/-?[0-9]+/reset-password")) return ADMIN_RESET_IP;
        if (path.matches("/api/accounts/-?[0-9]+/resend-activation")) return RESEND_IP;
        return null;
    }
}
