package com.peoplebase.api;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Non-destructive integration checks against the explicitly prepared synthetic FE05 fixture. */
@EnabledIfSystemProperty(named="leave.ledger.test.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55491/fe01")
@SpringBootTest(properties={"spring.docker.compose.enabled=false","spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false","app.bootstrap.admin.username=","app.bootstrap.admin.password=",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="})
@AutoConfigureMockMvc
@Tag("lab")
class LeaveLedgerIntegrationTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        String url=System.getProperty("leave.ledger.test.url");
        if(!"jdbc:postgresql://127.0.0.1:55491/fe01".equals(url)) throw new IllegalStateException("Dedicated FE05 fixture only");
        r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",()->"fe01db");
        r.add("spring.datasource.password",()->System.getenv("DB_PASSWORD"));
    }
    @Autowired MockMvc mvc;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private long employee() {
        return jdbc.queryForObject("select id from employees where employee_code='FE05QA'", Long.class);
    }

    @Test void annualHistoryIsLimitedToAuthorizedReaders() throws Exception {
        checkHistory("/api/leave/employees/" + employee() + "/annual-balances/2026-12-01/history");
    }

    @Test void compensatoryHistoryIsLimitedToAuthorizedReaders() throws Exception {
        checkHistory("/api/leave/employees/" + employee() + "/compensatory-balance/history");
    }

    private void checkHistory(String url) throws Exception {
        mvc.perform(get(url).with(user("fe01owner"))).andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
        mvc.perform(get(url).with(user("fe03staff"))).andExpect(status().isForbidden());
    }
}
