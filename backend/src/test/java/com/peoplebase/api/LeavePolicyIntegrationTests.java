package com.peoplebase.api;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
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
class LeavePolicyIntegrationTests {
    private static final String OWNER = "leave.owner@peoplebase.test";
    private static final LocalDate TODAY = LocalDate.of(2030, 1, 2);
    static class TestClock extends Clock {
        volatile LocalDate day = TODAY;
        public Instant instant() { return day.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(); }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class TestTime { @Bean @Primary TestClock leaveClock() { return new TestClock(); } }

    @Autowired LeavePolicyService policies;
    @Autowired LeaveBalanceService balances;
    @Autowired LeaveAssignmentService assignments;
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
        assertThat(flyway.info().applied()).hasSize(32);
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

    @AfterEach void reset() { clock.day = TODAY; }

    @Test void apiAndDerivedTerms() throws Exception {
        mvc.perform(get("/api/leave/types")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/leave/types").with(user(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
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

    @Test void scopeAndProtectedTargets() {
        var actor = member();
        grant(actor, "SELF", "leave.manage_policy");
        grant(actor, "ORGANIZATION", "leave.manage_assignment");
        assertThatThrownBy(() -> policies.types(actor)).isInstanceOf(AccessDeniedException.class);
        var request = new Assign(policy().id(), null, TODAY, "test");
        assertThatThrownBy(() -> assignments.assign(hrHead, request, actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", "leave.manage_assignment_protected");
        assertThat(assignments.assign(hrHead, request, actor).employeeId()).isEqualTo(hrHead);
        assertThatThrownBy(() -> assignments.assign(ceo, request, OWNER)).isInstanceOf(ConflictException.class);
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
        return id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('a',64),'application/pdf',12,'LEAVE',?,CURRENT_TIMESTAMP) returning id
                """, code(), ownerId);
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

    @Test void verifiedMonthlyAccrualUsesLastPolicyAndThreshold() {
        long employee = newFund();
        var first = assignments.assign(employee,new Assign(policy().id(),null,TODAY,"initial"),OWNER);
        var second = policies.create(new PolicyCreate(code(),"second",TODAY,new BigDecimal("1.5"),BigDecimal.TWO,"rev"),OWNER);
        assignments.assign(employee,new Assign(second.id(),first.id(),YEAR.plusDays(14),"replace"),OWNER);
        clock.day = YEAR.plusMonths(1);
        activate();
        long asset = evidence();
        var below = new Accrue(UUID.randomUUID(),YEAR,new BigDecimal("20"),new BigDecimal("9.5"),asset,"verify");
        assertThat(recordBalance(employee,below).outcome()).isEqualTo("BELOW_THRESHOLD");
        var eligible = new Accrue(UUID.randomUUID(),YEAR,new BigDecimal("20"),BigDecimal.TEN,asset,"verified");
        var result = recordBalance(employee,eligible);
        assertThat(result.available()).isEqualByComparingTo("1.5");
        assertThat(recordBalance(employee,eligible).entryNo()).isOne();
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
            assertThatThrownBy(() -> balances.execute(employee,next,carry,OWNER)).isInstanceOf(BusinessRuleException.class);
            clock.day = next;
            activate();
            var posted = balances.execute(employee,next,carry,OWNER);
            assertThat(posted.available()).isEqualByComparingTo(cap);
            assertThat(balances.execute(employee,next,carry,OWNER).available()).isEqualByComparingTo(cap);
            assertThat(balances.balance(employee,YEAR,OWNER).closed()).isTrue();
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
