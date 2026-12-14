package com.peoplebase.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Non-destructive integration checks against the explicitly prepared synthetic FE03 fixture. */
@EnabledIfSystemProperty(named="attendance.self.test.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55491/fe01")
@SpringBootTest(properties={"spring.docker.compose.enabled=false","spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false","app.bootstrap.admin.username=","app.bootstrap.admin.password=",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="})
@AutoConfigureMockMvc
class MyAttendanceIntegrationTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        String url=System.getProperty("attendance.self.test.url");
        if(!"jdbc:postgresql://127.0.0.1:55491/fe01".equals(url)) throw new IllegalStateException("Dedicated FE03 fixture only");
        r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",()->"fe01db");
        r.add("spring.datasource.password",()->System.getenv("DB_PASSWORD"));
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Test void overviewUsesOwnScheduleAndPeriodWithoutWriting() throws Exception {
        var employee=jdbc.queryForObject("select id from employees where employee_code='FE03'",Long.class);
        long logs=jdbc.queryForObject("select count(*) from attendance_logs",Long.class);
        long audit=jdbc.queryForObject("select count(*) from audit_logs",Long.class);
        mvc.perform(get("/api/me/attendance/overview").with(user("fe03staff"))
                .param("from","2026-12-10").param("to","2026-12-15").param("employeeId","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employeeId").value(employee))
                .andExpect(jsonPath("$.days.length()").value(5))
                .andExpect(jsonPath("$.today.shifts.length()").value(2))
                .andExpect(jsonPath("$.periods[0].state").value("OPEN"));
        assertThat(jdbc.queryForObject("select count(*) from attendance_logs",Long.class)).isEqualTo(logs);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(audit);
    }
    @Test void missingGrantAndUnlinkedOwnerFailClosed() throws Exception {
        for(String actor:new String[]{"fe01staff","fe01owner"})
            mvc.perform(get("/api/me/attendance/overview").with(user(actor))).andExpect(status().isForbidden());
    }
    @Test void crossEmployeeAndInvalidDateRangeAreRejected() throws Exception {
        mvc.perform(get("/api/attendance/employees/2/results").with(user("fe03staff"))
                .param("from","2026-12-10").param("to","2026-12-15")).andExpect(status().isForbidden());
        mvc.perform(get("/api/me/attendance/overview").with(user("fe03staff"))
                .param("from","2026-12-15").param("to","2026-12-10")).andExpect(status().isBadRequest());
    }
    @Test void missingLookupUsesConfiguredCutoffAndStoredOwnShifts() throws Exception {
        mvc.perform(get("/api/me/attendance/missing-options").with(user("fe03staff")).param("workDate","2026-12-12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cutoffDate").value("2026-12-15"))
                .andExpect(jsonPath("$.utcOffset").value("+07:00"))
                .andExpect(jsonPath("$.shifts.length()").value(2))
                .andExpect(jsonPath("$.shifts[0].events.length()").value(2));
        mvc.perform(get("/api/me/attendance/missing-options").with(user("fe03staff")).param("workDate","2026-12-10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.blockers[0]").value("Đã quá hạn yêu cầu bổ sung chấm công."));
    }
    @Test void missingLookupDoesNotBorrowAttendanceViewOrOwnerAuthority() throws Exception {
        for(String actor:new String[]{"fe01staff","fe01owner"})
            mvc.perform(get("/api/me/attendance/missing-options").with(user(actor)).param("workDate","2026-12-12"))
                    .andExpect(status().isForbidden());
    }
    @Test void ownDeviceFilterIsValidatedAndDoesNotRevealCredentials() throws Exception {
        var response=mvc.perform(get("/api/me/attendance/devices").with(user("fe03staff"))
                .param("status","ACTIVE").param("limit","1")).andExpect(status().isOk()).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("deviceKey","tokenHash","peer","fingerprint");
        mvc.perform(get("/api/me/attendance/devices").with(user("fe03staff")).param("status","INVALID"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/me/attendance/devices/9223372036854775807").with(user("fe03staff")))
                .andExpect(status().isNotFound());
    }
}
