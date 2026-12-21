package com.peoplebase.api;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos;
import com.peoplebase.api.leave.dto.LeaveQueryDtos;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Credit;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Operation;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Result;
import com.peoplebase.api.leave.entity.LeaveType;
import com.peoplebase.api.leave.service.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Fresh disposable PostgreSQL 18 only. No real employee facts or credentials. */
@EnabledIfSystemProperty(named="leave.policy.test.url", matches="jdbc:postgresql://127[.]0[.]0[.]1:55473/peoplebase_leave_policy_test")
@SpringBootTest(properties={
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55473/peoplebase_leave_policy_test",
        "spring.datasource.username=postgres", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.docker.compose.enabled=false", "app.bootstrap.admin.username=", "app.bootstrap.admin.password=",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="})
@AutoConfigureMockMvc
@Import(LeavePolicyIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Tag("lab")
class LeavePolicyIntegrationTests {
    private static final String OWNER = "leave.owner@peoplebase.test";
    private static final LocalDate TODAY = LocalDate.of(2030, 1, 2);
    static class TestClock extends Clock {
        volatile LocalDate day = TODAY;
        volatile LocalTime time = LocalTime.MIDNIGHT;
        public Instant instant() { return day.atTime(time).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(); }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class TestTime { @Bean @Primary TestClock leaveClock() { return new TestClock(); } }

    @Autowired LeavePolicyService policies;
    @Autowired LeaveBalanceService balances;
    @Autowired AnnualBalanceDirectory annualDirectory;
    @Autowired LeaveRequestService requests;
    @Autowired LeaveWorkflowService workflow;
    @Autowired LeaveQueryService queries;
    @Autowired CompensatoryLeaveService comp;
    @Autowired CompensatoryReconciliationService compReconciliation;
    @Autowired com.peoplebase.api.overtime.service.OvertimeConfirmationService otConfirmations;
    @Autowired com.peoplebase.api.overtime.repository.CompensatoryLeaveRepository compLedger;
    @Autowired LeaveAssignmentService assignments;
    @Autowired LeaveAssignmentQuery assignmentQuery;
    @Autowired TestClock clock;
    @Autowired Flyway flyway;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired LeaveActivationJob job;
    long ownerId, positionId, ceo, hrHead;

    @BeforeAll void setup() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_leave_policy_test");
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(id("select count(*) from permissions where code like 'leave.manage_%' and active")).isEqualTo(3);
        for (String table : List.of("role_permissions", "management_level_permissions"))
            assertThat(id("select count(*) from " + table + " r join permissions p on p.id=r.permission_id where p.code like 'leave.manage_%'")).isZero();
        ownerId = id("insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id", OWNER);
        jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,TIMESTAMPTZ '2020-01-01 00:00Z')", ownerId, ownerId);
        positionId = id("insert into positions(code,name) values (?,?) returning id", code(), code());
        ceo = employee(true);
        placement(ceo, "CEO", null, null, LocalDate.of(2020,1,1), LocalDate.of(2035,1,1));
        hrHead = employee(true);
        long hr = id("insert into departments(code,name,is_hr_department) values (?,?,true) returning id", code(), code());
        long team = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), hr);
        placement(hrHead, "DEPARTMENT_MANAGER", hr, team, LocalDate.of(2020,1,1), null);
        jdbc.update("insert into manager_assignments(manager_id,department_id,effective_from,management_level) values (?,?,DATE '2020-01-01','DEPARTMENT_MANAGER')", hrHead, hr);
    }

    @AfterEach void reset() { clock.day = TODAY; clock.time = LocalTime.MIDNIGHT; }

    @Test void apiAndDerivedTerms() throws Exception {
        mvc.perform(get("/api/leave/types")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/leave/types").with(user(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/api/leave/policies/workspace")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/leave/policies/workspace").with(user(member()))).andExpect(status().isForbidden());
        String body = """
                {"code":"HTTP","name":"Annual","effectiveFrom":"2030-01-02","monthlyAccrualDays":1.5,
                "maxCarryForwardDays":2.5,"reason":"fixture"}
                """;
        for (String invalid : List.of(body.replace("1.5","1.25"), body.replace("2.5","0.1"), body.replace("fixture"," "),
                body.replace("}", ",\"leaveTypeCode\":\"UNPAID_LEAVE\"}"),
                body.replace("}", ",\"annualEntitlementDays\":24}")))
            mvc.perform(post("/api/leave/policies").with(user(OWNER)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave/policies").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.annualEntitlementDays").value(18));
        mvc.perform(get("/api/leave/policies/workspace").with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.businessDate").value(TODAY.toString()))
                .andExpect(jsonPath("$.annualLeaveActive").value(true))
                .andExpect(jsonPath("$.policies[?(@.code == 'HTTP')].code").value(org.hamcrest.Matchers.contains("HTTP")));
        mvc.perform(post("/api/leave/policies").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
    }

    @Test void assignmentHttpAndImmediateReplacement() throws Exception {
        long employee = employee(true);
        var from = policy();
        var to = policy();
        String url = "/api/leave/employees/" + employee + "/policy-assignments";
        String body = """
                {"policyId":%d,"effectiveFrom":"2030-01-02","reason":"initial"}
                """.formatted(from.id());
        mvc.perform(post(url).with(user(member())).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.policyId").value(from.id()));
        long previous = assignments.list(employee, TODAY, OWNER).getFirst().id();
        clock.day = TODAY.plusDays(1);
        var change = new Assign(to.id(), previous, clock.day, "now");
        var next = assignments.assign(employee, change, OWNER);
        mvc.perform(get(url).param("effectiveOn", clock.day.toString()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(next.id()));
        assertThat(assignments.list(employee, TODAY, OWNER).getFirst().policyId()).isEqualTo(from.id());
        assertThatThrownBy(() -> assignments.assign(employee, new Assign(from.id(), next.id(), TODAY, "past"), OWNER))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test void scopeAndProtectedTargets() throws Exception {
        var actor = member();
        grant(actor, "SELF", "leave.manage_policy");
        grant(actor, "ORGANIZATION", "leave.manage_assignment");
        assertThatThrownBy(() -> policies.types(actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> policies.workspace(actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> assignmentQuery.roster(null, TODAY, null, 0, 10, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", "employee.view");
        grant(actor, "ORGANIZATION", "employee.view_protected");
        var hrCode = jdbc.queryForObject("select employee_code from employees where id=?", String.class, hrHead);
        assertThat(assignmentQuery.roster(hrCode, TODAY, null, 0, 10, actor).items()).isEmpty();
        mvc.perform(get("/api/leave/employees/" + hrHead + "/policy-assignments/workspace").with(user(actor)))
                .andExpect(status().isForbidden());
        var request = new Assign(policy().id(), null, TODAY, "test");
        assertThatThrownBy(() -> assignments.assign(hrHead, request, actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", "leave.manage_assignment_protected");
        var hrAssignment = assignments.assign(hrHead, request, actor);
        assertThat(hrAssignment.employeeId()).isEqualTo(hrHead);
        assertThat(assignmentQuery.roster(hrCode, TODAY, null, 0, 10, actor).items()).hasSize(1);
        assertThat(assignmentQuery.workspace(hrHead, actor).events()).hasSize(1);
        assertThatThrownBy(() -> assignments.assign(ceo, request, OWNER)).isInstanceOf(ConflictException.class);

        String accrualReview = "/api/leave/employees/" + hrHead + "/annual-accruals/" + TODAY.withDayOfMonth(1);
        String carryReview = "/api/leave/employees/" + hrHead + "/annual-balances/" + YEAR + "/carry-review";
        grant(actor, "ORGANIZATION", "leave.administer_balance");
        for (String link : List.of(accrualReview, carryReview)) {
            mvc.perform(get(link).with(user(actor))).andExpect(status().isForbidden());
        }
        grant(actor, "ORGANIZATION", "leave.balance_protected");
        mvc.perform(get(accrualReview).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canRecord").value(false));
        mvc.perform(get(carryReview).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canRecord").value(false));
    }

    @Test void assignmentReviewKeepsFutureRequestSnapshot() throws Exception {
        long employee = newFund();
        var future = TODAY.plusDays(2);
        shifts(employee, true, future);
        var first = assignments.assign(employee, new Assign(policy().id(), null, TODAY, "initial"), OWNER);
        recordBalance(employee, new Adjust(UUID.randomUUID(), TODAY, BigDecimal.TWO, evidence(), "fund"));
        var request = requests.save(employee, null, draft(Type.ANNUAL_LEAVE, new Detail(future, Unit.DAY)), OWNER);
        submit(request);

        String url = "/api/leave/employees/" + employee + "/policy-assignments";
        mvc.perform(get(url + "/" + first.id() + "/deactivation-review").with(user(OWNER)).param("effectiveTo", future.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.blockingReason").isNotEmpty());
        assertThatThrownBy(() -> assignments.close(employee, first.id(), new Close(future, "stop"), OWNER))
                .isInstanceOf(ConflictException.class);

        var next = assignments.assign(employee, new Assign(policy().id(), first.id(), future, "replace"), OWNER);
        var roster = assignmentQuery.roster(null, future, AssignmentStatus.PENDING, 0, 100, OWNER);
        assertThat(roster.items()).anyMatch(row -> row.employee().id() == employee && row.policy().id() == next.policyId());
        var workspace = assignmentQuery.workspace(employee, OWNER);
        assertThat(workspace.timeline()).hasSize(2);
        assertThat(workspace.events()).extracting(AssignmentEvent::action)
                .containsExactly("LEAVE_POLICY_REPLACED", "LEAVE_POLICY_ASSIGNED");
        assertThat(workspace.events().getFirst().reason()).isEqualTo("replace");
        assertThat(id("select policy_assignment_id from leave_requests where request_id=?", request.id())).isEqualTo(first.id());
        assertThat(balances.balance(employee, YEAR, OWNER).pending()).isEqualByComparingTo("1");
    }

    @Test void closeHierarchyAndRevision() {
        var policy = policy();
        long employee = employee(true);
        var first = assignments.assign(employee, new Assign(policy.id(), null, TODAY, "start"), OWNER);
        var end = new Close(TODAY.plusDays(2), "stop");
        assertThatThrownBy(() -> policies.close(policy.id(), end, OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> policies.changeType("ANNUAL_LEAVE",
                new TypeChange("Annual", null, LeaveType.Status.INACTIVE, "stop"), OWNER)).isInstanceOf(ConflictException.class);
        assignments.close(employee, first.id(), end, OWNER);
        policies.close(policy.id(), end, OWNER);
        var next = policies.create(new PolicyCreate(policy.code(), "Next", end.effectiveTo(), BigDecimal.TWO, BigDecimal.ZERO, "rev"), OWNER);
        assertThat(next.revisionNo()).isEqualTo(2);
        assertThat(next.annualEntitlementDays()).isEqualByComparingTo("24");
        assertThat(assignments.list(employee, end.effectiveTo(), OWNER)).isEmpty();
        var input = new TypeChange("Unpaid", null, LeaveType.Status.INACTIVE, "stop");
        policies.changeType("UNPAID_LEAVE", input, OWNER);
        policies.changeType("UNPAID_LEAVE", input, OWNER);
        assertThat(id("select count(*) from audit_logs where action='LEAVE_TYPE_UPDATED'")).isOne();
        policies.changeType("UNPAID_LEAVE",new TypeChange("Unpaid Leave",null,LeaveType.Status.ACTIVE,"restore"),OWNER);
    }

    @Test void replacementAtBusinessMidnight() {
        long employee = employee(true);
        var first = assignments.assign(employee, new Assign(policy().id(), null, TODAY, "initial"), OWNER);
        var replace = new Assign(policy().id(), first.id(), TODAY.plusDays(1), "change");
        var next = assignments.assign(employee, replace, OWNER);
        assertThat(next.checkStatus()).isEqualTo("PENDING");
        assertThat(assignments.list(employee, TODAY, OWNER).getFirst().id()).isEqualTo(first.id());
        assertThatThrownBy(() -> assignments.assign(employee, replace, OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> assignments.list(employee, replace.effectiveFrom(), OWNER)).isInstanceOf(ConflictException.class);
        clock.day = replace.effectiveFrom();
        activate();
        activate();
        assertThat(assignments.list(employee, clock.day, OWNER).getFirst().id()).isEqualTo(next.id());
        assertThat(id("select count(*) from audit_logs where action='LEAVE_POLICY_REPLACED' and entity_id=?", next.id())).isOne();
    }

    @Test void concurrentAssignmentOnlyOneCommit() throws Exception {
        long employee = employee(true);
        var request = new Assign(policy().id(), null, TODAY, "initial");
        var start = new CountDownLatch(1);
        Callable<Boolean> attempt = () -> {
            start.await();
            try { assignments.assign(employee, request, OWNER); return true; }
            catch (ConflictException expected) { return false; }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        }
        assertThat(assignments.list(employee, null, OWNER)).hasSize(1);
    }

    @Test void changedEligibilityBlocksActivation() {
        long employee = employee(true);
        var first = assignments.assign(employee, new Assign(policy().id(), null, TODAY, "initial"), OWNER);
        var date = LocalDate.of(2035,1,1);
        assignments.assign(employee, new Assign(policy().id(), first.id(), date, "scheduled"), OWNER);
        placement(employee, "CEO", null, null, date, null);
        clock.day = date;
        activate();
        assertThat(assignments.list(employee, null, OWNER).getLast().blockingIssue()).isEqualTo("CEO_INELIGIBLE");
        assertThatThrownBy(() -> assignments.list(employee, date, OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void deferredAuditFailureRollsBackBothIntervalsAndCheck() {
        long employee = employee(true);
        var first = assignments.assign(employee, new Assign(policy().id(), null, TODAY, "initial"), OWNER);
        var replace = new Assign(policy().id(), first.id(), TODAY.plusDays(3), "FAIL_COMMIT");
        jdbc.execute("""
                create function leave_test_failure() returns trigger language plpgsql as $$
                begin if NEW.reason='FAIL_COMMIT' then raise exception 'LEAVE_TEST_FAILURE'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger leave_test_commit after insert on audit_logs deferrable initially deferred for each row execute function leave_test_failure()");
        assertThatThrownBy(() -> assignments.assign(employee, replace, OWNER)).hasStackTraceContaining("LEAVE_TEST_FAILURE");
        assertThat(assignments.list(employee, null, OWNER)).singleElement().satisfies(a -> assertThat(a.effectiveTo()).isNull());
        assertThat(id("select count(*) from leave_assignment_checks where previous_id=?", first.id())).isZero();
    }

    private static final LocalDate YEAR = TODAY.withDayOfYear(1);
    private long evidence() {
        return evidence(ownerId);
    }

    private long evidence(long uploader) {
        return id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('a',64),'application/pdf',12,'LEAVE',?,CURRENT_TIMESTAMP) returning id
                """, code(), uploader);
    }

    private Decision recordBalance(long employee, Command request) {
        return balances.execute(employee, YEAR, request, OWNER);
    }

    private long newFund() {
        long employee = employee(true);
        var request = new Open(UUID.randomUUID(), "verified year");
        var result = recordBalance(employee, request);
        assertThat(result.available()).isZero();
        assertThat(recordBalance(employee, request)).isEqualTo(result);
        return employee;
    }

    @Test void balanceHttpPermissionsAndNoForecast() throws Exception {
        long employee = employee(true);
        var url = "/api/leave/employees/" + employee + "/annual-balances/2031-01-01";
        var body = "{\"requestKey\":\"" + UUID.randomUUID() + "\",\"reason\":\"next year\"}";
        mvc.perform(post(url+"/open").with(user(member())).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(url+"/open").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(0));
        mvc.perform(get(url).with(user(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.entitled").value(0));
        var admin = member();
        grant(admin,"ORGANIZATION","leave.administer_balance");
        assertThatThrownBy(() -> balances.execute(hrHead,YEAR,new Open(UUID.randomUUID(),"HR"),admin))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> balances.execute(employee,YEAR,new Adjust(UUID.randomUUID(),TODAY,
                BigDecimal.ONE,evidence(),"test"),admin)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> balances.execute(employee,YEAR.plusYears(1),
                new Accrue(UUID.randomUUID(),YEAR.plusYears(1),BigDecimal.TEN,BigDecimal.TEN,evidence(),"future"),OWNER))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test void annualWorkspaceAndVerifiedInitialization() throws Exception {
        long employee = employee(true);
        var start = TODAY.withDayOfYear(1);
        String url = "/api/leave/employees/" + employee + "/annual-balances/" + start;
        var opening = new Open(UUID.randomUUID(), "verified opening");
        var body = """
                {"requestKey":"%s","reason":"verified opening"}
                """.formatted(opening.requestKey());
        mvc.perform(post(url + "/initialize").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assignments.assign(employee, new Assign(policy().id(), null, TODAY, "fixture"), OWNER);
        var preview = balances.workspace(employee, start, OWNER);
        assertThat(preview.initializationBlocker()).isNull();
        assertThat(preview.balance()).isNull();
        assertThat(preview.policy().basisDate()).isEqualTo(TODAY);
        var code = preview.employee().code();
        assertThat(annualDirectory.list(start.getYear(), null, code, 0, 10, OWNER).total()).isZero();
        mvc.perform(post(url + "/initialize").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(0));
        assertThat(balances.initialize(employee, start, opening, OWNER).outcome()).isEqualTo("OPENED");
        assertThatThrownBy(() -> balances.initialize(employee, start, new Open(UUID.randomUUID(), "duplicate"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(annualDirectory.list(start.getYear(), null, code, 0, 10, OWNER).items()).hasSize(1);

        var first = balances.execute(employee, start, new Adjust(UUID.randomUUID(), TODAY, BigDecimal.ONE, evidence(), "adjust"), OWNER);
        balances.execute(employee, start, new Reverse(UUID.randomUUID(), first.entryNo(), evidence(), "reverse"), OWNER);
        var detail = balances.workspace(employee, start, OWNER);
        assertThat(detail.balance().available()).isEqualByComparingTo("0");
        assertThat(detail.entries()).hasSize(2);
        assertThat(detail.entries().getFirst().availableBefore()).isEqualByComparingTo("1");
        assertThat(detail.entries().getFirst().reversedEntry()).isEqualTo(first.entryNo());
        assertThat(detail.opening().reason()).isEqualTo("verified opening");

        var admin = member();
        grant(admin, "ORGANIZATION", "leave.administer_balance");
        assertThat(balances.workspace(employee, start, admin).canAdjust()).isFalse();
        assertThatThrownBy(() -> annualDirectory.list(null, null, null, 0, 10, admin))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> balances.workspace(hrHead, start, admin)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void verifiedMonthlyAccrualUsesLastPolicyAndThreshold() {
        long employee = newFund();
        var first = assignments.assign(employee,new Assign(policy().id(),null,TODAY,"initial"),OWNER);
        var second = policies.create(new PolicyCreate(code(),"second",TODAY,new BigDecimal("1.5"),BigDecimal.TWO,"rev"),OWNER);
        assignments.assign(employee,new Assign(second.id(),first.id(),YEAR.plusDays(14),"replace"),OWNER);
        clock.day = YEAR.plusMonths(1);
        activate();
        long asset = evidence();
        var review = balances.monthlyReview(employee,YEAR,OWNER);
        assertThat(review.state()).isEqualTo("READY");
        assertThat(review.policy().monthlyDays()).isEqualByComparingTo("1.5");
        assertThat(review.history()).isEmpty();
        assertThatThrownBy(() -> balances.monthlyReview(employee,YEAR,member())).isInstanceOf(AccessDeniedException.class);
        var below = new Accrue(UUID.randomUUID(),YEAR,new BigDecimal("20"),new BigDecimal("9.5"),asset,"verify");
        assertThat(recordBalance(employee,below).outcome()).isEqualTo("BELOW_THRESHOLD");
        var noCredit = balances.monthlyReview(employee,YEAR,OWNER).history().getFirst();
        assertThat(noCredit.entryNo()).isNull();
        assertThat(noCredit.qualifyingDays()).isEqualByComparingTo("9.5");
        var eligible = new Accrue(UUID.randomUUID(),YEAR,new BigDecimal("20"),BigDecimal.TEN,asset,"verified");
        var result = recordBalance(employee,eligible);
        assertThat(result.available()).isEqualByComparingTo("1.5");
        assertThat(recordBalance(employee,eligible).entryNo()).isOne();
        var posted = balances.monthlyReview(employee,YEAR,OWNER);
        assertThat(posted.canRecord()).isFalse();
        assertThat(posted.state()).isEqualTo("POSTED");
        assertThat(posted.history()).extracting(ReviewDecision::outcome).containsExactly("POSTED", "BELOW_THRESHOLD");
        assertThat(posted.history().getFirst().availableBefore()).isEqualByComparingTo("0");
        assertThat(posted.history().getFirst().availableAfter()).isEqualByComparingTo("1.5");
        assertThat(id("select policy_id from leave_balance_transactions where entitlement_id=?",result.entitlementId())).isEqualTo(second.id());
        assertThatThrownBy(() -> recordBalance(employee,new Accrue(UUID.randomUUID(),YEAR,
                BigDecimal.TEN,BigDecimal.TEN,asset,"again"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> recordBalance(employee,new Adjust(eligible.requestKey(),TODAY,
                BigDecimal.ONE,asset,"reuse"))).isInstanceOf(ConflictException.class);
    }

    @Test void missingEvidenceOrPolicyRecordsIssueWithoutPosting() {
        long employee = newFund();
        assignments.assign(employee,new Assign(policy().id(),null,TODAY,"initial"),OWNER);
        long missing = newFund();
        clock.day = YEAR.plusMonths(1);
        var result = recordBalance(employee,new Accrue(UUID.randomUUID(),YEAR,null,null,null,"verify"));
        assertThat(result.outcome()).isEqualTo("ISSUE_EVIDENCE");
        assertThat(result.available()).isZero();
        assertThat(recordBalance(missing,new Accrue(UUID.randomUUID(),YEAR,BigDecimal.TEN,
                BigDecimal.TEN,evidence(),"verify")).outcome()).isEqualTo("ISSUE_POLICY");
        assertThat(id("select count(*) from leave_balance_transactions where employee_id in (?,?)",employee,missing)).isZero();
        assertThat(balances.balance(employee,YEAR,OWNER).issues()).extracting(Issue::code).containsExactly("ISSUE_EVIDENCE");
        recordBalance(employee,new Accrue(UUID.randomUUID(),YEAR,BigDecimal.TEN,BigDecimal.TEN,evidence(),"verified"));
        assertThat(balances.balance(employee,YEAR,OWNER).issues()).isEmpty();
    }

    @Test void verifiedLastWorkingDatePrecedesScheduledPolicyChange() {
        long employee = newFund();
        var old = policy();
        var initial = assignments.assign(employee,new Assign(old.id(),null,TODAY,"initial"),OWNER);
        var next = policies.create(new PolicyCreate(code(),"new",TODAY,BigDecimal.TWO,BigDecimal.ZERO,"rev"),OWNER);
        var lwd = YEAR.plusDays(13);
        assignments.assign(employee,new Assign(next.id(),initial.id(),lwd.plusDays(1),"replacement"),OWNER);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            long workflow = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'RESIGNATION',?,?,'Synthetic source') returning id", code(), ownerId, employee);
            jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values (?,?,?,?)", workflow, employee, lwd, lwd);
            jdbc.update("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?", lwd.plusDays(1), workflow);
        });
        clock.day = YEAR.plusMonths(2);
        activate();
        var result = recordBalance(employee,new Accrue(UUID.randomUUID(),YEAR,new BigDecimal("20"),
                BigDecimal.TEN,evidence(),"verified month"));
        assertThat(result.basisDate()).isEqualTo(lwd);
        assertThat(result.available()).isEqualByComparingTo("1");
        assertThatThrownBy(() -> recordBalance(employee,new Accrue(UUID.randomUUID(),YEAR.plusMonths(1),
                BigDecimal.TEN,BigDecimal.TEN,evidence(),"after LWD"))).isInstanceOf(BusinessRuleException.class);
    }

    @Test void failedCommitDoesNotCloseSourceOrCreditTarget() {
        long employee = newFund();
        var p = policies.create(new PolicyCreate(code(),"carry",TODAY,BigDecimal.ONE,BigDecimal.ONE,"cap"),OWNER);
        assignments.assign(employee,new Assign(p.id(),null,TODAY,"start"),OWNER);
        var source = recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"test"));
        var next = YEAR.plusYears(1);
        balances.execute(employee,next,new Open(UUID.randomUUID(),"open"),OWNER);
        clock.day = next;
        jdbc.execute("""
                create function test_balance_commit() returns trigger language plpgsql as $$
                begin if NEW.reason='CARRY_FAIL' then raise exception 'ROLLBACK_CARRY'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger test_balance_commit after insert on audit_logs deferrable initially deferred for each row execute function test_balance_commit()");
        var carry = new Carry(UUID.randomUUID(),"CARRY_FAIL");
        assertThatThrownBy(() -> balances.execute(employee,next,carry,OWNER)).hasStackTraceContaining("ROLLBACK_CARRY");
        assertThat(id("select count(*) from leave_balance_decisions where request_key=?",carry.requestKey())).isZero();
        assertThat(id("select count(*) from leave_year_transfers where source_id=?",source.entitlementId())).isZero();
        assertThat(balances.balance(employee,next,OWNER).available()).isZero();
    }

    @Test void adjustmentsAndReversalAreAppendOnly() {
        long employee = newFund();
        long asset = evidence();
        var first = recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,asset,"correction"));
        var second = recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE.negate(),asset,"reduce"));
        assertThatThrownBy(() -> recordBalance(employee,new Reverse(UUID.randomUUID(),first.entryNo(),asset,"negative")))
                .isInstanceOf(ConflictException.class);
        assertThat(recordBalance(employee,new Reverse(UUID.randomUUID(),second.entryNo(),asset,"undo")).available()).isEqualByComparingTo("2");
        assertThatThrownBy(() -> recordBalance(employee,new Reverse(UUID.randomUUID(),second.entryNo(),asset,"twice")))
                .isInstanceOf(ConflictException.class);
        assertThat(balances.balance(employee,YEAR,OWNER).adjustment()).isEqualByComparingTo("2");
        assertThat(id("select count(*) from leave_balance_transactions where employee_id=?",employee)).isEqualTo(3);
    }

    @Test void carryUsesSourceCapAndLocksSourceEvenWhenZero() {
        for (var cap : List.of(BigDecimal.ZERO, new BigDecimal("1.5"))) {
            long employee = newFund();
            var policy = policies.create(new PolicyCreate(code(),"annual",TODAY,BigDecimal.ONE,cap,"test"),OWNER);
            var initial = assignments.assign(employee,new Assign(policy.id(),null,TODAY,"start"),OWNER);
            var next = YEAR.plusYears(1);
            assignments.assign(employee,new Assign(policy().id(),initial.id(),next,"next"),OWNER);
            var source = recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,evidence(),"verified"));
            balances.execute(employee,next,new Open(UUID.randomUUID(),"next"),OWNER);
            var carry = new Carry(UUID.randomUUID(),"confirmed");
            assertThat(balances.carryReview(employee,next,OWNER).terms()).isNull();
            assertThatThrownBy(() -> balances.execute(employee,next,carry,OWNER)).isInstanceOf(BusinessRuleException.class);
            clock.day = next;
            activate();
            var preview = balances.carryReview(employee,next,OWNER);
            assertThat(preview.terms().cap()).isEqualByComparingTo(cap);
            assertThat(preview.state()).isEqualTo("READY");
            assertThat(preview.history()).isEmpty();
            var posted = balances.execute(employee,next,carry,OWNER);
            assertThat(posted.available()).isEqualByComparingTo(cap);
            assertThat(balances.execute(employee,next,carry,OWNER).available()).isEqualByComparingTo(cap);
            assertThat(balances.balance(employee,YEAR,OWNER).closed()).isTrue();
            var frozen = balances.carryReview(employee,next,OWNER);
            assertThat(frozen.state()).isEqualTo("POSTED");
            assertThat(frozen.terms().policyCode()).isEqualTo(policy.code());
            assertThat(frozen.history()).hasSize(1);
            assertThat(id("select policy_id from leave_year_transfers where source_id=?",source.entitlementId())).isEqualTo(policy.id());
            assertThatThrownBy(() -> recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"closed")))
                    .isInstanceOf(ConflictException.class);
            clock.day = TODAY;
        }
    }

    @Test void competingDebitsDoNotOverdraw() throws Exception {
        long employee = newFund();
        long asset = evidence();
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,asset,"credit"));
        var start = new CountDownLatch(1);
        Callable<Boolean> debit = () -> {
            start.await();
            try {
                recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE.negate(),asset,"debit"));
                return true;
            } catch (ConflictException expected) { return false; }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(debit);
            var b = pool.submit(debit);
            start.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        }
        assertThat(balances.balance(employee,YEAR,OWNER).available()).isZero();
    }

    private void shifts(long employee, boolean afternoon, LocalDate... days) {
        shiftsAt(employee,afternoon,LocalTime.of(13,30),days);
    }

    private void shiftsAt(long employee, boolean afternoon, LocalTime afternoonStart, LocalDate... days) {
        long department = id("insert into departments(code,name) values (?,?) returning id",code(),code());
        long team = id("insert into teams(code,name,department_id) values (?,?,?) returning id",code(),code(),department);
        if (employee!=hrHead) placement(employee,"EMPLOYEE",department,team,LocalDate.of(2020,1,1),null);
        long schedule = id("insert into work_schedules(code,revision_no,name,created_by_id) values (?,1,'annual',?) returning id",code(),ownerId);
        long settings = id("select id from organization_settings where revision=1");
        long assignment = id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,created_by_id,reason) values (?,?,DATE '2020-01-01',?,'test') returning id",employee,schedule,ownerId);
        for (var unit : afternoon ? List.of(Unit.MORNING_SHIFT,Unit.AFTERNOON_SHIFT) : List.of(Unit.MORNING_SHIFT)) {
            long shift = id("insert into shifts(code,name,slot) values (?,'test',?) returning id",code(),unit.name());
            var start = unit==Unit.MORNING_SHIFT ? LocalTime.of(8,0) : afternoonStart;
            var end = start.plusHours(4);
            long revision = id("""
                    insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,checkin_from,
                        checkin_to,checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id)
                    values (?,1,DATE '2020-01-01',?,?,?,?,?,?,0,0,?) returning id
                    """,shift,start,end,start.minusMinutes(30),start.plusMinutes(30),end.minusMinutes(30),end.plusMinutes(30),ownerId);
            jdbc.update("insert into work_schedule_days(schedule_id,weekday,slot,shift_id) select ?,d,?,? from generate_series(1,6) d",
                    schedule,unit.name(),shift);
            for (var day : days) {
                jdbc.update("""
                        insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,
                            shift_id,shift_revision_id,organization_settings_id,business_timezone,created_by_id)
                        values (?,?,?,1,?,?,?,?,?,'Asia/Ho_Chi_Minh',?)
                        """,employee,day,unit.name(),assignment,schedule,shift,revision,settings,ownerId);
            }
        }
    }

    private Draft draft(Type type, Detail... days) {
        return new Draft(UUID.randomUUID(),null,type,"leave",List.of(days));
    }

    private RequestView submit(RequestView draft) {
        return requests.submit(draft.employeeId(),draft.id(),new Submit(UUID.randomUUID(),draft.version()),OWNER);
    }

    @Test void draftEditRetryAndUnpaidRouting() {
        long employee = employee(true);
        shifts(employee,true,TODAY);
        var create = draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.DAY));
        var first = requests.save(employee,null,create,OWNER);
        assertThat(first.requestedDays()).isEqualByComparingTo("1");
        assertThat(requests.save(employee,null,create,OWNER).id()).isEqualTo(first.id());
        var edit = new Draft(UUID.randomUUID(),first.version(),Type.UNPAID_LEAVE,"edit",List.of(new Detail(TODAY,Unit.AFTERNOON_SHIFT)));
        var current = requests.save(employee,first.id(),edit,OWNER);
        assertThat(current.requestedDays()).isEqualByComparingTo("0.5");
        assertThatThrownBy(() -> submit(first)).isInstanceOf(ConflictException.class);
        var action = new Submit(UUID.randomUUID(),current.version());
        var sent = requests.submit(employee,first.id(),action,OWNER);
        assertThat(sent.status()).isEqualTo("PENDING_HR_APPROVAL");
        assertThat(sent.warnings()).contains("LEAVE_HR_UNAVAILABLE");
        assertThat(requests.submit(employee,first.id(),action,OWNER).version()).isEqualTo(sent.version());
        assertThat(id("select count(*) from workflow_issues where request_id=? and blocking",first.id())).isOne();
        assertThat(id("select count(*) from leave_balance_transactions where employee_id=?",employee)).isZero();
        assertThatThrownBy(() -> requests.save(employee,first.id(),new Draft(UUID.randomUUID(),sent.version(),Type.UNPAID_LEAVE,
                "illegal",edit.details()),OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void validateSlotsWindowAndSubmitCutoff() {
        long employee = employee(true);
        shifts(employee,false,TODAY);
        var morning = new Detail(TODAY,Unit.MORNING_SHIFT);
        for (var invalid : List.of(draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.DAY)),
                draft(Type.UNPAID_LEAVE,morning,morning),draft(Type.UNPAID_LEAVE,new Detail(TODAY.minusDays(1),Unit.MORNING_SHIFT)),
                draft(Type.UNPAID_LEAVE,new Detail(TODAY.plusMonths(2),Unit.MORNING_SHIFT))))
            assertThatThrownBy(() -> requests.save(employee,null,invalid,OWNER)).isInstanceOf(BusinessRuleException.class);
        clock.time = LocalTime.of(12,0,59);
        var first = requests.save(employee,null,draft(Type.UNPAID_LEAVE,morning),OWNER);
        clock.time = LocalTime.of(12,1);
        assertThatThrownBy(() -> submit(first)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void annualFundingAndConflict() {
        long employee = newFund();
        shifts(employee,true,TODAY);
        var policy = policy();
        assignments.assign(employee,new Assign(policy.id(),null,TODAY,"initial"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,evidence(),"test"));
        var first = requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(TODAY,Unit.DAY)),OWNER);
        var second = requests.save(employee,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER);
        assertThat(balances.balance(employee,YEAR,OWNER).pending()).isZero();
        submit(first);
        assertThatThrownBy(() -> submit(second)).isInstanceOf(ConflictException.class);
        assertThat(id("select policy_id from leave_requests where request_id=?",first.id())).isEqualTo(policy.id());
        var balance = balances.balance(employee,YEAR,OWNER);
        assertThat(balance.available()).isEqualByComparingTo("1");
        assertThat(balance.pending()).isEqualByComparingTo("1");
        assertThat(id("select count(*) from leave_request_days where request_id=? and blocks_overlap",first.id())).isEqualTo(2);
    }

    @Test void crossYearFundingFailureLeavesDraftAndAllBalancesUntouched() {
        long employee = newFund();
        var next = YEAR.plusYears(1);
        var last = next.minusDays(1);
        shifts(employee,false,last,next);
        assignments.assign(employee,new Assign(policy().id(),null,TODAY,"initial"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"test"));
        clock.day = last;
        var draft = requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(last,Unit.MORNING_SHIFT),
                new Detail(next,Unit.MORNING_SHIFT)),OWNER);
        assertThatThrownBy(() -> submit(draft)).isInstanceOf(ConflictException.class);
        balances.execute(employee,next,new Open(UUID.randomUUID(),"new year"),OWNER);
        assertThatThrownBy(() -> submit(draft)).isInstanceOf(ConflictException.class);
        assertThat(balances.balance(employee,YEAR,OWNER).pending()).isZero();
        assertThat(id("select count(*) from workflow_requests where id=? and status='DRAFT'",draft.id())).isOne();
        assertThat(id("select count(*) from leave_balance_transactions where related_leave_request_id=?",draft.id())).isZero();
    }

    @Test void selfAndDelegatedPermissions() throws Exception {
        String self = member();
        long employee = id("select employee_id from user_accounts where username=?",self);
        shifts(employee,false,TODAY);
        grant(self,"SELF","leave.create");
        String path = "/api/leave/employees/"+employee+"/requests";
        String body = """
                {"requestKey":"%s","leaveType":"UNPAID_LEAVE","reason":"test",
                 "details":[{"date":"2030-01-02","unit":"MORNING_SHIFT"}]}
                """.formatted(UUID.randomUUID());
        mvc.perform(post(path).with(user(member())).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).with(user(self)).contentType("application/json").content(body.replace("\"reason\"","\"requestedDays\":3,\"reason\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(self)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.requestedDays").value(0.5));
    }

    @Test void pendingAcrossTwoFundedYearsUsesSeparateReservesAndFrozenCap() {
        long employee = newFund();
        var next = YEAR.plusYears(1);
        var last = next.minusDays(1);
        shifts(employee,false,last,next);
        var p = policies.create(new PolicyCreate(code(),"source",TODAY,BigDecimal.ONE,BigDecimal.TWO,"cap"),OWNER);
        assignments.assign(employee,new Assign(p.id(),null,TODAY,"initial"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"source credit"));
        long target = balances.execute(employee,next,new Open(UUID.randomUUID(),"next"),OWNER).entitlementId();
        // Existing confirmed target credit is a fixture. Submission must not create or forecast it.
        jdbc.update("""
                insert into leave_balance_transactions(entitlement_id,entry_no,employee_id,transaction_kind,days,
                    available_before,business_date,actor_id,reason,evidence_asset_id,idempotency_key)
                values (?,1,?,'ADJUSTMENT',1,0,?,?,'confirmed fixture',?,?)
                """,target,employee,next,ownerId,evidence(),code());
        clock.day = last;
        var request = requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(last,Unit.MORNING_SHIFT),
                new Detail(next,Unit.MORNING_SHIFT)),OWNER);
        submit(request);
        for (var start : List.of(YEAR,next)) {
            var balance = balances.balance(employee,start,OWNER);
            assertThat(balance.pending()).isEqualByComparingTo("0.5");
            assertThat(balance.available()).isEqualByComparingTo("0.5");
        }
        clock.day = next;
        balances.execute(employee,next,new Carry(UUID.randomUUID(),"carry"),OWNER);
        var closed = balances.balance(employee,YEAR,OWNER);
        assertThat(closed.priorYearPendingReserve()).isEqualByComparingTo("0.5");
        assertThat(closed.pending()).isZero();
        assertThat(balances.balance(employee,next,OWNER).carryForward()).isEqualByComparingTo("0.5");
        assertThat(id("select count(*) from leave_balance_transactions where related_leave_request_id=?",request.id())).isEqualTo(2);
    }

    @Test void simultaneousSubmissionsOccupyOneSlotAndChargeOnce() throws Exception {
        long employee = newFund();
        shifts(employee,false,TODAY);
        assignments.assign(employee,new Assign(policy().id(),null,TODAY,"start"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,evidence(),"credit"));
        var morning = new Detail(TODAY,Unit.MORNING_SHIFT);
        var first = requests.save(employee,null,draft(Type.ANNUAL_LEAVE,morning),OWNER);
        var second = requests.save(employee,null,draft(Type.ANNUAL_LEAVE,morning),OWNER);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(first,second).stream().map(view -> pool.submit(() -> {
                start.await();
                try { submit(view); return true; }
                catch (ConflictException expected) { return false; }
            })).toList();
            start.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(balances.balance(employee,YEAR,OWNER).pending()).isEqualByComparingTo("0.5");
        assertThat(id("select count(*) from leave_request_days where employee_id=? and blocks_overlap",employee)).isOne();
    }

    @Test void failedSubmissionCommitRestoresDraftAndFunds() {
        long employee = newFund();
        shifts(employee,false,TODAY);
        assignments.assign(employee,new Assign(policy().id(),null,TODAY,"start"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"credit"));
        var draft = new Draft(UUID.randomUUID(),null,Type.ANNUAL_LEAVE,"SUBMIT_FAIL",
                List.of(new Detail(TODAY,Unit.MORNING_SHIFT)));
        var view = requests.save(employee,null,draft,OWNER);
        jdbc.execute("""
                create function test_leave_submit_commit() returns trigger language plpgsql as $$
                begin if NEW.action='LEAVE_REQUEST_SUBMIT' and NEW.reason='SUBMIT_FAIL'
                    then raise exception 'ROLLBACK_SUBMIT'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger test_submit_commit after insert on audit_logs deferrable initially deferred for each row execute function test_leave_submit_commit()");
        assertThatThrownBy(() -> submit(view)).hasStackTraceContaining("ROLLBACK_SUBMIT");
        assertThat(id("select count(*) from workflow_requests where id=? and status='DRAFT' and version=?",view.id(),view.version())).isOne();
        assertThat(id("select count(*) from approval_tasks where request_id=?",view.id())).isZero();
        assertThat(id("select count(*) from leave_request_commands where request_id=? and operation='SUBMIT'",view.id())).isZero();
        assertThat(balances.balance(employee,YEAR,OWNER).pending()).isZero();
    }

    @Test void unavailableM1FallsBackToAuthorizedM2() throws Exception {
        long employee = employee(true);
        shifts(employee,false,TODAY);
        long department = id("select department_id from employee_assignments where employee_id=?",employee);
        long team = id("select team_id from employee_assignments where employee_id=?",employee);
        long m1 = employee(true);
        placement(m1,"TEAM_MANAGER",department,team,LocalDate.of(2020,1,1),null);
        jdbc.update("insert into manager_assignments(manager_id,team_id,effective_from,management_level) values (?,?,DATE '2020-01-01','TEAM_MANAGER')",m1,team);
        var username = member();
        long m2 = id("select employee_id from user_accounts where username=?",username);
        placement(m2,"DEPARTMENT_MANAGER",department,team,LocalDate.of(2020,1,1),null);
        jdbc.update("insert into manager_assignments(manager_id,department_id,effective_from,management_level) values (?,?,DATE '2020-01-01','DEPARTMENT_MANAGER')",m2,department);
        grant(username,"DEPARTMENT","leave.approve_manager");
        grant(username,"DEPARTMENT","leave.view");
        var sent = submit(requests.save(employee,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        assertThat(sent.status()).isEqualTo("PENDING_MANAGER_APPROVAL");
        assertThat(queries.queue(false,LeaveQueryDtos.QueueStage.MANAGER,LeaveQueryDtos.QueueMode.MINE,null,username).items())
                .extracting(row -> row.request().id()).containsExactly(sent.id());
        assertThat(queries.queue(false,LeaveQueryDtos.QueueStage.HR,null,null,username).items()).isEmpty();
        String inbox = "/api/my-tasks/work";
        mvc.perform(get(inbox).param("kind","LEAVE").with(user(username))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].requestId").value(sent.id()))
                .andExpect(jsonPath("$.items[0].step").value("MANAGER"));
        assertThat(queries.detail(employee,sent.id(),username).review()).singleElement().satisfies(action -> {
            assertThat(action.approve()).isTrue();
            assertThat(action.reject()).isFalse();
        });
        assertThat(id("select assigned_to_id from approval_tasks where request_id=? and step_no=1",sent.id()))
                .isEqualTo(id("select id from user_accounts where employee_id=?",m2));
        assertThat(id("select count(*) from approval_tasks where request_id=? and status='WAITING'",sent.id())).isOne();
        var next = workflow.act(employee,sent.id(),action(sent.version(),Operation.APPROVE),username);
        assertThat(next.status()).isEqualTo("PENDING_HR_APPROVAL");
        mvc.perform(get(inbox).with(user(username))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        assertThat(id("select count(*) from leave_approval_evidence where request_id=?",sent.id())).isZero();
        var finalActor = authorized("leave.approve_hr","leave.view");
        var dispatcher = authorized("leave.reroute","leave.view");
        mvc.perform(get(inbox).with(user(dispatcher))).andExpect(status().isForbidden());
        long replacement = id("select id from user_accounts where username=?",finalActor);
        assertThat(queries.detail(employee,sent.id(),dispatcher).review()).singleElement().satisfies(action -> {
            assertThat(action.reroute()).isTrue();
            assertThat(action.candidates()).extracting(LeaveQueryDtos.Approver::id).contains(replacement);
        });
        var assigned = workflow.act(employee,sent.id(),new LeaveWorkflowDtos.Command(UUID.randomUUID(),next.version(),
                Operation.REROUTE,replacement,"cover"),dispatcher);
        assertThat(queries.detail(employee,sent.id(),dispatcher).routing()).singleElement()
                .satisfies(event -> assertThat(event.alternate()).isEqualTo(replacement));
        assertThat(queries.queue(false,LeaveQueryDtos.QueueStage.HR,LeaveQueryDtos.QueueMode.MINE,null,finalActor).items())
                .extracting(row -> row.request().id()).containsExactly(sent.id());
        mvc.perform(get(inbox).param("search",sent.requestCode()).with(user(finalActor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].step").value("HR"))
                .andExpect(jsonPath("$.items[0].employee.name").doesNotExist());
        var approved = workflow.act(employee,sent.id(),action(assigned.version(),Operation.APPROVE),finalActor);
        assertThat(approved.status()).isEqualTo("APPROVED");
        mvc.perform(get(inbox).with(user(finalActor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        assertThat(id("select count(*) from approval_decisions where request_id=?",sent.id())).isEqualTo(2);
    }

    private String authorized(String... permissions) {
        var actor = member();
        for (var permission : permissions) grant(actor,"ORGANIZATION",permission);
        return actor;
    }

    private LeaveWorkflowDtos.Command action(long version, Operation operation) {
        return new LeaveWorkflowDtos.Command(UUID.randomUUID(),version,operation,null,"test action");
    }

    private Result route(RequestView pending, String approver) {
        var dispatcher = authorized("leave.reroute");
        long account = id("select id from user_accounts where username=?",approver);
        return workflow.act(pending.employeeId(),pending.id(),new LeaveWorkflowDtos.Command(
                UUID.randomUUID(),pending.version(),Operation.REROUTE,account,"cover vacancy"),dispatcher);
    }

    private RequestView annual(LocalDate day) {
        long employee = newFund();
        shifts(employee,true,day);
        var p = policies.create(new PolicyCreate(code(),"leave",TODAY,BigDecimal.ONE,new BigDecimal("1.5"),"test"),OWNER);
        assignments.assign(employee,new Assign(p.id(),null,TODAY,"initial"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,evidence(),"credit"));
        return submit(requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(day,Unit.DAY)),OWNER));
    }

    @Test void approveThenCancelOnlyThroughSeparateAuthorizedDecision() {
        var pending = annual(TODAY.plusDays(1));
        var employee = pending.employeeId();
        var approver = authorized("leave.approve_hr","leave.reject");
        var ready = route(pending,approver);
        var decision = action(ready.version(),Operation.APPROVE);
        assertThatThrownBy(() -> workflow.act(employee,pending.id(),decision,OWNER)).isInstanceOf(AccessDeniedException.class);
        var approved = workflow.act(employee,pending.id(),decision,approver);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(workflow.act(employee,pending.id(),decision,approver)).isEqualTo(approved);
        assertThat(id("select count(*) from approval_decisions where request_id=? and authority_source='ROLE' and role_grant_id is not null",pending.id())).isOne();
        var balance = balances.balance(employee,YEAR,OWNER);
        assertThat(balance.used()).isEqualByComparingTo("1");
        assertThat(balance.available()).isEqualByComparingTo("1");
        assertThat(balance.pending()).isZero();
        assertThatThrownBy(() -> workflow.act(employee,pending.id(),action(approved.version(),Operation.WITHDRAW),OWNER))
                .isInstanceOf(ConflictException.class);
        var cancelCommand = action(approved.version(),Operation.REQUEST_CANCEL);
        var cancel = workflow.act(employee,pending.id(),cancelCommand,OWNER);
        assertThat(cancel.status()).isEqualTo("PENDING_CANCELLATION_APPROVAL");
        assertThat(workflow.act(employee,pending.id(),cancelCommand,OWNER)).isEqualTo(cancel);
        assertThatThrownBy(() -> workflow.act(employee,pending.id(),action(cancel.originalVersion(),Operation.REQUEST_CANCEL),OWNER))
                .isInstanceOf(ConflictException.class).hasMessage("Đơn đã có yêu cầu hủy đang chờ duyệt.");
        var reviewer = authorized("leave.cancel_approve","leave.reject");
        var refused = workflow.act(employee,cancel.workflowId(),action(cancel.version(),Operation.REJECT),reviewer);
        assertThat(refused.originalStatus()).isEqualTo("APPROVED");
        assertThat(balances.balance(employee,YEAR,OWNER).used()).isEqualByComparingTo("1");
        var retry = workflow.act(employee,pending.id(),action(refused.originalVersion(),Operation.REQUEST_CANCEL),OWNER);
        var refund = workflow.act(employee,retry.workflowId(),action(retry.version(),Operation.APPROVE),reviewer);
        assertThat(refund.originalStatus()).isEqualTo("CANCELLED");
        assertThat(id("select count(*) from leave_effective_slots where request_id=?",pending.id())).isZero();
        assertThat(balances.balance(employee,YEAR,OWNER).used()).isZero();
        assertThat(balances.balance(employee,YEAR,OWNER).available()).isEqualByComparingTo("2");
        assertThat(id("select count(*) from leave_approval_evidence where request_id in (?,?)",pending.id(),retry.workflowId())).isEqualTo(2);
        assertThat(id("select count(*) from leave_request_days where request_id=? and blocks_overlap",pending.id())).isZero();
    }

    @Test void rejectChecksPermissionAndReleasesOnce() {
        var pending = annual(TODAY);
        var actor = authorized("leave.approve_hr");
        var ready = route(pending,actor);
        var reject = action(ready.version(),Operation.REJECT);
        assertThatThrownBy(() -> workflow.act(pending.employeeId(),pending.id(),reject,actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor,"ORGANIZATION","leave.reject");
        var rejected = workflow.act(pending.employeeId(),pending.id(),reject,actor);
        assertThat(rejected.status()).isEqualTo("REJECTED");
        assertThat(workflow.act(pending.employeeId(),pending.id(),reject,actor)).isEqualTo(rejected);
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).available()).isEqualByComparingTo("2");
        assertThat(id("select count(*) from leave_balance_transactions where related_leave_request_id=? and transaction_kind='RELEASE'",pending.id())).isOne();
    }

    @Test void withdrawLatePendingAcrossYearUsesOnlyRemainingFrozenCap() {
        var pending = annual(TODAY);
        var employee = pending.employeeId();
        var next = YEAR.plusYears(1);
        balances.execute(employee,next,new Open(UUID.randomUUID(),"next"),OWNER);
        clock.day = next;
        balances.execute(employee,next,new Carry(UUID.randomUUID(),"carry"),OWNER);
        assertThat(balances.balance(employee,next,OWNER).carryForward()).isEqualByComparingTo("1");
        assertThat(balances.carryReview(employee,next,OWNER).reserve().pending()).isEqualByComparingTo("1");
        balances.execute(employee,next,new Adjust(UUID.randomUUID(),next,BigDecimal.ONE.negate(),evidence(),"correction"),OWNER);
        var cancel = action(pending.version(),Operation.WITHDRAW);
        assertThatThrownBy(() -> workflow.act(employee,pending.id(),cancel,authorized("leave.create_for_others")))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(workflow.act(employee,pending.id(),cancel,OWNER).status()).isEqualTo("CANCELLED");
        assertThat(queries.detail(employee,pending.id(),OWNER).withdrawal().reason()).isEqualTo(cancel.reason());
        assertThat(balances.balance(employee,YEAR,OWNER).priorYearPendingReserve()).isZero();
        assertThat(balances.balance(employee,next,OWNER).carryForward()).isEqualByComparingTo("1.5");
        assertThat(balances.balance(employee,next,OWNER).available()).isEqualByComparingTo("0.5");
        var review = balances.carryReview(employee,next,OWNER);
        assertThat(review.terms().initialCarry()).isEqualByComparingTo("1");
        assertThat(review.reserve().releasedToTarget()).isEqualByComparingTo("0.5");
        assertThat(review.reserve().pending()).isEqualByComparingTo("0");
    }

    @Test void approveOldPendingConsumesReserveWithoutIncreasingCarry() {
        var pending = annual(TODAY);
        var approver = authorized("leave.approve_hr");
        var ready = route(pending, approver);
        var next = YEAR.plusYears(1);
        balances.execute(pending.employeeId(), next, new Open(UUID.randomUUID(),"next"), OWNER);
        clock.day = next;
        balances.execute(pending.employeeId(), next, new Carry(UUID.randomUUID(),"carry"), OWNER);
        assertThat(balances.carryReview(pending.employeeId(),next,OWNER).reserve().pending()).isEqualByComparingTo("1");
        var approve = action(ready.version(), Operation.APPROVE);
        var approved = workflow.act(pending.employeeId(),pending.id(),approve,approver);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(workflow.act(pending.employeeId(),pending.id(),approve,approver)).isEqualTo(approved);
        var review = balances.carryReview(pending.employeeId(),next,OWNER);
        assertThat(review.reserve().pending()).isEqualByComparingTo("0");
        assertThat(review.reserve().consumed()).isEqualByComparingTo("1");
        assertThat(review.reserve().releasedToTarget()).isEqualByComparingTo("0");
        assertThat(balances.balance(pending.employeeId(),next,OWNER).available()).isEqualByComparingTo("1");
    }

    @Test void cancellationCannotCrossShiftStart() {
        var pending = annual(TODAY);
        var actor = authorized("leave.approve_hr");
        var ready = route(pending,actor);
        var approved = workflow.act(pending.employeeId(),pending.id(),action(ready.version(),Operation.APPROVE),actor);
        var cancel = workflow.act(pending.employeeId(),pending.id(),action(approved.version(),Operation.REQUEST_CANCEL),OWNER);
        var cancellationReviewer = authorized("leave.cancel_approve","leave.view");
        assertThat(queries.detail(pending.employeeId(),pending.id(),cancellationReviewer).review()).singleElement()
                .satisfies(review -> assertThat(review.approve()).isTrue());
        clock.time = LocalTime.of(8,0);
        assertThat(queries.detail(pending.employeeId(),pending.id(),cancellationReviewer).review()).singleElement().satisfies(review -> {
            assertThat(review.approve()).isFalse();
            assertThat(review.approvalBlocker()).contains("Đơn đã bắt đầu");
        });
        assertThatThrownBy(() -> workflow.act(pending.employeeId(),cancel.workflowId(),action(cancel.version(),Operation.APPROVE),
                authorized("leave.cancel_approve"))).isInstanceOf(ConflictException.class);
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).used()).isEqualByComparingTo("1");
    }

    @Test void competingDecisionsSettleExactlyOnce() throws Exception {
        var pending = annual(TODAY);
        var actor = authorized("leave.approve_hr","leave.reject");
        var ready = route(pending,actor);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(Operation.APPROVE,Operation.REJECT).stream().map(op -> pool.submit(() -> {
                start.await();
                try { workflow.act(pending.employeeId(),pending.id(),action(ready.version(),op),actor); return true; }
                catch (ConflictException expected) { return false; }
            })).toList();
            start.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(id("select count(*) from approval_decisions where request_id=?",pending.id())).isOne();
        assertThat(id("select count(*) from leave_reservation_settlements where request_id=?",pending.id())).isOne();
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).pending()).isZero();
    }

    @Test void hrHeadRequiresBothCeoPermissionsAndProtectedScope() {
        shifts(hrHead,false,TODAY);
        var username = code().toLowerCase(Locale.ROOT)+"@peoplebase.test";
        jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username,ceo);
        grant(username,"ORGANIZATION","leave.approve_manager");
        grant(username,"ORGANIZATION","leave.approve_hr");
        long protectedRole = grant(username,"ORGANIZATION","leave.approve_protected");
        var sent = submit(requests.save(hrHead,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        assertThat(id("select count(*) from approval_tasks where request_id=? and step_code='CEO_MANAGER_HR'",sent.id())).isOne();
        var action = action(sent.version(),Operation.APPROVE);
        jdbc.update("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?",ownerId,protectedRole);
        assertThatThrownBy(() -> workflow.act(hrHead,sent.id(),action,username)).isInstanceOf(AccessDeniedException.class);
        grant(username,"ORGANIZATION","leave.approve_protected");
        assertThat(workflow.act(hrHead,sent.id(),action,username).status()).isEqualTo("APPROVED");
        assertThat(id("select count(*) from approval_decisions where request_id=? and protected_permission_id is not null",sent.id())).isOne();
    }

    @Test void decisionAuditFailureRollsBackReleaseAndTask() {
        var pending = annual(TODAY);
        var actor = authorized("leave.approve_hr","leave.reject");
        var ready = route(pending,actor);
        jdbc.execute("""
                create function test_leave_decision_commit() returns trigger language plpgsql as $$
                begin if NEW.action='LEAVE_REJECT' and NEW.reason='DECISION_FAIL'
                    then raise exception 'ROLLBACK_DECISION'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger test_leave_decision_commit after insert on audit_logs deferrable initially deferred for each row execute function test_leave_decision_commit()");
        var fail = new LeaveWorkflowDtos.Command(UUID.randomUUID(),ready.version(),Operation.REJECT,null,"DECISION_FAIL");
        assertThatThrownBy(() -> workflow.act(pending.employeeId(),pending.id(),fail,actor)).hasStackTraceContaining("ROLLBACK_DECISION");
        assertThat(id("select count(*) from approval_tasks where request_id=? and status='PENDING'",pending.id())).isOne();
        assertThat(id("select count(*) from approval_decisions where request_id=?",pending.id())).isZero();
        assertThat(id("select count(*) from leave_workflow_commands where request_key=?",fail.requestKey())).isZero();
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).pending()).isEqualByComparingTo("1");
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).available()).isEqualByComparingTo("1");
    }

    @Test void targetWithdrawsDelegatedDraftViaHttp() throws Exception {
        String owner = member();
        long role = grant(owner,"SELF","leave.create");
        long employee = id("select employee_id from user_accounts where username=?",owner);
        shifts(employee,false,TODAY);
        var draft = requests.save(employee,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER);
        String path = "/api/leave/employees/"+employee+"/requests/"+draft.id()+"/actions";
        String body = """
                {"requestKey":"%s","expectedVersion":%d,"operation":"WITHDRAW","reason":"withdraw"}
                """.formatted(UUID.randomUUID(),draft.version());
        mvc.perform(post(path).with(user(member())).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        jdbc.update("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?",ownerId,role);
        mvc.perform(post(path).with(user(owner)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        assertThat(id("select count(*) from workflow_requests where id=? and status='DRAFT' and version=?",draft.id(),draft.version())).isOne();
        grant(owner,"SELF","leave.create");
        mvc.perform(post(path).with(user(owner)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(id("select count(*) from leave_balance_transactions where employee_id=?",employee)).isZero();
    }

    // Seed only OT-owned facts through the real V4/V7/V9 constraints. This is not an OT engine.
    private long overtimeFixture(long employee, int seconds, BigDecimal rate, boolean approvalOnly) {
        // Future Leave overlap cases only reach approval. Credits use a completed historical occurrence.
        LocalDate workDate = approvalOnly ? YEAR : LocalDate.of(2025,1,1);
        long schedule = id("select schedule_id from employee_schedule_assignments where employee_id=?",employee);
        long assignment = id("select id from employee_schedule_assignments where employee_id=?",employee);
        long settings = id("select id from organization_settings where revision=1");
        long evidence = evidence();
        long policy = id("""
                insert into overtime_policies(code,revision_no,name,effective_from,backdate_days,confirmation_deadline_minutes,
                    max_details,normal_day_limit_minutes,scheduled_day_off_limit_minutes,holiday_limit_minutes,
                    week_limit_minutes,attendance_cycle_limit_minutes,approved_by_id,approved_at)
                values (?,1,'OT',DATE '2020-01-01',0,60,1,240,480,480,600,1200,?,TIMESTAMPTZ '2020-01-01 00:00Z') returning id
                """,code(),ownerId);
        long compPolicy = id("""
                insert into compensatory_policies(code,revision_no,day_context,effective_from,
                    credit_minutes_per_ot_minute,approved_by_id,approved_at,evidence_asset_id)
                values (?,1,'NORMAL_WORKING_DAY',DATE '2020-01-01',?,?,TIMESTAMPTZ '2020-01-01 00:00Z',?) returning id
                """,code(),rate,ownerId,evidence);
        long window = id("""
                insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,end_time,compensatory_policy_id)
                values (?,?,'NORMAL_WORKING_DAY','COMPENSATORY_LEAVE','18:00','22:00',?) returning id
                """,policy,schedule,compPolicy);
        long cycle = id("""
                insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,
                    organization_settings_id,business_timezone,created_by_id)
                values (?,1,1,0,DATE '2020-01-01',?,'Asia/Ho_Chi_Minh',?) returning id
                """,code(),settings,ownerId);
        long link = id("insert into attendance_cycle_schedules(cycle_id,schedule_id,effective_from) values (?,?,DATE '2020-01-01') returning id",
                cycle,schedule);
        long period = id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values (?,?,?,?) returning id",
                cycle,workDate,workDate.plusMonths(1).minusDays(1),ownerId);
        long requester = id("select id from user_accounts where username=?",member());
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(tx -> {
            long request = id("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                    values (?,'OVERTIME',?,?,'OT fixture') returning id
                    """,code(),requester,employee);
            jdbc.update("insert into overtime_requests(request_id,employee_id,policy_id,max_details,compensation_type) values (?,?,?,1,'COMPENSATORY_LEAVE')",
                    request,employee,policy);
            long detail = id("""
                    insert into overtime_request_details(request_id,employee_id,work_date,detail_no,policy_id,max_details,
                        compensation_type,compensatory_policy_id,schedule_assignment_id,schedule_id,day_context,
                        window_id,window_start,window_end,settings_id,business_timezone,requested_start,requested_end)
                    values (?,?,?,1,?,1,'COMPENSATORY_LEAVE',?,?,?,'NORMAL_WORKING_DAY',
                        ?,'18:00','22:00',?,'Asia/Ho_Chi_Minh','18:00','22:00') returning id
                    """,request,employee,workDate,policy,compPolicy,assignment,schedule,window,settings);
            long permission = id("select id from permissions where code='overtime.approve'");
            long task = id("""
                    insert into approval_tasks(request_id,step_no,step_code,required_permission_id,assigned_to_id,
                        routing_business_date,assigned_at,status,completed_at)
                    values (?,1,'OT',?,?,DATE '2024-12-31',TIMESTAMPTZ '2024-12-31 00:00Z','APPROVED',
                        TIMESTAMPTZ '2024-12-31 01:00Z') returning id
                    """,request,permission,ownerId);
            jdbc.update("update workflow_requests set status='PENDING',submitted_at=TIMESTAMPTZ '2024-12-31 00:00Z',current_step_no=1,routing_snapshot='{}' where id=?",request);
            jdbc.update("update overtime_request_details set approved_start=requested_start,approved_end=requested_end where id=?",detail);
            long decision = id("""
                    insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                        decision,decided_at,business_date,idempotency_key,permission_id,authority_source,authority_scope,authorization_snapshot)
                    values (?,?,?,'OVERTIME',?,?,'APPROVE',TIMESTAMPTZ '2024-12-31 01:00Z',DATE '2024-12-31',
                        ?,?,'SYSTEM_OWNER','ORGANIZATION','{}') returning id
                    """,task,request,requester,employee,ownerId,code(),permission);
            jdbc.update("update workflow_requests set status='APPROVED',decided_at=TIMESTAMPTZ '2024-12-31 01:00Z',current_step_no=null where id=?",request);
            jdbc.update("insert into overtime_approvals(request_id,employee_id,decision_id,approved_at) values (?,?,?,TIMESTAMPTZ '2024-12-31 01:00Z')",
                    request,employee,decision);
            if (approvalOnly) return request;
            jdbc.update("""
                    insert into attendance_policy_versions(revision_no,effective_from,approved_by_id,approved_at)
                    values (1,date '2020-01-01',?,timestamp '2020-01-01') on conflict do nothing
                    """,ownerId);
            long run = id("""
                    insert into attendance_calculation_runs(employee_id,work_date,revision_no,schedule_assignment_id,
                        schedule_id,organization_settings_id,business_timezone,policy_id,input_key,match_count,
                        result_count,evaluated_at,actor_id,reason)
                    select employee_id,work_date,1,schedule_assignment_id,schedule_id,settings_id,business_timezone,
                        (select id from attendance_policy_versions where revision_no=1),
                        attendance_calculation_input_key(employee_id,work_date,business_timezone),0,0,clock_timestamp(),?,'fixture'
                    from overtime_request_details where id=? returning id
                    """,ownerId,detail);
            long issue = id("""
                    insert into overtime_issues(detail_id,employee_id,code,blocking,details,created_by_id)
                    values (?,?,'CONFIRMATION_EXCEPTION',true,'MISSING_OR_OUTSIDE',?) returning id
                    """,detail,employee,ownerId);
            long calculation = id("""
                    insert into overtime_calculations(detail_id,employee_id,attendance_run_id,exception_code,issue_id,actor_id)
                    values (?,?,?,'MISSING_OR_OUTSIDE',?,?) returning id
                    """,detail,employee,run,issue,ownerId);
            jdbc.update("""
                    update overtime_issues set resolved_by_id=?,resolved_at=clock_timestamp(),resolution_reason='HR evidence'
                    where id=?
                    """,ownerId,issue);
            long confirmation = id("""
                    insert into overtime_confirmation_versions(detail_id,version_no,employee_id,work_date,schedule_id,window_id,
                        compensation_outcome,day_context,approved_period,period_id,cycle_id,cycle_schedule_id,outcome_status,
                        confirmed_start,confirmed_end,confirmed_by_id,confirmed_at,reason,adjustment_asset_id,calculation_id)
                    select id,1,employee_id,work_date,schedule_id,window_id,compensation_type,day_context,approved_span,
                        ?,?,?,'CONFIRMED',lower(approved_span),lower(approved_span)+? * interval '1 second',?,
                        TIMESTAMPTZ '2030-01-01 16:00Z','HR fixture',?,? from overtime_request_details where id=? returning id
                    """,period,cycle,link,seconds,ownerId,evidence,calculation,detail);
            jdbc.update("""
                    update overtime_request_details set confirmation_status='CONFIRMED',last_confirmation_no=1,
                        current_confirmation_no=1,current_actual_period=(select confirmed_period from overtime_confirmation_versions where id=?)
                    where id=?
                    """,confirmation,detail);
            return confirmation;
        });
    }

    private long compEmployee() {
        long employee = employee(true);
        shifts(employee,true,YEAR,TODAY,TODAY.plusDays(1));
        return employee;
    }

    private Credit credit(long employee, int seconds, BigDecimal rate) {
        return new Credit(UUID.randomUUID(),overtimeFixture(employee,seconds,rate,false),evidence(),"confirmed OT");
    }

    @Test void compUsesExactSecondsAndReturnsOriginalReservation() {
        long employee = compEmployee();
        var input = credit(employee,9601,new BigDecimal("1.5"));
        var receipt = comp.credit(employee,input,OWNER);
        assertThat(receipt.availableSeconds()).isEqualByComparingTo("14401.5");
        assertThat(comp.credit(employee,input,OWNER).postingId()).isEqualTo(receipt.postingId());
        assertThatThrownBy(() -> comp.credit(employee,new Credit(UUID.randomUUID(),input.confirmationId(),
                input.evidenceAssetId(),"again"),OWNER)).isInstanceOf(ConflictException.class);
        var leave = submit(requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,
                new Detail(TODAY.plusDays(1),Unit.MORNING_SHIFT)),OWNER));
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("1.5");
        assertThat(comp.balance(employee,OWNER).pendingSeconds()).isEqualByComparingTo("14400");
        String reviewer = authorized("leave.approve_hr");
        var ready = route(leave,reviewer);
        var approved = workflow.act(employee,leave.id(),action(ready.version(),Operation.APPROVE),reviewer);
        assertThat(id("select count(*) from leave_effective_slots where request_id=? and payable and reason_code='COMPENSATORY_LEAVE'",leave.id())).isOne();
        assertThat(comp.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("14400");
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("1.5");
        var cancel = workflow.act(employee,leave.id(),action(approved.version(),Operation.REQUEST_CANCEL),OWNER);
        workflow.act(employee,cancel.workflowId(),action(cancel.version(),Operation.APPROVE),authorized("leave.cancel_approve"));
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("14401.5");
        assertThat(comp.balance(employee,OWNER).usedSeconds()).isZero();
        assertThat(compLedger.findEntries(employee)).extracting(e -> e.getEntryKind()).containsExactly("CREDIT","RESERVE","CONSUME","REFUND");
        assertThat(id("select count(*) from leave_balance_transactions where employee_id=?",employee)).isZero();
    }

    @Test void compOneSecondShortCannotSubmit() {
        long employee = compEmployee();
        var input = credit(employee,14399,BigDecimal.ONE);
        assertThatThrownBy(() -> comp.credit(employee,input,member())).isInstanceOf(AccessDeniedException.class);
        comp.credit(employee,input,OWNER);
        var request = requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,new Detail(TODAY,Unit.AFTERNOON_SHIFT)),OWNER);
        assertThatThrownBy(() -> submit(request)).isInstanceOf(ConflictException.class);
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("14399");
        assertThat(id("select count(*) from approval_tasks where request_id=?",request.id())).isZero();
    }

    @Test void compExactFundingReleasedAfterWithdrawal() {
        long employee = compEmployee();
        comp.credit(employee,credit(employee,14400,BigDecimal.ONE),OWNER);
        var pending = submit(requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isZero();
        workflow.act(employee,pending.id(),action(pending.version(),Operation.WITHDRAW),OWNER);
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("14400");
        assertThat(compLedger.findEntry(employee,3L).orElseThrow().getEntryKind()).isEqualTo("RELEASE");
    }

    @Test void compSubMinuteHttpRetryScopeAndInputOwnership() throws Exception {
        long employee = compEmployee();
        var input = credit(employee,1,BigDecimal.ONE);
        String path = "/api/leave/employees/"+employee+"/compensatory-balance";
        String body = """
                {"requestKey":"%s","confirmationId":%d,"evidenceAssetId":%d,"reason":"confirmed OT"}
                """.formatted(input.requestKey(),input.confirmationId(),input.evidenceAssetId());
        mvc.perform(post(path+"/credits").with(user(OWNER)).contentType("application/json")
                .content(body.replace("}",",\"minutes\":999}"))).andExpect(status().isBadRequest());
        for (int attempt=0;attempt<2;attempt++)
            mvc.perform(post(path+"/credits").with(user(OWNER)).contentType("application/json").content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.creditedSeconds").value(1));
        mvc.perform(get(path).with(user(authorized("leave.administer_balance")))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(authorized("leave.view_compensatory"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableSeconds").value(1));
        var row = compLedger.findEntry(employee,1L).orElseThrow();
        assertThat(row.getMinutes()).isZero();
        assertThat(row.getDeltaSeconds()).isEqualByComparingTo("1");
        assertThat(row.getRemainderAfter()).isEqualByComparingTo("1");
        assertThat(id("select count(*) from overtime_postings where confirmation_id=?",input.confirmationId())).isOne();
    }

    @Test void compWorkspaceShowsAuthorizedSourceAndCommittedMovement() throws Exception {
        long employee = compEmployee();
        var input = credit(employee,61,new BigDecimal("1.5"));
        String path = "/api/leave/employees/"+employee+"/compensatory-balance";
        String roster = "/api/leave/compensatory-balances";
        String reader = authorized("leave.view_compensatory");
        mvc.perform(get(roster).with(user(reader))).andExpect(status().isForbidden());
        mvc.perform(get("/api/leave/compensatory-policies").with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].rate").isNotEmpty());
        mvc.perform(get(path+"/workspace").with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employee.name").doesNotExist()).andExpect(jsonPath("$.balance").doesNotExist());
        mvc.perform(get(path+"/ot-sources").with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].canCredit").value(false));
        mvc.perform(get("/api/leave/employees/"+hrHead+"/compensatory-balance/workspace").with(user(reader)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/leave/employees/"+hrHead+"/compensatory-balance/ot-sources").with(user(reader)))
                .andExpect(status().isForbidden());
        mvc.perform(get(path+"/ot-sources").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].confirmationId").value(input.confirmationId()))
                .andExpect(jsonPath("$[0].expectedSeconds").value("91.5"))
                .andExpect(jsonPath("$[0].canCredit").value(true));
        assertThat(id("select count(*) from compensatory_leave_accounts where employee_id=?",employee)).isZero();

        comp.credit(employee,input,OWNER);
        String code = jdbc.queryForObject("select employee_code from employees where id=?",String.class,employee);
        mvc.perform(get(roster).with(user(OWNER)).param("search",code))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].balance.availableSeconds").value(91.5));
        mvc.perform(get(path+"/workspace").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.history[0].availableBefore").value(0))
                .andExpect(jsonPath("$.history[0].entry.availableAfter").value(91.5))
                .andExpect(jsonPath("$.history[0].policy.revisionNo").value(1))
                .andExpect(jsonPath("$.history[0].confirmationId").value(input.confirmationId()))
                .andExpect(jsonPath("$.history[0].actorId").value(ownerId));
        mvc.perform(get(path+"/ot-sources").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].canCredit").value(false))
                .andExpect(jsonPath("$[0].deltaSeconds").value("0"));
    }

    @Test void compRejectReturnsBothShiftsWithoutAnnualFund() {
        long employee = compEmployee();
        comp.credit(employee,credit(employee,14400,BigDecimal.TWO),OWNER);
        var pending = submit(requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,new Detail(TODAY,Unit.DAY)),OWNER));
        assertThat(comp.balance(employee,OWNER).pendingSeconds()).isEqualByComparingTo("28800");
        String actor = authorized("leave.approve_hr","leave.reject");
        var ready = route(pending,actor);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.REJECT),actor);
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("28800");
        assertThat(comp.balance(employee,OWNER).pendingSeconds()).isZero();
        assertThat(id("select count(*) from leave_entitlements where employee_id=?",employee)).isZero();
    }

    @Test void compUnavailableOrWrongEmployeeSourceNeverCreatesBalance() throws Exception {
        long employee = compEmployee();
        var input = credit(employee,3600,BigDecimal.ONE);
        long other = compEmployee();
        assertThatThrownBy(() -> comp.credit(other,input,OWNER)).isInstanceOf(ResourceNotFoundException.class);
        jdbc.update("""
                insert into overtime_issues(detail_id,employee_id,code,blocking,details,created_by_id)
                select detail_id,employee_id,'ELIGIBILITY',true,'reconcile source',? from overtime_confirmation_versions where id=?
                """,ownerId,input.confirmationId());
        assertThatThrownBy(() -> comp.credit(employee,input,OWNER)).isInstanceOf(ConflictException.class);
        mvc.perform(get("/api/leave/employees/"+employee+"/compensatory-balance/ot-sources").with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThat(id("select count(*) from compensatory_leave_accounts where employee_id in (?,?)",employee,other)).isZero();
    }

    @Test void compRacingCreditsPostOnlyOneGrant() throws Exception {
        long employee = compEmployee();
        var first = credit(employee,60,BigDecimal.ONE);
        var second = new Credit(UUID.randomUUID(),first.confirmationId(),first.evidenceAssetId(),"again");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(first,second).stream().map(c -> pool.submit(() -> {
                start.await();
                try { comp.credit(employee,c,OWNER); return true; }
                catch (ConflictException expected) { return false; }
            })).toList();
            start.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("60");
        assertThat(id("select count(*) from overtime_postings where employee_id=?",employee)).isOne();
    }

    @Test void compCreditCommitFailureRollsBackAccountPostingAndLedger() {
        long employee = compEmployee();
        var input = credit(employee,3600,BigDecimal.ONE);
        jdbc.execute("""
                create function test_comp_commit() returns trigger language plpgsql as $$
                begin if NEW.action='LEAVE_COMPENSATORY_CREDIT' and NEW.reason='COMP_FAIL'
                    then raise exception 'ROLLBACK_COMP'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger test_comp_commit after insert on audit_logs deferrable initially deferred for each row execute function test_comp_commit()");
        var fail = new Credit(input.requestKey(),input.confirmationId(),input.evidenceAssetId(),"COMP_FAIL");
        assertThatThrownBy(() -> comp.credit(employee,fail,OWNER)).hasStackTraceContaining("ROLLBACK_COMP");
        assertThat(id("select count(*) from overtime_postings where employee_id=?",employee)).isZero();
        assertThat(id("select count(*) from compensatory_leave_accounts where employee_id=?",employee)).isZero();
        assertThat(compLedger.findEntries(employee)).isEmpty();
    }

    private long resignation(long employee, LocalDate last) {
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(tx -> {
            long request = id("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                    values (?,'RESIGNATION',?,?,'Synthetic source') returning id
                    """,code(),ownerId,employee);
            jdbc.update("""
                    insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
                    values (?,?,?,?)
                    """,request,employee,last,last);
            jdbc.update("""
                    update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',
                        routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?
                    """,last.plusDays(1),request);
            return request;
        });
    }

    @Test void resignationWaitsForWithdrawalAndRelease() {
        var pending = annual(TODAY.plusDays(1));
        long request = resignation(pending.employeeId(),TODAY);
        assertThat(id("select count(*) from leave_resignation_exceptions where resignation_id=?",request)).isEqualTo(2);
        jdbc.update("""
                update resignation_requests set contract_basis_confirmed_by_id=?,reconciliation_completed_at=current_timestamp
                where request_id=?
                """,ownerId,request);
        String complete = "update workflow_requests set status='COMPLETED' where id=?";
        assertThatThrownBy(() -> jdbc.update(complete,request)).hasStackTraceContaining("Resolve Leave");
        workflow.act(pending.employeeId(),pending.id(),action(pending.version(),Operation.WITHDRAW),OWNER);
        assertThat(balances.balance(pending.employeeId(),YEAR,OWNER).pending()).isZero();
        assertThat(jdbc.update(complete,request)).isOne();
    }

    @Test void approvedLeaveBlocksInactiveApplicationAndLosesEffectAfterLastDay() {
        var pending = annual(TODAY.plusDays(1));
        var employee = pending.employeeId();
        var reviewer = authorized("leave.approve_hr");
        var ready = route(pending,reviewer);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        assertThat(id("""
                select count(*) from leave_effective_slots where request_id=? and presence='EXCUSED_LEAVE'
                    and covering_reason='APPROVED_LEAVE' and reason_code='ANNUAL_LEAVE' and payable
                """,pending.id())).isEqualTo(2);
        assertThatThrownBy(() -> new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(tx -> {
                    long request = id("""
                            insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                            values (?,'TEMPORARY_INACTIVE',?,?,'Synthetic source') returning id
                            """,code(),ownerId,employee);
                    var day = TODAY.plusDays(1);
                    jdbc.update("insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date) values (?,?,?,?)",
                            request,employee,day,day);
                    jdbc.update("""
                            update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',
                                routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?
                            """,day,request);
                    jdbc.update("""
                            insert into employee_status_periods(employee_id,status,effective_from,effective_to,source_request_id,actor_username)
                            values (?,'TEMPORARILY_INACTIVE',?,?,?,?)
                            """,employee,day,day.plusDays(1),request,OWNER);
                })).hasStackTraceContaining("Resolve approved Leave");
        resignation(employee,TODAY);
        assertThat(id("select count(*) from leave_effective_slots where request_id=?",pending.id())).isZero();
        assertThat(id("select count(*) from leave_resignation_exceptions where request_id=?",pending.id())).isEqualTo(2);
        assertThat(balances.balance(employee,YEAR,OWNER).used()).isEqualByComparingTo("1");
    }

    @Test void overtimeApprovalUsesHalfOpenShiftAndUnpaidLeaveHasNoCredit() {
        clock.day = YEAR;
        var reviewer = authorized("leave.approve_hr");
        for (var start : List.of(LocalTime.of(14,0),LocalTime.of(14,1))) {
            long employee = employee(true);
            shiftsAt(employee,true,start,YEAR);
            var pending = submit(requests.save(employee,null,draft(Type.UNPAID_LEAVE,
                    new Detail(YEAR,Unit.AFTERNOON_SHIFT)),OWNER));
            var ready = route(pending,reviewer);
            workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
            assertThat(id("select count(*) from leave_effective_slots where request_id=? and not payable",pending.id())).isOne();
            if (start.getMinute()==0) {
                overtimeFixture(employee,3600,BigDecimal.ONE,true);
            } else {
                assertThatThrownBy(() -> overtimeFixture(employee,3600,BigDecimal.ONE,true))
                        .hasStackTraceContaining("Overtime overlaps approved Leave");
            }
        }
    }

    @Test void requestQueryFiltersActualDatesAndPaginatesWithoutSplittingRequests() throws Exception {
        long employee = employee(true);
        shifts(employee,true,TODAY,TODAY.plusDays(1),TODAY.plusDays(2));
        var reader = authorized("leave.view");
        // The organization-wide list also includes requests from earlier fixtures.
        var filter = new LeaveQueryDtos.ManagementFilter(null,null,null,null,null,null,null,1);
        long visibleBefore = queries.management(filter,reader).counts().visible();
        var first = submit(requests.save(employee,null,draft(Type.UNPAID_LEAVE,
                new Detail(TODAY,Unit.DAY),new Detail(TODAY.plusDays(2),Unit.MORNING_SHIFT)),OWNER));
        var second = requests.save(employee,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY.plusDays(1),Unit.DAY)),OWNER);
        String url = "/api/leave/employees/"+employee+"/requests";
        mvc.perform(get(url).with(user(reader)).param("limit","1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(second.id()))
                .andExpect(jsonPath("$.nextBeforeId").value(second.id()));
        mvc.perform(get(url).with(user(reader)).param("beforeId",Long.toString(second.id()))
                        .param("status","PENDING").param("leaveType","UNPAID_LEAVE").param("to",TODAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first.id()))
                .andExpect(jsonPath("$.items[0].requestedDays").value(1.5))
                .andExpect(jsonPath("$.items[0].status").value(first.status()));
        String gap = TODAY.plusDays(1).toString();
        mvc.perform(get(url).with(user(reader)).param("from",gap).param("to",gap).param("status","PENDING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(url).with(user(reader)).param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(get(url).with(user(reader)).param("from",gap).param("to",TODAY.toString()))
                .andExpect(status().isBadRequest());
        String workspace = "/api/leave/management-requests";
        mvc.perform(get(workspace).with(user(reader)).param("limit","1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.visible").value(visibleBefore + 2))
                .andExpect(jsonPath("$.items[0].request.id").value(second.id()))
                .andExpect(jsonPath("$.items[0].employee.name").isEmpty())
                .andExpect(jsonPath("$.nextBeforeId").value(second.id()));
        mvc.perform(get(workspace).with(user(reader)).param("limit","1").param("beforeId",Long.toString(second.id())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].request.id").value(first.id()))
                .andExpect(jsonPath("$.counts.visible").value(visibleBefore + 2));
        mvc.perform(get(workspace).with(user(reader)).param("search",first.requestCode()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.visible").value(1))
                .andExpect(jsonPath("$.items[0].request.id").value(first.id()));
    }

    @Test void requestHistoryRequiresScopeAndProtectedPermission() throws Exception {
        var pending = annual(TODAY);
        String url = "/api/leave/employees/"+pending.employeeId()+"/requests/"+pending.id();
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).with(user(authorized("leave.create")))).andExpect(status().isForbidden());
        String self = member();
        grant(self,"SELF","leave.view");
        mvc.perform(get(url).with(user(self))).andExpect(status().isForbidden());
        mvc.perform(get("/api/leave/management-requests").with(user(self))).andExpect(status().isForbidden());
        var reader = authorized("leave.view");
        mvc.perform(get("/api/leave/employees/"+employee(true)+"/requests/"+pending.id()).with(user(reader)))
                .andExpect(status().isNotFound());
        String protectedUrl = "/api/leave/employees/"+hrHead+"/requests";
        mvc.perform(get(protectedUrl).with(user(reader))).andExpect(status().isForbidden());
        grant(reader,"ORGANIZATION","leave.view_protected");
        mvc.perform(get(protectedUrl).with(user(reader))).andExpect(status().isOk());
    }

    @Test void requestHistoryLinksCancellationAndExcludesPrivateCommandData() throws Exception {
        var pending = annual(TODAY.plusDays(1));
        var reviewer = authorized("leave.approve_hr");
        var ready = route(pending,reviewer);
        long employee = pending.employeeId();
        var approved = workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        var cancelCommand = action(approved.version(),Operation.REQUEST_CANCEL);
        var cancel = workflow.act(employee,pending.id(),cancelCommand,OWNER);
        workflow.act(employee,cancel.workflowId(),action(cancel.version(),Operation.APPROVE),authorized("leave.cancel_approve"));
        mvc.perform(get("/api/leave/employees/"+employee+"/requests/"+pending.id()).with(user(authorized("leave.view"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("CANCELLED"))
                .andExpect(jsonPath("$.shifts[0].unit").value("MORNING_SHIFT"))
                .andExpect(jsonPath("$.shifts[1].unit").value("AFTERNOON_SHIFT"))
                .andExpect(jsonPath("$.cancellations[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.cancellations[0].requestCode").value("LC-"+cancelCommand.requestKey()))
                .andExpect(jsonPath("$.cancellations[0].reason").value(cancelCommand.reason()))
                .andExpect(jsonPath("$.cancellations[0].submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.events.length()").value(6))
                .andExpect(jsonPath("$.events[4].operation").value("REQUEST_CANCEL"))
                .andExpect(jsonPath("$.events[4].workflowId").value(cancel.workflowId()))
                .andExpect(jsonPath("$.events[5].status").value("APPROVED"))
                .andExpect(jsonPath("$.events[0].payload").doesNotExist())
                .andExpect(jsonPath("$.events[0].requestKey").doesNotExist());
    }

    @Autowired LeaveCorrectionService corrections;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"0", "0.5", "1", "CHAIN"})
    void crossYearCorrectionUsesFrozenCapAndAtomicFunding(String capText) throws Exception {
        long employee = newFund();
        var next = YEAR.plusYears(capText.equals("CHAIN")?2:1);
        shifts(employee,false,TODAY,next.plusDays(1));
        var policy = policies.create(new PolicyCreate(code(),"reconcile",TODAY,BigDecimal.ONE,
                capText.equals("CHAIN")?BigDecimal.ONE:new BigDecimal(capText),"cap"),OWNER);
        assignments.assign(employee,new Assign(policy.id(),null,TODAY,"annual"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.ONE,evidence(),"fund"));
        var pending=submit(requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        var reviewer=authorized("leave.approve_hr");
        var ready=route(pending,reviewer);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        long original=id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id());
        clock.day=next.plusDays(2);
        if(capText.equals("CHAIN")) {
            balances.execute(employee,YEAR.plusYears(1),new Open(UUID.randomUUID(),"intermediate year"),OWNER);
            balances.execute(employee,YEAR.plusYears(1),new Carry(UUID.randomUUID(),"first rollover"),OWNER);
        }
        balances.execute(employee,next,new Open(UUID.randomUUID(),"next"),OWNER);
        balances.execute(employee,next,new Carry(UUID.randomUUID(),"frozen rollover"),OWNER);
        var input=new Correction(UUID.randomUUID(),0L,original,new Detail(next.plusDays(1),Unit.MORNING_SHIFT),evidence(),"move across year");
        if (capText.equals("0")) {
            assertThatThrownBy(()->corrections.correct(employee,pending.id(),input,OWNER)).isInstanceOf(ConflictException.class);
            assertThat(id("select count(*) from leave_correction_funding where request_key=?",input.requestKey())).isZero();
            assertThat(id("select scheduled_shift_id from leave_current_days where request_id=?",pending.id())).isEqualTo(original);
            return;
        }
        if(capText.equals("1")) {
            jdbc.execute("create function fail_cross_year_correction() returns trigger language plpgsql as $$ begin if NEW.action='LEAVE_SHIFT_CORRECTION' then raise exception 'CROSS_YEAR_ROLLBACK'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_cross_year_correction after insert on audit_logs deferrable initially deferred for each row execute function fail_cross_year_correction()");
            try {
                assertThatThrownBy(()->corrections.correct(employee,pending.id(),input,OWNER)).hasStackTraceContaining("CROSS_YEAR_ROLLBACK");
                assertThat(id("select count(*) from leave_correction_funding where request_key=?",input.requestKey())).isZero();
                assertThat(balances.balance(employee,next,OWNER).available()).isEqualByComparingTo("0.5");
            } finally {
                jdbc.execute("drop trigger fail_cross_year_correction on audit_logs");
                jdbc.execute("drop function fail_cross_year_correction()");
            }
            try(var pool=Executors.newFixedThreadPool(2)) {
                var gate=new CyclicBarrier(2);
                Callable<Revision> act=()->{gate.await(10,TimeUnit.SECONDS);return corrections.correct(employee,pending.id(),input,OWNER);};
                var a=pool.submit(act);var b=pool.submit(act);
                assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));
            }
        }
        var result=corrections.correct(employee,pending.id(),input,OWNER);
        assertThat(corrections.correct(employee,pending.id(),input,OWNER)).isEqualTo(result);
        assertThat(id("select count(*) from leave_request_days where request_id=? and scheduled_shift_id=?",pending.id(),original)).isOne();
        assertThat(balances.balance(employee,YEAR,OWNER).used()).isEqualByComparingTo("0");
        assertThat(balances.balance(employee,next,OWNER).used()).isEqualByComparingTo("0.5");
        assertThat(balances.balance(employee,next,OWNER).available()).isEqualByComparingTo(capText.equals("0.5")?"0":"0.5");
        assertThat(jdbc.queryForObject("select credited from leave_correction_funding where request_key=?",BigDecimal.class,input.requestKey()))
                .isEqualByComparingTo(capText.equals("0.5")?"0":"0.5");
    }

    @Test void historicalCorrectionKeepsOriginalAndMovesOnlyEffectiveSlot() throws Exception {
        long employee = employee(true);
        shifts(employee,true,TODAY,TODAY.plusDays(1));
        var pending = submit(requests.save(employee,null,draft(Type.UNPAID_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        var reviewer = authorized("leave.approve_hr");
        var ready = route(pending,reviewer);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        long original = id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id());
        var input = new Correction(UUID.randomUUID(),0L,original,new Detail(TODAY.plusDays(1),Unit.AFTERNOON_SHIFT),evidence(),"move");
        assertThat(queries.reconciliation(employee,pending.id(),OWNER).slots()).singleElement()
                .satisfies(slot -> assertThat(slot.correctable()).isFalse());
        assertThatThrownBy(() -> corrections.correct(employee,pending.id(),input,OWNER)).isInstanceOf(BusinessRuleException.class);
        clock.day = TODAY.plusDays(2);
        assertThat(queries.reconciliation(employee,pending.id(),OWNER).slots()).singleElement()
                .satisfies(slot -> assertThat(slot.correctable()).isTrue());
        assertThatThrownBy(() -> corrections.correct(employee,pending.id(),input,reviewer)).isInstanceOf(AccessDeniedException.class);
        var result = corrections.correct(employee,pending.id(),input,OWNER);
        assertThat(corrections.correct(employee,pending.id(),input,OWNER)).isEqualTo(result);
        assertThat(id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id())).isEqualTo(original);
        assertThat(id("select scheduled_shift_id from leave_effective_slots where request_id=?",pending.id())).isEqualTo(result.afterShiftId());
        mvc.perform(get("/api/leave/employees/"+employee+"/requests/"+pending.id()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.corrections[0].revision").value(1))
                .andExpect(jsonPath("$.corrections[0].reason").value("move"))
                .andExpect(jsonPath("$.effectiveShifts[0].scheduledShiftId").value(result.afterShiftId()))
                .andExpect(jsonPath("$.shifts[0].scheduledShiftId").value(original));
        var reverse = new Correction(UUID.randomUUID(),1L,result.afterShiftId(),result.before(),evidence(),"undo");
        assertThat(corrections.correct(employee,pending.id(),reverse,OWNER).afterShiftId()).isEqualTo(original);
        assertThatThrownBy(() -> corrections.correct(employee,pending.id(),new Correction(UUID.randomUUID(),0L,
                original,input.replacement(),input.evidenceAssetId(),"stale"),OWNER)).isInstanceOf(ConflictException.class);
        assertThat(id("select count(*) from leave_shift_corrections where request_id=?",pending.id())).isEqualTo(2);
    }

    @Test void compAdjustmentReversesFractionExactlyOnce() {
        long employee = compEmployee();
        var credit = comp.credit(employee,credit(employee,9601,new BigDecimal("1.5")),OWNER);
        var debit = new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Adjustment(UUID.randomUUID(),
                credit.entryNo(),new BigDecimal("-0.75"),evidence(),"reconcile");
        assertThatThrownBy(() -> comp.adjust(employee,debit,member())).isInstanceOf(AccessDeniedException.class);
        var row = comp.adjust(employee,debit,OWNER);
        assertThat(row.availableSeconds()).isEqualByComparingTo("14400.75");
        assertThat(comp.adjust(employee,debit,OWNER).entryNo()).isEqualTo(row.entryNo());
        var undo = new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Adjustment(UUID.randomUUID(),
                row.entryNo(),new BigDecimal("0.75"),evidence(),"reverse");
        assertThat(comp.adjust(employee,undo,OWNER).availableSeconds()).isEqualByComparingTo("14401.5");
        assertThatThrownBy(() -> comp.adjust(employee,new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Adjustment(
                UUID.randomUUID(),row.entryNo(),undo.deltaSeconds(),undo.evidenceAssetId(),"again"),OWNER))
                .isInstanceOf(ConflictException.class);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"-0.75","0","0.75"})
    void compensatoryReconciliationMatchesAuthoritativeDeltaWithoutRounding(String deltaText) {
        long employee=compEmployee();
        var input=credit(employee,1,new BigDecimal("1.5"));
        var credited=comp.credit(employee,input,OWNER);
        var delta=new BigDecimal(deltaText);
        if(delta.signum()>0) comp.adjust(employee,new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Adjustment(
                UUID.randomUUID(),credited.entryNo(),delta.negate(),evidence(),"prior adjustment"),OWNER);
        if(delta.signum()<0) jdbc.update("""
                insert into compensatory_leave_ledger(employee_id,entry_no,entry_kind,minutes,available_before,
                    remainder_before,remainder_after,actor_id,recorded_at,reason,evidence_asset_id,idempotency_key,adjustment_source_no)
                values (?,2,'ADJUSTMENT',0,0,1.5,2.25,?,?,'Legacy excess',?,?,1)
                """,employee,ownerId,java.sql.Timestamp.from(clock.instant()),evidence(),code());
        var source=compReconciliation.source(employee,input.confirmationId(),OWNER);
        assertThat(source.deltaSeconds()).isEqualByComparingTo(delta);
        var command=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),input.confirmationId(),
                source.netSeconds(),delta,evidence(),"authoritative reconciliation");
        assertThatThrownBy(()->compReconciliation.reconcile(employee,command,member())).isInstanceOf(AccessDeniedException.class);
        long before=id("select count(*) from compensatory_leave_ledger where employee_id=?",employee);
        var result=compReconciliation.reconcile(employee,command,OWNER);
        assertThat(compReconciliation.reconcile(employee,command,OWNER)).isEqualTo(result);
        assertThat(result.availableSeconds()).isEqualByComparingTo("1.5");
        assertThat(id("select count(*) from compensatory_leave_ledger where employee_id=?",employee)).isEqualTo(before+(delta.signum()==0?0:1));
        assertThat(compReconciliation.source(employee,input.confirmationId(),OWNER).deltaSeconds()).isZero();
        var stale=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),input.confirmationId(),
                source.netSeconds(),delta,evidence(),"stale");
        if(delta.signum()!=0) assertThatThrownBy(()->compReconciliation.reconcile(employee,stale,OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void compensatoryReconciliationCanEstablishFirstCredit() throws Exception {
        long employee=compEmployee();
        var source=credit(employee,1,new BigDecimal("1.5"));
        var command=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),source.confirmationId(),
                BigDecimal.ZERO,new BigDecimal("1.5"),evidence(),"first source credit");
        String path="/api/leave/employees/"+employee+"/compensatory-balance/reconciliations";
        String body="""
                {"requestKey":"%s","confirmationId":%d,"expectedNetSeconds":0,"deltaSeconds":1.5,
                "evidenceAssetId":%d,"reason":"first source credit"}
                """.formatted(command.requestKey(),command.confirmationId(),command.evidenceAssetId());
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user(member())).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body.replace("}",",\"actorId\":1}")))
                .andExpect(status().isBadRequest());
        jdbc.update("update employees set employee_type_id=(select id from employee_types where code='CONTRACTOR') where id=?",employee);
        assertThatThrownBy(()->compReconciliation.reconcile(employee,command,OWNER)).isInstanceOf(ConflictException.class);
        assertThat(id("select count(*) from overtime_postings where confirmation_id=?",source.confirmationId())).isZero();
        jdbc.update("update employees set employee_type_id=(select id from employee_types where code='REGULAR') where id=?",employee);
        var result=compReconciliation.reconcile(employee,command,OWNER);
        assertThat(result.availableSeconds()).isEqualByComparingTo("1.5");
        assertThat(id("select count(*) from overtime_postings where confirmation_id=?",source.confirmationId())).isOne();
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entryNo").value(result.entryNo()));
        mvc.perform(get("/api/leave/employees/{id}/compensatory-balance/reconciliation-source",employee)
                .param("confirmationId",source.confirmationId().toString()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deltaSeconds").value(0));
    }

    @Test @Order(Integer.MAX_VALUE)
    void reconciliationRequiresCurrentAndHistoricalProtectedScope() {
        // Reuse the established HR Head after the shared-fixture workflow scenarios have finished.
        long employee=hrHead;
        if(id("select count(*) from employee_schedule_assignments where employee_id=?",employee)==0)
            shifts(employee,true,YEAR,TODAY);
        var input=credit(employee,1,new BigDecimal("1.5"));
        comp.credit(employee,input,OWNER);
        var reviewer=authorized("leave.view_compensatory","leave.adjust_compensatory");
        assertThatThrownBy(()->compReconciliation.source(employee,input.confirmationId(),reviewer)).isInstanceOf(AccessDeniedException.class);
        long reviewerId=id("select id from user_accounts where username=?",reviewer);
        long proof=evidence(reviewerId);
        var command=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),input.confirmationId(),
                new BigDecimal("1.5"),BigDecimal.ZERO,proof,"zero reconciliation after promotion");
        assertThatThrownBy(()->compReconciliation.reconcile(employee,command,reviewer)).isInstanceOf(AccessDeniedException.class);
        grant(reviewer,"ORGANIZATION","leave.balance_protected");
        assertThat(compReconciliation.source(employee,input.confirmationId(),reviewer).deltaSeconds()).isZero();
        assertThat(compReconciliation.reconcile(employee,command,reviewer).entryNo()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"ROLLBACK","RACE"})
    void compensatoryReconciliationIsAtomicAndIdempotent(String mode) throws Exception {
        long employee=compEmployee();
        var input=credit(employee,1,new BigDecimal("1.5"));
        var first=comp.credit(employee,input,OWNER);
        comp.adjust(employee,new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Adjustment(UUID.randomUUID(),
                first.entryNo(),new BigDecimal("-0.75"),evidence(),"prior reduction"),OWNER);
        var command=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),input.confirmationId(),
                new BigDecimal("0.75"),new BigDecimal("0.75"),evidence(),"atomic reconcile");
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_comp_reconciliation() returns trigger language plpgsql as $$ begin if NEW.action='LEAVE_COMPENSATORY_RECONCILE' then raise exception 'RECONCILIATION_ROLLBACK'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_comp_reconciliation after insert on audit_logs deferrable initially deferred for each row execute function fail_comp_reconciliation()");
            try {
                assertThatThrownBy(()->compReconciliation.reconcile(employee,command,OWNER)).hasStackTraceContaining("RECONCILIATION_ROLLBACK");
                assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("0.75");
                assertThat(id("select count(*) from compensatory_reconciliations where request_key=?",command.requestKey())).isZero();
            } finally {
                jdbc.execute("drop trigger fail_comp_reconciliation on audit_logs");
                jdbc.execute("drop function fail_comp_reconciliation()");
            }
        } else try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);
            Callable<com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconciliation> act=()->{
                gate.await(10,TimeUnit.SECONDS); return compReconciliation.reconcile(employee,command,OWNER);
            };
            var a=pool.submit(act); var b=pool.submit(act);
            assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(b.get(20,TimeUnit.SECONDS));
        }
        assertThat(compReconciliation.reconcile(employee,command,OWNER).availableSeconds()).isEqualByComparingTo("1.5");
        assertThat(id("select count(*) from compensatory_reconciliations where request_key=?",command.requestKey())).isOne();
        assertThat(id("select count(*) from compensatory_leave_ledger where employee_id=?",employee)).isEqualTo(3);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void usedCompensatoryRightsMustBeReleasedBeforeAuthoritativeReduction(boolean approvedLeave) {
        long employee=compEmployee();
        var input=credit(employee,9600,new BigDecimal("1.5"));
        comp.credit(employee,input,OWNER);
        var pending=submit(requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,
                new Detail(TODAY.plusDays(1),Unit.MORNING_SHIFT)),OWNER));
        Long approvedVersion=null;
        if(approvedLeave) {
            var reviewer=authorized("leave.approve_hr");
            var ready=route(pending,reviewer);
            approvedVersion=workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer).version();
            assertThat(comp.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("14400");
        }
        long detail=id("select detail_id from overtime_confirmation_versions where id=?",input.confirmationId());
        long request=id("select request_id from overtime_request_details where id=?",detail);
        long calculation=id("select calculation_id from overtime_confirmation_versions where id=?",input.confirmationId());
        otConfirmations.act(employee,request,detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),
                com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.UNCONFIRM,1,calculation,null,null,null,"revisit source"),OWNER);
        assertThatThrownBy(()->compReconciliation.source(employee,input.confirmationId(),OWNER)).isInstanceOf(ConflictException.class);
        otConfirmations.act(employee,request,detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),
                com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM_NO_OVERTIME,1,calculation,null,null,null,"authoritative zero"),OWNER);
        long confirmation=id("select id from overtime_confirmation_versions where detail_id=? and version_no=2",detail);
        var source=compReconciliation.source(employee,confirmation,OWNER);
        assertThat(source.deltaSeconds()).isEqualByComparingTo("-14400");
        var command=new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),confirmation,
                source.netSeconds(),source.deltaSeconds(),evidence(),"reduce after review");
        assertThatThrownBy(()->compReconciliation.reconcile(employee,command,OWNER)).isInstanceOf(ConflictException.class);
        assertThat(id("select count(*) from compensatory_reconciliations where request_key=?",command.requestKey())).isZero();
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isZero();
        if(approvedLeave) {
            var cancel=workflow.act(employee,pending.id(),action(approvedVersion,Operation.REQUEST_CANCEL),OWNER);
            workflow.act(employee,cancel.workflowId(),action(cancel.version(),Operation.APPROVE),authorized("leave.cancel_approve"));
        } else workflow.act(employee,pending.id(),action(pending.version(),Operation.WITHDRAW),OWNER);
        assertThat(compReconciliation.reconcile(employee,command,OWNER).availableSeconds()).isZero();
        assertThat(compReconciliation.source(employee,confirmation,OWNER).netSeconds()).isZero();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints={3,5})
    void historicalCompensatoryCorrectionFundsExactDuration(int hours) {
        long employee=compEmployee();
        var input=credit(employee,9600,new BigDecimal("1.5"));
        comp.credit(employee,input,OWNER);
        var pending=submit(requests.save(employee,null,draft(Type.COMPENSATORY_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        var reviewer=authorized("leave.approve_hr");var ready=route(pending,reviewer);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        long before=id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id());
        long afternoon=id("select id from scheduled_shifts where employee_id=? and work_date=? and slot='AFTERNOON_SHIFT'",employee,TODAY);
        long revision=id("select shift_revision_id from scheduled_shifts where id=?",afternoon);
        var date=TODAY.plusDays(2);
        jdbc.update("update shift_revisions set effective_to=? where id=?",date,revision);
        long replacement=id("""
                insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,checkin_from,checkin_to,
                  checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id)
                select shift_id,2,?,start_time,start_time+?*interval '1 hour',checkin_from,checkin_to,
                  start_time+?*interval '1 hour'-interval '30 minutes',start_time+?*interval '1 hour'+interval '30 minutes',0,0,?
                from shift_revisions where id=? returning id
                """,date,hours,hours,hours,ownerId,revision);
        jdbc.update("""
                insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,
                  shift_id,shift_revision_id,organization_settings_id,business_timezone,created_by_id)
                select employee_id,?,slot,1,schedule_assignment_id,schedule_id,shift_id,?,organization_settings_id,business_timezone,?
                from scheduled_shifts where id=?
                """,date,replacement,ownerId,afternoon);
        clock.day=date.plusDays(1);
        var correction=new Correction(UUID.randomUUID(),0L,before,new Detail(date,Unit.AFTERNOON_SHIFT),evidence(),"correct consumed duration");
        if(hours==5) {
            assertThatThrownBy(()->corrections.correct(employee,pending.id(),correction,OWNER)).isInstanceOf(ConflictException.class);
            assertThat(id("select count(*) from leave_compensatory_corrections where request_key=?",correction.requestKey())).isZero();
            assertThat(comp.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("14400");
            return;
        }
        var moved=corrections.correct(employee,pending.id(),correction,OWNER);
        assertThat(corrections.correct(employee,pending.id(),correction,OWNER)).isEqualTo(moved);
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isEqualByComparingTo("3600");
        assertThat(comp.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("10800");
        long detail=id("select detail_id from overtime_confirmation_versions where id=?",input.confirmationId());
        assertThat(jdbc.queryForObject("select overtime_credit_net(?)",BigDecimal.class,detail)).isEqualByComparingTo("14400");
        corrections.correct(employee,pending.id(),new Correction(UUID.randomUUID(),1L,moved.afterShiftId(),moved.before(),evidence(),"restore original duration"),OWNER);
        assertThat(comp.balance(employee,OWNER).availableSeconds()).isZero();
        assertThat(comp.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("14400");
        assertThat(id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id())).isEqualTo(before);
    }

    @Test void competingAnnualCorrectionsKeepOneRevisionAndFundedAmount() throws Exception {
        long employee = newFund();
        shifts(employee,true,TODAY,TODAY.plusDays(1));
        assignments.assign(employee,new Assign(policy().id(),null,TODAY,"annual"),OWNER);
        recordBalance(employee,new Adjust(UUID.randomUUID(),TODAY,BigDecimal.TWO,evidence(),"fund"));
        var pending = submit(requests.save(employee,null,draft(Type.ANNUAL_LEAVE,new Detail(TODAY,Unit.MORNING_SHIFT)),OWNER));
        var reviewer = authorized("leave.approve_hr");
        var ready = route(pending,reviewer);
        workflow.act(employee,pending.id(),action(ready.version(),Operation.APPROVE),reviewer);
        long original = id("select scheduled_shift_id from leave_request_days where request_id=?",pending.id());
        clock.day = TODAY.plusDays(2);
        long asset = evidence();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(Unit.MORNING_SHIFT,Unit.AFTERNOON_SHIFT).stream().map(unit -> pool.submit(() -> {
                start.await();
                try {
                    corrections.correct(employee,pending.id(),new Correction(UUID.randomUUID(),0L,original,
                            new Detail(TODAY.plusDays(1),unit),asset,"correct"),OWNER);
                    return true;
                } catch (ConflictException expected) { return false; }
            })).toList();
            start.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(id("select correction_revision from leave_effective_slots where request_id=?",pending.id())).isOne();
        assertThat(id("select count(distinct work_date) from leave_schedule_dependencies where employee_id=?",employee)).isEqualTo(2);
        assertThat(balances.balance(employee,YEAR,OWNER).used()).isEqualByComparingTo("0.5");
        assertThat(balances.balance(employee,YEAR,OWNER).available()).isEqualByComparingTo("1.5");
        assertThatThrownBy(() -> jdbc.update("delete from leave_shift_corrections where request_id=?",pending.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    private void activate() {
        job.activate();
    }

    private PolicyView policy() {
        return policies.create(new PolicyCreate(code(), "Annual", TODAY, BigDecimal.ONE, BigDecimal.ZERO, "start"), OWNER);
    }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "LV" + UUID.randomUUID().toString().replace("-", "").substring(0,16).toUpperCase(Locale.ROOT); }
    private long employee(boolean joined) {
        String unique = code();
        return id("""
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
                    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','Assignment',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,
                    (select id from employee_types where code='REGULAR'),?,?,?) returning id
                """, unique, unique.toLowerCase(Locale.ROOT) + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2),
                joined ? LocalDate.of(2020, 1, 1) : LocalDate.of(2025, 1, 1), joined ? LocalDate.of(2020, 1, 1) : null, joined ? "ACTIVE" : "PENDING_ONBOARDING");
    }
    private void placement(long employee, String level, Long department, Long team, LocalDate from, LocalDate to) {
        jdbc.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,reason,provenance) values (?,?,?,?,?,?,?,'Synthetic source placement','INITIAL_ONBOARDING')", employee, department, team, positionId, level, from, to);
    }
    private String member() {
        long employee = employee(true); String username = code().toLowerCase(Locale.ROOT) + "@peoplebase.test";
        jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username, employee);
        return username;
    }
    private long grant(String username, String scope, String permission) {
        long role = id("insert into roles(code,name,default_scope) values (?,'Synthetic assignment role',?) returning id", code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from user_accounts where username=?", role, ownerId, username);
        return role;
    }

}
