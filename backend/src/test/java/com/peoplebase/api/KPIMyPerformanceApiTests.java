package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPIMyPerformanceApiTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate sql; @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts; @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_my_performance",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);
        r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");
        r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();
        r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    String owner(){return new JwtTokenService(jwt).issue(accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow()).value();}
    String member(long id){return new JwtTokenService(jwt).issue(accounts.findById(id).orElseThrow()).value();}
    int write(String path,Object body,String token)throws Exception {
        return mvc.perform(post("/api/kpi-assignments"+path).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();
    }
    JsonNode read(String path,String token)throws Exception {var r=mvc.perform(get("/api/kpi-assignments"+path).header("Authorization","Bearer "+token)).andReturn().getResponse();assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    long cycle(int offset){var existing=sql.queryForList("select id from performance_cycles where start_date=?",Long.class,LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(offset));if(!existing.isEmpty())return existing.getFirst();return sql.queryForObject("insert into performance_cycles(code,start_date,status,scoring_policy_id,rating_policy_id,created_by_id,assignment_deadline,progress_cutoff,review_deadline) values(?,?,'OPEN',1,1,?,now()+interval '5 years',now()+interval '6 years',now()+interval '7 years') returning id",Long.class,UUID.randomUUID().toString(),LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(offset),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    long definition(){return sql.queryForObject("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) values(?,1,'Quality','COUNT','HIGHER_IS_BETTER','LATEST_VALUE','NONE',?) returning id",Long.class,"TEST_"+UUID.randomUUID(),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    void grant(long role,String... permissions){for(String permission:permissions)sql.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=? on conflict do nothing",role,permission);}
    Map<String,Object> draft(long c,long d,String weight,LocalDate date){return new LinkedHashMap<>(Map.of("employeeId",102,"cycleId",c,"definitionId",d,"targetValue","100.1234567890123456789","weightPct",weight,"effectiveDate",date.toString(),"reason","Approved assignment"));}
    long create(long c,long d,String weight,LocalDate date)throws Exception {return createFor(102,c,d,weight,date);}
    long createFor(long target,long c,long d,String weight,LocalDate date)throws Exception {var body=draft(c,d,weight,date);body.put("employeeId",target);assertThat(write("",body,owner())).isEqualTo(204);return sql.queryForObject("select id from employee_kpi_assignments where cycle_id=? and kpi_code=(select code from kpi_definitions where id=?)",Long.class,c,d);}
    void reviewer(){grant(101,"kpi.review");}
    void activate(long id)throws Exception {assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Activate"),owner())).isEqualTo(204);}
    Map<String,Object> progress(long id)throws Exception {var h=read("/"+id,owner());
        // Setup and API share a test transaction; V10 recorded_at is its start, not wall-clock now.
        var observed=sql.queryForObject("select current_timestamp",java.time.OffsetDateTime.class).toInstant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        return new LinkedHashMap<>(Map.of("assignmentRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"reportedActual","9007199254740993.123456789","observedAt",observed.toString(),"note","Reported only","idempotencyKey",UUID.randomUUID().toString()));}
    Map<String,Object> revision(long id,long d,String weight,LocalDate date)throws Exception {var h=read("/"+id,owner());return new LinkedHashMap<>(Map.of("expectedRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"definitionId",d,"targetValue","200","weightPct",weight,"effectiveDate",date.toString(),"reason","Explicit revision"));}

    void self(long account,String... permissions){
        sql.update("insert into roles(id,code,name,default_scope) values(104,'PERSONAL_KPI','Personal KPI','SELF') on conflict do nothing");grant(104,permissions);
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(?,104,now()-interval '1 day',now()+interval '1 day',101,'Explicit SELF fixture') on conflict do nothing",account);
    }
    org.springframework.mock.web.MockHttpServletResponse personal(String path,String token)throws Exception{return mvc.perform(get("/api/my-performance"+path).header("Authorization","Bearer "+token)).andReturn().getResponse();}
    JsonNode personalRead(String path,String token)throws Exception {var r=personal(path,token);assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    int personalWrite(long id,Map<String,Object> body,String token)throws Exception{return mvc.perform(post("/api/my-performance/assignments/"+id+"/progress").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();}

    @Test @Transactional void explicitSelfGrantAndLinkedEmployeeAreRequired()throws Exception {
        grant(102,"kpi.view");assertThat(personal("/cycles",member(103)).getStatus()).isEqualTo(403);
        assertThat(personal("/cycles",owner()).getStatus()).isEqualTo(403);
        self(102,"kpi.view");assertThat(personalRead("/cycles",member(102)).get("items").size()).isZero();
        sql.update("update roles set default_scope='ORGANIZATION' where id=104");assertThat(personal("/cycles",member(102)).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void orgGrantNeverPublishesOwnDraftOrOtherEmployees()throws Exception {
        sql.update("update employee_assignments set team_id=101 where employee_id=108");
        reviewer();self(102,"kpi.view");sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,102,now()-interval '1 day',now()+interval '1 day',101,'Additional management role')");grant(102,"kpi.view");
        long c=cycle(0),draft=create(c,definition(),"10",LocalDate.now(ZONE)),active=create(c,definition(),"20",LocalDate.now(ZONE));activate(active);
        long other=createFor(108,c,definition(),"30",LocalDate.now(ZONE));activate(other);
        String token=member(102);assertThat(personal("/assignments/"+draft,token).getStatus()).isEqualTo(404);assertThat(personal("/assignments/"+other,token).getStatus()).isEqualTo(404);
        var page=personalRead("/assignments?cycleId="+c+"&size=1",token);assertThat(page.get("total").asInt()).isEqualTo(1);assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(active);assertThat(page.get("activeWeightTotal").asText()).isEqualTo("20");
        assertThat(personalRead("/assignments?cycleId="+c+"&search=does-not-exist",token).get("total").asInt()).isZero();
    }
    @Test @Transactional void cancelledUnpublishedDraftAndItsCycleStayPrivate()throws Exception {
        self(102,"kpi.view");long c=cycle(0),id=create(c,definition(),"20",LocalDate.now(ZONE));
        assertThat(write("/"+id+"/transitions",Map.of("status","CANCELLED","version",read("/"+id,owner()).get("version").asText(),"reason","Never published"),owner())).isEqualTo(204);
        assertThat(personal("/assignments/"+id,member(102)).getStatus()).isEqualTo(404);assertThat(personalRead("/cycles",member(102)).get("items").size()).isZero();
    }
    @Test @Transactional void currentPublishedProjectionRetainsExactDecimalsWithoutInternalMetadata()throws Exception {
        reviewer();self(102,"kpi.view","kpi.progress_self");long c=cycle(0),id=create(c,definition(),"20",LocalDate.now(ZONE));activate(id);
        assertThat(personalWrite(id,progress(id),member(102))).isEqualTo(204);var h=personalRead("/assignments/"+id,member(102));
        assertThat(h.get("revision").get("target_value").asText()).isEqualTo("100.1234567890123456789");assertThat(h.get("progress").get(0).get("reported_actual").asText()).isEqualTo("9007199254740993.123456789");
        assertThat(h.get("evidenceStatus").asText()).isEqualTo("UNVERIFIED");assertThat(h.get("revision").get("reviewer").asText()).isNotBlank();
        assertThat(h.toString()).doesNotContain("idempotency", "evidence_id", "bonus", "audit", "verified_actual", "storage", "created_by", "reviewer_id");
        assertThat(sql.queryForObject("select count(*) from kpi_assessments",Integer.class)).isZero();
    }
    @Test @Transactional void selfProgressUsesCanonicalIdempotencyAndActorWithoutForOthersSubstitution()throws Exception {
        reviewer();self(102,"kpi.view","kpi.progress_for_others");long c=cycle(0),id=create(c,definition(),"20",LocalDate.now(ZONE));activate(id);var p=progress(id);
        assertThat(personalWrite(id,p,member(102))).isEqualTo(403);grant(104,"kpi.progress_self");String token=member(102);
        assertThat(personalWrite(id,p,token)).isEqualTo(204);assertThat(personalWrite(id,p,token)).isEqualTo(204);p.put("reportedActual","1");assertThat(personalWrite(id,p,token)).isEqualTo(409);
        assertThat(sql.queryForObject("select count(*) from kpi_progress where assignment_id=? and actor_id=102",Integer.class,id)).isEqualTo(1);
    }
    @Test @Transactional void selfWriteNeverTargetsAnotherEmployeeEvenWithOrganizationWrite()throws Exception {
        sql.update("update employee_assignments set team_id=101 where employee_id=108");
        reviewer();self(102,"kpi.view","kpi.progress_self");long c=cycle(0),id=createFor(108,c,definition(),"20",LocalDate.now(ZONE));activate(id);
        assertThat(personalWrite(id,progress(id),member(102))).isEqualTo(404);assertThat(sql.queryForObject("select count(*) from kpi_progress",Integer.class)).isZero();
    }
    @Test @Transactional void protectedEmployeeNeedsSeparateNonSelfProtectedPermissions()throws Exception {
        reviewer();self(105,"kpi.view","kpi.progress_self","kpi.view_protected","kpi.update_protected");long c=cycle(0),id=createFor(105,c,definition(),"20",LocalDate.now(ZONE));
        assertThat(personal("/assignments/"+id,member(105)).getStatus()).isEqualTo(404);assertThat(personalWrite(id,progress(id),member(105))).isEqualTo(403);
    }
    @Test @Transactional void cycleCutoffAndUnexpectedFieldsRemainGuarded()throws Exception {
        reviewer();self(102,"kpi.view","kpi.progress_self");long c=cycle(0),id=create(c,definition(),"20",LocalDate.now(ZONE));activate(id);var p=progress(id);p.put("verifiedActual","10");
        assertThat(personalWrite(id,p,member(102))).isEqualTo(400);p=progress(id);p.put("evidenceIds",List.of(1));assertThat(personalWrite(id,p,member(102))).isEqualTo(503);
        sql.update("update performance_cycles set status='EVALUATING' where id=?",c);assertThat(personalRead("/assignments/"+id,member(102)).get("canReport").asBoolean()).isFalse();assertThat(personalWrite(id,progress(id),member(102))).isEqualTo(409);
    }
    @Test @Transactional void cyclesFiltersAndPaginationDoNotLeakOrInventRows()throws Exception {
        reviewer();self(102,"kpi.view");long c=cycle(0),id=create(c,definition(),"20",LocalDate.now(ZONE));activate(id);long privateCycle=cycle(1);create(privateCycle,definition(),"20",LocalDate.now(ZONE).plusMonths(1));
        String token=member(102);var cycles=personalRead("/cycles",token);assertThat(cycles.get("items").size()).isEqualTo(1);assertThat(cycles.get("items").get(0).get("id").asLong()).isEqualTo(c);
        assertThat(personalRead("/assignments?cycleId="+c+"&page=1&size=1",token).get("items").size()).isZero();
        assertThat(personal("/assignments?cycleId="+c+"&size=0",token).getStatus()).isEqualTo(400);assertThat(personal("/assignments?cycleId="+c+"&status=DRAFT",token).getStatus()).isEqualTo(400);
    }
}

