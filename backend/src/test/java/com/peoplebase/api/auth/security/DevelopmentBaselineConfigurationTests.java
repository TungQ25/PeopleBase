package com.peoplebase.api.auth.security;

import com.peoplebase.api.auth.config.AdminBootstrap;
import com.peoplebase.api.auth.config.AdminBootstrapProperties;
import com.peoplebase.api.auth.service.AccountService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class DevelopmentBaselineConfigurationTests {
    private static final String JWT = key(32);

    private static String key(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private ApplicationContextRunner context() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(AuthenticationRateConfiguration.class, Fixture.class)
                // Isolate tests from private developer .env files while loading actual profile resources.
                .withPropertyValues("spring.config.import=", "spring.profiles.active=local");
    }

    @Configuration(proxyBeanMethods = false)
    static class Fixture {
        @Bean JwtProperties jwtProperties() { return new JwtProperties(JWT, Duration.ofHours(8)); }
        @Bean MeterRegistry metrics() { return new SimpleMeterRegistry(); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
    }

    @Test void missingPrivateLimiterSecretFailsClosed() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=").run(ctx ->
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage(
                        "Authentication limiter secret decodes to 0 bytes; configure app.auth.rate-limit.secret / APP_AUTH_RATE_LIMIT_SECRET with at least 32 random bytes encoded as Base64."));
    }

    @Test void malformedPrivateLimiterSecretFailsClosed() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=invalid-base64!").run(ctx ->
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage("Configure a valid independent Base64 limiter secret."));
    }

    @Test void shortLimiterSecretFailsClosed() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=" + key(31)).run(ctx ->
                assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Test void jwtKeyReuseFailsClosed() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=" + JWT).run(ctx ->
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage(
                        "Authentication limiter secret must differ from app.security.jwt.secret / APP_JWT_SECRET."));
    }

    @Test void piiKeyReuseFailsClosed() {
        String pii = key(32);
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=" + pii, "APP_EMPLOYEE_PII_KEY=" + pii).run(ctx ->
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage(
                        "Authentication limiter secret must differ from APP_EMPLOYEE_PII_KEY."));
    }

    @Test void independentPrivateKeyStartsLocalWithoutBootstrapDespiteLegacyVariables() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=" + key(32),
                "APP_SYSTEM_OWNER_USERNAME=ignored-fixture", "APP_SYSTEM_OWNER_PASSWORD=ignored-fixture").run(ctx -> {
            assertThat(ctx).hasNotFailed().hasSingleBean(AuthenticationRateLimiter.class);
            assertThat(ctx.getEnvironment().getProperty("server.forward-headers-strategy")).isEqualTo("NONE");
            assertThat(ctx.getEnvironment().getProperty("spring.datasource.url"))
                    .isEqualTo("jdbc:postgresql://localhost:15432/peoplebase");
            var bootstrap = Binder.get(ctx.getEnvironment()).bind("app.bootstrap.admin", AdminBootstrapProperties.class).get();
            assertThat(bootstrap.username()).isEmpty();
            assertThat(bootstrap.password()).isEmpty();
            AccountService accounts = mock(AccountService.class);
            new AdminBootstrap(bootstrap, accounts).run(new DefaultApplicationArguments(new String[0]));
            verifyNoInteractions(accounts);
        });
    }

    @Test void forwardedAddressRewritingFailsClosed() {
        context().withPropertyValues("APP_AUTH_RATE_LIMIT_SECRET=" + key(32), "server.forward-headers-strategy=NATIVE")
                .run(ctx -> assertThat(ctx.getStartupFailure()).isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("direct-peer mode"));
    }
}
