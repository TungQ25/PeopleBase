package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SELF API and actual PostgreSQL commit boundaries; no runtime storage or test binary adapter. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class EmployeeSelfProfileTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired JwtProperties jwt;
    @Autowired UserAccountRepository accounts;
    @Autowired jakarta.persistence.EntityManager entityManager;
    static final String SELF="/api/employees/me";

    @DynamicPropertySource
    static void isolatedSchema(DynamicPropertyRegistry r) {
        String schema="employee_self_profile";
        String url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);
        r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");
        r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);
        r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String jwt=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();
        r.add("app.security.jwt.secret",()->jwt);r.add("APP_EMPLOYEE_PII_KEY",()->pii);
        r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    String token(long member) { return new JwtTokenService(jwt).issue(accounts.findById(member).orElseThrow()).value(); }
    JsonNode read(long member) throws Exception {
        var response=mvc.perform(get(SELF).header("Authorization","Bearer "+token(member)))
                .andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
    Map<String,Object> input(long version,String phone,String address,Long avatar) {
        var value=new LinkedHashMap<String,Object>();value.put("phone",phone);value.put("address",address);
        value.put("avatarAssetId",avatar);value.put("version",version);return value;
    }
    int put(String token,Map<String,Object> input) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(SELF).header("Authorization","Bearer "+token).contentType("application/json")
                .content(json.writeValueAsBytes(input))).andReturn().getResponse().getStatus();
    }
    String row(long member) {
        return jdbc.queryForObject("select to_jsonb(e)::text from employees e where id=?",String.class,member);
    }
    String otherFields(long member) {
        return jdbc.queryForObject("select (to_jsonb(e)-array['phone','address','avatar_asset_id','version','updated_at','updated_by'])::text from employees e where id=?",String.class,member);
    }
    long history(long member) {
        return jdbc.queryForObject("select count(*) from employee_history where employee_id=? and action='PROFILE_UPDATED'",Long.class,member);
    }
    long asset(long member,String type) {
        return jdbc.queryForObject("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values(?,repeat('a',64),?,20,'PERSONAL',?,now()) returning id
                """,Long.class,"test-only/profile/"+UUID.randomUUID(),type,member);
    }

    @Test @Transactional
    void selfProjectionOmitsSensitiveAndAdministrativeFieldsAndKeepsOwnAccountSeparate() throws Exception {
        var me=read(102);
        assertThat(me.required("id").asLong()).isEqualTo(102);
        assertThat(me.required("profileVisible").asBoolean()).isTrue();
        assertThat(me.required("accountUsername").asString()).isEqualTo("member102");
        assertThat(me.required("accountVisible").asBoolean()).isTrue();
        assertThat(me.required("personalEmailEditable").asBoolean()).isFalse();
        assertThat(me.required("actions").isEmpty()).isTrue();
        assertThat(me.toString().toLowerCase()).doesNotContain("cccd","fingerprint","ciphertext","bank_account","financial","salary");
        mvc.perform(get("/api/employees/103").header("Authorization","Bearer "+token(102))).andExpect(status().isForbidden());
        mvc.perform(get(SELF)).andExpect(status().isUnauthorized());
        long owner=accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId();
        mvc.perform(get(SELF).header("Authorization","Bearer "+token(owner))).andExpect(status().isForbidden());
    }

    @Test @Transactional
    void selfEditChangesOnlyAllowedFieldsPreservesUntouchedAvatarAndRecordsOneHistory() throws Exception {
        long avatar=asset(102,"image/png");
        String before=otherFields(102);long version=read(102).required("version").asLong();long history=history(102);
        assertThat(put(token(102),input(version," 0123456789 "," Updated address ",avatar))).isEqualTo(200);
        var saved=read(102);
        assertThat(saved.required("phone").asString()).isEqualTo("0123456789");
        assertThat(saved.required("address").asString()).isEqualTo("Updated address");
        assertThat(saved.required("avatarAssetId").asLong()).isEqualTo(avatar);
        assertThat(saved.required("version").asLong()).isEqualTo(version+1);
        assertThat(otherFields(102)).isEqualTo(before);
        assertThat(history(102)).isEqualTo(history+1);
        assertThat(jdbc.queryForObject("select actor_username||':'||changed_fields from employee_history where employee_id=102 and action='PROFILE_UPDATED' order by id desc limit 1",String.class))
                .isEqualTo("member102:phone,address,avatarAssetId");
        assertThat(put(token(102),input(version+1,"0123456789","Updated address",avatar))).isEqualTo(200);
        assertThat(read(102).required("version").asLong()).isEqualTo(version+1);
        assertThat(history(102)).isEqualTo(history+1);
        assertThat(put(token(102),input(version+1,"0123456789","Updated address",null))).isEqualTo(200);
        assertThat(read(102).required("avatarAssetId").isNull()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from document_assets where id=?",Long.class,avatar)).isOne();
    }

    @Test @Transactional
    void restrictedIdentityEmploymentFinancialAndTargetFieldsAreRejectedBeforeAnyWrite() throws Exception {
        String before=row(102);long history=history(102);String token=token(102);
        for(String field:List.of("id","employeeId","accountId","firstName","lastName","dateOfBirth","gender","personalEmail",
                "cccdNumber","employeeCode","companyEmail","departmentId","teamId","positionId","managementLevel",
                "reportingProfile","status","accountStatus","bankAccountNumber","financialDetails")) {
            var payload=input(0,"12345","Other address",null);payload.put(field,"forbidden");
            assertThat(put(token,payload)).as(field).isEqualTo(400);
        }
        assertThat(row(102)).isEqualTo(before);assertThat(history(102)).isEqualTo(history);
    }

    @Test @Transactional
    void invalidContactsVersionsAndForeignOrNonImageAssetsLeaveSelfUnchanged() throws Exception {
        String before=row(102);long history=history(102);String token=token(102);
        for(var value:List.of(input(0," ","Lab",null),input(0,"123"," ",null),input(0,"x".repeat(21),"Lab",null),
                input(0,"123","x".repeat(501),null),input(-1,"123","Lab",null),input(0,"123","Lab",-1L)))
            assertThat(put(token,value)).isEqualTo(400);
        var noVersion=input(0,"123","Lab",null);noVersion.remove("version");assertThat(put(token,noVersion)).isEqualTo(400);
        assertThat(put(token,input(0,"123","Lab",asset(103,"image/png")))).isEqualTo(403);
        assertThat(put(token,input(0,"123","Lab",asset(102,"application/pdf")))).isEqualTo(403);
        assertThat(put(token,input(999,"123","Lab",null))).isEqualTo(409);
        assertThat(row(102)).isEqualTo(before);assertThat(history(102)).isEqualTo(history);
    }

    @Test @Transactional
    void standardReportingLineUsesAuthorizedSourcesAndPreservesVacancyAndCeoNulls() throws Exception {
        jdbc.update("""
                insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
                select 103,103,now()-interval '1 day',now()+interval '1 day',id,'SELF reporting test'
                from user_accounts where username='apiowner'
                """);
        var regular=read(103);
        assertThat(regular.required("managerId").isNull()).isTrue();
        assertThat(regular.required("m2").isNull()).isTrue();
        assertThat(regular.required("m3").required("id").asLong()).isEqualTo(104);
        var ceo=read(104);
        for(String name:List.of("departmentId","teamId","managerId","m2","m3")) assertThat(ceo.required(name).isNull()).as(name).isTrue();
        jdbc.update("update employee_assignments set reporting_profile='HR_SPECIALIST' where employee_id=106");
        var specialist=read(106);
        assertThat(specialist.required("managerId").asLong()).isEqualTo(105);
        assertThat(specialist.required("m2").required("id").asLong()).isEqualTo(104);
        assertThat(specialist.required("m3").isNull()).isTrue();
        assertThat(read(102).required("managerId").isNull()).isTrue(); // The manager exists but is outside this SELF viewer's read authority.
    }

    @Test @Transactional
    void temporaryInactivityAllowsOnlySelfReadAndEndedEmploymentCannotReuseASession() throws Exception {
        String token=token(102);String before=row(102);long history=history(102);
        jdbc.update("update employees set status='TEMPORARILY_INACTIVE' where id=102");
        entityManager.clear();
        mvc.perform(get(SELF).servletPath(SELF).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        assertThat(put(token,input(0,"123","Other address",null))).isEqualTo(403);
        assertThat(history(102)).isEqualTo(history);
        jdbc.update("update employees set status='RESIGNED',termination_date=current_date-1 where id=102");
        entityManager.clear();
        mvc.perform(get(SELF).header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select phone from employees where id=102",String.class)).isEqualTo(json.readTree(before).required("phone").asString());
    }

    @Test @Transactional
    void effectiveSelfGrantsRemainIndependentFromOrganizationReadAndAccountStatus() throws Exception {
        String token=token(106);String before=row(106);long history=history(106);
        jdbc.update("update permissions set active=false where code='employee.update_self'");
        assertThat(put(token,input(0,"123","Other address",null))).isEqualTo(403);
        assertThat(row(106)).isEqualTo(before);assertThat(history(106)).isEqualTo(history);
        mvc.perform(get(SELF).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        jdbc.update("update permissions set active=true where code='employee.update_self'");
        jdbc.update("update permissions set active=false where code='employee.view_self'");
        mvc.perform(get(SELF).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(SELF)
                .header("Authorization","Bearer "+token).contentType("application/json")
                .content(json.writeValueAsBytes(input(0,"123","Write without read",null))))
                .andExpect(status().isNoContent()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(""));
        assertThat(history(106)).isEqualTo(history+1);
        jdbc.update("update user_accounts set status='LOCKED' where id=106");
        entityManager.clear();
        mvc.perform(get(SELF).header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }

    @Test
    void twoCommittedSelfEditsAllowOneVersionAndOneHistoryWithoutLastWriteWins() throws Exception {
        long version=read(112).required("version").asLong();long history=history(112);String token=token(112);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{start.await();return put(token,input(version,"11111","First address",null));});
            var second=pool.submit(()->{start.await();return put(token,input(version,"22222","Second address",null));});
            start.countDown();assertThat(List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(read(112).required("version").asLong()).isEqualTo(version+1);
        assertThat(history(112)).isEqualTo(history+1);
    }

    @Test
    void revokedSessionWhileWaitingForProfileLocksCannotCommitContactChanges() throws Exception {
        String token=token(113),before=row(113);long history=history(113);
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
            hold.setAutoCommit(false);
            try(var statement=hold.createStatement()) {
                statement.execute("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
                var future=pool.submit(()->put(token,input(0,"12345","Uncommitted address",null)));
                awaitWaiter();
                mvc.perform(post("/api/auth/logout").header("Authorization","Bearer "+token)).andExpect(status().isNoContent());
                hold.commit();assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(401);
            } finally { hold.rollback(); }
        }
        assertThat(row(113)).isEqualTo(before);assertThat(history(113)).isEqualTo(history);
    }

    @Test
    void withdrawnSelfPermissionWhileWaitingCannotCommitContactChanges() throws Exception {
        String token=token(114),before=row(114);long history=history(114);
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
            hold.setAutoCommit(false);
            try(var statement=hold.createStatement()) {
                statement.execute("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
                var future=pool.submit(()->put(token,input(0,"12345","Uncommitted address",null)));
                awaitWaiter();
                jdbc.update("update permissions set active=false where code='employee.update_self'");
                hold.commit();assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(403);
            } finally { hold.rollback(); }
        } finally { jdbc.update("update permissions set active=true where code='employee.update_self'"); }
        assertThat(row(114)).isEqualTo(before);assertThat(history(114)).isEqualTo(history);
    }

    @Test
    void failedHistoryInsertRollsBackContactAndVersionAtAnActualTransactionBoundary() throws Exception {
        String token=token(111),before=row(111);long history=history(111);
        jdbc.execute("create function profile_history_failure() returns trigger language plpgsql as $$ begin raise exception 'Isolated history failure' using errcode='23514'; end $$");
        jdbc.execute("create trigger profile_history_failure before insert on employee_history for each row when (new.employee_id=111) execute function profile_history_failure()");
        try { assertThat(put(token,input(0,"12345","Rolled back address",null))).isEqualTo(409); }
        finally { jdbc.execute("drop trigger profile_history_failure on employee_history");jdbc.execute("drop function profile_history_failure()"); }
        assertThat(row(111)).isEqualTo(before);assertThat(history(111)).isEqualTo(history);
    }

    void awaitWaiter() {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(jdbc.queryForObject(
                "select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and state='active'",Long.class)).isGreaterThanOrEqualTo(1));
    }
}
