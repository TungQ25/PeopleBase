package com.peoplebase.api;

import org.junit.jupiter.api.Tag;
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
@Tag("lab")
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
    @Test void personalRequestsFilterBeforePagingAndKeepApplicationSeparate() throws Exception {
        var path="/api/me/attendance/requests";
        var staff=user("fe03staff");
        mvc.perform(get(path).with(staff).param("from","2026-12-01").param("to","2027-01-01")
                .param("type","DEVICE_CHANGE").param("status","REJECTED").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requests.items[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.requests.items[0].applied").value(false));
        mvc.perform(get(path).with(staff).param("from","2026-12-01").param("to","2027-01-01")
                .param("type","DEVICE_CHANGE").param("status","APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requests.items[0].applied").value(true));
        for(String actor: java.util.List.of("fe01owner","fe01staff"))
            mvc.perform(get(path).with(user(actor)).param("from","2026-12-01").param("to","2027-01-01"))
                    .andExpect(status().isForbidden());
        mvc.perform(get(path).with(staff).param("from","2026-12-01").param("to","2027-01-01").param("size","101"))
                .andExpect(status().isBadRequest());
    }
    @Test void detailAndHistoryBelongToLinkedEmployee() throws Exception {
        var path="/api/me/attendance/";
        for(String suffix:java.util.List.of("missing-requests/1","missing-requests/1/history","device-change-requests/3")){
            mvc.perform(get(path+suffix).with(user("fe03staff"))).andExpect(status().isOk());
            mvc.perform(get(path+suffix).with(user("fe01staff"))).andExpect(result ->
                    assertThat(result.getResponse().getStatus()).isIn(403,404));
        }
        mvc.perform(get(path+"device-change-requests/3").with(user("fe03staff")))
                .andExpect(jsonPath("$.decision.reason").isNotEmpty()).andExpect(jsonPath("$.events").isNotEmpty());
    }

    @Test void deviceReviewRequiresApprovalScopeAndReturnsNoDeviceSecrets() throws Exception {
        String path = "/api/attendance/device-change-requests/3/review";
        mvc.perform(get(path).with(user("fe03staff"))).andExpect(status().isForbidden());
        var response = mvc.perform(get(path).with(user("fe01owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.status").value("REJECTED"))
                .andExpect(jsonPath("$.decisionReason").isNotEmpty())
                .andExpect(jsonPath("$.applied").value(false)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("deviceKey","tokenHash","peer","fingerprint");
    }
}
