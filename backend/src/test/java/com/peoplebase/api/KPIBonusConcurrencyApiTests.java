package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("api")
@Tag("concurrency")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@Import(KPIBonusTestSupport.Proofs.class)
class KPIBonusConcurrencyApiTests {
    @Autowired MockMvc mvc;@Autowired JdbcTemplate sql;@Autowired ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;@Autowired PlatformTransactionManager tx;
    @Autowired PayrollKpiBonusSourceStore consumer;
    @Autowired javax.sql.DataSource dataSource;
    KPIBonusTestSupport k;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        String schema="kpi_bonus_races",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    @BeforeEach void setup(){k=new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,tx);k.reset();k.payroll();}
    java.util.List<Integer> race(java.util.concurrent.Callable<Integer> a,java.util.concurrent.Callable<Integer> b)throws Exception {
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){var ready=new java.util.concurrent.CountDownLatch(2);var start=new java.util.concurrent.CountDownLatch(1);
            var one=pool.submit(()->{ready.countDown();start.await();return a.call();});var two=pool.submit(()->{ready.countDown();start.await();return b.call();});assertThat(ready.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();start.countDown();return List.of(one.get(60,java.util.concurrent.TimeUnit.SECONDS),two.get(60,java.util.concurrent.TimeUnit.SECONDS));}
    }
    String path(long id){return "/api/kpi-bonus/proposals/"+id;}
    @Test void concurrentCreateHasOneCommittedAwardAndExactRetry()throws Exception {
        var source=k.source(108,"100");k.policy("101",true);var a=k.draft(source,"BONUS-P0","101",null,101);var b=k.draft(source,"BONUS-P0","101",null,101);
        assertThat(race(()->k.response("POST","/api/kpi-bonus/proposals",a,101).getStatus(),()->k.response("POST","/api/kpi-bonus/proposals",b,101).getStatus())).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_awards where employee_id=108",Integer.class)).isEqualTo(1);assertThat(sql.queryForObject("select count(*) from kpi_bonus_proposals where employee_id=108",Integer.class)).isEqualTo(1);
    }
    @Test void concurrentApproveHasOneDecisionAndOnePublishedPointer()throws Exception {
        var s=k.source(109,"100");k.policy("101",true);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);var a=k.action(p,"APPROVE");var b=k.action(p,"APPROVE");
        assertThat(race(()->k.response("POST",path(p)+"/actions",a,103).getStatus(),()->k.response("POST",path(p)+"/actions",b,103).getStatus())).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_decisions where proposal_id=? and action='APPROVE'",Integer.class,p)).isEqualTo(1);assertThat(sql.queryForObject("select current_approved_version_no from kpi_bonus_awards where employee_id=109",Integer.class)).isEqualTo(1);assertThat(consumer.approved(109,"BONUS-P0")).isEmpty();
        var winner=sql.queryForObject("select idempotency_key from kpi_bonus_decisions where proposal_id=? and action='APPROVE'",String.class,p);k.ok("POST",path(p)+"/actions",winner.equals(a.get("idempotencyKey"))?a:b,103);
    }
    @Test void approveAndReturnCannotBothCommit()throws Exception {
        var s=k.source(110,"100");k.policy("101",true);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);var a=k.action(p,"APPROVE");var b=k.action(p,"REQUEST_REVISION");
        assertThat(race(()->k.response("POST",path(p)+"/actions",a,103).getStatus(),()->k.response("POST",path(p)+"/actions",b,103).getStatus())).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_decisions where proposal_id=? and action in ('APPROVE','REQUEST_REVISION')",Integer.class,p)).isEqualTo(1);
    }
    @Test void draftEditAndSubmitUseOneExactVersion()throws Exception {
        var s=k.source(111,"100");k.policy("101",true);long p=k.create(s,"101",null,101);var submit=k.action(p,"SUBMIT");var edit=k.draft(s,"BONUS-P0","102","Explicit new amount",101);edit.put("version",k.get(path(p),0).get("version").asText());
        assertThat(race(()->k.response("POST",path(p)+"/actions",submit,101).getStatus(),()->k.response("PUT",path(p),edit,101).getStatus())).containsExactlyInAnyOrder(204,409);
        var state=k.get(path(p),0);assertThat(state.get("status").asText()).isIn("DRAFT","PENDING_APPROVAL");if(state.get("status").asText().equals("PENDING_APPROVAL"))assertThat(state.get("proposed_amount").asText()).isEqualTo("101");
    }
    @Test void failedApprovalAuditRollsBackDecisionAmountAndPublicationThenRetries()throws Exception {
        var s=k.source(112,"100");k.policy("101",true);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);var action=k.action(p,"APPROVE");String before=k.get(path(p),0).get("version").asText();
        sql.execute("create function test_bonus_audit_failure() returns trigger language plpgsql as $$ begin if NEW.entity_type='KPIBonusProposal' and NEW.entity_id="+p+" and NEW.action='APPROVE' then raise exception using errcode='23514',message='Isolated audit failure'; end if; return NEW; end $$");sql.execute("create trigger test_bonus_audit_failure before insert on audit_logs for each row execute function test_bonus_audit_failure()");
        try{assertThat(k.response("POST",path(p)+"/actions",action,103).getStatus()).isEqualTo(409);}finally{sql.execute("drop trigger test_bonus_audit_failure on audit_logs");sql.execute("drop function test_bonus_audit_failure()");}
        var after=k.get(path(p),0);assertThat(after.get("version").asText()).isEqualTo(before);assertThat(after.get("status").asText()).isEqualTo("PENDING_APPROVAL");assertThat(after.get("approved_amount").isNull()).isTrue();assertThat(sql.queryForObject("select count(*) from kpi_bonus_decisions where proposal_id=? and action='APPROVE'",Integer.class,p)).isZero();assertThat(consumer.approved(112,"BONUS-P0")).isEmpty();k.ok("POST",path(p)+"/actions",action,103);
    }
    @Test void payrollShareReservationBlocksPublicationBeforeOwnerIncludingEmptyPopulation()throws Exception {
        var s=k.source(113,"100");k.policy("101",true);var body=k.draft(s,"BONUS-P0","101",null,101);
        try(var c=dataSource.getConnection()){c.setAutoCommit(false);try(var statement=c.createStatement()){statement.execute("lock table kpi_bonus_awards in share mode nowait");}assertThat(k.response("POST","/api/kpi-bonus/proposals",body,101).getStatus()).isEqualTo(409);c.rollback();}
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_awards where employee_id=113",Integer.class)).isZero();k.ok("POST","/api/kpi-bonus/proposals",body,101);
        try(var c=dataSource.getConnection()){c.setAutoCommit(false);try(var statement=c.createStatement()){statement.execute("lock table kpi_bonus_awards in row exclusive mode nowait");try{statement.execute("lock table kpi_bonus_awards in share mode nowait");}catch(java.sql.SQLException impossible){fail("Same connection may promote its own lock");}}
            try(var other=dataSource.getConnection()){other.setAutoCommit(false);try(var statement=other.createStatement()){assertThatThrownBy(()->statement.execute("lock table kpi_bonus_awards in share mode nowait")).isInstanceOf(java.sql.SQLException.class).satisfies(e->assertThat(((java.sql.SQLException)e).getSQLState()).isEqualTo("55P03"));}other.rollback();}c.rollback();}
    }
    @Test void simultaneousPolicyActivationPublishesOnlyOnce()throws Exception {
        long parent=k.policy("101",true);var p=k.get("/api/kpi-bonus/policies/"+parent,0);var body=k.policyBody("BONUS","202",false);body.put("predecessorPolicyId",parent);body.put("predecessorVersion",p.get("version").asText());body.put("effectiveFrom",LocalDate.now(KPIBonusTestSupport.ZONE).withDayOfMonth(1).plusMonths(1).toString());k.ok("POST","/api/kpi-bonus/policy-drafts",body,0);long draft=sql.queryForObject("select max(id) from kpi_bonus_policy_drafts",Long.class);var a=k.policyAction(draft);var b=k.policyAction(draft);
        assertThat(race(()->k.response("POST","/api/kpi-bonus/policy-drafts/"+draft+"/actions",a,0).getStatus(),()->k.response("POST","/api/kpi-bonus/policy-drafts/"+draft+"/actions",b,0).getStatus())).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_policies where code='BONUS' and revision_no=2",Integer.class)).isEqualTo(1);assertThat(sql.queryForObject("select count(*) from kpi_bonus_tiers where policy_id=(select published_policy_id from kpi_bonus_policy_drafts where id=?)",Integer.class,draft)).isEqualTo(6);
    }
}
