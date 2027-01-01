package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.reports.ReportReadAccess;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@org.springframework.context.annotation.Import(KPIBonusTestSupport.Proofs.class)
class KPIInboxApiTests {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;@Autowired org.springframework.jdbc.core.JdbcTemplate sql;
    @Autowired tools.jackson.databind.ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;@Autowired PlatformTransactionManager tx;
    @Autowired javax.sql.DataSource dataSource;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean ReportReadAccess reads;
    KPIBonusTestSupport k;
    @DynamicPropertySource static void schema(DynamicPropertyRegistry p){
        String schema="kpi_inbox_api",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        p.add("spring.datasource.url",()->url);p.add("spring.flyway.url",()->url);p.add("spring.datasource.username",()->"er01_test");p.add("spring.flyway.user",()->"er01_test");p.add("spring.datasource.password",()->"");p.add("spring.flyway.password",()->"");
        p.add("spring.flyway.schemas",()->schema);p.add("spring.flyway.default-schema",()->schema);p.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        p.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);p.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();p.add("app.security.jwt.secret",()->key);p.add("APP_EMPLOYEE_PII_KEY",()->pii);p.add("app.auth.rate-limit.secret",()->rate);p.add("app.auth.test-smtp-port",()->0);
    }
    @BeforeEach void setup(){k=new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,tx);k.reset();}
    JsonNode inbox(long actor)throws Exception{return k.get("/api/my-tasks/kpi",actor);}
    void remove(long role,String code){sql.update("delete from role_permissions where role_id=? and permission_id=(select id from permissions where code=?)",role,code);}
    void role(long account,long role){long grantor=account==101?103:101;sql.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select ?,?,now()-interval '1 day',?,'Explicit independently granted inbox fixture' where not exists(select 1 from account_roles where account_id=? and role_id=?)",account,role,grantor,account,role);}
    long pendingBonus()throws Exception{k.payroll();k.policy("100000000000000000001",true);long p=k.create(k.source(102,"115"),"120000000000000000001",null,101);k.act(p,"SUBMIT",101);return p;}

    @Test @Transactional void managerAssignedTaskRequiresExactReviewerAndNativePermission()throws Exception{
        var s=k.sourceAt(102,"UNDER_MANAGER_REVIEW");var r=inbox(101);assertThat(r.path("assignedCount").asLong()).isEqualTo(1);assertThat(r.path("eligibleCount").asLong()).isZero();
        var item=r.path("items").get(0);assertThat(item.path("sourceId").asString()).isEqualTo(Long.toString(s.review()));assertThat(item.path("kind").asString()).isEqualTo("MANAGER_REVIEW");assertThat(item.path("category").asString()).isEqualTo("ASSIGNED");
        assertThat(inbox(104).path("total").asLong()).isZero();remove(101,"kpi.review");assertThat(k.response("GET","/api/my-tasks/kpi",null,101).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void hrApprovalIsEligibleForMultipleIndependentApproversNotAssigned()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");for(long actor:List.of(103L,106L)){var r=inbox(actor);assertThat(r.path("eligibleCount").asLong()).isEqualTo(1);assertThat(r.path("assignedCount").asLong()).isZero();assertThat(r.path("items").get(0).path("kind").asString()).isEqualTo("HR_APPROVAL");assertThat(r.path("items").get(0).path("category").asString()).isEqualTo("ELIGIBLE");}
    }
    @Test @Transactional void reviewerAndSubjectCannotBecomeHrApproverEvenWithGrants()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");k.grant(101,"kpi.approve");role(102,102);assertThat(inbox(101).path("total").asLong()).isZero();assertThat(inbox(102).path("total").asLong()).isZero();
    }
    @Test @Transactional void bonusPendingIsEligibleForManyButNeverItsProposerOrSubject()throws Exception{
        long p=pendingBonus();for(long actor:List.of(103L,106L)){var r=inbox(actor);assertThat(r.path("eligibleCount").asLong()).isEqualTo(1);assertThat(r.path("items").get(0).path("sourceId").asString()).isEqualTo(Long.toString(p));assertThat(r.path("items").get(0).path("kind").asString()).isEqualTo("BONUS_APPROVAL");}
        k.grant(101,"kpi.bonus_approve");role(102,102);assertThat(inbox(101).path("total").asLong()).isZero();assertThat(inbox(102).path("total").asLong()).isZero();
    }
    @Test @Transactional void nativeHrReturnRemovesTaskForOtherApproversAndRejectsStaleDecision()throws Exception{
        var s=k.sourceAt(102,"PENDING_APPROVAL");String version=k.get("/api/kpi-reviews/"+s.review(),103).path("version").asString();
        var body=Map.of("version",version,"action","RETURN_FOR_REVISION","reason","Independent return","idempotencyKey",UUID.randomUUID().toString());
        k.ok("POST","/api/kpi-reviews/"+s.review()+"/actions",body,103);assertThat(inbox(106).path("total").asLong()).isZero();
        assertThat(k.response("POST","/api/kpi-reviews/"+s.review()+"/actions",Map.of("version",version,"action","RETURN_FOR_REVISION","reason","Stale second decision","idempotencyKey",UUID.randomUUID().toString()),106).getStatus()).isEqualTo(409);
    }
    @Test @Transactional void nativeBonusRejectRemovesPendingForAllAndNoGenericWriterExists()throws Exception{
        long p=pendingBonus();var stale=k.action(p,"REJECT");k.act(p,"REJECT",103);assertThat(inbox(106).path("total").asLong()).isZero();assertThat(k.response("POST","/api/kpi-bonus/proposals/"+p+"/actions",stale,106).getStatus()).isEqualTo(409);
        assertThat(k.response("POST","/api/my-tasks/kpi",Map.of("action","APPROVE"),106).getStatus()).isEqualTo(405);
    }
    @Test @Transactional void protectedReadAndProtectedActionAreBothRequiredBeforeCounts()throws Exception{
        k.sourceAt(105,"PENDING_APPROVAL");k.grant(101,"kpi.approve");assertThat(inbox(101).path("total").asLong()).isZero();
        k.grant(101,"kpi.view_protected");assertThat(inbox(101).path("total").asLong()).isZero();k.grant(101,"kpi.update_protected");assertThat(inbox(101).path("total").asLong()).isEqualTo(1);
    }
    @Test @Transactional void actionCannotBorrowOrganizationScopeFromReadGrant()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");sql.update("update roles set default_scope='TEAM' where id=102");
        sql.update("insert into roles(id,code,name,default_scope) values(998,'KPI_INBOX_READ','Read only','ORGANIZATION')");k.grant(998,"kpi.view","kpi.view_protected");role(103,998);
        assertThat(inbox(103).path("total").asLong()).isZero();k.grant(998,"kpi.approve","kpi.update_protected");assertThat(inbox(103).path("total").asLong()).isEqualTo(1);
    }
    @Test @Transactional void grantsRevokedDuringReadFailBeforeProjectionIsReturned()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");doAnswer(i->{remove(102,"kpi.approve");return i.callRealMethod();}).when(reads).close(any(),any());
        var r=k.response("GET","/api/my-tasks/kpi",null,103);assertThat(r.getStatus()).isEqualTo(403);assertThat(r.getContentAsString()).doesNotContain("employeeCode","items","pendingCount");
    }
    @Test @Transactional void liveRevokedSessionOrDisabledAccountDoesNotKeepInboxAccess()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");String token=k.token(103);sql.update("update user_accounts set status='LOCKED' where id=103");
        var r=mvc.perform(get("/api/my-tasks/kpi").header("Authorization","Bearer "+token)).andReturn().getResponse();assertThat(r.getStatus()).isIn(401,403);assertThat(r.getContentAsString()).doesNotContain("employeeCode","pendingCount");
    }
    @Test @Transactional void authorizedSummaryPrecedesSearchFilterPaginationAndHugeOffsetsAreEmpty()throws Exception{
        k.sourceAt(102,"PENDING_APPROVAL");var second=k.sourceAt(107,"PENDING_APPROVAL");
        assertThat(sql.queryForObject("select reviewer_id from performance_review_versions where id=?",Long.class,second.review())).isEqualTo(103L);
        assertThat(inbox(103).path("total").asLong()).isEqualTo(1); // Its own review is correctly excluded by SoD.
        var all=inbox(106);assertThat(all.path("total").asLong()).isEqualTo(2);
        var page=k.get("/api/my-tasks/kpi?size=1&page=1",106);assertThat(page.path("items")).hasSize(1);assertThat(page.path("pendingCount").asLong()).isEqualTo(2);
        assertThat(k.get("/api/my-tasks/kpi?size=100&page=2147483647",106).path("items")).isEmpty();
        assertThat(k.get("/api/my-tasks/kpi?search=NoSuchVisibleEmployee",106).path("total").asLong()).isZero();
    }
    @Test @Transactional void unauthorizedKindSelfOrGenericWorkflowGrantNeverOpensKpiInbox()throws Exception{
        remove(101,"kpi.review");k.grant(101,"workflow.approve");assertThat(k.response("GET","/api/my-tasks/kpi?search=SECRET",null,101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.review");sql.update("update roles set default_scope='SELF' where id=101");assertThat(k.response("GET","/api/my-tasks/kpi",null,101).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void minimalProjectionHasNoMoneyPrivateAssessmentOrWorkflowSideEffects()throws Exception{
        pendingBonus();long events=sql.queryForObject("select count(*) from audit_logs",Long.class),tasks=sql.queryForObject("select count(*) from workflow_requests",Long.class);
        var r=k.response("GET","/api/my-tasks/kpi",null,103);assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(r.getContentAsString()).doesNotContain("amount","120000000000000000001","finalScore","comment","assessment","rating","evidence","authorization_snapshot");
        assertThat(sql.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(events);assertThat(sql.queryForObject("select count(*) from workflow_requests",Long.class)).isEqualTo(tasks);
    }
    @Test @Transactional void invalidFiltersAndUnsupportedKindAreNotSilentEmptySuccess()throws Exception{
        assertThat(k.response("GET","/api/my-tasks/kpi?kind=ALL",null,103).getStatus()).isEqualTo(400);
        assertThat(k.response("GET","/api/my-tasks/kpi?size=101",null,103).getStatus()).isEqualTo(400);
        assertThat(k.response("GET","/api/my-tasks/kpi?kind=HR_APPROVAL",null,101).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void existingDev2InboxKeepsItsOwnReadActionPermissionsAndEmptyProjection()throws Exception{
        assertThat(k.response("GET","/api/my-tasks/work",null,101).getStatus()).isEqualTo(403);
        k.grant(101,"attendance.view","attendance.approve_missing_request","leave.view","leave.approve_hr","overtime.view","overtime.approve");
        var r=k.get("/api/my-tasks/work",101);assertThat(r.path("items")).isEmpty();assertThat(r.path("pendingCount").asLong()).isZero();
        assertThat(r.toString()).doesNotContain("MANAGER_REVIEW","BONUS_APPROVAL");
    }
    @Test @Transactional void personnelAndLife07RemainSeparateTypedInboxes()throws Exception{
        k.grant(101,"employee.view","lifecycle.view","personnel_change.decide_minor");
        assertThat(k.get("/api/personnel-changes/my-tasks",101).path("items")).isEmpty();
        sql.update("insert into roles(id,code,name,default_scope) values(998,'LIFE_INBOX_SELF','Own task reader','SELF')");k.grant(998,"lifecycle_task.view_self");role(101,998);
        var own=k.get("/api/lifecycle-tasks/me",101);assertThat(own.path("items")).isEmpty();assertThat(own.toString()).doesNotContain("MANAGER_REVIEW","BONUS_APPROVAL");
    }
    @Test void nativeWriterReservationCannotPassAnInFlightInboxRead()throws Exception{
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();String reader=k.token(103);
        doAnswer(i->{entered.countDown();if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Isolated inbox latch timeout");return i.callRealMethod();}).when(reads).close(any(),any());
        var response=pool.submit(()->mvc.perform(get("/api/my-tasks/kpi").header("Authorization","Bearer "+reader)).andReturn().getResponse().getStatus());
        try{
            assertThat(entered.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try(var c=dataSource.getConnection();var q=c.createStatement()){
                c.setAutoCommit(false);try{assertThatExceptionOfType(java.sql.SQLException.class).isThrownBy(()->q.executeQuery("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update nowait")).satisfies(e->assertThat(e.getSQLState()).isEqualTo("55P03"));}finally{c.rollback();}
            }
        }finally{release.countDown();pool.shutdown();}
        assertThat(response.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
    }
}
