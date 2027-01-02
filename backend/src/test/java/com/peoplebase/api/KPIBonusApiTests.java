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
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@Import(KPIBonusTestSupport.Proofs.class)
class KPIBonusApiTests {
    @Autowired MockMvc mvc;@Autowired JdbcTemplate sql;@Autowired ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;@Autowired PlatformTransactionManager tx;
    @Autowired PayrollKpiBonusSourceStore consumer;
    KPIBonusTestSupport k;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        String schema="kpi_bonus_api",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    @BeforeEach void setup(){k=new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,tx);k.reset();k.payroll();}
    String path(long id){return "/api/kpi-bonus/proposals/"+id;}
    int action(long id,String action,long actor)throws Exception {return k.response("POST",path(id)+"/actions",k.action(id,action),actor).getStatus();}
    void remove(long role,String permission){sql.update("delete from role_permissions where role_id=? and permission_id=(select id from permissions where code=?)",role,permission);}
    long count(String table){return sql.queryForObject("select count(*) from "+table,Long.class);}
    @Test @Transactional void catalogSeparatesFinancialViewAndNeverSeedsDefaultGrants()throws Exception {
        var codes=List.of("kpi.bonus_view","kpi.bonus_create","kpi.bonus_approve","kpi.bonus_policy_manage");
        for(String code:codes)assertThat(sql.queryForObject("select count(*) from permissions where active and code=?",Integer.class,code)).isEqualTo(1);
        assertThat(sql.queryForObject("select count(*) from management_level_permissions x join permissions p on p.id=x.permission_id where p.code like 'kpi.bonus%'",Integer.class)).isZero();
        remove(101,"kpi.bonus_view");assertThat(k.response("GET","/api/kpi-bonus/cycles",null,101).getStatus()).isEqualTo(403);
        assertThat(k.response("GET","/api/kpi-bonus/policies",null,101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.bonus_view");sql.update("update roles set default_scope='SELF' where id=101");assertThat(k.response("GET","/api/kpi-bonus/cycles",null,101).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void policyDraftIsIsolatedUntilExactSignedActivationAndRetry()throws Exception {
        var body=k.policyBody("EXPLICIT_BASE","101",true);k.ok("POST","/api/kpi-bonus/policy-drafts",body,0);k.ok("POST","/api/kpi-bonus/policy-drafts",body,0);
        assertThat(count("kpi_bonus_policy_drafts")).isEqualTo(1);assertThat(count("kpi_bonus_policies")).isZero();assertThat(count("kpi_bonus_tier_drafts")).isEqualTo(6);
        long id=sql.queryForObject("select id from kpi_bonus_policy_drafts",Long.class);var request=k.policyAction(id);k.ok("POST","/api/kpi-bonus/policy-drafts/"+id+"/actions",request,0);k.ok("POST","/api/kpi-bonus/policy-drafts/"+id+"/actions",request,0);
        assertThat(count("kpi_bonus_policies")).isEqualTo(1);assertThat(count("kpi_bonus_tiers")).isEqualTo(6);
        assertThat(sql.queryForObject("select base_bonus_amount::text from kpi_bonus_policies",String.class)).isEqualTo("101");
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='KPIBonusPolicyDraft' and action='ACTIVATE' and after_data->'grant'->>'source'='SYSTEM_OWNER'",Integer.class)).isEqualTo(1);
        body.put("version",k.get("/api/kpi-bonus/policy-drafts/"+id,0).get("version").asText());body.put("idempotencyKey",UUID.randomUUID().toString());body.put("baseBonusAmount","102");assertThat(k.response("PUT","/api/kpi-bonus/policy-drafts/"+id,body,0).getStatus()).isEqualTo(409);
    }
    @Test @Transactional void policyNeedsOrganizationAndRejectsGapNullTierUnknownFieldsAndFractionalBase()throws Exception {
        var body=k.policyBody("NO_DEFAULT","101",false);assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.bonus_policy_manage");sql.update("update roles set default_scope='TEAM' where id=101");assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,101).getStatus()).isEqualTo(403);
        body.put("baseBonusAmount","101.5");assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,0).getStatus()).isEqualTo(400);body.put("baseBonusAmount","101");
        body.put("approvedBy",101);assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,0).getStatus()).isEqualTo(400);body.remove("approvedBy");
        var tiers=new ArrayList<>((List<?>)body.get("tiers"));tiers.set(0,null);body.put("tiers",tiers);assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,0).getStatus()).isEqualTo(400);
        body=k.policyBody("GAP","101",false);@SuppressWarnings("unchecked") var invalid=(List<Map<String,Object>>)body.get("tiers");invalid.stream().filter(t->t.get("rating").equals("E")).findFirst().orElseThrow().put("scoreSpan","[0,70)");assertThat(k.response("POST","/api/kpi-bonus/policy-drafts",body,0).getStatus()).isEqualTo(409);
        assertThat(count("kpi_bonus_policies")).isZero();
    }
    @Test @Transactional void missingPolicyRecordsOnlyBonusIssueAndNeverChangesLockedReviewOrInventsZero()throws Exception {
        var s=k.source(102,"100");String before=k.get("/api/kpi-reviews/"+s.review(),0).get("version").asText();
        var result=k.preview(s,"BONUS-P0",101);assertThat(result.get("ready").asBoolean()).isFalse();assertThat(result.get("calculatedAmount").isNull()).isTrue();assertThat(result.get("blockers").toString()).contains("MISSING_BONUS_POLICY");
        k.preview(s,"BONUS-P0",101);assertThat(sql.queryForObject("select count(*) from performance_issues where code='BONUS_POLICY_CONFLICT' and resolved_at is null",Integer.class)).isEqualTo(1);
        assertThat(k.get("/api/kpi-reviews/"+s.review(),0).get("version").asText()).isEqualTo(before);assertThat(count("kpi_bonus_awards")).isZero();
        k.policy("101",false);assertThat(k.preview(s,"BONUS-P0",101).get("ready").asBoolean()).isTrue();assertThat(sql.queryForObject("select count(*) from performance_issues where code='BONUS_POLICY_CONFLICT' and resolved_at is null",Integer.class)).isZero();
    }
    @Test @Transactional void independentAmountsRoundVndButIsolatedProofCannotEmitNativeSource()throws Exception {
        var s=k.source(102,"80");k.policy("101",false);var quote=k.preview(s,"BONUS-P0",101);assertThat(quote.get("calculatedAmount").asText()).isEqualTo("51");
        long p=k.create(s,"99999999999999999999999","Explicit unbounded proposal",101);assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();
        k.act(p,"SUBMIT",101);assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();k.act(p,"APPROVE",103);
        var row=k.get(path(p),0);assertThat(row.get("calculated_amount").asText()).isEqualTo("51");assertThat(row.get("proposed_amount").asText()).isEqualTo("99999999999999999999999");assertThat(row.get("approved_amount").asText()).isEqualTo("99999999999999999999999");
        assertThat(row.has("idempotency_key")).isFalse();assertThat(row.has("eligibility_asset_id")).isFalse();
        // This suite deliberately installs isolated adapters. V78 must not publish their proof
        // as native Payroll provenance; the real A/B/C suite checks the positive consumer path.
        assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();assertThat(sql.queryForObject("select kpi_native_bonus_source_valid(?)",Boolean.class,p)).isFalse();
        assertThat(count("payroll_earning_claims")).isZero();assertThat(count("payroll_source_references")).isZero();assertThat(count("payroll_runs")).isZero();
    }
    @Test @Transactional void adjustmentNeedsReasonAndClientCannotSetApprovalOrScore()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);var body=k.draft(s,"BONUS-P0","102",null,101);
        assertThat(k.response("POST","/api/kpi-bonus/proposals",body,101).getStatus()).isEqualTo(400);assertThat(count("kpi_bonus_awards")).isZero();
        body.put("adjustmentReason","Approved C&B explanation");body.put("approvedAmount","102");assertThat(k.response("POST","/api/kpi-bonus/proposals",body,101).getStatus()).isEqualTo(400);body.remove("approvedAmount");
        body.put("finalScore","150");assertThat(k.response("POST","/api/kpi-bonus/proposals",body,101).getStatus()).isEqualTo(400);assertThat(count("kpi_bonus_proposals")).isZero();
    }
    @Test @Transactional void sameSubjectProposerAndOwnerCannotApproveEvenWithPermission()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);
        k.grant(101,"kpi.bonus_approve");assertThat(action(p,"APPROVE",101)).isEqualTo(403);assertThat(action(p,"APPROVE",0)).isEqualTo(403);
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,102,now()-interval '1 day',now()+interval '1 day',101,'Anti-self fixture')");assertThat(action(p,"APPROVE",102)).isEqualTo(403);
        assertThat(k.response("GET",path(p),null,102).getStatus()).isEqualTo(404);assertThat(sql.queryForObject("select approved_amount is null from kpi_bonus_proposals where id=?",Boolean.class,p)).isTrue();
    }
    @Test @Transactional void sourceAndPayoutProofsFailClosedWithoutCreatingAwardOrDecision()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);var input=Map.of("reviewVersionId",s.review(),"payoutPeriodCode","BONUS-P0");
        KPIBonusTestSupport.reviewReady=false;var unavailable=k.response("POST","/api/kpi-bonus/previews",input,101);assertThat(unavailable.getStatus()).isEqualTo(503);assertThat(json.readTree(unavailable.getContentAsByteArray()).get("path").asText()).isEqualTo("/api/kpi-bonus/previews");
        KPIBonusTestSupport.reviewReady=true;KPIBonusTestSupport.badReview=true;assertThat(k.response("POST","/api/kpi-bonus/previews",input,101).getStatus()).isEqualTo(409);KPIBonusTestSupport.badReview=false;
        KPIBonusTestSupport.payoutReady=false;assertThat(k.response("POST","/api/kpi-bonus/previews",input,101).getStatus()).isEqualTo(503);KPIBonusTestSupport.payoutReady=true;
        for(int mode=0;mode<4;mode++){KPIBonusTestSupport.badPayout=mode==0;KPIBonusTestSupport.eligible=mode!=1;KPIBonusTestSupport.claimed=mode==2;KPIBonusTestSupport.frozen=mode==3;assertThat(k.response("POST","/api/kpi-bonus/previews",input,101).getStatus()).isEqualTo(409);}
        assertThat(count("kpi_bonus_awards")).isZero();assertThat(count("kpi_bonus_decisions")).isZero();
    }
    @Test @Transactional void narrowScopeAndGrantExpiryDoNotBorrowReviewOrOrganizationAccess()throws Exception {
        var s=k.source(108,"100");k.policy("101",false);long p=k.create(s,"101",null,101);
        sql.update("update roles set default_scope='TEAM' where id=101");assertThat(k.response("GET",path(p),null,101).getStatus()).isEqualTo(404);assertThat(k.get("/api/kpi-bonus/proposals",101).get("total").asInt()).isZero();
        sql.update("update roles set default_scope='ORGANIZATION' where id=101");remove(101,"kpi.bonus_create");assertThat(action(p,"SUBMIT",101)).isEqualTo(403);k.grant(101,"kpi.bonus_create");
        sql.update("update account_roles set valid_to=now()-interval '1 second' where account_id=101 and role_id=101");assertThat(action(p,"SUBMIT",101)).isEqualTo(403);
        assertThat(sql.queryForObject("select status from kpi_bonus_proposals where id=?",String.class,p)).isEqualTo("DRAFT");
    }
    @Test @Transactional void protectedTargetNeedsDedicatedReadAndWriteOverrideAtBothSteps()throws Exception {
        var s=k.source(105,"100");k.policy("101",false);assertThat(k.get("/api/kpi-bonus/reviews?cycleId="+s.cycle(),101).get("total").asInt()).isZero();
        k.grant(101,"kpi.view_protected");assertThat(k.response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",s.review(),"payoutPeriodCode","BONUS-P0"),101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.update_protected");long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);remove(102,"kpi.update_protected");
        assertThat(action(p,"APPROVE",103)).isEqualTo(403);k.grant(102,"kpi.update_protected");k.act(p,"APPROVE",103);
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_decisions where proposal_id=? and action='APPROVE' and protected_permission_id is not null and authorization_snapshot->'protectedGrant' is not null",Integer.class,p)).isEqualTo(1);
    }
    @Test @Transactional void returnedProposalUsesNewVersionAndMayMoveToExplicitNewPayoutPeriod()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);k.act(p,"REQUEST_REVISION",103);
        var old=sql.queryForObject("select to_jsonb(p)::text from kpi_bonus_proposals p where id=?",String.class,p);
        k.grant(103,"kpi.bonus_create","kpi.bonus_view");var body=k.draft(s,"BONUS-P1","102","Explicit C&B revised amount",106);body.put("version",k.get(path(p),0).get("version").asText());
        k.ok("POST",path(p)+"/revisions",body,106);k.ok("POST",path(p)+"/revisions",body,106);
        long next=sql.queryForObject("select max(id) from kpi_bonus_proposals",Long.class);assertThat(next).isNotEqualTo(p);assertThat(sql.queryForObject("select created_by_id from kpi_bonus_proposals where id=?",Long.class,next)).isEqualTo(106);
        k.act(next,"SUBMIT",106);k.act(next,"APPROVE",103);assertThat(sql.queryForObject("select current_approved_version_no from kpi_bonus_awards",Integer.class)).isEqualTo(2);
        assertThat(sql.queryForObject("select to_jsonb(p)::text from kpi_bonus_proposals p where id=?",String.class,p)).isEqualTo(old);assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();assertThat(consumer.approved(102,"BONUS-P1")).isEmpty();assertThat(k.get(path(next),0).get("approved_amount").asText()).isEqualTo("102");
    }
    @Test @Transactional void rejectedAndCancelledVersionsCannotBeReopenedOrApprovedInPlace()throws Exception {
        var s=k.source(102,"100");k.policy("101",true);long p=k.create(s,"101",null,101);k.act(p,"CANCEL",101);assertThat(action(p,"SUBMIT",101)).isEqualTo(409);
        var body=k.draft(s,"BONUS-P0","101",null,101);body.put("version",k.get(path(p),0).get("version").asText());k.ok("POST",path(p)+"/revisions",body,101);long next=sql.queryForObject("select max(id) from kpi_bonus_proposals",Long.class);
        k.act(next,"SUBMIT",101);k.act(next,"REJECT",103);assertThat(action(next,"APPROVE",103)).isEqualTo(409);assertThat(count("kpi_bonus_awards")).isEqualTo(1);assertThat(sql.queryForObject("select current_approved_version_no is null from kpi_bonus_awards",Boolean.class)).isTrue();
    }
    @Test @Transactional void draftCancellationRequiresPolicyAndNoApprovedCorrectionIsExposed()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);long p=k.create(s,"101",null,101);assertThat(action(p,"CANCEL",101)).isEqualTo(409);k.act(p,"SUBMIT",101);k.act(p,"APPROVE",103);
        var body=k.draft(s,"BONUS-P0","102","Correction must stay closed",101);body.put("version",k.get(path(p),0).get("version").asText());assertThat(k.response("POST",path(p)+"/revisions",body,101).getStatus()).isEqualTo(409);
        assertThat(k.get(path(p),0).get("actions").size()).isZero();assertThat(count("kpi_bonus_proposals")).isEqualTo(1);
    }
    @Test @Transactional void exactIdempotencyRejectsAmountAndActorChangesAndStaleDraftToken()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);var body=k.draft(s,"BONUS-P0","9007199254740993","Exact whole VND",101);k.ok("POST","/api/kpi-bonus/proposals",body,101);k.ok("POST","/api/kpi-bonus/proposals",body,101);
        body.put("proposedAmount","9007199254740992");assertThat(k.response("POST","/api/kpi-bonus/proposals",body,101).getStatus()).isEqualTo(409);
        long p=sql.queryForObject("select id from kpi_bonus_proposals",Long.class);var stale=k.action(p,"SUBMIT");var edit=k.draft(s,"BONUS-P0","101",null,101);edit.put("version",k.get(path(p),0).get("version").asText());k.ok("PUT",path(p),edit,101);
        assertThat(k.response("POST",path(p)+"/actions",stale,101).getStatus()).isEqualTo(409);assertThat(count("kpi_bonus_decisions")).isZero();
    }
    @Test @Transactional void resignedAndNonRegularSubjectsDoNotBecomePayrollEarnings()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);sql.update("update employees set employee_type_id=(select id from employee_types where code='PART_TIME') where id=102");
        assertThat(k.response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",s.review(),"payoutPeriodCode","BONUS-P0"),101).getStatus()).isEqualTo(409);assertThat(count("kpi_bonus_awards")).isZero();
    }
    @Test @Transactional void activeSubjectWithoutAccountCanHaveVerifiedBonusButNoSelfEndpoint()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);sql.update("delete from user_accounts where id=102");long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);k.act(p,"APPROVE",103);
        assertThat(k.get(path(p),0).get("status").asText()).isEqualTo("APPROVED");assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();assertThat(k.response("GET","/api/my-performance/bonus",null,101).getStatus()).isIn(404,405);
    }
    @Test @Transactional void firstInputLockRemainsCutoffAfterReopenAndApprovalDoesNotRetarget()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);long p=k.create(s,"101",null,101);k.act(p,"SUBMIT",101);
        long period=sql.queryForObject("select id from payroll_periods where code='BONUS-P0'",Long.class);
        long snapshot=sql.queryForObject("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,801,801,801,101) returning id",Long.class,period);
        sql.update("update payroll_source_snapshots set sealed_by_id=101,sealed_at=clock_timestamp() where id=?",snapshot);sql.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot,period);
        var first=sql.queryForObject("select first_input_locked_at from payroll_periods where id=?",java.sql.Timestamp.class,period);assertThat(first).isNotNull();assertThat(action(p,"APPROVE",103)).isEqualTo(409);
        sql.update("update payroll_periods set status='OPEN',input_snapshot_id=null where id=?",period);assertThat(sql.queryForObject("select first_input_locked_at from payroll_periods where id=?",java.sql.Timestamp.class,period)).isEqualTo(first);assertThat(action(p,"APPROVE",103)).isEqualTo(409);
        assertThat(sql.queryForObject("select payout_period_code from kpi_bonus_proposals where id=?",String.class,p)).isEqualTo("BONUS-P0");assertThat(consumer.approved(102,"BONUS-P0")).isEmpty();
    }
    @Test @Transactional void resignedAndTerminationBeforePayoutFailClosedEvenWithPositiveTestGateway()throws Exception {
        var s=k.source(102,"100");k.policy("101",false);sql.update("update employees set status='RESIGNED',termination_date=current_date where id=102");
        assertThat(k.response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",s.review(),"payoutPeriodCode","BONUS-P0"),101).getStatus()).isEqualTo(409);assertThat(count("kpi_bonus_awards")).isZero();
    }
}
