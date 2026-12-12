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
        assertThat(flyway.info().applied()).hasSize(35);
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
                List.of(ManualAttendanceService.ENTRY, ManualAttendanceService.PROTECTED)) {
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
                    + " ('ATTENDANCE_MANUAL_LOG_CREATED','ATTENDANCE_CALCULATED') and"
                    + " NEW.reason='FAIL_MANUAL_COMMIT' then raise exception using"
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
