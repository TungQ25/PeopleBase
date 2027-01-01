package com.peoplebase.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

abstract class ApiTestSupport {
    static final String DATABASE = "jdbc:postgresql://127.0.0.1:55463/peoplebase_api_ci";
    static final String PASSWORD = UUID.randomUUID().toString();
    static final String OWNER = "apiowner";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry properties) {
        // Never use a developer's DB_URL, bootstrap credentials, SMTP or signing keys.
        properties.add("spring.datasource.url", () -> DATABASE);
        properties.add("spring.datasource.username", () -> "er01_test");
        properties.add("spring.datasource.password", () -> "");
        properties.add("spring.flyway.url", () -> DATABASE);
        properties.add("spring.flyway.user", () -> "er01_test");
        properties.add("spring.flyway.password", () -> "");
        properties.add("app.bootstrap.admin.username", () -> OWNER);
        properties.add("app.bootstrap.admin.password", () -> PASSWORD);
        properties.add("app.auth.test-smtp-port", () -> 0);
        String jwt = key();
        String pii = key();
        String limiter = key();
        properties.add("app.auth.rate-limit.secret", () -> limiter);
        properties.add("app.security.jwt.secret", () -> jwt);
        properties.add("APP_EMPLOYEE_PII_KEY", () -> pii);
    }

    static String key() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    String login(String username) throws Exception {
        return login(username, PASSWORD);
    }

    String login(String username, String password) throws Exception {
        var result = call(post("/api/auth/login"), null, Map.of("username", username, "password", password), 200);
        assertThat(result.path("account").path("username").asString()).isEqualTo(username);
        assertThat(result.path("tokenType").asString()).isEqualTo("Bearer");
        assertThat(result.path("expiresAt").asString()).isNotBlank();
        return result.required("accessToken").asString();
    }

    JsonNode call(AbstractMockHttpServletRequestBuilder<?> request, String token, Object body, int expected) throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(APPLICATION_JSON).content(mapper.writeValueAsBytes(body));
        var result = mvc.perform(request.accept(APPLICATION_JSON)).andExpect(status().is(expected));
        if (expected == 204 || expected == 202) {
            result.andExpect(content().string(""));
            return null;
        }
        result.andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON));
        if (expected >= 400) {
            result.andExpect(jsonPath("$.status").value(expected))
                    .andExpect(jsonPath("$.error").value(HttpStatus.valueOf(expected).name()))
                    .andExpect(jsonPath("$.path").value(result.andReturn().getRequest().getRequestURI()))
                    .andExpect(jsonPath("$.timestamp").isNotEmpty())
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(jsonPath("$.fieldErrors").isMap())
                    .andExpect(jsonPath("$.accessToken").doesNotExist());
        }
        String json = result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json.contains(PASSWORD) || json.contains("$2a$")).as("credential exposure").isFalse();
        assertThat(json.matches("(?is).*\"(passwordHash|tokenVersion|cccd[^\" ]*|digest|secret|stackTrace)\"\\s*:.*"))
                .as("internal fields exposed").isFalse();
        return mapper.readTree(json);
    }
}
