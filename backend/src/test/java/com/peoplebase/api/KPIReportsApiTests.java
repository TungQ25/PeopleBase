package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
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

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@org.springframework.context.annotation.Import(KPIBonusTestSupport.Proofs.class)
class KPIReportsApiTests {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;@Autowired org.springframework.jdbc.core.JdbcTemplate sql;
    @Autowired tools.jackson.databind.ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;@Autowired PlatformTransactionManager tx;
    KPIBonusTestSupport k;
    @DynamicPropertySource static void schema(DynamicPropertyRegistry p) {
        String schema="kpi_reports_api",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        p.add("spring.datasource.url",()->url);p.add("spring.flyway.url",()->url);p.add("spring.datasource.username",()->"er01_test");p.add("spring.flyway.user",()->"er01_test");p.add("spring.datasource.password",()->"");p.add("spring.flyway.password",()->"");
        p.add("spring.flyway.schemas",()->schema);p.add("spring.flyway.default-schema",()->schema);p.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        p.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);p.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();p.add("app.security.jwt.secret",()->key);p.add("APP_EMPLOYEE_PII_KEY",()->pii);p.add("app.auth.rate-limit.secret",()->rate);p.add("app.auth.test-smtp-port",()->0);
    }
    @BeforeEach void setup(){k=new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,tx);k.reset();k.grant(101,"kpi.view_report");k.grant(102,"kpi.view_report");}
    private JsonNode report(long cycle,String section,long actor)throws Exception{return k.get("/api/reports/kpi?cycleId="+cycle+"&section="+section,actor);}
    private void remove(long role,String code){sql.update("delete from role_permissions where role_id=? and permission_id=(select id from permissions where code=?)",role,code);}
    @Test @Transactional void reportAccessIsIndependentFromSourceViewAndSelfNeverOpensTheReport()throws Exception {
        remove(101,"kpi.view_report");assertThat(k.response("GET","/api/reports/kpi/cycles",null,101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.view_report");remove(101,"kpi.view");assertThat(k.response("GET","/api/reports/kpi/cycles",null,101).getStatus()).isEqualTo(403);
        k.grant(101,"kpi.view");sql.update("update roles set default_scope='SELF' where id=101");assertThat(k.response("GET","/api/reports/kpi/cycles",null,101).getStatus()).isEqualTo(403);
    }
    @Test @Transactional void cycleOverviewHasBoundedPaginationAndNoFakeEligibilityDenominator()throws Exception {
        var source=k.source(102,"115");var cycles=k.get("/api/reports/kpi/cycles?size=1",101);assertThat(cycles.path("total").asLong()).isEqualTo(1);
        assertThat(cycles.path("items").get(0).path("scoringPolicyId").asString()).isEqualTo("1");
        var assignments=report(source.cycle(),"ASSIGNMENTS",101);assertThat(assignments.path("summary").path("assignedEmployees").asLong()).isEqualTo(1);
        assertThat(assignments.path("summary").path("activeAssignedEmployees").asLong()).isEqualTo(1);
        assertThat(assignments.path("availability").path("eligiblePopulationDenominator").asString()).isEqualTo("NOT_INFERRED_FROM_ASSIGNMENT_ROWS");
    }
    @Test @Transactional void nativeDraftWithoutRevisionRemainsAnAuthorizedHeaderWithUnavailableTermsNotFakeZeroOrVersion()throws Exception {
        long cycle=sql.queryForObject("insert into performance_cycles(code,start_date,scoring_policy_id,rating_policy_id,created_by_id) values('NO_REVISION_SOURCE',?,1,1,101) returning id",Long.class,java.time.LocalDate.now(KPIBonusTestSupport.ZONE).withDayOfMonth(1));
        sql.update("insert into employee_kpi_assignments(employee_id,cycle_id,kpi_code,created_by_id) values(107,?,'DRAFT_WITHOUT_REVISION',101)",cycle);
        var r=report(cycle,"ASSIGNMENTS",101);assertThat(r.path("summary").path("assignedEmployees").asLong()).isEqualTo(1);assertThat(r.path("summary").path("unavailableRevisions").asLong()).isEqualTo(1);
        assertThat(r.path("items").get(0).path("revision").isNull()).isTrue();assertThat(r.path("items").get(0).path("weight").isNull()).isTrue();assertThat(r.path("items").get(0).path("revisionState").asString()).isEqualTo("UNAVAILABLE");
    }
    @Test @Transactional void officialResultsUseCurrentLockedPointerAndKeepAssessmentRevisionPolicyDecisionLineage()throws Exception {
        var source=k.source(102,"115");var result=report(source.cycle(),"RESULTS",101);assertThat(result.path("summary").path("officialResults").asLong()).isEqualTo(1);
        var row=result.path("items").get(0);assertThat(row.path("reviewVersionId").asString()).isEqualTo(Long.toString(source.review()));assertThat(row.path("rating").asString()).isEqualTo("A");
        assertThat(row.path("finalScore").asString()).isEqualTo("115");assertThat(row.path("resultSources")).hasSize(1);assertThat(row.path("resultSources").get(0).path("assignmentId").asString()).isEqualTo(Long.toString(source.assignment()));
        assertThat(row.path("approvalDecisionId").asString()).isNotBlank();assertThat(row.toString()).doesNotContain("reviewer_comment","self_comment","evidence","authorization_snapshot");
        sql.update("insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,status,created_by_id,revision_reason) select review_id,2,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,'DRAFT',103,'Unpublished correction' from performance_review_versions where id=?",source.review());
        sql.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) select 'PerformanceReview',v.id,'CREATE_VERSION',103,'member103',jsonb_build_object('sourceAssignments',jsonb_build_array(to_jsonb(r))),'Correction scope snapshot',clock_timestamp() at time zone 'UTC' from performance_review_versions v join kpi_assignment_revisions r on r.assignment_id=? and r.revision_no=1 where v.employee_id=102 and v.cycle_id=? and v.version_no=2",source.assignment(),source.cycle());
        assertThat(report(source.cycle(),"REVIEWS",101).path("summary").path("statuses").path("DRAFT").asLong()).isEqualTo(1);
        assertThat(report(source.cycle(),"RESULTS",101).path("items").get(0).path("reviewVersionId").asString()).isEqualTo(Long.toString(source.review()));
    }
    @Test @Transactional void approvedButNotLockedReviewAndReportedProgressNeverBecomeOfficialResults()throws Exception {
        var source=k.source(102,"115",false);
        assertThat(report(source.cycle(),"REVIEWS",101).path("summary").path("statuses").path("APPROVED").asLong()).isEqualTo(1);
        var r=report(source.cycle(),"RESULTS",101);assertThat(r.path("total").asLong()).isZero();
        assertThat(r.toString()).doesNotContain("reported_actual","verified_actual");
    }
    @Test @Transactional void bonusStatusesDoNotImplyMoneyPermissionPostingOrPayment()throws Exception {
        k.payroll();k.policy("100000000000000000001",true);var source=k.source(102,"115");long proposal=k.create(source,"120000000000000000001",null,101);
        k.act(proposal,"SUBMIT",101);k.act(proposal,"APPROVE",103);remove(101,"kpi.bonus_view");
        var r=report(source.cycle(),"BONUS",101);assertThat(r.path("summary").path("approvedAwards").asLong()).isEqualTo(1);assertThat(r.path("summary").path("approvedAmount").isNull()).isTrue();
        var item=r.path("items").get(0);assertThat(item.path("status").asString()).isEqualTo("APPROVED");assertThat(item.path("approvedAmount").isNull()).isTrue();assertThat(item.path("calculatedAmount").isNull()).isTrue();assertThat(item.path("amountState").asString()).isEqualTo("FORBIDDEN");
        k.grant(101,"kpi.bonus_view");var money=report(source.cycle(),"BONUS",101);assertThat(money.path("summary").path("approvedAmountState").asString()).isEqualTo("AVAILABLE");
        assertThat(money.path("summary").path("approvedAmount").asString()).isEqualTo("120000000000000000001");assertThat(money.path("availability").path("postingPayment").asString()).isEqualTo("NOT_INFERRED_FROM_APPROVAL");
    }
    @Test @Transactional void sourceScopeCannotBeBorrowedFromTheOtherPermission()throws Exception {
        var source=k.source(111,"115");sql.update("update roles set default_scope='TEAM' where id=101");
        sql.update("insert into roles(id,code,name,default_scope) values(998,'REPORT_SOURCE_ONLY','Source reader only','ORGANIZATION')");k.grant(998,"kpi.view");
        sql.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) values(101,998,now()-interval '1 day',103,'Independent source-view grant')");
        var denied=k.response("GET","/api/reports/kpi?cycleId="+source.cycle()+"&section=ASSIGNMENTS",null,101);assertThat(denied.getStatus()).isEqualTo(404);assertThat(denied.getContentAsString()).doesNotContain("Member111","total");
        sql.update("update roles set default_scope='ORGANIZATION' where id=101");
        assertThat(report(source.cycle(),"RESULTS",101).path("total").asLong()).isEqualTo(1);
    }
    @Test @Transactional void protectedSourceRequiresProtectedPermissionBeforeAnyResultCount()throws Exception {
        var source=k.source(105,"115");assertThat(report(source.cycle(),"RESULTS",101).path("total").asLong()).isZero();
        k.grant(101,"kpi.view_protected");assertThat(report(source.cycle(),"RESULTS",101).path("total").asLong()).isEqualTo(1);
    }
    @Test @Transactional void paginationSummariesInvalidSectionsAndEmptyResultsHaveNoSourceEffects()throws Exception {
        var source=k.source(102,"115");long audit=sql.queryForObject("select count(*) from audit_logs",Long.class);
        var r=report(source.cycle(),"RESULTS",101);var page=k.get("/api/reports/kpi?cycleId="+source.cycle()+"&section=RESULTS&page=1&size=1",101);assertThat(page.path("items")).isEmpty();assertThat(page.path("summary")).isEqualTo(r.path("summary"));
        assertThat(k.response("GET","/api/reports/kpi?cycleId="+source.cycle()+"&section=FAKE",null,101).getStatus()).isEqualTo(400);
        assertThat(k.response("GET","/api/reports/kpi?cycleId="+source.cycle()+"&section=RESULTS&status=APPROVED",null,101).getStatus()).isEqualTo(400);
        assertThat(sql.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(audit);
    }
}
