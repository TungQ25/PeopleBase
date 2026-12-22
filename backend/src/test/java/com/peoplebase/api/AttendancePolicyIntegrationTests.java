package com.peoplebase.api;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.service.AttendancePolicyService;
import com.peoplebase.api.common.exception.*;

import jakarta.validation.ConstraintViolationException;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Dedicated disposable PostgreSQL only; commands are tested through real COMMIT. */
@EnabledIfSystemProperty(
        named = "attendance.policy.test.url",
        matches = "jdbc:postgresql://localhost:55440/peoplebase_attendance_policy_test")
@SpringBootTest(
        properties = {
            "spring.docker.compose.enabled=false",
            "app.leave.activation.enabled=false",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.jpa.show-sql=false",
            "logging.level.org.hibernate.SQL=WARN",
            "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
            "app.bootstrap.admin.username=",
            "app.bootstrap.admin.password="
        })
@AutoConfigureMockMvc
@Import(AttendancePolicyIntegrationTests.TestTime.class)
@Tag("lab")
class AttendancePolicyIntegrationTests {
    static final String URL = "jdbc:postgresql://localhost:55440/peoplebase_attendance_policy_test";
    static final String OWNER = "policy.owner@peoplebase.test";
    static final LocalDate TODAY = LocalDate.of(2030, 1, 2);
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
        MutableClock policyClock() {
            return new MutableClock();
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry p) {
        if (!URL.equals(System.getProperty("attendance.policy.test.url")))
            throw new IllegalStateException("Requires the disposable Attendance Policy database");
        p.add("spring.datasource.url", () -> URL);
        p.add("spring.datasource.username", () -> "attendance_policy_test");
        p.add("spring.datasource.password", () -> "");
    }

    @Autowired AttendancePolicyService policies;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    long ownerId;

    @BeforeEach
    void disposableFixture() {
        jdbc.setQueryTimeout(10);
        assertThat(jdbc.queryForObject("select current_database()", String.class))
                .isEqualTo("peoplebase_attendance_policy_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        // The exact URL above and database identity gate this destructive fixture reset.
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        flyway.migrate();
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        clock.time.set(NOW);
        seedConfiguration();
    }

    private void seedConfiguration() {
        ownerId =
                id(
                        """
insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at)
values (?,'SYSTEM_OWNER','ACTIVE','fixture',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id
""",
                        OWNER);
        jdbc.update(
                """
insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at)
values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,TIMESTAMPTZ '2020-01-01 00:00Z')
""",
                ownerId,
                ownerId);
    }

    @Test
    void upgradeBackfillsExactLegacyPolicyImageWithoutChangingThePolicy() {
        var legacy =
                Flyway.configure()
                        .dataSource(jdbc.getDataSource())
                        .target("31")
                        .cleanDisabled(false)
                        .load();
        legacy.clean();
        legacy.migrate();
        seedConfiguration();
        long policy =
                id(
                        """
insert into attendance_policy_versions(revision_no,missing_cutoff_days,effective_from,effective_to,approved_by_id,approved_at)
values (1,3,DATE '2020-01-01',DATE '2040-01-01',?,TIMESTAMPTZ '2020-01-01 00:00Z') returning id
""",
                        ownerId);
        String before =
                jdbc.queryForObject(
                        "select to_jsonb(p)::text from attendance_policy_versions p where id=?",
                        String.class,
                        policy);
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT - 31);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "select source_image::text from attendance_policy_source_images"
                                        + " where policy_id=?",
                                String.class,
                                policy))
                .isEqualTo(before);
        assertThat(
                        jdbc.queryForObject(
                                "select to_jsonb(p)::text from attendance_policy_versions p where"
                                        + " id=?",
                                String.class,
                                policy))
                .isEqualTo(before);
    }

    @Test
    void migrationRegistersPermissionsWithoutGrantingThemOrSeedingOperationalPolicy() {
        for (String permission :
                List.of(AttendancePolicyService.MANAGE, AttendancePolicyService.PROTECTED)) {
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
        assertThat(policies.list(null, OWNER)).isEmpty();
    }

    @Test
    void apiCommitsDefaultPolicyActualApprovalAndHalfOpenHistory() throws Exception {
        var created =
                mvc.perform(
                                post("/api/attendance/policies")
                                        .with(user(OWNER))
                                        .contentType("application/json")
                                        .content(
                                                "{\"effectiveFrom\":\"2020-01-01\",\"reason\":\"Initial"
                                                    + " approved configuration\"}"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.missingCutoffDays").value(3))
                        .andReturn();
        long first =
                json.readTree(created.getResponse().getContentAsString()).get("id").longValue();
        assertThat(policies.get(first, OWNER).approvedAt()).isEqualTo(NOW);
        assertThat(policies.get(first, OWNER).approvedById()).isEqualTo(ownerId);
        var next =
                policies.revise(
                        first, request(5, TODAY.plusDays(1), null, "Prospective revision"), OWNER);
        assertThat(next.revisionNo()).isEqualTo(2);
        assertThat(policies.list(TODAY, OWNER))
                .extracting(PolicyResponse::id)
                .containsExactly(first);
        assertThat(policies.list(TODAY.plusDays(1), OWNER))
                .extracting(PolicyResponse::id)
                .containsExactly(next.id());
        assertThat(policies.get(first, OWNER).effectiveTo()).isEqualTo(TODAY.plusDays(1));
        assertThat(policies.list(null, OWNER)).hasSize(2);
        mvc.perform(get("/api/attendance/policies/{id}", first).with(user(OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.missingCutoffDays").value(3));
        mvc.perform(
                        get("/api/attendance/policies")
                                .param("effectiveOn", TODAY.plusDays(1).toString())
                                .with(user(OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(next.id()));
        assertThat(count("select count(*) from attendance_policy_source_images")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                    + " action='ATTENDANCE_POLICY_REVISED' and entity_id=? and"
                                    + " actor_id=? and before_data->'values'->>'effectiveTo'='' and"
                                    + " after_data->'values'->>'previousPolicyId'=?",
                                next.id(),
                                ownerId,
                                Long.toString(first)))
                .isEqualTo(1);
    }

    @Test
    void revisionEndpointRequiresExactLatestIdAndDoesNotReplay() throws Exception {
        var first = initial();
        String body =
                json.writeValueAsString(request(0, TODAY.plusDays(1), null, "Zero-day cutoff"));
        mvc.perform(
                        post("/api/attendance/policies/{id}/revisions", first.id())
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.missingCutoffDays").value(0));
        mvc.perform(
                        post("/api/attendance/policies/{id}/revisions", first.id())
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(body))
                .andExpect(status().isConflict());
        mvc.perform(
                        post("/api/attendance/policies")
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(body))
                .andExpect(status().isConflict());
        assertThat(count("select count(*) from attendance_policy_versions")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " entity_type='AttendancePolicyVersion'"))
                .isEqualTo(2);
    }

    @Test
    void authenticationAuthorizationValidationAndNotFoundUseExistingApiError() throws Exception {
        mvc.perform(get("/api/attendance/policies")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attendance/policies/9223372036854775807").with(user(OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mvc.perform(
                        post("/api/attendance/policies")
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.effectiveFrom").exists());
        for (String body :
                List.of(
                        "{\"missingCutoffDays\":-1,\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\"}",
                        "{\"missingCutoffDays\":32768,\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\"}",
                        "{\"missingCutoffDays\":3.5,\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\"}",
                        "{\"missingCutoffDays\":\"3\",\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\"}",
                        "{\"effectiveFrom\":\"2030-01-03\",\"reason\":\"   \"}",
                        "{\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\",\"approvedById\":1}",
                        "{\"effectiveFrom\":\"2030-01-03\",\"reason\":\"Invalid\",\"approvedAt\":\"2020-01-01T00:00:00Z\"}"))
            mvc.perform(
                            post("/api/attendance/policies")
                                    .with(user(OWNER))
                                    .contentType("application/json")
                                    .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(
                        get("/api/attendance/policies")
                                .param("effectiveOn", "bad-date")
                                .with(user(OWNER)))
                .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from attendance_policy_versions")).isZero();
    }

    @Test
    void organizationPermissionMustComeFromSameGrantAndRevocationTakesEffect() throws Exception {
        String split = member();
        grant(split, "SELF", AttendancePolicyService.MANAGE);
        grant(split, "ORGANIZATION", "attendance.view");
        mvc.perform(get("/api/attendance/policies").with(user(split)))
                .andExpect(status().isForbidden());
        assertThatThrownBy(() -> policies.create(request(3, TODAY, null, "Denied"), split))
                .isInstanceOf(AccessDeniedException.class);
        String allowed = member();
        long role = grant(allowed, "ORGANIZATION", AttendancePolicyService.MANAGE);
        var first = policies.create(request(3, TODAY, null, "Allowed"), allowed);
        jdbc.update(
                "update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where"
                        + " role_id=?",
                ownerId,
                role);
        assertThatThrownBy(() -> policies.get(first.id(), allowed))
                .isInstanceOf(AccessDeniedException.class);
        String inactive = member();
        grant(inactive, "ORGANIZATION", AttendancePolicyService.MANAGE);
        jdbc.update("update user_accounts set status='LOCKED' where username=?", inactive);
        assertThatThrownBy(() -> policies.list(null, inactive))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void prospectiveProtectedAppointmentNeedsItsOwnCoveringPermission() {
        String ceo = member();
        long employee = id("select employee_id from user_accounts where username=?", ceo);
        long position =
                id("insert into positions(code,name) values (?,?) returning id", code(), code());
        jdbc.update(
                """
insert into employee_assignments(employee_id,position_id,management_level,effective_from,effective_to,reason,provenance)
values (?,?,'CEO',?,?,'Synthetic appointment','TEST_FIXTURE')
""",
                employee,
                position,
                TODAY.plusDays(5),
                TODAY.plusDays(6));
        String actor = member();
        grant(actor, "ORGANIZATION", AttendancePolicyService.MANAGE);
        grant(actor, "SELF", AttendancePolicyService.PROTECTED);
        assertThatThrownBy(
                        () ->
                                policies.create(
                                        request(3, TODAY.plusDays(1), null, "Protected"), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendancePolicyService.PROTECTED);
        assertThat(
                        policies.create(
                                        request(3, TODAY.plusDays(1), null, "Protected allowed"),
                                        actor)
                                .id())
                .isNotNull();
    }

    @Test
    void protectedHrHeadStartingEmploymentInsideTheIntervalCannotBeMissed() {
        // Lifecycle/appointment facts are fixtures; this tests Policy authorization, not Lifecycle
        // apply.
        String hr = member(TODAY.plusDays(3));
        long employee = id("select employee_id from user_accounts where username=?", hr);
        long department =
                id(
                        "insert into departments(code,name,is_hr_department) values (?,?,true)"
                            + " returning id",
                        code(),
                        code());
        long team =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        department);
        long position =
                id("insert into positions(code,name) values (?,?) returning id", code(), code());
        jdbc.update(
                """
insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance)
values (?,?,?,?,'DEPARTMENT_MANAGER',?,'Synthetic appointment','TEST_FIXTURE')
""",
                employee,
                department,
                team,
                position,
                TODAY.minusDays(1));
        jdbc.update(
                """
insert into manager_assignments(manager_id,department_id,management_level,effective_from)
values (?,?,'DEPARTMENT_MANAGER',?)
""",
                employee,
                department,
                TODAY.minusDays(1));
        String actor = member();
        grant(actor, "ORGANIZATION", AttendancePolicyService.MANAGE);
        assertThatThrownBy(
                        () ->
                                policies.create(
                                        request(
                                                3,
                                                TODAY.plusDays(1),
                                                null,
                                                "HR employment boundary"),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendancePolicyService.PROTECTED);
        assertThat(
                        policies.create(
                                        request(3, TODAY.plusDays(1), null, "Protected HR allowed"),
                                        actor)
                                .id())
                .isNotNull();
    }

    @Test
    void rejectsHistoricalRevisionAndInvalidRangeWithoutClosingPrevious() {
        var first =
                policies.create(
                        request(3, TODAY.minusDays(1), TODAY.plusDays(10), "Bounded initial"),
                        OWNER);
        for (LocalDate date : List.of(TODAY.minusDays(1), TODAY))
            assertThatThrownBy(
                            () ->
                                    policies.revise(
                                            first.id(),
                                            request(5, date, null, "Invalid revision"),
                                            OWNER))
                    .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                policies.revise(
                                        first.id(),
                                        request(
                                                5,
                                                TODAY.plusDays(1),
                                                TODAY.plusDays(1),
                                                "Invalid range"),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                policies.revise(
                                        first.id(),
                                        request(5, LocalDate.MAX, null, "Infinite"),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                policies.revise(
                                        first.id(),
                                        request(-1, TODAY.plusDays(1), null, "Invalid cutoff"),
                                        OWNER))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(policies.get(first.id(), OWNER).effectiveTo()).isEqualTo(first.effectiveTo());
        var next =
                policies.revise(
                        first.id(),
                        request(32767, first.effectiveTo(), null, "Adjacent extension"),
                        OWNER);
        assertThat(next.missingCutoffDays()).isEqualTo((short) 32767);
        assertThat(policies.list(first.effectiveTo(), OWNER))
                .extracting(PolicyResponse::id)
                .containsExactly(next.id());
    }

    @Test
    void expiredPolicyCanHaveAFutureSuccessorWithoutRewritingOrFillingTheGap() {
        var first =
                policies.create(
                        request(3, TODAY.minusDays(5), TODAY.minusDays(1), "Expired initial"),
                        OWNER);
        var next =
                policies.revise(
                        first.id(), request(5, TODAY.plusDays(1), null, "Future successor"), OWNER);
        assertThat(policies.get(first.id(), OWNER).effectiveTo()).isEqualTo(first.effectiveTo());
        assertThat(policies.list(TODAY, OWNER)).isEmpty();
        assertThat(policies.list(TODAY.plusDays(1), OWNER))
                .extracting(PolicyResponse::id)
                .containsExactly(next.id());
    }

    @Test
    void missingSettingsDoesNotCreatePolicyOrAudit() {
        assertThatThrownBy(
                        () ->
                                policies.create(
                                        request(
                                                3,
                                                LocalDate.of(2010, 1, 1),
                                                null,
                                                "No source settings"),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from attendance_policy_versions")).isZero();
        assertThat(count("select count(*) from audit_logs")).isZero();
    }

    @Test
    void databasePreservesPolicyContentApprovalAndSourceImage() {
        var first = initial();
        for (String sql :
                List.of(
                        "update attendance_policy_versions set missing_cutoff_days=4 where id=?",
                        "update attendance_policy_versions set approved_at=CURRENT_TIMESTAMP where"
                                + " id=?",
                        "delete from attendance_policy_versions where id=?",
                        "update attendance_policy_source_images set source_image='{}' where"
                                + " policy_id=?",
                        "delete from attendance_policy_source_images where policy_id=?"))
            assertThatThrownBy(() -> jdbc.update(sql, first.id()))
                    .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.execute("truncate attendance_policy_source_images"))
                .isInstanceOf(RuntimeException.class);
        var original =
                jdbc.queryForObject(
                        "select source_image::text from attendance_policy_source_images where"
                                + " policy_id=?",
                        String.class,
                        first.id());
        policies.revise(first.id(), request(5, TODAY.plusDays(1), null, "Future revision"), OWNER);
        assertThat(
                        jdbc.queryForObject(
                                "select source_image::text from attendance_policy_source_images"
                                        + " where policy_id=?",
                                String.class,
                                first.id()))
                .isEqualTo(original);
        assertThat(policies.get(first.id(), OWNER).missingCutoffDays()).isEqualTo((short) 3);
    }

    @Test
    void deferredAuditFailureRollsBackBootstrapAndRevisionClosure() {
        installAuditFailure();
        assertThatThrownBy(() -> policies.create(request(3, TODAY, null, "FAIL_COMMIT"), OWNER))
                .hasStackTraceContaining("POLICY_TEST_COMMIT_FAILURE");
        assertThat(count("select count(*) from attendance_policy_versions")).isZero();
        assertThat(count("select count(*) from attendance_policy_source_images")).isZero();
        var first = initial();
        assertThatThrownBy(
                        () ->
                                policies.revise(
                                        first.id(),
                                        request(5, TODAY.plusDays(1), null, "FAIL_COMMIT"),
                                        OWNER))
                .hasStackTraceContaining("POLICY_TEST_COMMIT_FAILURE");
        assertThat(policies.get(first.id(), OWNER).effectiveTo()).isNull();
        assertThat(count("select count(*) from attendance_policy_versions")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_policy_source_images")).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs")).isEqualTo(1);
    }

    @Test
    void concurrentBootstrapAndSuccessorEachCommitExactlyOnce() throws Exception {
        race(() -> policies.create(request(3, TODAY, null, "Concurrent initial"), OWNER));
        var first = policies.list(null, OWNER).getFirst();
        race(
                () ->
                        policies.revise(
                                first.id(),
                                request(5, TODAY.plusDays(1), null, "Concurrent successor"),
                                OWNER));
        assertThat(count("select count(*) from attendance_policy_versions")).isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " entity_type='AttendancePolicyVersion'"))
                .isEqualTo(2);
        assertThat(policies.get(first.id(), OWNER).effectiveTo()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void roleRevokedWhileWaitingForOwnerLockCannotWrite() throws Exception {
        String actor = member();
        long role = grant(actor, "ORGANIZATION", AttendancePolicyService.MANAGE);
        whileOwnerLocked(
                () -> policies.create(request(3, TODAY, null, "Revoked while waiting"), actor),
                connection -> {
                    try (var statement =
                            connection.prepareStatement(
                                    "update account_roles set"
                                            + " valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where"
                                            + " role_id=?")) {
                        statement.setLong(1, ownerId);
                        statement.setLong(2, role);
                        statement.executeUpdate();
                    }
                },
                AccessDeniedException.class);
        assertThat(count("select count(*) from attendance_policy_versions")).isZero();
    }

    @Test
    void businessMidnightAfterWaitingCannotBackdateRevision() throws Exception {
        var first = initial();
        whileOwnerLocked(
                () ->
                        policies.revise(
                                first.id(), request(5, TODAY.plusDays(1), null, "Midnight"), OWNER),
                connection -> clock.time.set(NOW.plus(Duration.ofDays(1))),
                BusinessRuleException.class);
        assertThat(policies.get(first.id(), OWNER).effectiveTo()).isNull();
        assertThat(count("select count(*) from audit_logs")).isEqualTo(1);
    }

    @FunctionalInterface
    private interface BeforeUnlock {
        void apply(Connection connection) throws SQLException;
    }

    private void whileOwnerLocked(
            Runnable action, BeforeUnlock beforeUnlock, Class<? extends Throwable> failure)
            throws Exception {
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int blocker;
            try (var s = connection.createStatement();
                    var rows =
                            s.executeQuery(
                                    "select pg_backend_pid() from user_accounts where"
                                            + " account_type='SYSTEM_OWNER' for update")) {
                assertThat(rows.next()).isTrue();
                blocker = rows.getInt(1);
            }
            var command = pool.submit(() -> catchThrowable(action::run));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean blocked = false;
            while (System.nanoTime() < deadline && !blocked) {
                blocked =
                        Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        "select exists(select 1 from pg_stat_activity where ? ="
                                                + " any(pg_blocking_pids(pid)))",
                                        Boolean.class,
                                        blocker));
                if (!blocked) Thread.sleep(20);
            }
            try {
                assertThat(blocked).isTrue();
                beforeUnlock.apply(connection);
            } finally {
                connection.commit();
            }
            assertThat(command.get(15, TimeUnit.SECONDS)).isInstanceOf(failure);
        }
    }

    private void race(Runnable action) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> run =
                    () -> {
                        start.await();
                        try {
                            action.run();
                            return true;
                        } catch (ConflictException expected) {
                            return false;
                        }
                    };
            var first = pool.submit(run);
            var second = pool.submit(run);
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
    }

    private void installAuditFailure() {
        jdbc.execute(
                """
create function policy_test_audit_failure() returns trigger language plpgsql as $$
begin if NEW.reason='FAIL_COMMIT' then raise exception using errcode='23514',message='POLICY_TEST_COMMIT_FAILURE';
end if; return NEW; end $$
""");
        jdbc.execute(
                "create constraint trigger policy_test_audit_failure after insert on audit_logs"
                        + " deferrable initially deferred for each row execute function"
                        + " policy_test_audit_failure()");
    }

    private PolicyResponse initial() {
        return policies.create(request(3, TODAY, null, "Initial policy"), OWNER);
    }

    private PolicyWriteRequest request(int days, LocalDate from, LocalDate to, String reason) {
        return new PolicyWriteRequest((short) days, from, to, reason);
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long count(String sql, Object... args) {
        return id(sql, args);
    }

    private String code() {
        return "AP"
                + UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .substring(0, 16)
                        .toUpperCase(Locale.ROOT);
    }

    private String member() {
        return member(LocalDate.of(2020, 1, 1));
    }

    private String member(LocalDate actualJoin) {
        String unique = code();
        long employee =
                id(
                        """
insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,
    personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
values (?,?,'Synthetic','Policy',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',
    decode(repeat('00',29),'hex'),?,(select id from employee_types where code='REGULAR'),
    DATE '2020-01-01',?,'ACTIVE') returning id
""",
                        unique,
                        unique.toLowerCase(Locale.ROOT) + "@peoplebase.test",
                        UUID.randomUUID().toString().replace("-", "").repeat(2),
                        actualJoin);
        String username = unique.toLowerCase(Locale.ROOT) + "@peoplebase.test";
        jdbc.update(
                """
insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at)
values (?,'MEMBER',?,'ACTIVE','fixture',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
""",
                username,
                employee);
        return username;
    }

    private long grant(String username, String scope, String permission) {
        long role =
                id(
                        "insert into roles(code,name,default_scope) values (?,'Synthetic policy"
                                + " role',?) returning id",
                        code(),
                        scope);
        jdbc.update(
                "insert into role_permissions(role_id,permission_id) select ?,id from permissions"
                        + " where code=?",
                role,
                permission);
        jdbc.update(
                """
insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic policy grant' from user_accounts where username=?
""",
                role,
                ownerId,
                username);
        return role;
    }
}
