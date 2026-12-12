package com.peoplebase.api.auth.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.catalina.Container;
import org.apache.catalina.valves.RemoteIpValve;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.*;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.web.filter.ForwardedHeaderFilter;
import tools.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
public class AuthenticationRateConfiguration implements ApplicationListener<ApplicationReadyEvent> {
    @Bean static BeanFactoryPostProcessor directPeerMode(ConfigurableEnvironment environment) {
        return factory -> {
            String strategy = environment.getProperty("server.forward-headers-strategy", "NONE");
            if (!"NONE".equalsIgnoreCase(strategy)) throw new IllegalStateException("Authentication limiting requires direct-peer mode; forwarded address rewriting is not approved.");
            environment.getPropertySources().addFirst(new MapPropertySource("authenticationDirectPeer", Map.of("server.forward-headers-strategy", "NONE")));
        };
    }

    @Bean AuthenticationRateLimiter authenticationRateLimiter(
            @Value("${app.auth.rate-limit.secret:${APP_AUTH_RATE_LIMIT_SECRET:}}") String encoded,
            @Value("${APP_EMPLOYEE_PII_KEY:}") String pii,
            JwtProperties jwt, MeterRegistry metrics) {
        byte[] key = decode(encoded);
        if (key.length < 32)
            throw new IllegalStateException("Authentication limiter secret decodes to " + key.length
                    + " bytes; configure app.auth.rate-limit.secret / APP_AUTH_RATE_LIMIT_SECRET with at least 32 random bytes encoded as Base64.");
        if (MessageDigest.isEqual(key, decode(jwt.secret())))
            throw new IllegalStateException("Authentication limiter secret must differ from app.security.jwt.secret / APP_JWT_SECRET.");
        if (!pii.isBlank() && MessageDigest.isEqual(key, decode(pii)))
            throw new IllegalStateException("Authentication limiter secret must differ from APP_EMPLOYEE_PII_KEY.");
        return new AuthenticationRateLimiter(key, metrics);
    }
    private byte[] decode(String encoded) {
        try { return Base64.getDecoder().decode(encoded == null ? "" : encoded); }
        catch (IllegalArgumentException invalid) { throw new IllegalStateException("Configure a valid independent Base64 limiter secret."); }
    }
    @Bean TransportPeerResolver transportPeerResolver() { return new TransportPeerResolver(); }
    @Bean AuthenticationRateFilter authenticationRateFilter(AuthenticationRateLimiter limiter, TransportPeerResolver peers, ObjectMapper mapper) {
        return new AuthenticationRateFilter(limiter, peers, mapper);
    }
    @Bean FilterRegistrationBean<AuthenticationRateFilter> rateFilterRegistration(AuthenticationRateFilter filter) {
        var registration = new FilterRegistrationBean<>(filter); registration.setEnabled(false); return registration;
    }
    @Override public void onApplicationEvent(ApplicationReadyEvent event) {
        var context = event.getApplicationContext();
        if (!context.getBeansOfType(ForwardedHeaderFilter.class).isEmpty())
            throw new IllegalStateException("ForwardedHeaderFilter is not approved in authentication direct-peer mode.");
        if (context instanceof ServletWebServerApplicationContext web && web.getWebServer() instanceof TomcatWebServer server) {
            verify(server.getTomcat().getEngine());
            if (web.getServletContext() != null) web.getServletContext().getFilterRegistrations().values().forEach(filter -> {
                String name = filter.getClassName();
                if (name != null && (name.contains("RemoteIpFilter") || name.contains("ForwardedHeaderFilter")))
                    throw new IllegalStateException("Forwarded address filters are not approved in authentication direct-peer mode.");
            });
        }
    }
    private void verify(Container container) {
        for (var valve : container.getPipeline().getValves()) if (valve instanceof RemoteIpValve)
            throw new IllegalStateException("RemoteIpValve is not approved in authentication direct-peer mode.");
        for (Container child : container.findChildren()) verify(child);
    }
}
