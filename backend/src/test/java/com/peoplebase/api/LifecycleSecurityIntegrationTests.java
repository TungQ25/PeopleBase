package com.peoplebase.api;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import com.peoplebase.api.auth.service.AccountService.LifecycleAction;
import com.peoplebase.api.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("h2")
class LifecycleSecurityIntegrationTests extends LifecycleTestSupport {
    @Autowired private JwtProperties jwtProperties;

    @Test
    void rejectsWrongPasswordAndExpiredSessionAndRevokesSessionAfterPasswordChange() throws Exception {
        var member = member(employeeService.create(request(tag, "INTERN"), actor).employee(), true);
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", member.getUsername(), "password", "Wrong password fixture"))))
                .andExpect(status().isUnauthorized());

        var expiredTokens = new JwtTokenService(new JwtProperties(jwtProperties.secret(), Duration.ofMinutes(-1)));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expiredTokens.issue(member).value()))
                .andExpect(status().isUnauthorized());
        String originalSession = bearer(member);
        mvc.perform(get("/api/auth/me").header("Authorization", originalSession)).andExpect(status().isOk());
        String newPassword = "Replacement integration password";
        mvc.perform(post("/api/auth/change-password").header("Authorization", originalSession).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", "Wrong password fixture", "password", newPassword))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/me").header("Authorization", originalSession)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/change-password").header("Authorization", originalSession).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "password", newPassword))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").header("Authorization", originalSession)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", member.getUsername(), "password", PASSWORD))))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", member.getUsername(), "password", newPassword))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.account.username").value(member.getUsername()));
    }

    @Test
    void locksAndUnlocksWithoutRevivingSessionsAndClosedAccountsCannotBeReactivated() throws Exception {
        var profile = employeeService.create(request(tag + "active", "INTERN"), actor).employee();
        var member = member(profile, true);
        String old = bearer(member);
        var pending = employeeService.create(request(tag + "pending", "REGULAR"), actor).employee();
        assertThatThrownBy(() -> accountService.lifecycle(pending.accountId(), LifecycleAction.UNLOCK, "test", actor.getName()))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(accountService.lifecycle(member.getId(), LifecycleAction.LOCK, "test", actor.getName()).status())
                .isEqualTo(AccountStatus.LOCKED);
        mvc.perform(get("/api/auth/me").header("Authorization", old)).andExpect(status().isUnauthorized());
        assertThat(accountService.lifecycle(member.getId(), LifecycleAction.UNLOCK, "test", actor.getName()).status())
                .isEqualTo(AccountStatus.ACTIVE);
        mvc.perform(get("/api/auth/me").header("Authorization", old)).andExpect(status().isUnauthorized());
        assertThat(accountService.lifecycle(member.getId(), LifecycleAction.DISABLE, "test", actor.getName()).status())
                .isEqualTo(AccountStatus.DISABLED);
        assertThatThrownBy(() -> accountService.lifecycle(member.getId(), LifecycleAction.UNLOCK, "test", actor.getName()))
                .isInstanceOf(BusinessRuleException.class);
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(refresh(member)))).andExpect(status().isUnauthorized());
    }

    @Test
    void hrCreatesAnEmployeeButCannotConfirmJoinWithoutPermission() throws Exception {
        var hr = member(employeeService.create(request(tag + "actor", "INTERN"), actor).employee(), true);
        grant(hr, DataScopeType.ORGANIZATION, "employee.create");
        mvc.perform(post("/api/employees").header("Authorization", bearer(refresh(hr))).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request(tag + "hr", "INTERN"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employee.status").value("PENDING_ONBOARDING"))
                .andExpect(jsonPath("$.employee.cccdNumber").doesNotExist());
        var employee = employeeService.create(request(tag + "other", "INTERN"), actor).employee();
        mvc.perform(post("/api/employees/{id}/confirm-join", employee.id()).header("Authorization", bearer(refresh(hr)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actualJoinDate\":\"2025-01-10\"}"))
                .andExpect(status().isForbidden());
        grant(hr, DataScopeType.ORGANIZATION, "employee.confirm_join");
        mvc.perform(post("/api/employees/{id}/confirm-join", employee.id()).header("Authorization", bearer(refresh(hr)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"actualJoinDate\":\"2025-01-10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void selfRequiresOwnGrantAndRejectsEmploymentAndSensitiveFields() throws Exception {
        var employee = employeeService.create(request(tag, "INTERN"), actor).employee();
        var own = member(employee, false);
        var originalFrom = jdbc.queryForObject("SELECT effective_from FROM employee_assignments WHERE employee_id=?", java.time.LocalDate.class, employee.id());
        jdbc.update("UPDATE employee_assignments SET effective_from=? WHERE employee_id=?", originalFrom.plusDays(7), employee.id());
        String body = "{\"phone\":\"0123456789\",\"address\":\"Changed\",\"version\":" + employee.version() + "}";
        mvc.perform(put("/api/employees/me").header("Authorization", bearer(own)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        jdbc.update("UPDATE employee_assignments SET effective_from=? WHERE employee_id=?", originalFrom, employee.id());
        mvc.perform(put("/api/employees/me").header("Authorization", bearer(own)).contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("}", ",\"bankAccountNumber\":\"123\"}")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/employees/{id}", employee.id()).header("Authorization", bearer(own))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(update(employee, "0123456789"))))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/employees/me").header("Authorization", bearer(own)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0123456789"));
    }
}
