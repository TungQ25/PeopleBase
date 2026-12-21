package com.peoplebase.api.auth.security;

import com.peoplebase.api.auth.service.AccountService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenService tokens;
    private final AccountService accounts;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ") && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                var token = tokens.extractIdentity(header.substring(7));
                var session = accounts.sessionForToken(token);
                if (session.inactive() && !personalRead(request)) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    return;
                }
                String username = session.username();
                var authentication = UsernamePasswordAuthenticationToken.authenticated(username, null, List.of());
                authentication.setDetails(token);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | IllegalArgumentException | UsernameNotFoundException failure) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }

    // Cover APIs that identify members directly without a permission check.
    private static boolean personalRead(HttpServletRequest request) {
        String path=request.getServletPath();
        if ("POST".equals(request.getMethod())) return path.equals("/api/auth/logout");
        return "GET".equals(request.getMethod()) && (path.equals("/api/auth/me") || path.equals("/api/employees/me")
                || path.matches("/api/resignation-requests/(?:me(?:/[1-9][0-9]*)?|[1-9][0-9]*(?:/history|/completion-status|/actions)?)")
                || path.matches("/api/temporary-inactive-requests(?:/me|/[1-9][0-9]*(?:/history|/actions)?)?")
                || path.matches("/api/employees/[1-9][0-9]*/temporary-inactive-periods"));
    }
}
