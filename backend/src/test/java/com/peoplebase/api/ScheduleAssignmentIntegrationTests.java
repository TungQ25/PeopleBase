package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeService;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.MORNING_SHIFT;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Dedicated disposable PostgreSQL. Lifecycle/publication fixtures are source facts, not engine E2E. */
@EnabledIfSystemProperty(named = "assignment.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-assignment-test:5432)/peoplebase_assignment_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false", "logging.level.org.hibernate.SQL=WARN",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@Import(ScheduleAssignmentIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class ScheduleAssignmentIntegrationTests {
    private static final String OWNER = "assignment.owner@peoplebase.test";
    private static final String MANAGE = ScheduleAssignmentService.MANAGE_ASSIGNMENT;
    private static final String PROTECTED = ScheduleAssignmentService.MANAGE_PROTECTED;
    private static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z");
    private final AtomicInteger sequence = new AtomicInteger();
    static class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
        void set(Instant value) { time.set(value); }
        @Override public Instant instant() { return time.get(); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime { @Bean @Primary MutableClock assignmentTestClock() { return new MutableClock(); } }
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("assignment.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-assignment-test:5432/peoplebase_assignment_test", "jdbc:postgresql://localhost:55444/peoplebase_assignment_test").contains(url))
            throw new IllegalStateException("Requires the disposable assignment test database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "assignment_test");
        properties.add("spring.datasource.password", () -> "");
    }
    @Autowired ScheduleAssignmentService assignments;
    @Autowired ScheduleAssignmentEmployeeLock employeeLock;
    @Autowired AttendanceCycleService cycles;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired EmployeeService employeeService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    private long ownerId, settingsId, shiftId, shiftRevisionId, positionId, departmentId, teamId, currentCeo, futureCeo, hrHead;
    private long workPolicyId, basisPolicyId, payrollPolicyId;

    @BeforeEach void resetClock() { clock.set(NOW); }
    @BeforeAll void fixtures() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_assignment_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate(); assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        for (String permission : List.of(MANAGE, PROTECTED)) {
            assertThat(count("select count(*) from permissions where code=? and active", permission)).isEqualTo(1);
            assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
            assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
        }
        ownerId = id("insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id", OWNER);
        settingsId = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id", ownerId, ownerId);
        var shift = catalogs.createShift(new ShiftCreateRequest(code(), "Synthetic assignment shift", MORNING_SHIFT,
                LocalDate.of(2020, 1, 1), null, LocalTime.of(8, 0), LocalTime.NOON,
                LocalTime.of(7, 30), LocalTime.of(8, 30), LocalTime.of(11, 30), LocalTime.of(12, 30),
                (short) 0, (short) 0, "Synthetic fixture"), OWNER);
        shiftId = shift.id(); shiftRevisionId = shift.revisions().getFirst().id();
        positionId = id("insert into positions(code,name) values (?,?) returning id", code(), code());
        departmentId = id("insert into departments(code,name) values (?,?) returning id", code(), code());
        teamId = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), departmentId);
        currentCeo = employee(true); futureCeo = employee(true); hrHead = employee(true);
        placement(currentCeo, "CEO", null, null, LocalDate.of(2020, 1, 1), LocalDate.of(2032, 1, 1));
        placement(futureCeo, "EMPLOYEE", departmentId, teamId, LocalDate.of(2020, 1, 1), LocalDate.of(2032, 1, 1));
        placement(futureCeo, "CEO", null, null, LocalDate.of(2032, 1, 1), null);
        long hrDepartment = id("insert into departments(code,name,is_hr_department) values (?,?,true) returning id", code(), code());
        long hrTeam = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), hrDepartment);
        placement(hrHead, "DEPARTMENT_MANAGER", hrDepartment, hrTeam, LocalDate.of(2020, 1, 1), null);
        jdbc.update("insert into manager_assignments(manager_id,department_id,effective_from,management_level) values (?,?,DATE '2020-01-01','DEPARTMENT_MANAGER')", hrHead, hrDepartment);
        policyFixtures();
    }

    @Test void createsInitialAssignmentWithExactCycleEvidenceAndNoWorkSideEffects() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = date(); var cycle = cycle(schedule, from);
        long shifts = count("select count(*) from scheduled_shifts"), periods = count("select count(*) from attendance_periods"), results = count("select count(*) from attendance_results");
        var result = mvc.perform(post(url(employee)).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(request(schedule, from))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(employee))
                .andExpect(jsonPath("$.effectiveTo").isEmpty()).andExpect(jsonPath("$.configurationIssues").isEmpty()).andReturn();
        long assigned = json.readTree(result.getResponse().getContentAsString()).get("id").longValue();
        assertThat(assignments.list(employee, from, OWNER)).singleElement().satisfies(a -> assertThat(a.id()).isEqualTo(assigned));
        assertThat(assignments.list(employee, from.minusDays(1), OWNER)).isEmpty();
        assertThat(jdbc.queryForObject("select after_data->'values'->>'inclusionId' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, assigned))
                .isEqualTo(cycle.inclusions().getFirst().id().toString());
        assertThat(count("select count(*) from scheduled_shifts")).isEqualTo(shifts);
        assertThat(count("select count(*) from attendance_periods")).isEqualTo(periods);
        assertThat(count("select count(*) from attendance_results")).isEqualTo(results);
    }

    @Test void missingCycleCreatesAVisibleBlockingIssueAtomicallyAndDoesNotClaimRepair() {
        long employee = employee(true), schedule = schedule(); LocalDate from = date();
        var assigned = assignments.create(employee, request(schedule, from), OWNER);
        assertThat(assigned.configurationIssues()).singleElement().satisfies(issue -> {
            assertThat(issue.blocking()).isTrue(); assertThat(issue.state()).isEqualTo("OPEN");
            assertThat(issue.periodId()).isNull(); assertThat(issue.details()).contains(from.toString());
        });
        assertThat(assignments.list(employee, null, OWNER)).singleElement().satisfies(a -> assertThat(a.configurationIssues()).hasSize(1));
        assertThatThrownBy(() -> cycle(schedule, from)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_issues where schedule_assignment_id=? and state='OPEN'", assigned.id())).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", assigned.id())).isEqualTo(1);
    }

    @Test void coverageCheckDoesNotClaimAllFutureDates() {
        long employee = employee(true), schedule = schedule(); LocalDate from = date(), to = from.plusDays(1);
        cycles.create(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to,
                List.of(new InclusionCreateRequest(schedule, from, to)), "Synthetic one-day configuration"), OWNER);
        var assigned = assignments.create(employee, request(schedule, from), OWNER);
        assertThat(assigned.configurationIssues()).isEmpty();
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=? and effective_period @> cast(? as date)", schedule, to)).isZero();
        assertThat(jdbc.queryForObject("select after_data->'values'->>'coverageCheckedOn' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, assigned.id())).isEqualTo(from.toString());
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", employee)).isZero();
    }

    @Test void apiUsesStandardErrorsForAuthenticationInputUnknownSourcesAndRetry() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = date();
        mvc.perform(get(url(employee))).andExpect(status().isUnauthorized());
        mvc.perform(get(url(employee)).with(user(OWNER)).param("effectiveOn", "bad-date")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(post(url(employee)).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.scheduleId").exists());
        mvc.perform(get(url(Long.MAX_VALUE)).with(user(OWNER))).andExpect(status().isNotFound());
        mvc.perform(post(url(employee)).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(request(Long.MAX_VALUE, from))))
                .andExpect(status().isNotFound());
        assignments.create(employee, request(schedule, from), OWNER);
        mvc.perform(post(url(employee)).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(request(schedule, from))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        assertThatThrownBy(() -> assignments.create(employee(true), request(schedule, LocalDate.MAX), OWNER)).isInstanceOf(BusinessRuleException.class);
        mvc.perform(post(url(employee(true))).with(user(OWNER)).contentType("application/json")
                .content("{\"scheduleId\":" + schedule + ",\"effectiveFrom\":\"2031-01-01\",\"reason\":\"Synthetic\",\"effectiveTo\":\"2032-01-01\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void catalogPermissionsAndSplitScopesCannotManageEmployeeAssignments() {
        String catalog = member(); grant(catalog, "ORGANIZATION", "attendance.manage_schedule"); grant(catalog, "ORGANIZATION", "attendance.manage_cycle");
        assertThatThrownBy(() -> assignments.list(employee(true), null, catalog)).isInstanceOf(AccessDeniedException.class);
        String split = member(); grant(split, "SELF", MANAGE); grant(split, "ORGANIZATION", "attendance.view");
        assertThatThrownBy(() -> assignments.create(employee(true), request(schedule(), date()), split)).isInstanceOf(AccessDeniedException.class);
        String allowed = member(); grant(allowed, "ORGANIZATION", MANAGE);
        assertThat(assignments.create(employee(true), request(schedule(), date()), allowed).id()).isPositive();
        jdbc.update("update user_accounts set status='LOCKED' where username=?", allowed);
        assertThatThrownBy(() -> assignments.list(employee(true), null, allowed)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void protectedTargetsNeedTheDedicatedPermissionAtCurrentAndResourceDates() {
        String actor = member(); grant(actor, "ORGANIZATION", MANAGE); grant(actor, "ORGANIZATION", "employee.update_protected");
        assertThatThrownBy(() -> assignments.list(currentCeo, null, actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> assignments.create(hrHead, request(schedule(), date()), actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> assignments.create(futureCeo, request(schedule(), LocalDate.of(2033, 2, 1)), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", PROTECTED);
        assertThat(assignments.create(currentCeo, request(schedule(), date()), actor).id()).isPositive();
        assertThat(assignments.create(hrHead, request(schedule(), date()), actor).id()).isPositive();
        assertThat(assignments.create(futureCeo, request(schedule(), LocalDate.of(2033, 2, 1)), actor).id()).isPositive();
        String reader = member(); grant(reader, "ORGANIZATION", MANAGE);
        assertThatThrownBy(() -> assignments.list(futureCeo, null, reader)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void noExistingPastOrFutureTimelineIsClosedOrRewritten() {
        for (LocalDate existing : List.of(LocalDate.of(2020, 1, 1), date())) {
            long employee = employee(true), oldSchedule = schedule(); LocalDate end = existing.getYear() == 2020 ? LocalDate.of(2021, 1, 1) : null;
            long old = rawAssignment(employee, oldSchedule, existing, end);
            assertThatThrownBy(() -> assignments.create(employee, request(schedule(), date()), OWNER)).isInstanceOf(ConflictException.class);
            assertThat(jdbc.queryForObject("select schedule_id from employee_schedule_assignments where id=?", Long.class, old)).isEqualTo(oldSchedule);
            assertThat(jdbc.queryForObject("select effective_to from employee_schedule_assignments where id=?", LocalDate.class, old)).isEqualTo(end);
        }
    }

    @Test void readerPreservesHalfOpenBoundariesAndResolvedIssueHistory() {
        long employee = employee(true), schedule = schedule(); LocalDate from = date(), to = from.plusDays(2);
        long old = rawAssignment(employee, schedule, from, to);
        long issue = id("insert into attendance_issues(employee_id,schedule_assignment_id,code,blocking,details,created_by_id) values (?,?,'ATTENDANCE_CYCLE_CONFIGURATION_ISSUE',true,'Synthetic historical issue',?) returning id", employee, old, ownerId);
        jdbc.update("update attendance_issues set state='RESOLVED',resolution='SOURCE_RESOLVED',resolution_reason='Synthetic source repair evidence',resolved_by_id=?,resolved_at=CURRENT_TIMESTAMP where id=?", ownerId, issue);
        assertThat(assignments.list(employee, from, OWNER)).singleElement().satisfies(a -> assertThat(a.configurationIssues().getFirst().state()).isEqualTo("RESOLVED"));
        assertThat(assignments.list(employee, to, OWNER)).isEmpty();
        assertThat(count("select count(*) from attendance_issues where id=? and state='RESOLVED'", issue)).isEqualTo(1);
    }

    @Test void pendingOnboardingClosedOrResignedFactsFailClosed() {
        long pending = employee(false);
        assertThatThrownBy(() -> assignments.create(pending, request(schedule(), date()), OWNER)).isInstanceOf(ConflictException.class);
        long closed = employee(false); jdbc.update("update employees set onboarding_closed_at=CURRENT_TIMESTAMP where id=?", closed);
        assertThatThrownBy(() -> assignments.create(closed, request(schedule(), date()), OWNER)).isInstanceOf(ConflictException.class);
        long unknown = employee(true); jdbc.update("update employees set status='RESIGNED',termination_date=DATE '2029-12-31' where id=?", unknown);
        assertThatThrownBy(() -> assignments.create(unknown, request(schedule(), date()), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id in (?,?)", pending, unknown)).isZero();
    }

    @Test void approvedLwdIsInclusiveEvenBeforeTheResignationJobRuns() {
        LocalDate lwd = date(); long inclusive = employee(true), after = employee(true);
        long source = resignation(inclusive, lwd, true); resignation(after, lwd, true);
        var assigned = assignments.create(inclusive, request(schedule(), lwd), OWNER);
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, inclusive)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select after_data->'values'->>'approvedLwdSourceId' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, assigned.id())).isEqualTo(Long.toString(source));
        assertThatThrownBy(() -> assignments.create(after, request(schedule(), lwd.plusDays(1)), OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void unpublishedInactivePlansBlockButPublishedInactiveMetadataDoesNotCreateObligation() {
        LocalDate from = date(); long unknown = employee(true), known = employee(true);
        inactive(unknown, from, from.plusYears(1), false);
        assertThatThrownBy(() -> assignments.create(unknown, request(schedule(), from), OWNER)).isInstanceOf(ConflictException.class);
        inactive(known, LocalDate.of(2020, 1, 1), LocalDate.of(2040, 1, 1), true);
        assertThat(assignments.create(known, request(schedule(), from), OWNER).id()).isPositive();
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, known)).isEqualTo("TEMPORARILY_INACTIVE");
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", known)).isZero();
    }

    @Test void baselineRejectsCompetingApprovedResignationsAndPreservesTheKnownSource() {
        long employee = employee(true); LocalDate from = date();
        long source = resignation(employee, from.plusDays(2), true);
        assertThatThrownBy(() -> resignation(employee, from.plusDays(3), true)).rootCause()
                .isInstanceOfSatisfying(java.sql.SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23505"));
        var a = assignments.create(employee, request(schedule(), from), OWNER);
        assertThat(jdbc.queryForObject("select after_data->'values'->>'approvedLwdSourceId' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, a.id()))
                .isEqualTo(Long.toString(source));
    }

    @Test void currentOrPastBusinessDatesAreNotNormalInitialization() {
        long employee = employee(true), schedule = schedule();
        assertThatThrownBy(() -> assignments.create(employee, request(schedule, LocalDate.of(2030, 1, 2)), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> assignments.create(employee, request(schedule, LocalDate.of(2030, 1, 1)), OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void futureRawEvidenceBlocksReinterpretationButOlderEvidenceIsPreserved() {
        LocalDate from = date(); long future = employee(true), revised = employee(true), past = employee(true);
        Instant boundary = from.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        manualLog(future, boundary); long old = manualLog(past, boundary.minusSeconds(1));
        long original = manualLog(revised, boundary.minusSeconds(2));
        jdbc.update("insert into attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason) values (?,1,?,false,?,'Synthetic revised evidence')", original, boundary.atOffset(ZoneOffset.UTC), ownerId);
        assertThatThrownBy(() -> assignments.create(future, request(schedule(), from), OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> assignments.create(revised, request(schedule(), from), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(assignments.create(past, request(schedule(), from), OWNER).id()).isPositive();
        assertThat(count("select count(*) from attendance_logs where id=?", old)).isEqualTo(1);
    }

    @Test void theoreticalPayrollRowsWithoutAssignmentOrShiftStillBlockInitialization() {
        long employee = employee(true), schedule = schedule(); LocalDate from = date();
        tx().executeWithoutResult(status -> theoreticalCredit(employee, schedule, from));
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isZero();
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", employee)).isZero();
        assertThatThrownBy(() -> assignments.create(employee, request(schedule, from), OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void aLockedPayrollScopeWithNoEmployeeRowsCannotGainExpectedWork() {
        // January ends before every unrelated positive fixture date, keeping test order independent.
        LocalDate from = LocalDate.of(2030, 1, 3);
        tx().executeWithoutResult(status -> {
            var source = payrollSource(from);
            jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=CURRENT_TIMESTAMP where id=?", ownerId, source.snapshot());
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", source.snapshot(), source.period());
        });
        long employee = employee(true);
        assertThat(count("select count(*) from payroll_work_credit_results where employee_id=?", employee)).isZero();
        assertThatThrownBy(() -> assignments.create(employee, request(schedule(), from), OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void sealedAttendanceCoverageCannotBeExpandedWithANewEmployee() {
        long schedule = schedule(); LocalDate from = date(), to = from.plusMonths(1); var cycle = cycle(schedule, from);
        tx().executeWithoutResult(status -> {
            long period = id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values (?,?,?,?) returning id", cycle.id(), from, to.minusDays(1), ownerId);
            jdbc.update("update attendance_periods set state='REVIEWING',version=version+1 where id=?", period);
            long version = id("insert into attendance_period_versions(period_id,version_no,reviewed_by_id,reviewed_at,created_by_id) values (?,1,?,CURRENT_TIMESTAMP,?) returning id", period, ownerId, ownerId);
            jdbc.update("update attendance_period_versions set finalized_by_id=?,finalized_at=CURRENT_TIMESTAMP where id=?", ownerId, version);
            jdbc.update("update attendance_periods set state='FINALIZED',current_finalized_version_no=1,version=version+1 where id=?", period);
        });
        assertThatThrownBy(() -> assignments.create(employee(true), request(schedule, from), OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void missingSettingsFailClosedWhileMetadataReadsRemainAvailable() {
        long employee = employee(true); var assigned = assignments.create(employee, request(schedule(), date()), OWNER);
        clock.set(Instant.parse("2010-01-01T00:00:00Z"));
        assertThatThrownBy(() -> assignments.create(employee(true), request(schedule(), LocalDate.of(2011, 1, 1)), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThat(assignments.list(employee, null, OWNER)).singleElement().satisfies(a -> assertThat(a.id()).isEqualTo(assigned.id()));
    }

    @Test void sourceSettingsDetermineTheEvidenceDayAndMustBeApproved() {
        LocalDate unapprovedFrom = LocalDate.of(2090, 1, 1), futureFrom = LocalDate.of(2091, 1, 1);
        tx().executeWithoutResult(status -> {
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", unapprovedFrom, settingsId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,created_by_id) values (1,2,'Asia/Tokyo',?,?,?)", unapprovedFrom, futureFrom, ownerId);
        });
        long futureSettings = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,3,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP) returning id", futureFrom, ownerId, ownerId);
        assertThatThrownBy(() -> assignments.create(employee(true), request(schedule(), unapprovedFrom), OWNER)).isInstanceOf(BusinessRuleException.class);
        long used = employee(true);
        manualLog(used, Instant.parse("2090-12-31T15:30:00Z")); // Jan 1 in source Tokyo; Dec 31 in clock HCM.
        assertThatThrownBy(() -> assignments.create(used, request(schedule(), futureFrom), OWNER)).isInstanceOf(ConflictException.class);
        var a = assignments.create(employee(true), request(schedule(), futureFrom), OWNER);
        assertThat(jdbc.queryForObject("select after_data->'values'->>'sourceSettingsId' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, a.id())).isEqualTo(Long.toString(futureSettings));
        assertThat(jdbc.queryForObject("select after_data->'values'->>'clockTimezone' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, a.id())).isEqualTo("Asia/Ho_Chi_Minh");
    }

    @Test void concurrentFirstAssignmentsHaveOneTimelineIssueAndAudit() throws Exception {
        long employee = employee(true), first = schedule(), second = schedule(); LocalDate from = date(); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> createAfter(start, employee, first, from));
            var two = workers.submit(() -> createAfter(start, employee, second, from)); start.countDown();
            assertThat(List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isEqualTo(1);
        assertThat(count("select count(*) from attendance_issues where employee_id=?", employee)).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='EmployeeScheduleAssignment' and after_data->'values'->>'employeeId'=?", Long.toString(employee))).isEqualTo(1);
    }

    @Test void deferredAuditFailureRollsBackAssignmentAndIssueAtCommit() {
        long employee = employee(true);
        jdbc.execute("""
                create function assignment_test_audit_failure() returns trigger language plpgsql as $$
                begin if NEW.reason='ASSIGNMENT_FAIL_COMMIT' then
                    raise exception using errcode='23514',message='ASSIGNMENT_TEST_COMMIT_FAILURE';
                end if; return NEW; end $$
                """);
        jdbc.execute("create constraint trigger assignment_test_audit_commit after insert on audit_logs deferrable initially deferred for each row execute function assignment_test_audit_failure()");
        try {
            assertThatThrownBy(() -> assignments.create(employee, new AssignmentCreateRequest(schedule(), date(), "ASSIGNMENT_FAIL_COMMIT"), OWNER))
                    .hasStackTraceContaining("ASSIGNMENT_TEST_COMMIT_FAILURE");
            assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isZero();
            assertThat(count("select count(*) from attendance_issues where employee_id=?", employee)).isZero();
            assertThat(count("select count(*) from audit_logs where reason='ASSIGNMENT_FAIL_COMMIT'")).isZero();
        } finally {
            jdbc.execute("drop trigger assignment_test_audit_commit on audit_logs"); jdbc.execute("drop function assignment_test_audit_failure()");
        }
    }

    @Test void cycleCommitIsObservedAfterARealWaitBeforeAssignment() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = date();
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                var c = cycle(schedule, from); blocker.set(pid()); locked.countDown(); await(release); return c.inclusions().getFirst().id();
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> assignments.create(employee, request(schedule, from), OWNER));
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            long inclusion = holder.get(15, TimeUnit.SECONDS); var assigned = command.get(15, TimeUnit.SECONDS);
            assertThat(assigned.configurationIssues()).isEmpty();
            assertThat(jdbc.queryForObject("select after_data->'values'->>'inclusionId' from audit_logs where entity_type='EmployeeScheduleAssignment' and entity_id=?", String.class, assigned.id())).isEqualTo(Long.toString(inclusion));
        }
    }

    @Test void assignmentWinningTheRaceLeavesTheMissingCycleIssueAndRejectsLateInitialization() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = date();
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                var a = assignments.create(employee, request(schedule, from), OWNER); blocker.set(pid()); locked.countDown(); await(release); return a.id();
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> { try { cycle(schedule, from); return true; } catch (ConflictException expected) { return false; } });
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isPositive(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(count("select count(*) from attendance_issues where employee_id=? and state='OPEN' and blocking", employee)).isEqualTo(1);
    }

    @Test void realConfirmJoinWriterCommitsBeforeWaitingAssignmentRechecksTheEmployee() throws Exception {
        long employee = employee(false), schedule = schedule(); LocalDate from = date();
        placement(employee, "EMPLOYEE", departmentId, teamId, LocalDate.of(2025, 1, 1), null);
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                employeeService.confirmJoin(employee, LocalDate.of(2025, 1, 1), "Synthetic real confirmJoin", null,
                        UsernamePasswordAuthenticationToken.authenticated(OWNER, "", List.of()));
                blocker.set(pid()); locked.countDown(); await(release); return true;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> assignments.create(employee, request(schedule, from), OWNER));
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isTrue(); assertThat(command.get(15, TimeUnit.SECONDS).id()).isPositive();
        }
        assertThat(count("select count(*) from employee_history where employee_id=? and action='JOIN_CONFIRMED'", employee)).isEqualTo(1);
    }

    @Test void sourceInsertedWhileWaitingForEmployeeRequiresAFreshAttempt() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = date(); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockEmployee(connection, employee);
            var command = worker.submit(() -> { try { assignments.create(employee, request(schedule, from), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                long workflow;
                try (var insert = connection.prepareStatement("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id) values (?,'RESIGNATION',?,?) returning id")) {
                    insert.setString(1, code()); insert.setLong(2, ownerId); insert.setLong(3, employee);
                    try (var result = insert.executeQuery()) { assertThat(result.next()).isTrue(); workflow = result.getLong(1); }
                }
                try (var insert = connection.prepareStatement("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date) values (?,?,?)")) {
                    insert.setLong(1, workflow); insert.setLong(2, employee); insert.setObject(3, from.plusMonths(1)); insert.executeUpdate();
                }
                connection.commit(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isZero();
        assertThat(assignments.create(employee, request(schedule, from), OWNER).id()).isPositive(); // DRAFT is not an approved LWD.
    }

    @Test void lwdApprovedWhileWaitingOnWorkflowIsReReadBeforeWriting() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate lwd = date(); long workflow = resignation(employee, lwd, false);
        var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker;
            try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from workflow_requests where id=" + workflow + " for update")) {
                assertThat(result.next()).isTrue(); blocker = result.getInt(1);
            }
            var command = worker.submit(() -> { try { assignments.create(employee, request(schedule, lwd.plusDays(1)), OWNER); return true; } catch (BusinessRuleException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update resignation_requests set approved_last_working_date=? where request_id=?")) {
                    update.setObject(1, lwd); update.setLong(2, workflow); update.executeUpdate();
                }
                try (var update = connection.prepareStatement("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?")) {
                    update.setObject(1, lwd.plusDays(1)); update.setLong(2, workflow); update.executeUpdate();
                }
                connection.commit(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isZero();
    }

    @Test void midnightAfterEmployeeWaitCannotBackdateAnAssignment() throws Exception {
        long employee = employee(true), schedule = schedule(); LocalDate from = LocalDate.of(2030, 1, 2);
        clock.set(Instant.parse("2030-01-01T16:59:59Z")); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockEmployee(connection, employee);
            var command = worker.submit(() -> { try { assignments.create(employee, request(schedule, from), OWNER); return true; } catch (BusinessRuleException expected) { return false; } });
            try { awaitBlocked(blocker); clock.set(NOW); connection.commit(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse(); }
            finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
    }

    @Test void revokedAuthorityWhileWaitingCannotWriteAssignment() throws Exception {
        String actor = member(); long role = grant(actor, "ORGANIZATION", MANAGE); long employee = employee(true), schedule = schedule(); LocalDate from = date();
        var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker;
            try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from user_accounts where account_type='SYSTEM_OWNER' for update")) {
                assertThat(result.next()).isTrue(); blocker = result.getInt(1);
            }
            var command = worker.submit(() -> { try { assignments.create(employee, request(schedule, from), actor); return true; } catch (AccessDeniedException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?")) {
                    update.setLong(1, ownerId); update.setLong(2, role); update.executeUpdate();
                }
                connection.commit(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
    }

    @Test void repeatableReadCannotJoinTheCommandWithAStaleSnapshot() {
        long employee = employee(true), schedule = schedule(); LocalDate from = date(); var transaction = tx();
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> transaction.execute(status -> assignments.create(employee, request(schedule, from), OWNER))).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", employee)).isZero();
    }

    private AssignmentCreateRequest request(long schedule, LocalDate from) { return new AssignmentCreateRequest(schedule, from, "Synthetic assignment fixture"); }
    private String url(long employee) { return "/api/attendance/employees/" + employee + "/schedule-assignments"; }
    private LocalDate date() { return LocalDate.of(2030, 2, 1).plusWeeks(sequence.getAndIncrement()).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)); }
    private long schedule() {
        List<WorkScheduleDayRequest> pattern = new ArrayList<>();
        for (short weekday = 1; weekday <= 6; weekday++) pattern.add(new WorkScheduleDayRequest(weekday, MORNING_SHIFT, shiftId));
        return catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Synthetic assignment schedule", pattern, "Synthetic fixture"), OWNER).id();
    }
    private CycleResponse cycle(long schedule, LocalDate from) {
        return cycles.create(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, null,
                List.of(new InclusionCreateRequest(schedule, from, null)), "Synthetic Cycle fixture"), OWNER);
    }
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
    private long rawAssignment(long employee, long schedule, LocalDate from, LocalDate to) {
        return id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values (?,?,?,?,?,'Synthetic historical fixture') returning id", employee, schedule, from, to, ownerId);
    }
    private long resignation(long employee, LocalDate lwd, boolean approved) {
        return tx().execute(status -> {
            long workflow = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'RESIGNATION',?,?,'Synthetic lifecycle source') returning id", code(), ownerId, employee);
            jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values (?,?,?,?)", workflow, employee, lwd, approved ? lwd : null);
            if (approved) approve(workflow, lwd.plusDays(1));
            return workflow;
        });
    }
    private void inactive(long employee, LocalDate from, LocalDate to, boolean published) {
        tx().executeWithoutResult(status -> {
            long workflow = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'TEMPORARY_INACTIVE',?,?,'Synthetic lifecycle source') returning id", code(), ownerId, employee);
            jdbc.update("insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date) values (?,?,?,?)", workflow, employee, from, to);
            approve(workflow, from);
            if (published) {
                jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,effective_to,source_request_id,actor_username) values (?,'TEMPORARILY_INACTIVE',?,?,?,?)", employee, from, to.plusDays(1), workflow, OWNER);
                jdbc.update("update employees set status='TEMPORARILY_INACTIVE' where id=?", employee);
            }
        });
    }
    private void approve(long workflow, LocalDate effective) {
        jdbc.update("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?", effective, workflow);
    }
    private long manualLog(long employee, Instant at) {
        return id("insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key) values (?,'MANUAL','CHECK_IN',?,?,'Synthetic source evidence',?) returning id", employee, at.atOffset(ZoneOffset.UTC), ownerId, code());
    }
    private record PayrollSource(long period, long snapshot) {}
    private PayrollSource payrollSource(LocalDate date) {
        long period = id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values (?,'ASSIGNMENT_TEST',?,?,?,?) returning id", code(), date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()), date.withDayOfMonth(date.lengthOfMonth()), payrollPolicyId);
        long snapshot = id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values (?,1,?,?,?,?) returning id", period, payrollPolicyId, workPolicyId, basisPolicyId, ownerId);
        return new PayrollSource(period, snapshot);
    }
    private void theoreticalCredit(long employee, long schedule, LocalDate from) {
        var source = payrollSource(from);
        jdbc.update("""
                insert into payroll_work_credit_results(snapshot_id,period_id,employee_id,work_date,slot,schedule_id,shift_id,shift_revision_id,
                    work_credit_policy_id,standard_minutes,payable_normal_minutes,reason_code)
                values (?,?,?,?,'MORNING_SHIFT',?,?,?,?,0,0,'NOT_REQUIRED')
                """, source.snapshot(), source.period(), employee, from, schedule, shiftId, shiftRevisionId, workPolicyId);
    }
    private void policyFixtures() {
        long asset = id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values (?,?,'application/pdf',1,'INTERNAL',?,CURRENT_TIMESTAMP) returning id", code(), "a".repeat(64), ownerId);
        workPolicyId = id("insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        basisPolicyId = id("insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        payrollPolicyId = id("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values ('ASSIGNMENT_TEST',1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,?,?,CURRENT_TIMESTAMP) returning id", workPolicyId, basisPolicyId, asset, ownerId);
    }
    private boolean createAfter(CountDownLatch start, long employee, long schedule, LocalDate from) {
        await(start); try { assignments.create(employee, request(schedule, from), OWNER); return true; } catch (ConflictException expected) { return false; }
    }
    private int lockEmployee(Connection connection, long employee) throws Exception {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from employees where id=" + employee + " for update")) {
            assertThat(result.next()).isTrue(); return result.getInt(1);
        }
    }
    private int pid() { return jdbc.queryForObject("select pg_backend_pid()", Integer.class); }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "AS" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT); }
    private TransactionTemplate tx() { return new TransactionTemplate(transactions); }
    private void await(CountDownLatch latch) {
        try { if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture lock timed out"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
    }
    private void awaitBlocked(int blocker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (jdbc.queryForObject("select exists(select 1 from pg_stat_activity where ?=any(pg_blocking_pids(pid)))", Boolean.class, blocker)) return;
            Thread.sleep(25);
        }
        fail("Expected a real PostgreSQL waiter blocked by PID " + blocker);
    }
}
