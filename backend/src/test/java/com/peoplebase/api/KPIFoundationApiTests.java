package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
class KPIFoundationApiTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate sql;
    @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_foundation",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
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
    int write(String path,String method,Object body,String token)throws Exception {
        return mvc.perform(request(org.springframework.http.HttpMethod.valueOf(method),"/api/"+path).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();
    }
    JsonNode read(String path,String token)throws Exception {
        var response=mvc.perform(get("/api/"+path).header("Authorization","Bearer "+token)).andReturn().getResponse();assertThat(response.getStatus()).isEqualTo(200);return json.readTree(response.getContentAsByteArray());
    }
    Map<String,Object> cycle(String code){var r=new LinkedHashMap<String,Object>();r.put("code",code);r.put("year",code.startsWith("RACE")?2032:List.of("VALIDATION","OTHER").contains(code)?2030:code.equals("ROLLBACK")?2034:2028);r.put("month",2);r.put("scoringPolicyId",1);r.put("ratingPolicyId",1);r.put("reason","Approved test configuration");return r;}
    long create(String code)throws Exception {assertThat(write("kpi-cycles","POST",cycle(code),owner())).isEqualTo(204);return sql.queryForObject("select id from performance_cycles where code=?",Long.class,code);}
    Map<String,Object> definition(String code,int rev){return new LinkedHashMap<>(Map.of("code",code,"name","Quality","measurementUnit","PERCENT","scoringMethod","HIGHER_IS_BETTER","aggregationMethod","LATEST_VALUE","systemSource","NONE","status","ACTIVE","expectedRevision",rev,"reason","New immutable definition"));}

    @Test @Transactional void migrationAddsOnlyApprovedPermissionsWithoutDefaultGrants(){
        assertThat(sql.queryForObject("select count(*) from permissions where code in ('kpi.cycle.manage','kpi.definition.manage','kpi.policy.manage') and active",Integer.class)).isEqualTo(3);
        assertThat(sql.queryForObject("select count(*) from role_permissions rp join permissions p on p.id=rp.permission_id where p.code in ('kpi.cycle.manage','kpi.definition.manage','kpi.policy.manage')",Integer.class)).isZero();
        assertThat(sql.queryForObject("select count(*) from management_level_permissions m join permissions p on p.id=m.permission_id where p.code in ('kpi.cycle.manage','kpi.definition.manage','kpi.policy.manage')",Integer.class)).isZero();
    }
    @Test @Transactional void leapMonthDraftAndRequiredDeadlinesThenAdjacentLifecycle()throws Exception {
        long id=create("LEAP");var d=read("kpi-cycles/"+id,owner());assertThat(d.get("end_date").asText()).isEqualTo("2028-02-29");
        assertThat(write("kpi-cycles/"+id+"/transitions","POST",Map.of("status","OPEN","version",d.get("version").asText(),"reason","Open"),owner())).isEqualTo(409);
        var body=cycle("LEAP");body.put("version",d.get("version").asText());body.put("assignmentDeadline","2028-02-05T00:00:00Z");body.put("progressCutoff","2028-02-28T00:00:00Z");body.put("reviewDeadline","2028-03-03T00:00:00Z");
        assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(204);
        for(String state:List.of("OPEN","EVALUATING"))assertThat(write("kpi-cycles/"+id+"/transitions","POST",Map.of("status",state,"version",read("kpi-cycles/"+id,owner()).get("version").asText(),"reason","Transition"),owner())).isEqualTo(204);
        assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(409);
        assertThat(write("kpi-cycles/"+id+"/transitions","POST",Map.of("status","FINALIZED","version",read("kpi-cycles/"+id,owner()).get("version").asText(),"reason","Must remain blocked"),owner())).isEqualTo(409);
        assertThat(read("kpi-cycles/"+id,owner()).get("status").asText()).isEqualTo("EVALUATING");
    }
    @Test void staleVersionDuplicateMonthUnknownFieldsAndDeadlineOrderFail()throws Exception {
        long id=create("VALIDATION");var body=cycle("OTHER");assertThat(write("kpi-cycles","POST",body,owner())).isEqualTo(409);
        body=cycle("VALIDATION");body.put("version","stale");assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(409);
        body.put("version",read("kpi-cycles/"+id,owner()).get("version").asText());body.put("assignmentDeadline","2028-03-01T00:00:00Z");body.put("progressCutoff","2028-02-01T00:00:00Z");assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(400);
        body.put("status","ARCHIVED");assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(400);
    }
    @Test @Transactional void configurationCannotBorrowAssignmentPermissionOrTeamScope()throws Exception {
        assertThat(mvc.perform(get("/api/kpi-cycles").header("Authorization","Bearer "+member(102))).andReturn().getResponse().getStatus()).isEqualTo(403);
        sql.update("insert into role_permissions(role_id,permission_id) select 102,id from permissions where code='kpi.assign'");
        assertThat(write("kpi-cycles","POST",cycle("DENIED"),member(103))).isEqualTo(403);
        sql.update("insert into role_permissions(role_id,permission_id) select 102,id from permissions where code='kpi.cycle.manage'");
        assertThat(write("kpi-cycles","POST",cycle("WRITE_ONLY"),member(103))).isEqualTo(204);
        assertThat(mvc.perform(get("/api/kpi-cycles").header("Authorization","Bearer "+member(103))).andReturn().getResponse().getStatus()).isEqualTo(403);
        sql.update("update roles set default_scope='TEAM' where id=102");
        assertThat(write("kpi-cycles","POST",cycle("TEAM_DENIED"),member(103))).isEqualTo(403);
    }
    @Test @Transactional void definitionRevisionRetainsPriorSnapshotAndRejectsStaleSource()throws Exception {
        assertThat(write("kpi-definitions","POST",definition("QUALITY",0),owner())).isEqualTo(204);
        long id=sql.queryForObject("select id from kpi_definitions where code='QUALITY'",Long.class);
        var revision=definition("QUALITY",1);revision.put("measurementUnit","COUNT");revision.put("status","INACTIVE");
        assertThat(write("kpi-definitions/"+id+"/revisions","POST",revision,owner())).isEqualTo(204);
        assertThat(write("kpi-definitions/"+id+"/revisions","POST",revision,owner())).isEqualTo(409);
        assertThat(read("kpi-definitions/"+id,owner()).get("measurement_unit").asText()).isEqualTo("PERCENT");
        assertThat(read("kpi-definitions",owner()).get("items").get(0).get("status").asText()).isEqualTo("INACTIVE");
    }
    @Test @Transactional void policyRevisionDoesNotRetargetCycleAndKeepsFixedBands()throws Exception {
        long id=create("PINNED");assertThat(write("kpi-policies/rating/1/revisions","POST",Map.of("expectedRevision",1,"reason","New baseline revision"),owner())).isEqualTo(204);
        assertThat(read("kpi-cycles/"+id,owner()).get("rating_policy_id").asLong()).isEqualTo(1);
        assertThat(sql.queryForObject("select count(*) from kpi_rating_bands where policy_id<>1",Integer.class)).isEqualTo(6);
        assertThat(write("kpi-policies/rating/1/revisions","POST",Map.of("expectedRevision",1,"reason","Stale"),owner())).isEqualTo(409);
    }
    @Test @Transactional void referencePreviewIsReadAuthorizedAndDoesNotCreateAssessment()throws Exception {
        long count=sql.queryForObject("select count(*) from kpi_assessments",Long.class);
        var response=mvc.perform(post("/api/kpi-policies/preview").header("Authorization","Bearer "+owner()).contentType("application/json").content("{\"method\":\"LOWER_IS_BETTER\",\"target\":1,\"actual\":0}")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);assertThat(json.readTree(response.getContentAsByteArray()).get("completion").asText()).isEqualTo("150");
        assertThat(sql.queryForObject("select count(*) from kpi_assessments",Long.class)).isEqualTo(count);
    }
    @Test void competingCommittedCycleEditsKeepOneVersionAndOneAudit()throws Exception {
        long id=create("RACE");var current=read("kpi-cycles/"+id,owner());String token=owner();
        var a=cycle("RACE_A");a.put("version",current.get("version").asText());var b=cycle("RACE_B");b.put("version",current.get("version").asText());
        var pool=Executors.newFixedThreadPool(2);try {
            var start=new CountDownLatch(1);var first=pool.submit(()->{start.await();return write("kpi-cycles/"+id,"PUT",a,token);});var second=pool.submit(()->{start.await();return write("kpi-cycles/"+id,"PUT",b,token);});start.countDown();
            assertThat(List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);
            assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='KPICycle' and entity_id=? and action='CONFIGURE'",Integer.class,id)).isEqualTo(1);
        }finally{pool.shutdownNow();}
    }
    @Test void failedAuditInsertRollsBackAtActualCommitBoundary()throws Exception {
        long id=create("ROLLBACK");String version=read("kpi-cycles/"+id,owner()).get("version").asText();
        sql.execute("create function reject_kpi_test_audit() returns trigger language plpgsql as $$ begin if NEW.entity_type='KPICycle' and NEW.entity_id="+id+" then raise exception using errcode='23514',message='test audit failure'; end if; return NEW; end $$");
        sql.execute("create trigger reject_kpi_test_audit before insert on audit_logs for each row execute function reject_kpi_test_audit()");
        try {
            var body=cycle("ROLLBACK");body.put("version",version);body.put("assignmentDeadline","2034-02-05T00:00:00Z");
            assertThat(write("kpi-cycles/"+id,"PUT",body,owner())).isEqualTo(409);
            var actual=read("kpi-cycles/"+id,owner());assertThat(actual.get("assignment_deadline").isNull()).isTrue();assertThat(actual.get("version").asText()).isEqualTo(version);
            assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='KPICycle' and entity_id=?",Integer.class,id)).isEqualTo(1);
        }finally{sql.execute("drop trigger reject_kpi_test_audit on audit_logs");sql.execute("drop function reject_kpi_test_audit()");}
    }
    @Test void revokedSessionAndWithdrawnGrantCannotWriteAfterWaitingForConfigurationLock()throws Exception {
        for(long member:List.of(113L,114L)) {
            sql.update("insert into roles(id,code,name,default_scope) values(?,?,?,'ORGANIZATION')",member,"LAB_KPI_"+member,"Isolated KPI writer");
            sql.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code='kpi.cycle.manage'",member);
            sql.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select ?,?,now()-interval '1 day',id,'KPI locking test' from user_accounts where username=?",member,member,ApiTestSupport.OWNER);
            String token=member(member),code="WAIT_"+member;
            try(var hold=sql.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
                hold.setAutoCommit(false);
                try(var statement=hold.createStatement()) {
                    statement.execute("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
                    var result=pool.submit(()->write("kpi-cycles","POST",cycle(code),token));
                    org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(()->
                        assertThat(sql.queryForObject("select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and state='active'",Long.class)).isGreaterThanOrEqualTo(1));
                    if(member==113)assertThat(mvc.perform(post("/api/auth/logout").header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus()).isEqualTo(204);
                    else sql.update("delete from role_permissions where role_id=?",member);
                    hold.commit();assertThat(result.get(20,TimeUnit.SECONDS)).isIn(401,403);
                }finally{hold.rollback();}
            }
            assertThat(sql.queryForObject("select count(*) from performance_cycles where code=?",Integer.class,code)).isZero();
            sql.update("delete from role_permissions where role_id=?",member);
        }
    }
    @Test @Transactional void definitionWeightRetainsDecimalPrecisionAcrossReadAndRevision()throws Exception {
        var body=definition("PRECISE",0);String weight="25.12345678901234567890123456789";body.put("defaultWeightPct",weight);
        assertThat(write("kpi-definitions","POST",body,owner())).isEqualTo(204);
        long id=sql.queryForObject("select id from kpi_definitions where code='PRECISE'",Long.class);
        assertThat(read("kpi-definitions/"+id,owner()).get("default_weight_pct").asText()).isEqualTo(weight);
        body.put("expectedRevision",1);assertThat(write("kpi-definitions/"+id+"/revisions","POST",body,owner())).isEqualTo(204);
        assertThat(sql.queryForObject("select default_weight_pct::text from kpi_definitions where code='PRECISE' and revision_no=2",String.class)).isEqualTo(weight);
    }
}
