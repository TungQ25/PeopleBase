package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.performance.service.*;
import com.peoplebase.api.payroll.service.NativeKPIBonusPayoutGateway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;

/** Native payout provider integration. The deliberately synthetic old Review fixture is NOT native Review proof. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPINativePayoutApiTests {
    @Autowired MockMvc mvc;@Autowired JdbcTemplate sql;@Autowired ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;
    @Autowired PlatformTransactionManager transactions;@Autowired NativeKPIBonusPayoutGateway payout;@Autowired ApplicationContext application;
    @Autowired com.peoplebase.api.payroll.service.PayrollPlanEligibilityService plans;
    @Autowired com.peoplebase.api.payroll.repository.PayrollCoverageStore coverage;
    KPIBonusTestSupport k;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        String schema="kpi_native_payout",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    @BeforeEach void setup(){k=new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,transactions);k.reset();k.payroll();}
    long id(String query,Object...args){return sql.queryForObject(query,Long.class,args);}
    long salary(long employee){return salary(employee,true);}
    long salary(long employee,boolean history){
        var start=sql.queryForObject("select actual_join_date from employees where id=?",java.sql.Date.class,employee).toLocalDate();
        if(history)sql.update("insert into employee_status_periods(employee_id,status,effective_from,actor_username) values(?,'ACTIVE',?,'apiowner')",employee,start);
        long contract=id("insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id) values(?,?,'INDEFINITE_TERM',?,?,106) returning id","INT05_"+UUID.randomUUID(),employee,start,start);
        sql.update("update contracts set status='ACTIVE',finalized_at=clock_timestamp(),finalized_by_id=106 where id=?",contract);
        sql.update("insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,effective_from,created_by_id) values(?,'BONUS_TEST',1,?,106)",employee,start);
        long asset=id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('c',64),'application/pdf',12,'PAYROLL_DECISION',106,clock_timestamp()-interval '1 second') returning id","test-only/int05/salary/"+UUID.randomUUID());
        return id("insert into compensation_assignments(employee_id,component_code,rate,effective_from,decision_asset_id,decided_by_id,decided_at) values(?,'BASE_SALARY',12345678,?,?,106,clock_timestamp()) returning id",employee,start,asset);
    }
    <T> T locked(KPIBonusTestSupport.Source source,Supplier<T> action){
        return new TransactionTemplate(transactions).execute(status->{
            sql.execute("lock table kpi_bonus_awards in row exclusive mode nowait");
            sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update");
            sql.queryForList("select id from employees where id in (?,101) order by id for update",source.employee());
            sql.queryForList("select id from user_accounts where id=101 for share");
            sql.queryForList("select id from performance_cycles where id=? for update",source.cycle());
            sql.queryForList("select id from performance_review_versions where id=? for update",source.review());return action.get();
        });
    }
    KPIBonusPayoutGateway.Context context(KPIBonusTestSupport.Source s){return new KPIBonusPayoutGateway.Context(s.employee(),s.cycle(),s.review(),"BONUS-P0");}
    @Test @Transactional void productionProviderSelectionContainsNoTestAdapters(){
        assertThat(application.getBeansOfType(KPIBonusPayoutGateway.class)).hasSize(1);assertThat(application.getBean(KPIBonusPayoutGateway.class)).isSameAs(payout);
        assertThat(org.springframework.aop.support.AopUtils.getTargetClass(application.getBean(KPIBonusReviewGateway.class))).isEqualTo(NativeKPIBonusReviewGateway.class);
        assertThat(application.getBeansOfType(com.peoplebase.api.performance.service.KPIReviewEvidenceGateway.class)).hasSize(1);assertThat(org.springframework.aop.support.AopUtils.getTargetClass(application.getBean(com.peoplebase.api.performance.service.KPIReviewEvidenceGateway.class))).isEqualTo(com.peoplebase.api.performance.service.NativeKPIReviewEvidenceGateway.class);
    }
    @Test @Transactional void nativeCoverageProofIsStableAndDoesNotCaptureOrClaim(){
        var s=k.source(111,"100");salary(s.employee());long before=id("select count(*) from audit_logs");
        var a=locked(s,()->payout.lockAndVerify(context(s)));var b=locked(s,()->payout.lockAndVerify(context(s)));
        assertThat(a.eligible()).as("plan=%s; coverage=%s",plans.evaluate(a.period().id(),s.employee()),coverage.sources(a.period().id(),s.employee()).stream().limit(2).toList()).isTrue();assertThat(a.claimed()).isFalse();assertThat(a.frozenDependency()).isFalse();assertThat(a.digest()).isEqualTo(b.digest());
        assertThat(a.scopeDates()).containsExactlyElementsOf(a.period().start().datesUntil(a.period().end().plusDays(1)).toList());
        assertThat(id("select count(*) from payroll_earning_claims")).isZero();assertThat(id("select count(*) from payroll_source_snapshots")).isZero();assertThat(id("select count(*) from audit_logs")).isEqualTo(before);
    }
    @Test @Transactional void absentCompensationIsNotAnEligibleDefault(){var s=k.source(111,"100");var proof=locked(s,()->payout.lockAndVerify(context(s)));assertThat(proof.eligible()).isFalse();}
    @Test @Transactional void salaryAndCurrentActiveStatusDoNotReplaceMissingEmploymentHistory(){var s=k.source(111,"100");salary(s.employee(),false);assertThat(locked(s,()->payout.lockAndVerify(context(s))).eligible()).isFalse();}
    @Test @Transactional void exactTargetAndReviewCannotBeSubstituted(){
        var s=k.source(111,"100");salary(s.employee());
        var other=new KPIBonusPayoutGateway.Context(112,s.cycle(),s.review(),"BONUS-P0");assertThat(locked(s,()->payout.lockAndVerify(other)).eligible()).isFalse();
        var cycle=new KPIBonusPayoutGateway.Context(s.employee(),s.cycle()+99,s.review(),"BONUS-P0");assertThat(locked(s,()->payout.lockAndVerify(cycle)).eligible()).isFalse();
    }
    @Test @Transactional void changedNativeCoverageChangesTheProofWithoutMovingThePeriod(){
        var s=k.source(111,"100");long assignment=salary(s.employee());var before=locked(s,()->payout.lockAndVerify(context(s)));assertThat(before.eligible()).as("plan=%s; coverage=%s",plans.evaluate(before.period().id(),s.employee()),coverage.sources(before.period().id(),s.employee()).stream().limit(2).toList()).isTrue();
        sql.update("update compensation_assignments set effective_to=? where id=?",before.period().start().plusDays(4),assignment);
        var after=locked(s,()->payout.lockAndVerify(context(s)));assertThat(after.eligible()).isFalse();assertThat(after.digest()).isNotEqualTo(before.digest());assertThat(after.period()).isEqualTo(before.period());
    }
    @Test @Transactional void aFixtureLockedStatusAndDocumentFkCannotMintProductionBonusProof()throws Exception {
        var s=k.source(111,"100");salary(s.employee());k.policy("100",true);
        var response=k.response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",s.review(),"payoutPeriodCode","BONUS-P0"),101);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(id("select count(*) from kpi_bonus_awards")).isZero();assertThat(id("select count(*) from payroll_earning_claims")).isZero();
    }
    @Test @Transactional void reviewScopeDoesNotRevealFinancialPeriodsOutsideTheSameGrant()throws Exception {
        var s=k.source(111,"100");salary(s.employee());
        sql.update("update roles set default_scope='TEAM' where id=102");
        var boundary=LocalDate.now(KPIBonusTestSupport.ZONE).withDayOfMonth(1).plusMonths(1);
        sql.update("update employee_assignments set effective_to=? where employee_id=? and effective_to is null",boundary,s.employee());
        sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance) values(?,102,103,101,?,'Native financial scope fixture','EMPLOYEE','INT05_SCOPE_FIXTURE')",s.employee(),boundary);
        var response=k.response("GET","/api/kpi-bonus/reviews/"+s.review()+"/periods",null,103);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(response.getContentAsByteArray()).size()).isZero();
    }
}
