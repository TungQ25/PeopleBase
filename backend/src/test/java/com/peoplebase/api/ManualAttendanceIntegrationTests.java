package com.peoplebase.api;

import static com.peoplebase.api.attendance.enums.AttendanceEventType.*;
import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeService;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Actual MANUAL API/calculation COMMITs. Lifecycle approval and file metadata are fixtures, not
 * proof of Workflow/Lifecycle apply or Storage delivery. Never uses development DB.
 */
@EnabledIfSystemProperty(
        named = "manual.entry.test.url",
        matches = "jdbc:postgresql://localhost:55442/peoplebase_manual_entry_test")
@SpringBootTest(
        properties = {
            "spring.docker.compose.enabled=false",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.jpa.show-sql=false",
            "logging.level.org.hibernate.SQL=WARN",
            "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
            "app.bootstrap.admin.username=",
            "app.bootstrap.admin.password="
        })
@AutoConfigureMockMvc
@Import(ManualAttendanceIntegrationTests.TestTime.class)
class ManualAttendanceIntegrationTests {
    static final String URL = "jdbc:postgresql://localhost:55442/peoplebase_manual_entry_test";
    static final String OWNER = "manual.owner@peoplebase.test";
    static final LocalDate DAY = LocalDate.of(2031, 1, 6);
    static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z");

    static class MutableClock extends Clock {
        final AtomicReference<Instant> time = new AtomicReference<>(NOW);

        public Instant instant() {
            return time.get();
        }

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean
        @Primary
        MutableClock manualClock() {
            return new MutableClock();
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry p) {
        if (!URL.equals(System.getProperty("manual.entry.test.url")))
            throw new IllegalStateException("Requires isolated MANUAL fixture");
        p.add("spring.datasource.url", () -> URL);
        p.add("spring.datasource.username", () -> "manual_entry_test");
        p.add("spring.datasource.password", () -> "");
    }

    @Autowired ManualAttendanceService manual;
    @Autowired ManualAttendanceRevisionService revisions;
    @Autowired com.peoplebase.api.auth.service.AuthorizationService authorization;
    @Autowired AttendanceCalculationService calculations;
    @Autowired AttendancePolicyService policies;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired AttendanceCycleService cycles;
    @Autowired ScheduleAssignmentService assignments;
    @Autowired ScheduleGenerationService generation;
    @Autowired ScheduleSourceCorrectionService corrections;
    @Autowired EmployeeService employees;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    long ownerId, settingsId, departmentId, teamId, positionId;

    @BeforeEach
    void fixtureDatabase() {
        jdbc.setQueryTimeout(10);
        assertThat(jdbc.queryForObject("select current_database()", String.class))
                .isEqualTo("peoplebase_manual_entry_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        flyway.migrate();
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(37);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        clock.time.set(NOW);
        ownerId =
                id(
                        "insert into"
                            + " user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at)"
                            + " values"
                            + " (?,'SYSTEM_OWNER','ACTIVE','fixture',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)"
                            + " returning id",
                        OWNER);
        settingsId =
                id(
                        "insert into"
                            + " organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at)"
                            + " values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,TIMESTAMPTZ"
                            + " '2020-01-01 00:00Z') returning id",
                        ownerId,
                        ownerId);
        departmentId =
                id("insert into departments(code,name) values (?,?) returning id", code(), code());
        teamId =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        departmentId);
        positionId =
                id("insert into positions(code,name) values (?,?) returning id", code(), code());
    }

    @Test
    void permissionMigrationDoesNotGrantEntryToExistingRolesOrLevels() {
        for (String permission :
                List.of(
                        ManualAttendanceService.ENTRY, ManualAttendanceService.PROTECTED,
                        ManualAttendanceRevisionService.EDIT,
                                ManualAttendanceRevisionService.EDIT_PROTECTED,
                        ManualAttendanceRevisionService.VOID,
                                ManualAttendanceRevisionService.VOID_PROTECTED)) {
            assertThat(
                            count(
                                    "select count(*) from permissions where code=? and active",
                                    permission))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from role_permissions r join permissions p on"
                                            + " p.id=r.permission_id where p.code=?",
                                    permission))
                    .isZero();
            assertThat(
                            count(
                                    "select count(*) from management_level_permissions r join"
                                        + " permissions p on p.id=r.permission_id where p.code=?",
                                    permission))
                    .isZero();
        }
    }

    @Test
    void apiCreatesRealManualEvidenceAndAutomaticallyCalculatesWithEntryGrantOnly()
            throws Exception {
        Fixture f = fixture(true, true, false);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        long actorId = id("select id from user_accounts where username=?", actor);
        Instant before =
                jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
        var first =
                mvc.perform(
                                post(endpoint(f.employee()))
                                        .with(user(actor))
                                        .contentType("application/json")
                                        .content(
                                                json.writeValueAsString(input(CHECK_IN, 8, 5, 30))))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.source").value("MANUAL"))
                        .andExpect(jsonPath("$.actorId").value(actorId))
                        .andExpect(jsonPath("$.calculation.status").value("CALCULATED"))
                        .andExpect(jsonPath("$.calculation.current").value(true))
                        .andReturn();
        var body = json.readTree(first.getResponse().getContentAsString());
        long log = body.get("id").longValue();
        long initialRun = body.get("calculation").get("runId").longValue();
        mvc.perform(
                        post(endpoint(f.employee()))
                                .with(user(actor))
                                .contentType("application/json")
                                .content(json.writeValueAsString(input(CHECK_OUT, 12, 0, 0))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.calculation.current").value(true));
        assertThat(
                        jdbc.queryForObject(
                                        "select recorded_at from attendance_logs where id=?",
                                        Timestamp.class,
                                        log)
                                .toInstant())
                .isAfterOrEqualTo(before);
        assertThat(
                        count(
                                "select count(*) from attendance_logs where employee_id=? and"
                                    + " source='MANUAL' and actor_id=? and device_id is null and"
                                    + " network_id is null and missing_request_id is null",
                                f.employee(),
                                actorId))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "select normal_working_seconds from attendance_calculation_results"
                                    + " t join current_attendance_calculations r on r.id=t.run_id"
                                    + " where r.employee_id=?",
                                java.math.BigDecimal.class,
                                f.employee()))
                .isEqualByComparingTo("14070");
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                initialRun))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_MANUAL_LOG_CREATED' and actor_id=?",
                                actorId))
                .isEqualTo(2);
        assertThat(count("select count(*) from workflow_requests")).isZero();
        mvc.perform(
                        post("/api/attendance/employees/{id}/calculations", f.employee())
                                .with(user(actor))
                                .contentType("application/json")
                                .content(
                                        json.writeValueAsString(
                                                new CalculateRequest(
                                                        DAY, "No standalone calculation grant"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void replayReturnsOriginalCreationReceiptWithFreshCurrentFlagAndNoSecondEffect() {
        Fixture f = fixture(true, true, false);
        var request = input(CHECK_IN, 8, 0, 0);
        var first = manual.create(f.employee(), request, OWNER);
        var retry = manual.create(f.employee(), request, OWNER);
        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(retry.replayed()).isTrue();
        assertThat(retry.calculation().runId()).isEqualTo(first.calculation().runId());
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        var historical = manual.create(f.employee(), request, OWNER);
        assertThat(historical.id()).isEqualTo(first.id());
        assertThat(historical.calculation().current()).isFalse();
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(2);
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_MANUAL_LOG_CREATED'"))
                .isEqualTo(2);
    }

    @Test
    void idempotencyKeyCannotChangePayloadActorOrAdoptLegacyRaw() {
        Fixture f = fixture(true, true, false);
        var request = input(CHECK_IN, 8, 0, 0);
        manual.create(f.employee(), request, OWNER);
        var different =
                new CreateManualLogRequest(
                        DAY,
                        CHECK_IN,
                        at(DAY, 8, 0, 0),
                        "Changed reason",
                        request.idempotencyKey(),
                        null);
        assertThatThrownBy(() -> manual.create(f.employee(), different, OWNER))
                .isInstanceOf(ConflictException.class);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        assertThatThrownBy(() -> manual.create(f.employee(), request, actor))
                .isInstanceOf(ConflictException.class);
        String legacy = code();
        jdbc.update(
                "insert into"
                    + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                    + " values (?,'MANUAL','CHECK_IN',?,?,'Legacy fixture',?)",
                f.employee(),
                Timestamp.from(at(DAY, 8, 0, 0)),
                ownerId,
                legacy);
        assertThatThrownBy(
                        () ->
                                manual.create(
                                        f.employee(),
                                        new CreateManualLogRequest(
                                                DAY,
                                                CHECK_IN,
                                                at(DAY, 8, 0, 0),
                                                "Legacy fixture",
                                                legacy,
                                                null),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isEqualTo(1);
    }

    @Test
    void concurrentIdenticalKeysProduceOneRawOneReceiptAndOneAudit() throws Exception {
        Fixture f = fixture(true, true, false);
        var request = input(CHECK_IN, 8, 0, 0);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<ManualLogResponse> action =
                    () -> {
                        start.await();
                        return manual.create(f.employee(), request, OWNER);
                    };
            var a = pool.submit(action);
            var b = pool.submit(action);
            start.countDown();
            var first = a.get(20, TimeUnit.SECONDS);
            var second = b.get(20, TimeUnit.SECONDS);
            assertThat(first.id()).isEqualTo(second.id());
            assertThat(List.of(first.replayed(), second.replayed()))
                    .containsExactlyInAnyOrder(false, true);
        }
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_MANUAL_LOG_CREATED'"))
                .isEqualTo(1);
    }

    @Test
    void directSelfEntryIsForbiddenEvenWithOrganizationGrant() {
        Fixture f = fixture(true, true, false);
        String actor = account(f.employee());
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void scopeAndProtectedPermissionAreIndependentAndCannotBeBorrowedAcrossGrants() {
        Fixture f = fixture(true, true, false);
        String actor = member();
        grant(actor, "SELF", ManualAttendanceService.ENTRY);
        grant(actor, "ORGANIZATION", "attendance.view");
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY, DAY.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceService.PROTECTED);
        assertThat(manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor).id()).isNotNull();
    }

    @Test
    void departmentGrantUsesActualManagementAppointment() {
        Fixture f = fixture(true, true, false);
        String actor = member();
        long employee = id("select employee_id from user_accounts where username=?", actor);
        jdbc.update(
                "update employee_assignments set effective_to=DATE '2020-01-02' where"
                        + " employee_id=?",
                employee);
        placement(
                employee,
                "DEPARTMENT_MANAGER",
                departmentId,
                teamId,
                LocalDate.of(2020, 1, 2),
                null);
        jdbc.update(
                "insert into"
                    + " manager_assignments(manager_id,department_id,management_level,effective_from)"
                    + " values (?,?,'DEPARTMENT_MANAGER',DATE '2020-01-02')",
                employee,
                departmentId);
        grant(actor, "DEPARTMENT", ManualAttendanceService.ENTRY);
        assertThat(manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor).id()).isNotNull();
        long otherDept =
                id("insert into departments(code,name) values (?,?) returning id", code(), code());
        long otherTeam =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        otherDept);
        long other = joined(LocalDate.of(2020, 1, 1), otherDept, otherTeam);
        assertThatThrownBy(() -> manual.create(other, input(CHECK_IN, 8, 0, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingPolicyRetainsRawAndOnlyRealCalculationCanResolveItsPendingIssue() {
        Fixture f = fixture(true, false, false);
        var request = input(CHECK_IN, 8, 0, 0);
        var created = manual.create(f.employee(), request, OWNER);
        assertThat(created.calculation().status()).isEqualTo("PENDING_SOURCE");
        assertThat(created.calculation().pendingCode()).isEqualTo("POLICY_NOT_READY");
        long issue = created.calculation().pendingIssueId();
        assertThat(created.calculation().pendingIssueOpen()).isTrue();
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_issues set"
                                            + " state='RESOLVED',resolution='ACKNOWLEDGED_NO_ACTION',resolution_reason='Fake"
                                            + " acknowledgement',resolved_by_id=?,resolved_at=CURRENT_TIMESTAMP"
                                            + " where id=?",
                                        ownerId,
                                        issue))
                .hasStackTraceContaining("MANUAL_PENDING_ISSUE_REQUIRES_REAL_CALCULATION");
        policy();
        var result =
                calculations.calculate(
                        f.employee(),
                        new CalculateRequest(DAY, "Resolve real prepared source"),
                        OWNER);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_resolutions where"
                                        + " issue_id=? and run_id=?",
                                issue,
                                result.id()))
                .isEqualTo(1);
        var replay = manual.create(f.employee(), request, OWNER);
        assertThat(replay.calculation().status()).isEqualTo("PENDING_SOURCE");
        assertThat(replay.calculation().pendingIssueOpen()).isFalse();
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
    }

    @Test
    void absentScheduleAndUnmaterializedScheduleRetainEvidenceWithoutFakeSources() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        endDay();
        var noSchedule = manual.create(employee, input(CHECK_IN, 8, 0, 0), OWNER);
        assertThat(noSchedule.calculation().pendingCode()).isEqualTo("SCHEDULE_NOT_ASSIGNED");
        assertThat(count("select count(*) from employee_schedule_assignments")).isZero();
        assertThat(count("select count(*) from scheduled_shifts")).isZero();
    }

    @Test
    void unmaterializedSourceRetainsRawAndMarksCalculationPending() {
        Fixture f = fixture(false, true, false);
        var created = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThat(created.calculation().pendingCode()).isEqualTo("SCHEDULE_NOT_MATERIALIZED");
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
        assertThat(count("select count(*) from scheduled_shifts")).isZero();
    }

    @Test
    void inconsistentEventPairRetainsNewEvidenceAndMarksPendingRatherThanErasingIt() {
        Fixture f = fixture(true, true, true);
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var second = manual.create(f.employee(), input(CHECK_OUT, 7, 45, 0), OWNER);
        assertThat(second.calculation().pendingCode()).isEqualTo("CALCULATION_INPUT_CONFLICT");
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                first.calculation().runId()))
                .isZero();
        assertThat(count("select count(*) from attendance_calculation_runs")).isEqualTo(1);
    }

    @Test
    void correctedInputConflictAlsoRetainsEvidenceWithoutPublishingPartialRun() {
        Fixture f = fixture(true, true, true);
        clock.time.set(NOW);
        long replacement = schedule(f.shift());
        cycle(replacement);
        endDay();
        corrections.correct(
                f.employee(),
                new CorrectSourceRequest(
                        DAY, 0, List.of(f.base()), replacement, "Corrected manual fixture"),
                OWNER);
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var second = manual.create(f.employee(), input(CHECK_OUT, 7, 45, 0), OWNER);
        assertThat(second.calculation().sourceType()).isEqualTo("CORRECTED");
        assertThat(second.calculation().pendingCode()).isEqualTo("CALCULATION_INPUT_CONFLICT");
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from current_schedule_source_reconciliations where"
                                        + " id=?",
                                first.calculation().runId()))
                .isZero();
        assertThat(count("select count(*) from schedule_source_reconciliations")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
    }

    @Test
    void ongoingShiftReturnsPendingWithoutPublishingAbsence() {
        Fixture f = fixture(true, true, false);
        clock.time.set(at(DAY, 9, 0, 0));
        var created = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThat(created.calculation().status()).isEqualTo("PENDING_SHIFT_END");
        assertThat(created.calculation().runId()).isNull();
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
    }

    @Test
    void standaloneManualIsNotSubjectToMissingRequestSubmissionCutoff() {
        Fixture f = fixture(true, true, false);
        clock.time.set(at(DAY.plusDays(14), 12, 0, 0));
        var created = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThat(created.calculation().status()).isEqualTo("CALCULATED");
        assertThat(count("select count(*) from workflow_requests")).isZero();
    }

    @Test
    void invalidFuturePrecisionAndTimezoneDateDoNotWriteAnything() {
        Fixture f = fixture(true, true, false);
        var wrongDate =
                new CreateManualLogRequest(
                        DAY,
                        CHECK_IN,
                        at(DAY.plusDays(1), 0, 0, 0),
                        "Wrong business date",
                        code(),
                        null);
        assertThatThrownBy(() -> manual.create(f.employee(), wrongDate, OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var fractional =
                new CreateManualLogRequest(
                        DAY,
                        CHECK_IN,
                        at(DAY, 8, 0, 0).plusNanos(1),
                        "Precision loss",
                        code(),
                        null);
        assertThatThrownBy(() -> manual.create(f.employee(), fractional, OWNER))
                .isInstanceOf(BusinessRuleException.class);
        clock.time.set(at(DAY, 9, 0, 0));
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void evidenceCanOnlyReferenceAvailableAssetsWithoutExposingStorageMetadata() {
        Fixture f = fixture(true, true, false);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        long foreignAsset = asset(ownerId);
        var request =
                new CreateManualLogRequest(
                        DAY,
                        CHECK_IN,
                        at(DAY, 8, 0, 0),
                        "Evidence reference",
                        code(),
                        foreignAsset);
        assertThatThrownBy(() -> manual.create(f.employee(), request, actor))
                .isInstanceOf(ResourceNotFoundException.class);
        long own = asset(id("select id from user_accounts where username=?", actor));
        var created =
                manual.create(
                        f.employee(),
                        new CreateManualLogRequest(
                                DAY, CHECK_IN, at(DAY, 8, 0, 0), "Own evidence", code(), own),
                        actor);
        assertThat(created.evidenceAssetId()).isEqualTo(own);
    }

    @Test
    void resignedHistoricalEntryNeedsApprovedLwdAndEvidenceAndDoesNotReactivateAccount() {
        Fixture f = fixture(true, true, false);
        String former = account(f.employee());
        LocalDate lwd = DAY.plusDays(2);
        resign(f.employee(), lwd);
        jdbc.update("update user_accounts set status='DISABLED' where username=?", former);
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var created =
                manual.create(
                        f.employee(),
                        new CreateManualLogRequest(
                                DAY,
                                CHECK_IN,
                                at(DAY, 8, 0, 0),
                                "Historical evidence",
                                code(),
                                asset(ownerId)),
                        OWNER);
        assertThat(created.id()).isNotNull();
        assertThat(
                        jdbc.queryForObject(
                                "select status from user_accounts where username=?",
                                String.class,
                                former))
                .isEqualTo("DISABLED");
        clock.time.set(at(DAY.plusDays(5), 12, 0, 0));
        var after =
                new CreateManualLogRequest(
                        lwd.plusDays(1),
                        CHECK_IN,
                        at(lwd.plusDays(1), 8, 0, 0),
                        "After LWD",
                        code(),
                        asset(ownerId));
        assertThatThrownBy(() -> manual.create(f.employee(), after, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
    }

    @Test
    void missingWorkflowConsumerRemainsHoldAndDoesNotCreateASecondManualLog() {
        Fixture f = fixture(true, true, false);
        tx().executeWithoutResult(
                        status -> {
                            long request =
                                    id(
                                            "insert into"
                                                + " workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)"
                                                + " values (?,'MISSING_ATTENDANCE',?,?,'Missing"
                                                + " fixture') returning id",
                                            code(),
                                            ownerId,
                                            f.employee());
                            jdbc.update(
                                    "insert into"
                                        + " missing_attendance_requests(request_id,target_employee_id,scheduled_shift_id,event_type,proposed_event_at,intake_source,received_at)"
                                        + " values"
                                        + " (?,?,?,'CHECK_IN',?,'HR_ON_BEHALF',CURRENT_TIMESTAMP)",
                                    request,
                                    f.employee(),
                                    f.base(),
                                    Timestamp.from(at(DAY, 8, 0, 0)));
                        });
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void correctedSourceUsesActualReconciliationWithoutNeedingLegacyReconcileGrant() {
        Fixture f = fixture(true, true, false);
        clock.time.set(NOW);
        long replacement = schedule(f.shift());
        cycle(replacement);
        endDay();
        var correction =
                corrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                DAY, 0, List.of(f.base()), replacement, "Manual corrected source"),
                        OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        var created = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), actor);
        assertThat(created.calculation().sourceType()).isEqualTo("CORRECTED");
        assertThat(created.calculation().sourceCorrectionId()).isEqualTo(correction.id());
        assertThat(created.calculation().current()).isTrue();
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        assertThat(count("select count(*) from schedule_source_reconciliations")).isEqualTo(1);
    }

    @Test
    void pendingReceiptCanBeResolvedByRealCorrectedCalculation() {
        Fixture f = fixture(true, false, false);
        clock.time.set(NOW);
        long replacement = schedule(f.shift());
        cycle(replacement);
        endDay();
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = first.calculation().pendingIssueId();
        corrections.correct(
                f.employee(),
                new CorrectSourceRequest(
                        DAY, 0, List.of(f.base()), replacement, "Correct pending source"),
                OWNER);
        policy();
        var second = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        assertThat(second.calculation().sourceType()).isEqualTo("CORRECTED");
        assertThat(
                        count(
                                "select count(*) from schedule_source_reconciliation_resolutions"
                                        + " where issue_id=? and run_id=?",
                                issue,
                                second.calculation().runId()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_issues where id=? and"
                                        + " state='RESOLVED'",
                                issue))
                .isEqualTo(1);
    }

    @Test
    void deferredAuditFailureRollsBackRawCalculationReceiptAndResolution() {
        Fixture f = fixture(true, true, false);
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long oldIssue =
                id(
                        "select id from attendance_issues where calculation_run_id=? and"
                                + " code='INCOMPLETE'",
                        first.calculation().runId());
        installAuditFailure();
        var request =
                new CreateManualLogRequest(
                        DAY, CHECK_OUT, at(DAY, 12, 0, 0), "FAIL_MANUAL_COMMIT", code(), null);
        assertThatThrownBy(() -> manual.create(f.employee(), request, OWNER))
                .hasStackTraceContaining("MANUAL_TEST_COMMIT_FAILURE");
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_calculation_runs")).isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                first.calculation().runId()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_issues where id=? and"
                                        + " state='OPEN'",
                                oldIssue))
                .isEqualTo(1);
        jdbc.execute("drop trigger manual_test_audit_failure on audit_logs");
        jdbc.execute("drop function manual_test_audit_failure()");
        assertThat(manual.create(f.employee(), request, OWNER).replayed()).isFalse();
    }

    @Test
    void auditFailureAlsoRollsBackDeferredSourceReceiptAndIssue() {
        Fixture f = fixture(true, false, false);
        installAuditFailure();
        var request =
                new CreateManualLogRequest(
                        DAY, CHECK_IN, at(DAY, 8, 0, 0), "FAIL_MANUAL_COMMIT", code(), null);
        assertThatThrownBy(() -> manual.create(f.employee(), request, OWNER))
                .hasStackTraceContaining("MANUAL_TEST_COMMIT_FAILURE");
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isZero();
        assertThat(
                        count(
                                "select count(*) from attendance_issues where"
                                        + " code='ATTENDANCE_CALCULATION_PENDING'"))
                .isZero();
    }

    @Test
    void creationReceiptIsImmutableAndPendingIssueCannotExistWithoutReceipt() {
        Fixture f = fixture(true, true, false);
        var created = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from attendance_manual_log_receipts where log_id=?",
                                        created.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_manual_log_receipts set"
                                                + " status='PENDING_SHIFT_END' where log_id=?",
                                        created.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "insert into"
                                            + " attendance_issues(employee_id,log_id,code,blocking,details,created_by_id)"
                                            + " values"
                                            + " (?,?,'ATTENDANCE_CALCULATION_PENDING',true,'Fake"
                                            + " pending source',?)",
                                        f.employee(),
                                        created.id(),
                                        ownerId))
                .hasStackTraceContaining("MANUAL_PENDING_ISSUE_REQUIRES_RECEIPT");
    }

    @Test
    void apiRejectsSpoofingMalformedTypesAndAnonymousCaller() throws Exception {
        Fixture f = fixture(true, true, false);
        String endpoint = endpoint(f.employee());
        mvc.perform(post(endpoint).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.workDate").exists());
        var request = input(CHECK_IN, 8, 0, 0);
        String valid = json.writeValueAsString(request);
        for (String field :
                List.of(
                        "source",
                        "actorId",
                        "recordedAt",
                        "deviceId",
                        "networkId",
                        "missingRequestId"))
            mvc.perform(
                            post(endpoint)
                                    .with(user(OWNER))
                                    .contentType("application/json")
                                    .content(
                                            valid.substring(0, valid.length() - 1)
                                                    + ",\""
                                                    + field
                                                    + "\":1}"))
                    .andExpect(status().isBadRequest());
        for (String invalid :
                List.of(
                        valid.replace("\"CHECK_IN\"", "0"),
                        valid.replace("\"CHECK_IN\"", "\"CLOCK_IN\""),
                        valid.replace("\"" + request.eventAt() + "\"", "123"),
                        valid.replace("\"evidenceAssetId\":null", "\"evidenceAssetId\":1.5")))
            mvc.perform(
                            post(endpoint)
                                    .with(user(OWNER))
                                    .contentType("application/json")
                                    .content(invalid))
                    .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void revokedEntryRoleWhileWaitingCannotCreateLogOrPendingReceipt() throws Exception {
        Fixture f = fixture(true, true, false);
        String actor = member();
        long role = grant(actor, "ORGANIZATION", ManualAttendanceService.ENTRY);
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int pid;
            try (var s = connection.createStatement();
                    var r =
                            s.executeQuery(
                                    "select pg_backend_pid() from user_accounts where"
                                            + " account_type='SYSTEM_OWNER' for update")) {
                assertThat(r.next()).isTrue();
                pid = r.getInt(1);
            }
            var action =
                    pool.submit(
                            () ->
                                    catchThrowable(
                                            () ->
                                                    manual.create(
                                                            f.employee(),
                                                            input(CHECK_IN, 8, 0, 0),
                                                            actor)));
            try {
                awaitBlocked(pid);
                try (var s =
                        connection.prepareStatement(
                                "update account_roles set"
                                        + " valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where"
                                        + " role_id=?")) {
                    s.setLong(1, ownerId);
                    s.setLong(2, role);
                    s.executeUpdate();
                }
            } finally {
                connection.commit();
            }
            assertThat(action.get(20, TimeUnit.SECONDS)).isInstanceOf(AccessDeniedException.class);
        }
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_manual_log_receipts")).isZero();
    }

    @Test
    void editApiAppendsRevisionAndRecalculatesWithEditPermissionOnly() throws Exception {
        Fixture f = fixture(true, true, false);
        var original = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var last = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        Instant before =
                jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
        var response =
                mvc.perform(
                                post(endpoint(f.employee()) + "/" + original.id() + "/revisions")
                                        .with(user(actor))
                                        .contentType("application/json")
                                        .content(
                                                json.writeValueAsString(
                                                        edit(0, DAY, DAY, 8, 15, 0))))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.revisionNo").value(1))
                        .andExpect(jsonPath("$.voided").value(false))
                        .andExpect(jsonPath("$.calculations[0].calculation.current").value(true))
                        .andReturn();
        var result =
                json.readValue(
                        response.getResponse().getContentAsString(), ManualRevisionResponse.class);
        assertThat(result.recordedAt()).isAfterOrEqualTo(before);
        assertThat(result.actorId())
                .isEqualTo(id("select id from user_accounts where username=?", actor));
        assertThat(
                        jdbc.queryForObject(
                                "select normal_working_seconds from attendance_calculation_results"
                                        + " where run_id=?",
                                java.math.BigDecimal.class,
                                result.calculations().getFirst().calculation().runId()))
                .isEqualByComparingTo("13500");
        assertThat(
                        jdbc.queryForObject(
                                        "select event_at from attendance_logs where id=?",
                                        Timestamp.class,
                                        original.id())
                                .toInstant())
                .isEqualTo(original.eventAt());
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                last.calculation().runId()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_MANUAL_LOG_REVISED' and"
                                        + " before_data->'values'->>'revisionNo'='0' and"
                                        + " after_data->'values'->>'revisionNo'='1'"))
                .isEqualTo(1);
        mvc.perform(
                        post("/api/attendance/employees/" + f.employee() + "/calculations")
                                .with(user(actor))
                                .contentType("application/json")
                                .content(
                                        json.writeValueAsString(
                                                new CalculateRequest(DAY, "No extra grant"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void voidApiPreservesRawAndHistoryAndNeverFallsBackToRawCheckin() throws Exception {
        Fixture f = fixture(true, true, false);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var complete = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.VOID);
        var response =
                mvc.perform(
                                post(endpoint(f.employee()) + "/" + in.id() + "/void")
                                        .with(user(actor))
                                        .contentType("application/json")
                                        .content(json.writeValueAsString(voidRequest(0, DAY))))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.voided").value(true))
                        .andReturn();
        var result =
                json.readValue(
                        response.getResponse().getContentAsString(), ManualRevisionResponse.class);
        long run = result.calculations().getFirst().calculation().runId();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_matches where run_id=?"
                                        + " and log_id=? and log_revision_id=? and"
                                        + " status='VOIDED'",
                                run,
                                in.id(),
                                result.id()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and presence='INCOMPLETE' and in_log_id is null",
                                run))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and presence='ATTENDED'",
                                complete.calculation().runId()))
                .isEqualTo(1);
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(2);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        complete.id(),
                                        edit(0, DAY, DAY, 11, 59, 0),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void movingARealLogRecalculatesBothDaysAtomically() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        var result =
                revisions.edit(
                        f.employee(), out.id(), edit(0, DAY, DAY.plusDays(1), 12, 0, 0), OWNER);
        assertThat(result.calculations())
                .extracting(DayCalculation::workDate)
                .containsExactly(DAY, DAY.plusDays(1));
        for (var d : result.calculations()) assertThat(d.calculation().current()).isTrue();
        long oldRun = result.calculations().getFirst().calculation().runId(),
                newRun = result.calculations().getLast().calculation().runId();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_matches where run_id=?"
                                        + " and log_id=? and status='OUT_OF_DAY'",
                                oldRun,
                                out.id()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and out_log_id is null and presence='INCOMPLETE'",
                                oldRun))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and out_log_id=? and presence='INCOMPLETE'",
                                newRun,
                                out.id()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and presence='ATTENDED'",
                                out.calculation().runId()))
                .isEqualTo(1);
    }

    @Test
    void chainedMovesAndVoidRecalculateEveryHistoricalMembershipDay() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(3), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        var second =
                revisions.edit(
                        f.employee(),
                        raw.id(),
                        edit(1, DAY.plusDays(1), DAY.plusDays(2), 8, 0, 0),
                        OWNER);
        assertThat(second.calculations())
                .extracting(DayCalculation::workDate)
                .containsExactly(DAY, DAY.plusDays(1), DAY.plusDays(2));
        var last =
                revisions.voidLog(f.employee(), raw.id(), voidRequest(2, DAY.plusDays(2)), OWNER);
        assertThat(last.calculations()).hasSize(3);
        for (var day : last.calculations()) {
            assertThat(day.calculation().current()).isTrue();
            assertThat(
                            count(
                                    "select count(*) from attendance_calculation_matches where"
                                            + " run_id=? and log_id=? and log_revision_id=? and"
                                            + " status='VOIDED'",
                                    day.calculation().runId(),
                                    raw.id(),
                                    last.id()))
                    .isEqualTo(1);
        }
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(3);
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(1);
    }

    @Test
    void correctedOldDayAndBaseNewDayKeepTheirTypedRunIdentities() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(NOW);
        long replacement = schedule(f.shift());
        cycle(replacement);
        endDay();
        var correction =
                corrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                DAY, 0, List.of(f.base()), replacement, "Correction before move"),
                        OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        var result =
                revisions.edit(
                        f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        assertThat(result.calculations().getFirst().calculation().sourceType())
                .isEqualTo("CORRECTED");
        assertThat(result.calculations().getFirst().calculation().sourceCorrectionId())
                .isEqualTo(correction.id());
        assertThat(result.calculations().getLast().calculation().sourceType()).isEqualTo("BASE");
        assertThat(result.calculations()).allMatch(d -> d.calculation().current());
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " employee_id=? and work_date=?",
                                f.employee(),
                                DAY))
                .isZero();
    }

    @Test
    void missingPolicyKeepsRevisionAndIndependentPendingIssuesForEveryAffectedDay() {
        Fixture f = fixture(true, false, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        var request = edit(0, DAY, DAY.plusDays(1), 8, 0, 0);
        var result = revisions.edit(f.employee(), raw.id(), request, OWNER);
        assertThat(result.calculations())
                .hasSize(2)
                .allMatch(
                        d ->
                                d.calculation().status().equals("PENDING_SOURCE")
                                        && d.calculation()
                                                .pendingCode()
                                                .equals("POLICY_NOT_READY"));
        assertThat(
                        count(
                                "select count(*) from attendance_issues where"
                                    + " code='ATTENDANCE_CALCULATION_PENDING' and state='OPEN'"))
                .isEqualTo(3);
        policy();
        for (var day : result.calculations())
            calculations.calculate(
                    f.employee(),
                    new CalculateRequest(day.workDate(), "Resolve prepared revision"),
                    OWNER);
        assertThat(
                        count(
                                "select count(*) from attendance_issues where"
                                    + " code='ATTENDANCE_CALCULATION_PENDING' and state='OPEN'"))
                .isZero();
        var replay = revisions.edit(f.employee(), raw.id(), request, OWNER);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.calculations())
                .allMatch(
                        d ->
                                d.calculation().status().equals("PENDING_SOURCE")
                                        && !d.calculation().pendingIssueOpen());
    }

    @Test
    void missingDestinationMaterializationKeepsRealOldRunAndPendingNewDay() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(10), 0, 0, 0));
        var result =
                revisions.edit(
                        f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(8), 8, 0, 0), OWNER);
        assertThat(result.calculations().getFirst().calculation().current()).isTrue();
        assertThat(result.calculations().getLast().calculation().pendingCode())
                .isEqualTo("SCHEDULE_NOT_MATERIALIZED");
        assertThat(
                        count(
                                "select count(*) from scheduled_shifts where employee_id=? and"
                                        + " work_date=?",
                                f.employee(),
                                DAY.plusDays(8)))
                .isZero();
    }

    @Test
    void voidingAnInconsistentRevisionResolvesPendingOnlyThroughRealCalculation() {
        Fixture f = fixture(true, true, true);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        var broken = revisions.edit(f.employee(), out.id(), edit(0, DAY, DAY, 7, 45, 0), OWNER);
        var issue = broken.calculations().getFirst().calculation().pendingIssueId();
        assertThat(issue).isNotNull();
        var fixed = revisions.voidLog(f.employee(), out.id(), voidRequest(1, DAY), OWNER);
        assertThat(fixed.calculations().getFirst().calculation().current()).isTrue();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_resolutions where"
                                        + " issue_id=? and run_id=?",
                                issue,
                                fixed.calculations().getFirst().calculation().runId()))
                .isEqualTo(1);
    }

    @Test
    void replayRemainsOriginalAfterLaterRevisionAndConflictingKeyCannotBeReused() {
        Fixture f = fixture(true, true, false);
        var create = input(CHECK_IN, 8, 0, 0);
        var raw = manual.create(f.employee(), create, OWNER);
        var request = edit(0, DAY, DAY, 8, 1, 0);
        var first = revisions.edit(f.employee(), raw.id(), request, OWNER);
        revisions.edit(f.employee(), raw.id(), edit(1, DAY, DAY, 8, 2, 0), OWNER);
        var replay = revisions.edit(f.employee(), raw.id(), request, OWNER);
        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(replay.eventAt()).isEqualTo(first.eventAt());
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.calculations().getFirst().calculation().current()).isFalse();
        assertThat(manual.create(f.employee(), create, OWNER).eventAt()).isEqualTo(raw.eventAt());
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        new EditManualLogRequest(
                                                0,
                                                DAY,
                                                DAY,
                                                at(DAY, 8, 3, 0),
                                                request.reason(),
                                                request.idempotencyKey(),
                                                null),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        String other = member();
        grant(other, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        assertThatThrownBy(() -> revisions.edit(f.employee(), raw.id(), request, other))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(
                        () ->
                                revisions.voidLog(
                                        f.employee(),
                                        raw.id(),
                                        new VoidManualLogRequest(
                                                0,
                                                DAY,
                                                request.reason(),
                                                request.idempotencyKey(),
                                                null),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(2);
    }

    @Test
    void staleRevisionNoOpAndTerminalVoidDoNotAppendAnotherRevision() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(0, DAY, DAY, 8, 0, 0), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(1, DAY, DAY, 8, 1, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        var request = voidRequest(0, DAY);
        var result = revisions.voidLog(f.employee(), raw.id(), request, OWNER);
        assertThat(revisions.voidLog(f.employee(), raw.id(), request, OWNER).id())
                .isEqualTo(result.id());
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(1, DAY, DAY, 8, 1, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(
                        () -> revisions.voidLog(f.employee(), raw.id(), voidRequest(1, DAY), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(1);
    }

    @Test
    void concurrentIdenticalRevisionKeysCommitOnce() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var request = edit(0, DAY, DAY, 8, 1, 0);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                return revisions.edit(f.employee(), raw.id(), request, OWNER);
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                return revisions.edit(f.employee(), raw.id(), request, OWNER);
                            });
            start.countDown();
            var first = a.get(20, TimeUnit.SECONDS);
            var second = b.get(20, TimeUnit.SECONDS);
            assertThat(first.id()).isEqualTo(second.id());
            assertThat(List.of(first.replayed(), second.replayed()))
                    .containsExactlyInAnyOrder(false, true);
        }
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_MANUAL_LOG_REVISED'"))
                .isEqualTo(1);
    }

    @Test
    void concurrentEditAndVoidWithSameExpectedRevisionHaveOneWinner() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                try {
                                    return (Object)
                                            revisions.edit(
                                                    f.employee(),
                                                    raw.id(),
                                                    edit(0, DAY, DAY, 8, 1, 0),
                                                    OWNER);
                                } catch (ConflictException e) {
                                    return e;
                                }
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                try {
                                    return (Object)
                                            revisions.voidLog(
                                                    f.employee(),
                                                    raw.id(),
                                                    voidRequest(0, DAY),
                                                    OWNER);
                                } catch (ConflictException e) {
                                    return e;
                                }
                            });
            start.countDown();
            var results = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertThat(results.stream().filter(r -> r instanceof ManualRevisionResponse))
                    .hasSize(1);
            assertThat(results.stream().filter(r -> r instanceof ConflictException)).hasSize(1);
        }
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(1);
    }

    @Test
    void editScopeCannotBorrowOtherGrantOrBypassSelfOrProtectedTarget() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String self = account(f.employee());
        grant(self, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), self))
                .isInstanceOf(AccessDeniedException.class);
        String actor = member();
        grant(actor, "SELF", ManualAttendanceRevisionService.EDIT);
        grant(actor, "ORGANIZATION", "attendance.view");
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY, DAY.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT_PROTECTED);
        assertThat(revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), actor).id())
                .isNotNull();
    }

    @Test
    void voidProtectedPermissionIsSeparateFromEditProtectedPermission() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY, null);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.VOID);
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT_PROTECTED);
        assertThatThrownBy(
                        () -> revisions.voidLog(f.employee(), raw.id(), voidRequest(0, DAY), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.VOID_PROTECTED);
        assertThat(revisions.voidLog(f.employee(), raw.id(), voidRequest(0, DAY), actor).voided())
                .isTrue();
    }

    @Test
    void invalidDatePrecisionFutureAndUnavailableEvidenceCannotWriteRevision() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        edit(0, DAY.plusDays(1), DAY, 8, 1, 0),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        edit(0, DAY, DAY.plusDays(2), 8, 1, 0),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        new EditManualLogRequest(
                                                0,
                                                DAY,
                                                DAY,
                                                at(DAY, 8, 1, 0).plusNanos(1),
                                                "Precision",
                                                code(),
                                                null),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        new EditManualLogRequest(
                                                0,
                                                DAY,
                                                DAY,
                                                at(DAY, 8, 1, 0),
                                                "Unowned evidence",
                                                code(),
                                                asset(ownerId)),
                                        actor))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
    }

    @Test
    void resignedHistoricalVoidNeedsEvidenceAndKeepsAccountDisabled() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String account = account(f.employee());
        resign(f.employee(), DAY.plusDays(1));
        jdbc.update("update user_accounts set status='DISABLED' where username=?", account);
        assertThatThrownBy(
                        () -> revisions.voidLog(f.employee(), raw.id(), voidRequest(0, DAY), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(
                        revisions
                                .voidLog(
                                        f.employee(),
                                        raw.id(),
                                        new VoidManualLogRequest(
                                                0,
                                                DAY,
                                                "Historical removal",
                                                code(),
                                                asset(ownerId)),
                                        OWNER)
                                .voided())
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "select status from user_accounts where username=?",
                                String.class,
                                account))
                .isEqualTo("DISABLED");
    }

    @Test
    void missingConsumerOnDestinationRollsBackAllDaysBeforeAnyRevisionIsWritten() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        LocalDate next = DAY.plusDays(1);
        long shift =
                id(
                        "select id from scheduled_shifts where employee_id=? and work_date=?",
                        f.employee(),
                        next);
        tx().executeWithoutResult(
                        status -> {
                            long request =
                                    id(
                                            "insert into"
                                                + " workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)"
                                                + " values (?,'MISSING_ATTENDANCE',?,?,'Missing"
                                                + " destination') returning id",
                                            code(),
                                            ownerId,
                                            f.employee());
                            jdbc.update(
                                    "insert into"
                                        + " missing_attendance_requests(request_id,target_employee_id,scheduled_shift_id,event_type,proposed_event_at,intake_source,received_at)"
                                        + " values"
                                        + " (?,?,?,'CHECK_IN',?,'HR_ON_BEHALF',CURRENT_TIMESTAMP)",
                                    request,
                                    f.employee(),
                                    shift,
                                    Timestamp.from(at(next, 8, 0, 0)));
                        });
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(), raw.id(), edit(0, DAY, next, 8, 0, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                raw.calculation().runId()))
                .isEqualTo(1);
    }

    @Test
    void secondDayDeferredFailureRollsBackRevisionBothRunsAndOldIssueResolutions() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        long beforeRuns = count("select count(*) from attendance_calculation_runs"),
                beforeIssues = count("select count(*) from attendance_issues");
        jdbc.execute(
                "create function revision_test_day_failure() returns trigger language plpgsql as $$"
                        + " begin if NEW.work_date=DATE '2031-01-07' then raise exception using"
                        + " errcode='23514',message='REVISION_SECOND_DAY_COMMIT_FAILURE'; end if;"
                        + " return NEW; end $$");
        jdbc.execute(
                "create constraint trigger revision_test_day_failure after insert on"
                        + " attendance_calculation_runs deferrable initially deferred for each row"
                        + " execute function revision_test_day_failure()");
        var request = edit(0, DAY, DAY.plusDays(1), 8, 0, 0);
        assertThatThrownBy(() -> revisions.edit(f.employee(), raw.id(), request, OWNER))
                .hasStackTraceContaining("REVISION_SECOND_DAY_COMMIT_FAILURE");
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
        assertThat(count("select count(*) from attendance_manual_revision_commands")).isZero();
        assertThat(count("select count(*) from attendance_manual_revision_days")).isZero();
        assertThat(count("select count(*) from attendance_calculation_runs")).isEqualTo(beforeRuns);
        assertThat(count("select count(*) from attendance_issues")).isEqualTo(beforeIssues);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                raw.calculation().runId()))
                .isEqualTo(1);
        jdbc.execute("drop trigger revision_test_day_failure on attendance_calculation_runs");
        jdbc.execute("drop function revision_test_day_failure()");
        assertThat(revisions.edit(f.employee(), raw.id(), request, OWNER).replayed()).isFalse();
    }

    @Test
    void pendingRevisionAndIssuesRollBackWhenRevisionAuditCannotCommit() {
        Fixture f = fixture(true, false, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        installAuditFailure();
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        new EditManualLogRequest(
                                                0,
                                                DAY,
                                                DAY.plusDays(1),
                                                at(DAY.plusDays(1), 8, 0, 0),
                                                "FAIL_MANUAL_COMMIT",
                                                code(),
                                                null),
                                        OWNER))
                .hasStackTraceContaining("MANUAL_TEST_COMMIT_FAILURE");
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
        assertThat(count("select count(*) from attendance_manual_revision_commands")).isZero();
        assertThat(count("select count(*) from attendance_manual_revision_days")).isZero();
        assertThat(
                        count(
                                "select count(*) from attendance_issues where"
                                    + " code='ATTENDANCE_CALCULATION_PENDING' and state='OPEN'"))
                .isEqualTo(1);
    }

    @Test
    void commandReceiptsAndRevisionsStayImmutableAndIncompleteNativeCommandCannotCommit() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var first = revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), OWNER);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from attendance_manual_revision_commands where"
                                                + " revision_id=?",
                                        first.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_manual_revision_days set"
                                                + " status='PENDING_SHIFT_END' where revision_id=?",
                                        first.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from attendance_log_revisions where id=?",
                                        first.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
insert into attendance_manual_revision_days(revision_id,employee_id,work_date,organization_settings_id,business_timezone,status,source_type)
select revision_id,employee_id,work_date+1,organization_settings_id,business_timezone,'PENDING_SHIFT_END','BASE'
from attendance_manual_revision_days where revision_id=?
""",
                                        first.id()))
                .hasStackTraceContaining("MANUAL_REVISION_RECEIPT_CLOSED");
        assertThatThrownBy(
                        () ->
                                tx().executeWithoutResult(
                                                status -> {
                                                    long id =
                                                            id(
                                                                    "insert into"
                                                                        + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                                                                        + " values"
                                                                        + " (?,2,?,false,?,'Incomplete"
                                                                        + " native command')"
                                                                        + " returning id",
                                                                    raw.id(),
                                                                    Timestamp.from(
                                                                            at(DAY, 8, 2, 0)),
                                                                    ownerId);
                                                    jdbc.update(
                                                            "insert into"
                                                                + " attendance_manual_revision_commands(revision_id,log_id,employee_id,revision_no,expected_revision_no,idempotency_key,action,previous_event_at,from_work_date,work_date)"
                                                                + " values"
                                                                + " (?,?,?,2,1,?,'EDIT',?,?,?)",
                                                            id,
                                                            raw.id(),
                                                            f.employee(),
                                                            code(),
                                                            Timestamp.from(first.eventAt()),
                                                            DAY,
                                                            DAY);
                                                }))
                .hasStackTraceContaining("MANUAL_REVISION_COMMAND_INCOMPLETE");
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(1);
    }

    @Test
    void legacyStandaloneManualWithoutCreationReceiptStillKeepsItsOldDayAfterMove() {
        Fixture f = fixture(true, true, false);
        long log =
                id(
                        "insert into"
                            + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                            + " values (?,'MANUAL','CHECK_IN',?,?,'Legacy standalone fixture',?)"
                            + " returning id",
                        f.employee(),
                        Timestamp.from(at(DAY, 8, 0, 0)),
                        ownerId,
                        code());
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        var result =
                revisions.edit(f.employee(), log, edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        assertThat(result.calculations()).hasSize(2).allMatch(d -> d.calculation().current());
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_matches where run_id=?"
                                        + " and log_id=? and status='OUT_OF_DAY'",
                                result.calculations().getFirst().calculation().runId(),
                                log))
                .isEqualTo(1);
    }

    @Test
    void revisionApiRejectsUnknownFieldsCoercedRevisionAndAnonymousCaller() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String endpoint = endpoint(f.employee()) + "/" + raw.id() + "/revisions";
        mvc.perform(post(endpoint).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.expectedRevisionNo").exists());
        String valid = json.writeValueAsString(edit(0, DAY, DAY, 8, 1, 0));
        for (String invalid :
                List.of(
                        valid.replace("\"expectedRevisionNo\":0", "\"expectedRevisionNo\":0.5"),
                        valid.replace("\"expectedRevisionNo\":0", "\"expectedRevisionNo\":\"0\""),
                        valid.substring(0, valid.length() - 1) + ",\"eventType\":\"CHECK_OUT\"}",
                        valid.substring(0, valid.length() - 1) + ",\"actorId\":1}"))
            mvc.perform(
                            post(endpoint)
                                    .with(user(OWNER))
                                    .contentType("application/json")
                                    .content(invalid))
                    .andExpect(status().isBadRequest());
        mvc.perform(delete(endpoint(f.employee()) + "/" + raw.id()).with(user(OWNER)))
                .andExpect(status().is4xxClientError());
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
    }

    @Test
    void editRoleRevokedDuringOwnerLockWaitCannotWriteAnyRevision() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = member();
        long role = grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int pid;
            try (var statement = connection.createStatement();
                    var r =
                            statement.executeQuery(
                                    "select pg_backend_pid() from user_accounts where"
                                            + " account_type='SYSTEM_OWNER' for update")) {
                assertThat(r.next()).isTrue();
                pid = r.getInt(1);
            }
            var action =
                    pool.submit(
                            () ->
                                    catchThrowable(
                                            () ->
                                                    revisions.edit(
                                                            f.employee(),
                                                            raw.id(),
                                                            edit(0, DAY, DAY, 8, 1, 0),
                                                            actor)));
            try {
                awaitBlocked(pid);
                try (var s =
                        connection.prepareStatement(
                                "update account_roles set"
                                        + " valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where"
                                        + " role_id=?")) {
                    s.setLong(1, ownerId);
                    s.setLong(2, role);
                    s.executeUpdate();
                }
                connection.commit();
                assertThat(action.get(20, TimeUnit.SECONDS))
                        .isInstanceOf(AccessDeniedException.class);
            } finally {
                connection.rollback();
            }
        }
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
    }

    @Test
    void movedLogOnOngoingDestinationDoesNotPublishFalseAbsence() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(1), 9, 0, 0));
        var result =
                revisions.edit(
                        f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        assertThat(result.calculations().getFirst().calculation().current()).isTrue();
        assertThat(result.calculations().getLast().calculation().status())
                .isEqualTo("PENDING_SHIFT_END");
        assertThat(result.calculations().getLast().calculation().runId()).isNull();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=? and work_date=?",
                                f.employee(),
                                DAY.plusDays(1)))
                .isZero();
    }

    @Test
    void protectedDestinationRequiresPermissionEvenWhenOriginalDayIsOrdinary() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY.plusDays(1),
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY.plusDays(1), DAY.plusDays(2));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(2), null);
        clock.time.set(at(DAY.plusDays(3), 0, 0, 0));
        String actor = member();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        edit(0, DAY, DAY.plusDays(1), 8, 0, 0),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isZero();
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT_PROTECTED);
        assertThat(
                        revisions
                                .edit(
                                        f.employee(),
                                        raw.id(),
                                        edit(0, DAY, DAY.plusDays(1), 8, 0, 0),
                                        actor)
                                .calculations())
                .hasSize(2);
    }

    @Test
    void historicalMembershipOutsideDepartmentScopeBlocksLaterMove() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long department =
                id("insert into departments(code,name) values (?,?) returning id", code(), code());
        long team =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        department);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY.plusDays(1),
                f.employee());
        placement(f.employee(), "EMPLOYEE", department, team, DAY.plusDays(1), null);
        clock.time.set(at(DAY.plusDays(3), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        long manager = joined(LocalDate.of(2020, 1, 1), department, team);
        String actor = account(manager);
        jdbc.update(
                "update employee_assignments set effective_to=DATE '2020-01-02' where"
                        + " employee_id=?",
                manager);
        placement(manager, "DEPARTMENT_MANAGER", department, team, LocalDate.of(2020, 1, 2), null);
        jdbc.update(
                "insert into"
                    + " manager_assignments(manager_id,department_id,management_level,effective_from)"
                    + " values (?,?,'DEPARTMENT_MANAGER',DATE '2020-01-02')",
                manager,
                department);
        grant(actor, "DEPARTMENT", ManualAttendanceRevisionService.EDIT);
        var access = authorization.access(actor);
        assertThat(
                        authorization.canEmployee(
                                access,
                                ManualAttendanceRevisionService.EDIT,
                                ManualAttendanceRevisionService.EDIT_PROTECTED,
                                f.employee(),
                                DAY.plusDays(1)))
                .isTrue();
        assertThat(
                        authorization.canEmployee(
                                access,
                                ManualAttendanceRevisionService.EDIT,
                                ManualAttendanceRevisionService.EDIT_PROTECTED,
                                f.employee(),
                                DAY.plusDays(2)))
                .isTrue();
        assertThat(
                        authorization.canEmployee(
                                access,
                                ManualAttendanceRevisionService.EDIT,
                                ManualAttendanceRevisionService.EDIT_PROTECTED,
                                f.employee(),
                                DAY))
                .isFalse();
        assertThatThrownBy(
                        () ->
                                revisions.edit(
                                        f.employee(),
                                        raw.id(),
                                        edit(1, DAY.plusDays(1), DAY.plusDays(2), 8, 0, 0),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from attendance_log_revisions")).isEqualTo(1);
    }

    private EditManualLogRequest edit(
            int expected, LocalDate from, LocalDate to, int h, int m, int s) {
        return new EditManualLogRequest(
                expected, from, to, at(to, h, m, s), "Manual revision", code(), null);
    }

    private VoidManualLogRequest voidRequest(int expected, LocalDate date) {
        return new VoidManualLogRequest(expected, date, "Manual void", code(), null);
    }

    private record Fixture(long employee, long schedule, long shift, Long base) {}

    private Fixture fixture(boolean materialize, boolean withPolicy, boolean broad) {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var shift =
                catalogs.createShift(
                        new ShiftCreateRequest(
                                code(),
                                "Manual shift",
                                MORNING_SHIFT,
                                LocalDate.of(2020, 1, 1),
                                null,
                                LocalTime.of(8, 0),
                                LocalTime.NOON,
                                LocalTime.of(7, 30),
                                LocalTime.of(8, 30),
                                broad ? LocalTime.of(7, 30) : LocalTime.of(11, 30),
                                LocalTime.of(12, 30),
                                (short) 0,
                                (short) 0,
                                "Manual fixture"),
                        OWNER);
        long schedule = schedule(shift.id());
        cycle(schedule);
        assignments.create(
                employee,
                new AssignmentCreateRequest(schedule, DAY, "Manual fixture assignment"),
                OWNER);
        if (withPolicy) policy();
        Long base = null;
        if (materialize)
            base =
                    generation
                            .generate(
                                    employee,
                                    new GenerateRequest(
                                            DAY, DAY.plusDays(7), "Manual fixture generation"),
                                    OWNER)
                            .shifts()
                            .getFirst()
                            .id();
        endDay();
        return new Fixture(employee, schedule, shift.id(), base);
    }

    private long schedule(long shift) {
        var days = new ArrayList<WorkScheduleDayRequest>();
        for (short d = 1; d <= 6; d++)
            days.add(new WorkScheduleDayRequest(d, MORNING_SHIFT, shift));
        return catalogs.createSchedule(
                        new WorkScheduleCreateRequest(
                                code(), "Manual schedule", days, "Manual fixture"),
                        OWNER)
                .id();
    }

    private void cycle(long schedule) {
        cycles.create(
                new CycleCreateRequest(
                        code(),
                        (short) 1,
                        null,
                        (short) 0,
                        DAY,
                        null,
                        List.of(new InclusionCreateRequest(schedule, DAY, null)),
                        "Manual fixture cycle"),
                OWNER);
    }

    private void policy() {
        policies.create(
                new PolicyWriteRequest(
                        (short) 3, LocalDate.of(2020, 1, 1), null, "Manual fixture policy"),
                OWNER);
    }

    private void endDay() {
        clock.time.set(at(DAY.plusDays(1), 0, 0, 0));
    }

    private Instant at(LocalDate day, int h, int m, int s) {
        return day.atTime(h, m, s).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    }

    private CreateManualLogRequest input(AttendanceEventType type, int h, int m, int s) {
        return new CreateManualLogRequest(
                DAY, type, at(DAY, h, m, s), "Synthetic manual entry", code(), null);
    }

    private String endpoint(long employee) {
        return "/api/attendance/employees/" + employee + "/manual-logs";
    }

    private String code() {
        return "ME"
                + UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .substring(0, 16)
                        .toUpperCase(Locale.ROOT);
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long count(String sql, Object... args) {
        return id(sql, args);
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactions);
    }

    private long joined(LocalDate join, long department, long team) {
        String unique = code();
        long employee =
                id(
                        """
insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,status)
values (?,?,'Synthetic','Manual',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,
    (select id from employee_types where code='REGULAR'),?,'PENDING_ONBOARDING') returning id
""",
                        unique,
                        unique.toLowerCase(Locale.ROOT) + "@peoplebase.test",
                        UUID.randomUUID().toString().replace("-", "").repeat(2),
                        join);
        placement(employee, "EMPLOYEE", department, team, join, null);
        employees.confirmJoin(
                employee,
                join,
                "Manual fixture HR confirmation",
                null,
                UsernamePasswordAuthenticationToken.authenticated(OWNER, "", List.of()));
        return employee;
    }

    private void placement(
            long employee, String level, Long department, Long team, LocalDate from, LocalDate to) {
        jdbc.update(
                "insert into"
                    + " employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,reason,provenance)"
                    + " values (?,?,?,?,?,?,?,'Manual placement','INITIAL_ONBOARDING')",
                employee,
                department,
                team,
                positionId,
                level,
                from,
                to);
    }

    private String account(long employee) {
        String name = code().toLowerCase(Locale.ROOT) + "@peoplebase.test";
        jdbc.update(
                "insert into"
                    + " user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at)"
                    + " values"
                    + " (?,'MEMBER',?,'ACTIVE','fixture',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                name,
                employee);
        return name;
    }

    private String member() {
        return account(joined(LocalDate.of(2020, 1, 1), departmentId, teamId));
    }

    private long grant(String username, String scope, String permission) {
        long role =
                id(
                        "insert into roles(code,name,default_scope) values (?,'Manual fixture"
                                + " role',?) returning id",
                        code(),
                        scope);
        jdbc.update(
                "insert into role_permissions(role_id,permission_id) select ?,id from permissions"
                        + " where code=?",
                role,
                permission);
        jdbc.update(
                "insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)"
                        + " select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Manual fixture grant'"
                        + " from user_accounts where username=?",
                role,
                ownerId,
                username);
        return role;
    }

    private long asset(long uploader) {
        return id(
                "insert into"
                    + " document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)"
                    + " values"
                    + " (?,repeat('a',64),'application/pdf',1,'ATTENDANCE_EVIDENCE',?,CURRENT_TIMESTAMP)"
                    + " returning id",
                "fixture/" + code(),
                uploader);
    }

    private void resign(long employee, LocalDate lwd) {
        tx().executeWithoutResult(
                        status -> {
                            long source =
                                    id(
                                            "insert into"
                                                + " workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)"
                                                + " values (?,'RESIGNATION',?,?,'Approved LWD"
                                                + " fixture') returning id",
                                            code(),
                                            ownerId,
                                            employee);
                            jdbc.update(
                                    "insert into"
                                        + " resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)"
                                        + " values (?,?,?,?)",
                                    source,
                                    employee,
                                    lwd,
                                    lwd);
                            jdbc.update(
                                    "update workflow_requests set"
                                        + " status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval"
                                        + " '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=?"
                                        + " where id=?",
                                    lwd.plusDays(1),
                                    source);
                            jdbc.update(
                                    "update employee_status_periods set effective_to=? where"
                                            + " employee_id=?",
                                    lwd.plusDays(1),
                                    employee);
                            jdbc.update(
                                    "insert into"
                                        + " employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username)"
                                        + " values (?,'RESIGNED',?,?,?)",
                                    employee,
                                    lwd.plusDays(1),
                                    source,
                                    OWNER);
                            jdbc.update(
                                    "update employees set status='RESIGNED',termination_date=?"
                                            + " where id=?",
                                    lwd,
                                    employee);
                        });
    }

    private void installAuditFailure() {
        jdbc.execute(
                "create function manual_test_audit_failure() returns trigger language plpgsql as $$"
                    + " begin if NEW.action in"
                    + " ('ATTENDANCE_MANUAL_LOG_CREATED','ATTENDANCE_CALCULATED','ATTENDANCE_MANUAL_LOG_REVISED','ATTENDANCE_MANUAL_LOG_VOIDED')"
                    + " and NEW.reason='FAIL_MANUAL_COMMIT' then raise exception using"
                    + " errcode='23514',message='MANUAL_TEST_COMMIT_FAILURE'; end if; return NEW;"
                    + " end $$");
        jdbc.execute(
                "create constraint trigger manual_test_audit_failure after insert on audit_logs"
                        + " deferrable initially deferred for each row execute function"
                        + " manual_test_audit_failure()");
    }

    private void awaitBlocked(int pid) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            if (count(
                            "select count(*) from pg_stat_activity where"
                                    + " ?=any(pg_blocking_pids(pid))",
                            pid)
                    > 0) return;
            Thread.sleep(20);
        }
        fail("Expected PostgreSQL lock wait");
    }
}
