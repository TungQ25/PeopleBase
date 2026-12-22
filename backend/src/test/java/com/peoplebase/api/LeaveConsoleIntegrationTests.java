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

/** Non-destructive integration checks against the explicitly prepared synthetic FE06 fixture. */
@EnabledIfSystemProperty(named="leave.console.test.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55491/fe01")
@SpringBootTest(properties={"spring.docker.compose.enabled=false","spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false","app.bootstrap.admin.username=","app.bootstrap.admin.password=",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="})
@AutoConfigureMockMvc
@Tag("lab")
class LeaveConsoleIntegrationTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        String url=System.getProperty("leave.console.test.url");
        if(!"jdbc:postgresql://127.0.0.1:55491/fe01".equals(url)) throw new IllegalStateException("Dedicated FE06 fixture only");
        r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",()->"fe01db");
        r.add("spring.datasource.password",()->System.getenv("DB_PASSWORD"));
    }
    @Autowired MockMvc mvc;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;


    @Test void personalOverviewIsBoundToCurrentEmployee() throws Exception {
        mvc.perform(get("/api/me/leave").param("month","2026-12").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.calendar").isNotEmpty());
        mvc.perform(get("/api/me/leave").with(user("fe01owner"))).andExpect(status().isForbidden());
        long other = jdbc.queryForObject("select id from employees where employee_code='FE06DEMO'", Long.class);
        mvc.perform(get("/api/leave/employees/"+other+"/requests").with(user("fe06qa")))
                .andExpect(status().isForbidden());
    }

    @Test void queueRequiresReviewPermission() throws Exception {
        String path = "/api/leave/approval-queue";
        mvc.perform(get(path).with(user("fe06qa"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("fe06hr"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("fe06review"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mvc.perform(get(path).param("cancellations","true").with(user("fe01owner")))
                .andExpect(status().isOk());
    }
}
