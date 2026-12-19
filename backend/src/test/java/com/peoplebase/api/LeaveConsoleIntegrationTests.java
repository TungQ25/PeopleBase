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

    @Test void personalListFiltersBeforePaginationAndIgnoresForeignTarget() throws Exception {
        long employee = jdbc.queryForObject("select employee_id from user_accounts where username='fe06qa'",Long.class);
        long other = jdbc.queryForObject("select id from employees where employee_code='FE06DEMO'",Long.class);
        long rejected = jdbc.queryForObject("""
                select w.id from workflow_requests w join leave_requests r on r.request_id=w.id
                where r.employee_id=? and w.status='REJECTED' and r.leave_type_code='ANNUAL_LEAVE'
                order by w.id desc limit 1
                """,Long.class,employee);
        String path = "/api/me/leave/requests";
        mvc.perform(get(path).param("employeeId",Long.toString(other)).param("search","PHEP NAM")
                        .param("status","REJECTED").param("limit","1").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(rejected))
                .andExpect(jsonPath("$.items[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.items[0].createdAt").isNotEmpty()).andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(path).param("from","2026-12-31").param("to","2026-12-01").with(user("fe06qa")))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path).with(user("fe01owner"))).andExpect(status().isForbidden());
    }

    @Test void personalYearUsesStoredOwnInterval() throws Exception {
        String start = jdbc.queryForObject("""
                select e.year_start::text from leave_entitlements e join user_accounts a on a.employee_id=e.employee_id
                where a.username='fe06qa' order by e.year_start desc limit 1
                """,String.class);
        mvc.perform(get("/api/me/leave").param("yearStart",start).with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.annual.yearStart").value(start))
                .andExpect(jsonPath("$.years[0].yearStart").value(start))
                .andExpect(jsonPath("$.compensatory").doesNotExist());
        mvc.perform(get("/api/me/leave").param("yearStart","2020-01-01").with(user("fe06qa")))
                .andExpect(status().isNotFound());
    }

    @Test void personalCalendarDisplaysEffectiveLeaveAndCompanyCalendar() throws Exception {
        String path = "/api/me/leave/calendar";
        mvc.perform(get(path).param("month","2026-12").param("employeeId","12").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days.length()").value(31))
                .andExpect(jsonPath("$.days[19].kind").value("SUNDAY_OFF"))
                .andExpect(jsonPath("$.days[23].date").value("2026-12-24"))
                .andExpect(jsonPath("$.days[23].events[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.days[24].kind").value("COMPANY_DAY_OFF"))
                .andExpect(jsonPath("$.days[24].shifts").isEmpty())
                .andExpect(jsonPath("$.days[20].events[?(@.status=='CANCELLED')]").isEmpty())
                .andExpect(jsonPath("$.days[21].events[?(@.status=='REJECTED')]").isEmpty());
        mvc.perform(get(path).param("month","2026-02").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days.length()").value(28));
        mvc.perform(get(path).param("month","9999-12").with(user("fe06qa"))).andExpect(status().isBadRequest());
        mvc.perform(get(path).with(user("fe01owner"))).andExpect(status().isForbidden());
    }

    @Test void personalPolicyUsesAssignedVersionAndBusinessSettings() throws Exception {
        mvc.perform(get("/api/me/leave/policy").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.annual.code").isNotEmpty())
                .andExpect(jsonPath("$.annual.annualDays").isNumber())
                .andExpect(jsonPath("$.annual.revisionNo").isNumber())
                .andExpect(jsonPath("$.window.last").isNotEmpty())
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.types").isArray());
        mvc.perform(get("/api/me/leave/policy").with(user("fe01owner"))).andExpect(status().isForbidden());
    }

    @Test void draftContextReturnsOnlyOwnScheduledSlotsAndStoredFunding() throws Exception {
        var own = jdbc.queryForObject("select employee_id from user_accounts where username='fe06qa'",Long.class);
        String endpoint = "/api/me/leave/request-context";
        String result = mvc.perform(get(endpoint).param("employeeId","12").with(user("fe06qa")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.types").isArray())
                .andExpect(jsonPath("$.annual[0].available").isNumber())
                .andExpect(jsonPath("$.compensatorySeconds").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var slots = new tools.jackson.databind.ObjectMapper().readTree(result).path("shifts");
        for (var slot : slots) {
            long person = jdbc.queryForObject("select employee_id from scheduled_shifts where id=?",Long.class,
                    slot.path("scheduledShiftId").asLong());
            org.assertj.core.api.Assertions.assertThat(person).isEqualTo(own);
        }
        mvc.perform(get(endpoint).with(user("fe01owner"))).andExpect(status().isForbidden());
    }

    @Test void requestDetailReturnsTraceableSelfFacts() throws Exception {
        long employee = jdbc.queryForObject("select employee_id from user_accounts where username='fe06qa'",Long.class);
        long id = jdbc.queryForObject("""
                select w.id from workflow_requests w join leave_requests l on l.request_id=w.id
                where l.employee_id=? and w.status='APPROVED' order by w.id desc limit 1
                """,Long.class,employee);
        String endpoint = "/api/leave/employees/"+employee+"/requests/"+id;
        mvc.perform(get(endpoint).with(user("fe06qa"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").isNotEmpty()).andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.shifts[0].unit").isNotEmpty())
                .andExpect(jsonPath("$.decisions[0].stepCode").isNotEmpty())
                .andExpect(jsonPath("$.pendingDays").doesNotExist());
        mvc.perform(get(endpoint).with(user("fe06demo"))).andExpect(status().isForbidden());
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
