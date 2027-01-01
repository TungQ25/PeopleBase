package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.reports.ReportReadAccess;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.mockito.Mockito.*;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class PeopleReportsApiTests extends ApiTestSupport {
    @Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean ReportReadAccess readAccess;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean EmployeeIdentityService calendar;
    @DynamicPropertySource static void schema(DynamicPropertyRegistry p) {
        p.add("spring.flyway.schemas",()->"people_reports_api");p.add("spring.flyway.default-schema",()->"people_reports_api");
        p.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to people_reports_api,public");p.add("spring.jpa.properties.hibernate.default_schema",()->"people_reports_api");
    }
    @AfterEach void resetSpies(){reset(readAccess,calendar);}
    private String token(long id){return new JwtTokenService(jwt).issue(id==0?accounts.findByUsernameIgnoreCase(OWNER).orElseThrow():accounts.findById(id).orElseThrow()).value();}
    private tools.jackson.databind.JsonNode current(long who,String query)throws Exception{return call(get("/api/reports/people/current"+query),token(who),null,200);}
    @Test @Transactional void authPrecedesSourceAndSelfGrantNeverBecomesReportAccess()throws Exception {
        call(get("/api/reports/people/current"),null,null,401);call(get("/api/reports/people/current"),token(109),null,403);
        jdbc.update("update roles set default_scope='SELF' where id=102");call(get("/api/reports/people/current"),token(103),null,403);
        call(get("/api/reports/contracts/current"),token(103),null,403);
    }
    @Test @Transactional void currentHeadcountHasDistinctEmployeesIncludesAuthorizedCeoAndNeverCountsAccounts()throws Exception {
        var r=current(0,"");assertThat(r.path("summary").path("total").asLong()).isEqualTo(16);
        assertThat(r.path("summary").path("activeHeadcount").asLong()).isEqualTo(16);assertThat(r.path("summary").path("employedHeadcount").asLong()).isEqualTo(16);
        assertThat(r.path("items").valueStream().anyMatch(e->e.path("employeeId").asString().equals("104"))).isTrue();
        assertThat(r.toString()).doesNotContain("salary","personalEmail","cccd","phone","password","terminationReason");
    }
    @Test @Transactional void protectedTargetsAreExcludedBeforeCountsUnitsTypeOptionsAndSearch()throws Exception {
        jdbc.update("insert into employee_types(code,name,auto_create_account) values('REPORT_SECRET','Protected type',false)");jdbc.update("update employees set employee_type_id=(select id from employee_types where code='REPORT_SECRET') where id=104");
        var r=current(103,"");assertThat(r.path("total").asLong()).isEqualTo(14);assertThat(r.toString()).doesNotContain("REPORT_SECRET","LAB104","Member105");
        assertThat(current(103,"?search=LAB104").path("total").asLong()).isZero();assertThat(current(106,"").path("total").asLong()).isEqualTo(16);
    }
    @Test @Transactional void permissionAndScopeCannotBeBorrowedFromAnotherGrant()throws Exception {
        var r=current(101,"");assertThat(r.path("total").asLong()).isEqualTo(2);assertThat(r.path("options").path("units")).hasSize(1);
        assertThat(current(101,"?departmentId=102").path("summary").path("total").asLong()).isZero();
        assertThat(current(101,"?teamId=102").path("items")).isEmpty();
    }
    @Test @Transactional void summariesUseTheFilteredAuthorizedPopulationAndDoNotChangeAcrossPages()throws Exception {
        var first=current(106,"?page=0&size=1&departmentId=101");var second=current(106,"?page=1&size=1&departmentId=101");
        assertThat(first.path("items")).hasSize(1);assertThat(first.path("summary")).isEqualTo(second.path("summary"));
        long count=jdbc.queryForObject("select count(*) from employee_assignments where department_id=101 and effective_from<=current_date and (effective_to is null or effective_to>current_date)",Long.class);
        assertThat(first.path("summary").path("employedHeadcount").asLong()).isEqualTo(count);
    }
    @Test @Transactional void authorizedEmptyAndInvalidFiltersRemainDifferent()throws Exception {
        var empty=current(106,"?search=DOES_NOT_EXIST");assertThat(empty.path("items")).isEmpty();assertThat(empty.path("summary").path("activeHeadcount").asLong()).isZero();
        call(get("/api/reports/people/current?status=UNKNOWN"),token(106),null,400);call(get("/api/reports/people/current?population=UNMAPPED"),token(106),null,400);
        call(get("/api/reports/people/current?page=-1"),token(106),null,400);call(get("/api/reports/people/current?size=101"),token(106),null,400);
        assertThat(current(106,"?page=2147483647").path("items")).isEmpty();
    }
    @Test @Transactional void lostGrantBeforeResponseRechecksRealAuthorizationAndReturnsNoMetrics()throws Exception {
        doAnswer(invocation->{jdbc.update("delete from role_permissions where role_id=102 and permission_id=(select id from permissions where code='employee.view')");return invocation.callRealMethod();}).when(readAccess).close(any(),any());
        var denied=call(get("/api/reports/people/current"),token(103),null,403);assertThat(denied.toString()).doesNotContain("activeHeadcount","Member","LAB");
    }
    @Test @Transactional void aBusinessDayBoundaryCannotReturnAMixedDateReport()throws Exception {
        doAnswer(invocation->{var day=(EmployeeIdentityService.BusinessDateContext)invocation.callRealMethod();return new EmployeeIdentityService.BusinessDateContext(day.settingsId(),day.timezone(),day.date().plusDays(1),day.checkedAt());}).when(calendar).businessDateContext(any());
        call(get("/api/reports/people/current"),token(106),null,409);
    }
    @Test @Transactional void privateReadIsNoStoreAndHasNoAuditOrSourceEffects()throws Exception {
        long audit=jdbc.queryForObject("select count(*) from audit_logs",Long.class);String before=jdbc.queryForObject("select md5(string_agg(to_jsonb(e)::text,'|' order by id)) from employees e",String.class);
        mvc.perform(get("/api/reports/people/current").header("Authorization","Bearer "+token(106))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"));
        assertThat(jdbc.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(audit);assertThat(jdbc.queryForObject("select md5(string_agg(to_jsonb(e)::text,'|' order by id)) from employees e",String.class)).isEqualTo(before);
    }
    @Test @Transactional void historicalMissingLineageReturnsNullRatherThanInferringPastFromCurrentState()throws Exception {
        var day=calendar.businessDate(Instant.now()).minusDays(1);
        var r=call(get("/api/reports/people/historical?asOf="+day),token(106),null,200);
        assertThat(r.path("meta").path("state").asString()).isEqualTo("UNAVAILABLE");assertThat(r.path("activeHeadcount").isNull()).isTrue();assertThat(r.path("employedHeadcount").isNull()).isTrue();assertThat(r.path("total").isNull()).isTrue();assertThat(r.path("items")).isEmpty();
        assertThat(current(106,"").path("summary").path("activeHeadcount").asLong()).isEqualTo(16);
    }
    @Test @Transactional void historicalUsesCanonicalStatusAndAssignmentAtDateWithBothHistoricalAndCurrentGrants()throws Exception {
        jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,actor_username) select id,'ACTIVE',actual_join_date,'apiowner' from employees");
        var day=calendar.businessDate(Instant.now()).minusDays(1);
        var full=call(get("/api/reports/people/historical?asOf="+day),token(106),null,200);assertThat(full.path("meta").path("state").asString()).isEqualTo("AVAILABLE");assertThat(full.path("activeHeadcount").asLong()).isEqualTo(16);
        var scoped=call(get("/api/reports/people/historical?asOf="+day),token(101),null,200);assertThat(scoped.path("total").asLong()).isEqualTo(2);
        assertThat(scoped.path("items").valueStream().allMatch(e->e.hasNonNull("statusPeriodId") && e.hasNonNull("assignmentId"))).isTrue();
        var hidden=call(get("/api/reports/people/historical?asOf="+day+"&departmentId=102"),token(101),null,200);assertThat(hidden.path("total").asLong()).isZero();
        call(get("/api/reports/people/historical?asOf="+day.plusDays(2)),token(106),null,400);
    }
    @Test void readReservationExcludesConcurrentOwnerWritersUntilTheResponseTransactionEnds()throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();String reader=token(106);
        doAnswer(invocation->{entered.countDown();if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Isolated report latch timed out");return invocation.callRealMethod();}).when(readAccess).close(any(),any());
        var response=pool.submit(()->mvc.perform(get("/api/reports/people/current").header("Authorization","Bearer "+reader)).andReturn().getResponse().getStatus());
        try {
            assertThat(entered.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
                connection.setAutoCommit(false);
                try {assertThatExceptionOfType(java.sql.SQLException.class).isThrownBy(()->statement.executeQuery("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update nowait"))
                    .satisfies(e->assertThat(e.getSQLState()).isEqualTo("55P03"));}finally{connection.rollback();}
            }
        } finally {release.countDown();pool.shutdown();}
        assertThat(response.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
    }
    @Test @Transactional @Sql("/api-contracts.sql") void contractReportUsesExactlyTheH03PopulationAndMasksIdentity()throws Exception {
        String reader=token(106);var report=call(get("/api/reports/contracts/current"),reader,null,200);var h03=call(get("/api/contracts"),reader,null,200);
        assertThat(report.path("total").asLong()).isEqualTo(h03.path("total").asLong());assertThat(report.toString()).doesNotContain("CEO","HR\"","OWN","salary","document","draftVersion");
        for(var row:report.path("items"))assertThat(row.path("contractId").asString()).matches("[1-9][0-9]*");
    }
    @Test @Transactional @Sql("/api-contracts.sql") void persistedStatusDoesNotBecomeDateSemanticsAndWarningIncludesDay0And30Not31()throws Exception {
        var report=call(get("/api/reports/contracts/current?expiringSoon=true"),token(0),null,200);
        assertThat(report.path("items").valueStream().map(v->v.path("code").asString()).toList()).contains("DAY-0","DAY-30").doesNotContain("DAY-31","OPEN","NEXT");
        var expired=call(get("/api/reports/contracts/current?status=EXPIRED"),token(0),null,200);
        assertThat(expired.path("items").valueStream().allMatch(v->v.path("status").asString().equals("EXPIRED"))).isTrue();
        var past=call(get("/api/reports/contracts/current?timeState=ACTIVE_PAST_END"),token(0),null,200);
        assertThat(past.path("items").valueStream().allMatch(v->v.path("status").asString().equals("ACTIVE") && v.path("activePastEnd").asBoolean())).isTrue();
        assertThat(jdbc.queryForObject("select status from contracts where contract_code='PAST'",String.class)).isEqualTo("EXPIRED");
    }
    @Test @Transactional @Sql("/api-contracts.sql") void contractIdentityFiltersCannotProbeHiddenEmployeeAndTeamGrantCannotOpenReport()throws Exception {
        var r=call(get("/api/reports/contracts/current?employeeId=104"),token(106),null,200);assertThat(r.path("total").asLong()).isZero();
        jdbc.update("update roles set default_scope='TEAM' where code='CONTRACT_VIEW'");
        // Source H03 still rejects a scoped-only contract reader.
        jdbc.update("delete from role_permissions where permission_id=(select id from permissions where code='contract.view') and role_id in (201,901)");
        call(get("/api/reports/contracts/current"),token(106),null,403);
    }
}
