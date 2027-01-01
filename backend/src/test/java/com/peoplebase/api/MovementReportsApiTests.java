package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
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
class MovementReportsApiTests extends ApiTestSupport {
    @Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean Clock clock;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean EmployeeIdentityService calendar;
    @DynamicPropertySource static void schema(DynamicPropertyRegistry p) {
        p.add("spring.flyway.schemas",()->"movement_reports_api");p.add("spring.flyway.default-schema",()->"movement_reports_api");p.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to movement_reports_api,public");p.add("spring.jpa.properties.hibernate.default_schema",()->"movement_reports_api");
    }
    @AfterEach void resetClock(){reset(clock,calendar);}
    private String token(long who){return new JwtTokenService(jwt).issue(who==0?accounts.findByUsernameIgnoreCase(OWNER).orElseThrow():accounts.findById(who).orElseThrow()).value();}
    private LocalDate today(){return calendar.businessDate(Instant.now());}
    private JsonNode report(long who,LocalDate from,LocalDate to,String filter)throws Exception{return call(get("/api/reports/people/movements?from="+from+"&to="+to+filter),token(who),null,200);}
    private void prepare() {
        jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,actor_username) select id,'ACTIVE',actual_join_date,'apiowner' from employees");
        jdbc.update("update roles set active=true where code='HR_SPECIALIST'");
        jdbc.update("insert into role_permissions(role_id,permission_id) select r.id,p.id from roles r cross join permissions p where r.code='HR_SPECIALIST' and p.code in ('employee.view','lifecycle.view','temporary_inactive.decide_hr','resignation.decide_hr','personnel_change.decide_minor') on conflict do nothing");
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select 105,r.id,now()-interval '2 days',a.id,'Synthetic movement approval' from roles r cross join user_accounts a where r.code='HR_SPECIALIST' and a.username='apiowner'");
        jdbc.update("insert into role_permissions(role_id,permission_id) select 102,id from permissions where code='lifecycle.view' on conflict do nothing");
    }
    private String inactive(LocalDate start)throws Exception {
        var draft=call(post("/api/temporary-inactive-requests"),token(0),Map.of("employeeId",111,"startDate",start,"endDate",start.plusDays(3),"reason","Real applied source"),201);
        String path="/api/temporary-inactive-requests/"+draft.path("id").asLong();
        var submitted=call(post(path+"/submit"),token(0),Map.of("version",draft.path("version").asLong(),"reason","Submit","confirmed",true),200);
        var actions=call(get(path+"/actions?version="+submitted.path("version").asLong()),token(105),null,200);
        call(post(path+"/approve"),token(105),Map.of("version",submitted.path("version").asLong(),"taskId",actions.path("taskId").asLong(),"taskVersion",actions.path("taskVersion").asLong(),"reason","Independent HR approval","confirmed",true),200);
        return path;
    }
    private void applyInactive(String path)throws Exception {
        var detail=call(get(path),token(0),null,200);call(post(path+"/apply"),token(0),Map.of("version",detail.path("entry").path("version").asLong(),"confirmed",true,"reason","Apply real inactive source"),200);
    }
    @Test @Transactional void bothReadPermissionsAreRequiredAndSelfDoesNotOpenMovement()throws Exception {
        LocalDate d=today();call(get("/api/reports/people/movements?from="+d+"&to="+d),null,null,401);
        call(get("/api/reports/people/movements?from="+d+"&to="+d),token(103),null,403);
        prepare();jdbc.update("update roles set default_scope='SELF' where id=102");call(get("/api/reports/people/movements?from="+d+"&to="+d),token(103),null,403);
    }
    @Test @Transactional void joinUsesActualBusinessDateInclusiveBoundariesAndDistinctEmployeeGrain()throws Exception {
        prepare();LocalDate day=today().minusDays(10);
        var r=report(106,day,day,"");assertThat(r.path("summary").path("join").asLong()).isEqualTo(16);
        assertThat(r.path("items").valueStream().map(e->e.path("eventKey").asString()).distinct().count()).isEqualTo(16);
        assertThat(report(106,day.plusDays(1),day.plusDays(1),"").path("total").asLong()).isZero();
        var one=report(106,day,day,"&size=1");assertThat(one.path("summary")).isEqualTo(r.path("summary"));
    }
    @Test @Transactional void scopeProtectedAndFilterOptionsAreAppliedBeforeAnyEventAggregation()throws Exception {
        prepare();LocalDate day=today().minusDays(10);var r=report(103,day,day,"");assertThat(r.path("total").asLong()).isEqualTo(14);
        assertThat(r.toString()).doesNotContain("LAB104","Member105");
        jdbc.update("insert into role_permissions(role_id,permission_id) select 101,id from permissions where code='lifecycle.view'");
        var team=report(101,day,day,"");assertThat(team.path("total").asLong()).isEqualTo(2);assertThat(report(101,day,day,"&departmentId=102").path("total").asLong()).isZero();
    }
    @Test @Transactional void approvedButNotAppliedIsNotAnInactiveEvent()throws Exception {
        prepare();String path=inactive(today());
        assertThat(report(106,today(),today(),"").path("summary").path("inactive").asLong()).isZero();
        applyInactive(path);assertThat(report(106,today(),today(),"").path("summary").path("inactive").asLong()).isEqualTo(1);
        var current=call(get("/api/reports/people/current"),token(106),null,200);assertThat(current.path("summary").path("activeHeadcount").asLong()).isEqualTo(15);assertThat(current.path("summary").path("employedHeadcount").asLong()).isEqualTo(16);
        var historical=call(get("/api/reports/people/historical?asOf="+today().minusDays(1)),token(106),null,200);assertThat(historical.path("activeHeadcount").asLong()).isEqualTo(16);
    }
    @Test @Transactional void returnHasItsOwnEffectiveDateAndDoesNotBecomeAnotherJoinOrDeparture()throws Exception {
        prepare();LocalDate now=today();Instant instant=clock.instant();
        doReturn(instant.minus(Duration.ofDays(1))).when(clock).instant();doReturn(now.minusDays(1)).when(calendar).authorizationDate(any());
        String path;try{path=inactive(now.minusDays(1));applyInactive(path);}finally{reset(clock,calendar);}
        var detail=call(get(path),token(0),null,200);
        call(post(path+"/early-return"),token(0),Map.of("version",detail.path("entry").path("version").asLong(),"confirmed",true,"reason","Real return today"),200);
        var r=report(106,now,now,"");assertThat(r.path("summary").path("return").asLong()).isEqualTo(1);assertThat(r.path("summary").path("join").asLong()).isZero();assertThat(r.path("summary").path("departure").asLong()).isZero();
        assertThat(report(106,now.minusDays(1),now,"").path("summary").path("inactive").asLong()).isEqualTo(1);
        var historical=call(get("/api/reports/people/historical?asOf="+now.minusDays(1)),token(106),null,200);assertThat(historical.path("activeHeadcount").asLong()).isEqualTo(15);assertThat(historical.path("employedHeadcount").asLong()).isEqualTo(16);
    }
    @Test @Transactional void departureIsAfterLwdAndAClosedAssignmentIsNotReplacedWithCurrentOrganization()throws Exception {
        prepare();LocalDate now=today();Instant instant=clock.instant();
        doReturn(instant.minus(Duration.ofDays(1))).when(clock).instant();doReturn(now.minusDays(1)).when(calendar).authorizationDate(any());
        String path;try {
            var draft=call(post("/api/resignation-requests"),token(0),Map.of("employeeId",112,"proposedLwd",now.minusDays(1),"reason","Real departure source"),201);path="/api/resignation-requests/"+draft.path("id").asLong();
            var submitted=call(post(path+"/submit"),token(0),Map.of("version",draft.path("version").asLong(),"confirmed",true,"reason","Submit","confirmHrManagerEnd",false),200);
            var actions=call(get(path+"/actions?version="+submitted.path("version").asLong()),token(105),null,200);
            call(post(path+"/approve"),token(105),Map.of("version",submitted.path("version").asLong(),"taskId",actions.path("taskId").asLong(),"taskVersion",actions.path("taskVersion").asLong(),"confirmed",true,"reason","Independent HR","confirmHrManagerEnd",false),200);
        } finally {reset(clock,calendar);}
        var approved=call(get(path),token(0),null,200);call(post(path+"/apply"),token(0),Map.of("version",approved.path("entry").path("version").asLong(),"confirmed",true,"reason","Actual departure","confirmHrManagerEnd",false),200);
        var r=report(106,now,now,"&kind=DEPARTURE");assertThat(r.path("total").asLong()).isEqualTo(1);assertThat(r.path("items").get(0).path("eventDate").asString()).isEqualTo(now.toString());
        assertThat(r.path("items").get(0).path("departmentId").isNull()).isTrue();assertThat(r.path("items").get(0).path("unitState").asString()).isEqualTo("UNAVAILABLE_AT_EVENT");
        assertThat(report(106,now.minusDays(1),now.minusDays(1),"&kind=DEPARTURE").path("total").asLong()).isZero();
    }
    @Test @Transactional void aRealAppliedTransferHasOneIdentityBothUnitsAndNoDuplicateFromWorkflowAuditRows()throws Exception {
        prepare();LocalDate day=today();long from=jdbc.queryForObject("select id from employee_assignments where employee_id=111 and effective_to is null",Long.class);
        var draft=call(post("/api/personnel-changes"),token(0),Map.of("employeeId",111,"fromAssignmentId",from,"proposedEffectiveDate",day,"reason","Transfer to Alpha","actions",List.of(Map.of("type","TEAM_TRANSFER","departmentId",101,"teamId",101))),201);
        String path="/api/personnel-changes/"+draft.path("entry").path("id").asLong();var submitted=call(post(path+"/submit"),token(0),Map.of("version",draft.path("version").asLong()),200);
        var actions=call(get(path+"/workflow?version="+submitted.path("version").asLong()),token(105),null,200);
        var approved=call(post(path+"/approve"),token(105),Map.of("version",submitted.path("version").asLong(),"taskId",actions.path("taskId").asLong(),"taskVersion",actions.path("taskVersion").asLong(),"step",actions.path("step").asInt(),"reason","Real approval"),200);
        call(post(path+"/apply"),token(0),Map.of("version",approved.path("version").asLong(),"confirmed",true,"reason","Actual transfer","confirmHrManagerEnd",false),200);
        var r=report(106,day,day,"&kind=TRANSFER");assertThat(r.path("total").asLong()).isEqualTo(1);assertThat(r.path("summary").path("join").asLong()).isZero();assertThat(r.path("summary").path("departure").asLong()).isZero();
        assertThat(r.path("items").get(0).path("fromTeamId").asString()).isEqualTo("102");assertThat(r.path("items").get(0).path("teamId").asString()).isEqualTo("101");
        jdbc.update("insert into role_permissions(role_id,permission_id) select 101,id from permissions where code='lifecycle.view'");
        assertThat(report(101,day,day,"&kind=TRANSFER").path("total").asLong()).isZero();
        var historical=call(get("/api/reports/people/historical?asOf="+day.minusDays(1)),token(106),null,200);
        assertThat(historical.path("items").valueStream().filter(e->e.path("employeeId").asString().equals("111")).findFirst().orElseThrow().path("teamId").asString()).isEqualTo("102");
        var ownHistory=call(get("/api/reports/people/historical?asOf="+day.minusDays(1)),token(101),null,200);assertThat(ownHistory.path("total").asLong()).isEqualTo(2);
    }
    @Test @Transactional void invalidRangeAndUnavailableMetricsNeverBecomeFakeZeroOrTurnover()throws Exception {
        prepare();LocalDate day=today();call(get("/api/reports/people/movements?from="+day+"&to="+day.minusDays(1)),token(106),null,400);
        call(get("/api/reports/people/movements?from="+day+"&to="+day+"&kind=UNMAPPED"),token(106),null,400);
        var r=report(106,day,day,"");assertThat(r.path("availability").path("turnover").asString()).isEqualTo("NOT_APPROVED_DENOMINATOR");assertThat(r.path("availability").path("historicalHeadcount").asString()).startsWith("UNAVAILABLE");
    }
}
