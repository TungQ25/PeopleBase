package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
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

/** Dedicated disposable DB only; valid source fixtures do not represent consumer engines. */
@EnabledIfSystemProperty(named = "cycle.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-cycle-test:5432)/peoplebase_cycle_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false", "logging.level.org.hibernate.SQL=WARN",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@Import(AttendanceCycleIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class AttendanceCycleIntegrationTests {
    private static final String OWNER = "cycle.owner@peoplebase.test";
    private static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z");
    private static final String PERMISSION = AttendanceCycleService.MANAGE_CYCLE;
    private final AtomicInteger sequence = new AtomicInteger();

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
        void set(Instant instant) { time.set(instant); }
        @Override public Instant instant() { return time.get(); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime { @Bean @Primary MutableClock cycleTestClock() { return new MutableClock(); } }
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("cycle.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-cycle-test:5432/peoplebase_cycle_test", "jdbc:postgresql://localhost:55444/peoplebase_cycle_test").contains(url))
            throw new IllegalStateException("Requires the disposable Cycle test database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "cycle_test");
        properties.add("spring.datasource.password", () -> "");
    }

    @Autowired AttendanceCycleService cycles;
    @Autowired AttendanceCycleScheduleLock scheduleLock;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    private long ownerId, settingsId, shiftId, shiftRevisionId;
    private long workPolicyId, basisPolicyId, payrollPolicyId;

    @BeforeEach void resetClock() { clock.set(NOW); }
    @BeforeAll void fixtures() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_cycle_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from permissions where code=? and active", PERMISSION)).isEqualTo(1);
        assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code=?", PERMISSION)).isZero();
        assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code=?", PERMISSION)).isZero();
        ownerId = id("insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id", OWNER);
        settingsId = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id", ownerId, ownerId);
        var shift = catalogs.createShift(new ShiftCreateRequest(code(), "Synthetic Cycle shift", MORNING_SHIFT,
                LocalDate.of(2020, 1, 1), null, LocalTime.of(8, 0), LocalTime.NOON,
                LocalTime.of(7, 30), LocalTime.of(8, 30), LocalTime.of(11, 30), LocalTime.of(12, 30),
                (short) 0, (short) 0, "Synthetic source fixture"), OWNER);
        shiftId = shift.id(); shiftRevisionId = shift.revisions().getFirst().id();
        createPolicyFixtures();
    }

    @Test void createsReadsAndAuditsAnInitialConfigurationWithoutGeneratingWork() throws Exception {
        long schedule = schedule(); LocalDate from = date(), to = from.plusMonths(1);
        long periods = count("select count(*) from attendance_periods"), shifts = count("select count(*) from scheduled_shifts"), issues = count("select count(*) from attendance_issues");
        var input = new CycleCreateRequest(" " + code().toLowerCase() + " ", (short) 26, (short) 25, (short) 1, from, to,
                List.of(new InclusionCreateRequest(schedule, from, to)), "Synthetic Cycle creation");
        var result = mvc.perform(post("/api/attendance/cycles").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(input)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.revisionNo").value(1))
                .andExpect(jsonPath("$.startDay").value(26)).andExpect(jsonPath("$.endDay").value(25))
                .andExpect(jsonPath("$.createdById").value(ownerId)).andReturn();
        long cycle = json.readTree(result.getResponse().getContentAsString()).get("id").longValue();
        var stored = cycles.get(cycle, OWNER);
        assertThat(stored.code()).isEqualTo(input.code().trim().toUpperCase(Locale.ROOT));
        assertThat(stored.organizationSettingsId()).isEqualTo(settingsId);
        assertThat(stored.businessTimezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(stored.inclusions()).singleElement().satisfies(i -> {
            assertThat(i.id()).isPositive(); assertThat(i.scheduleId()).isEqualTo(schedule);
            assertThat(i.effectiveFrom()).isEqualTo(from); assertThat(i.effectiveTo()).isEqualTo(to);
        });
        mvc.perform(get("/api/attendance/cycles/{id}", cycle).with(user(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.endMonthOffset").value(1));
        assertThat(jdbc.queryForObject("select after_data->'values'->>'inclusions' from audit_logs where entity_type='AttendanceCycle' and entity_id=?", String.class, cycle))
                .contains(stored.inclusions().getFirst().id() + ":" + schedule + ":" + from + "/" + to);
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceCycle' and entity_id=? and actor_id=?", cycle, ownerId)).isEqualTo(1);
        assertThat(count("select count(*) from attendance_periods")).isEqualTo(periods);
        assertThat(count("select count(*) from scheduled_shifts")).isEqualTo(shifts);
        assertThat(count("select count(*) from attendance_issues")).isEqualTo(issues);
    }

    @Test void filtersSelectCyclesAndRetainCompleteStoredInclusionRanges() throws Exception {
        long schedule = schedule(); LocalDate from = date(), split = from.plusMonths(1), to = split.plusMonths(1);
        var c = cycles.create(new CycleCreateRequest(code(), (short) 31, null, (short) 0, from, to,
                List.of(new InclusionCreateRequest(schedule, from, split), new InclusionCreateRequest(schedule, split.plusDays(1), to)), "Synthetic ranges"), OWNER);
        assertThat(c.startDay()).isEqualTo((short) 31); assertThat(c.endDay()).isNull();
        assertThat(cycles.list(from, schedule, OWNER)).singleElement().satisfies(row -> assertThat(row.inclusions()).hasSize(2));
        assertThat(cycles.list(split, schedule, OWNER)).isEmpty();
        assertThat(cycles.list(to, schedule, OWNER)).isEmpty();
        mvc.perform(get("/api/attendance/cycles").with(user(OWNER)).param("effectiveOn", from.toString()).param("scheduleId", Long.toString(schedule)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        assertThat(cycles.list(null, Long.MAX_VALUE, OWNER)).isEmpty();
        long empty = id("insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,organization_settings_id,business_timezone,created_by_id) values (?,1,1,0,?,?, 'Asia/Ho_Chi_Minh',?) returning id", code(), from, settingsId, ownerId);
        assertThat(cycles.get(empty, OWNER).inclusions()).isEmpty();
    }

    @Test void apiUsesStandardAuthenticationValidationNotFoundAndConflictErrors() throws Exception {
        mvc.perform(get("/api/attendance/cycles")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attendance/cycles").with(user(OWNER)).param("effectiveOn", "bad-date")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(post("/api/attendance/cycles").with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.code").exists());
        mvc.perform(get("/api/attendance/cycles/9223372036854775807").with(user(OWNER))).andExpect(status().isNotFound());
        mvc.perform(get("/api/attendance/cycles").with(user(OWNER)).param("scheduleId", "0")).andExpect(status().isBadRequest());
        var input = request(schedule(), date(), null);
        mvc.perform(post("/api/attendance/cycles").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(input)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/attendance/cycles").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(input)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        assertThatThrownBy(() -> cycles.create(request(Long.MAX_VALUE, date(), null), OWNER)).isInstanceOf(com.peoplebase.api.common.exception.ResourceNotFoundException.class);
    }

    @Test void rejectsInvalidMarkersEmptyInclusionsAndRangesBeforeWriting() throws Exception {
        LocalDate from = date(), to = from.plusMonths(1); long schedule = schedule();
        var invalid = new CycleCreateRequest(code(), (short) 0, null, (short) 2, from, to, List.of(), "Synthetic invalid");
        mvc.perform(post("/api/attendance/cycles").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.startDay").exists()).andExpect(jsonPath("$.fieldErrors.inclusions").exists());
        assertBad(new CycleCreateRequest(code(), (short) 26, (short) 25, (short) 0, from, to, List.of(new InclusionCreateRequest(schedule, from, to)), "Synthetic invalid"));
        assertBad(request(schedule, from, from));
        assertBad(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to, List.of(new InclusionCreateRequest(schedule, from.minusDays(1), to)), "Synthetic invalid"));
        assertBad(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to, List.of(new InclusionCreateRequest(schedule, from, null)), "Synthetic invalid"));
        assertBad(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to, List.of(new InclusionCreateRequest(schedule, from, to), new InclusionCreateRequest(schedule, from.plusDays(1), to)), "Synthetic overlap"));
        assertBad(request(schedule, LocalDate.MAX, null));
        assertBad(new CycleCreateRequest("ß".repeat(26), (short) 1, null, (short) 0, from, to,
                List.of(new InclusionCreateRequest(schedule, from, to)), "Synthetic normalized code"));
    }

    @Test void requiresTheNewPermissionAndOrganizationInOneGrant() {
        String allowed = member(); grant(allowed, "ORGANIZATION", PERMISSION);
        assertThat(cycles.create(request(schedule(), date(), null), allowed).id()).isPositive();
        String split = member(); grant(split, "SELF", PERMISSION); grant(split, "ORGANIZATION", "attendance.view");
        assertThatThrownBy(() -> cycles.list(null, null, split)).isInstanceOf(AccessDeniedException.class);
        String catalog = member(); grant(catalog, "ORGANIZATION", "attendance.manage_schedule"); grant(catalog, "ORGANIZATION", "attendance.manage_calendar");
        assertThatThrownBy(() -> cycles.create(request(schedule(), date(), null), catalog)).isInstanceOf(AccessDeniedException.class);
        jdbc.update("update user_accounts set status='LOCKED' where username=?", allowed);
        assertThatThrownBy(() -> cycles.get(1L, allowed)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void usesTheBusinessDateAndMissingSettingsFailClosedButDoNotBreakReads() {
        long schedule = schedule();
        assertBad(request(schedule, LocalDate.of(2030, 1, 2), null)); // UTC Jan 1, business Jan 2.
        assertBad(request(schedule, LocalDate.of(2030, 1, 1), null));
        var future = cycles.create(request(schedule, LocalDate.of(2030, 1, 3), null), OWNER);
        clock.set(Instant.parse("2010-01-01T00:00:00Z"));
        assertBad(request(schedule(), LocalDate.of(2011, 1, 1), null));
        assertThat(cycles.get(future.id(), OWNER).id()).isEqualTo(future.id());
    }

    @Test void overlapAcrossCyclesConflictsButAdjacentRangesAreAllowed() {
        long schedule = schedule(); LocalDate from = date(), to = from.plusMonths(1);
        var first = cycles.create(request(schedule, from, to), OWNER);
        assertThatThrownBy(() -> cycles.create(request(schedule, from.plusDays(1), null), OWNER)).isInstanceOf(ConflictException.class);
        var second = cycles.create(request(schedule, to, null), OWNER);
        assertThat(cycles.list(to, schedule, OWNER)).singleElement().satisfies(c -> assertThat(c.id()).isEqualTo(second.id()));
        assertThat(cycles.get(first.id(), OWNER).inclusions()).singleElement().satisfies(i -> assertThat(i.effectiveTo()).isEqualTo(to));
    }

    @Test void adjacentInclusionsWithinOneCycleAndMonthEndMarkersRoundTrip() {
        long schedule = schedule(); LocalDate from = date(), split = from.plusMonths(1), to = split.plusMonths(1);
        var c = cycles.create(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to,
                List.of(new InclusionCreateRequest(schedule, split, to), new InclusionCreateRequest(schedule, from, split)), "Synthetic month-end configuration"), OWNER);
        assertThat(c.inclusions()).extracting(InclusionResponse::effectiveFrom).containsExactly(from, split);
        assertThat(c.endDay()).isNull(); assertThat(c.endMonthOffset()).isZero();
    }

    @Test void rejectsAnExistingAssignmentButPreservesAnAssignmentEndingAtTheBoundary() {
        LocalDate from = date(); long used = schedule();
        long assignment = assignment(used, from, null);
        assertThatThrownBy(() -> cycles.create(request(used, from, null), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from employee_schedule_assignments where id=?", assignment)).isEqualTo(1);
        long previous = schedule(); assignment(previous, LocalDate.of(2020, 1, 1), from);
        assertThat(cycles.create(request(previous, from, null), OWNER).id()).isPositive();
    }

    @Test void lockedPayrollEvidenceWithoutAssignmentOrScheduledShiftBlocksInclusion() {
        long schedule = schedule(); LocalDate from = date();
        long snapshot = tx().execute(status -> theoreticalCredit(schedule, from, true));
        assertThat(count("select count(*) from employee_schedule_assignments where schedule_id=?", schedule)).isZero();
        assertThat(count("select count(*) from scheduled_shifts where schedule_id=?", schedule)).isZero();
        assertThatThrownBy(() -> cycles.create(request(schedule, from, null), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_work_credit_results where snapshot_id=?", snapshot)).isEqualTo(1);
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", schedule)).isZero();
    }

    @Test void futureSettingsAreSelectedBySourceDateAndRevalidatedAfterWaiting() throws Exception {
        LocalDate unapprovedFrom = LocalDate.of(2090, 1, 1), approvedFrom = LocalDate.of(2091, 1, 1), cutover = LocalDate.of(2100, 1, 1);
        tx().executeWithoutResult(status -> {
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", unapprovedFrom, settingsId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,created_by_id) values (1,2,'Asia/Tokyo',?,?,?)", unapprovedFrom, approvedFrom, ownerId);
        });
        long futureSettings = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,3,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP) returning id", approvedFrom, ownerId, ownerId);
        assertBad(request(schedule(), unapprovedFrom, approvedFrom));
        var future = cycles.create(request(schedule(), approvedFrom, null), OWNER);
        assertThat(future.organizationSettingsId()).isEqualTo(futureSettings);
        assertThat(future.businessTimezone()).isEqualTo("Asia/Tokyo");
        assertThat(jdbc.queryForObject("select after_data->'values'->>'clockTimezone' from audit_logs where entity_type='AttendanceCycle' and entity_id=?", String.class, future.id()))
                .isEqualTo("Asia/Ho_Chi_Minh");
        long waitingSchedule = schedule(); var input = request(waitingSchedule, cutover, null);
        var worker = Executors.newSingleThreadExecutor(); long replacement;
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker;
            try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from organization_settings where id=" + futureSettings + " for update")) {
                assertThat(result.next()).isTrue(); blocker = result.getInt(1);
            }
            var command = worker.submit(() -> { try { cycles.create(input, OWNER); return true; } catch (ConflictException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update organization_settings set effective_to=?,version=version+1 where id=?")) {
                    update.setObject(1, cutover); update.setLong(2, futureSettings); update.executeUpdate();
                }
                try (var insert = connection.prepareStatement("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,4,'Asia/Singapore',?,?,?,CURRENT_TIMESTAMP) returning id")) {
                    insert.setObject(1, cutover); insert.setLong(2, ownerId); insert.setLong(3, ownerId);
                    try (var result = insert.executeQuery()) { assertThat(result.next()).isTrue(); replacement = result.getLong(1); }
                }
                connection.commit();
                assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isZero();
        assertThat(cycles.create(input, OWNER).organizationSettingsId()).isEqualTo(replacement);
    }

    @Test void duplicateConcurrentRequestsHaveOneAggregateAndAudit() throws Exception {
        var input = request(schedule(), date(), null); var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> create = () -> { ready.countDown(); await(start); try { cycles.create(input, OWNER); return true; } catch (ConflictException expected) { return false; } };
            var first = workers.submit(create); var second = workers.submit(create);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceCycle' and after_data->'values'->>'code'=?", input.code())).isEqualTo(1);
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", input.inclusions().getFirst().scheduleId())).isEqualTo(1);
    }

    @Test void competingCycleCodesCannotClaimAnOverlappingSchedule() throws Exception {
        long schedule = schedule(); LocalDate from = date(); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> createAfter(start, request(schedule, from, null)));
            var second = workers.submit(() -> createAfter(start, request(schedule, from, null)));
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", schedule)).isEqualTo(1);
    }

    @Test void deferredAuditFailureRollsBackHeaderAndAllInclusionsAtCommit() {
        long first = schedule(), second = schedule(); LocalDate from = date();
        var input = new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, null,
                List.of(new InclusionCreateRequest(first, from, null), new InclusionCreateRequest(second, from, null)), "CYCLE_FAIL_COMMIT");
        jdbc.execute("""
                create function cycle_test_audit_failure() returns trigger language plpgsql as $$
                begin if NEW.reason='CYCLE_FAIL_COMMIT' then
                    raise exception using errcode='23514',message='CYCLE_TEST_COMMIT_FAILURE';
                end if; return NEW; end $$
                """);
        jdbc.execute("create constraint trigger cycle_test_audit_commit after insert on audit_logs deferrable initially deferred for each row execute function cycle_test_audit_failure()");
        try {
            assertThatThrownBy(() -> cycles.create(input, OWNER)).hasStackTraceContaining("CYCLE_TEST_COMMIT_FAILURE");
            assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isZero();
            assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id in (?,?)", first, second)).isZero();
            assertThat(count("select count(*) from audit_logs where reason='CYCLE_FAIL_COMMIT'")).isZero();
        } finally {
            jdbc.execute("drop trigger cycle_test_audit_commit on audit_logs"); jdbc.execute("drop function cycle_test_audit_failure()");
        }
    }

    @Test void assignmentFirstWithoutTheAppLockStillMakesCycleWaitAndRecheck() throws Exception {
        long schedule = schedule(); LocalDate from = date(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                long assignment = assignment(schedule, from, null); // FK KEY SHARE, no application lock.
                blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class)); locked.countDown(); await(release); return assignment;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> { try { cycles.create(request(schedule, from, null), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isPositive(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", schedule)).isZero();
    }

    @Test void aPatternBasedPayrollWriterUsesTheProtocolBeforeCycleRechecksUsage() throws Exception {
        long schedule = schedule(); LocalDate from = date(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                scheduleLock.lockAll(List.of(schedule)); long source = theoreticalCredit(schedule, from, false);
                blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class)); locked.countDown(); await(release); return source;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> { try { cycles.create(request(schedule, from, null), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isPositive(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
    }

    @Test void aConsumerWaitsForCycleCommitThenReadsTheNewCoverage() throws Exception {
        long schedule = schedule(); LocalDate from = date(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                var cycle = cycles.create(request(schedule, from, null), OWNER);
                blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class)); locked.countDown(); await(release); return cycle.inclusions().getFirst().id();
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var consumer = workers.submit(() -> tx().execute(status -> {
                scheduleLock.lockAll(List.of(schedule));
                long inclusion = id("select id from attendance_cycle_schedules where schedule_id=? and effective_period @> cast(? as date)", schedule, from);
                assignment(schedule, from, null); return inclusion;
            }));
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(consumer.get(15, TimeUnit.SECONDS)).isEqualTo(holder.get(15, TimeUnit.SECONDS));
        }
    }

    @Test void staleRepeatableReadTransactionsAreRejected() {
        var input = request(schedule(), date(), null); var transaction = tx(); transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> transaction.execute(status -> cycles.create(input, OWNER))).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isZero();
    }

    @Test void aWaitCrossingBusinessMidnightCannotBackdateTheNewCycle() throws Exception {
        long schedule = schedule(); LocalDate from = LocalDate.of(2030, 1, 2); clock.set(Instant.parse("2030-01-01T16:59:59Z"));
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                scheduleLock.lockAll(List.of(schedule)); blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class)); locked.countDown(); await(release); return true;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> { try { cycles.create(request(schedule, from, null), OWNER); return true; } catch (BusinessRuleException expected) { return false; } });
            try { awaitBlocked(blocker.get()); clock.set(NOW); } finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isTrue(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
    }

    @Test void revokedAuthorityWhileWaitingCannotCreateConfiguration() throws Exception {
        String actor = member(); long role = grant(actor, "ORGANIZATION", PERMISSION); var input = request(schedule(), date(), null);
        var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker;
            try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from user_accounts where account_type='SYSTEM_OWNER' for update")) {
                assertThat(result.next()).isTrue(); blocker = result.getInt(1);
            }
            var command = worker.submit(() -> { try { cycles.create(input, actor); return true; } catch (AccessDeniedException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?")) {
                    update.setLong(1, ownerId); update.setLong(2, role); update.executeUpdate();
                }
                connection.commit(); assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isZero();
    }

    @Test void baselineStillEnforcesTemporalContainmentOverlapAndHistory() {
        long schedule = schedule(); LocalDate from = date(), to = from.plusMonths(1); var c = cycles.create(request(schedule, from, to), OWNER);
        assertSqlState("23514", () -> jdbc.update("update attendance_cycles set start_day=2 where id=?", c.id()));
        assertSqlState("23514", () -> jdbc.update("delete from attendance_cycle_schedules where id=?", c.inclusions().getFirst().id()));
        assertSqlState("23503", () -> jdbc.update("update attendance_cycles set effective_to=? where id=?", to.minusDays(1), c.id()));
        assertSqlState("23P01", () -> jdbc.update("insert into attendance_cycle_schedules(cycle_id,schedule_id,effective_from,effective_to) values (?,?,?,?)", c.id(), schedule, from, to));
        assertThat(cycles.get(c.id(), OWNER).effectiveTo()).isEqualTo(to);
    }

    private void assertSqlState(String expected, org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation).rootCause().isInstanceOfSatisfying(java.sql.SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo(expected));
    }
    private void assertBad(CycleCreateRequest input) {
        assertThatThrownBy(() -> cycles.create(input, OWNER)).isInstanceOfAny(BusinessRuleException.class, jakarta.validation.ConstraintViolationException.class);
        assertThat(count("select count(*) from attendance_cycles where code=?", input.code())).isZero();
    }
    private boolean createAfter(CountDownLatch start, CycleCreateRequest input) {
        await(start); try { cycles.create(input, OWNER); return true; } catch (ConflictException expected) { return false; }
    }
    private LocalDate date() { return LocalDate.of(2030, 2, 1).plusMonths(sequence.getAndIncrement()).with(java.time.temporal.TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY)); }
    private CycleCreateRequest request(long schedule, LocalDate from, LocalDate to) {
        return new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to,
                List.of(new InclusionCreateRequest(schedule, from, to)), "Synthetic Cycle fixture");
    }
    private long schedule() {
        List<WorkScheduleDayRequest> pattern = new ArrayList<>();
        for (short weekday = 1; weekday <= 6; weekday++) pattern.add(new WorkScheduleDayRequest(weekday, MORNING_SHIFT, shiftId));
        return catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Synthetic Cycle schedule", pattern, "Synthetic fixture"), OWNER).id();
    }
    private long assignment(long schedule, LocalDate from, LocalDate to) {
        return id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values (?,?,?,?,?,'Synthetic source fixture') returning id", employee(LocalDate.of(2020, 1, 1)), schedule, from, to, ownerId);
    }
    private long employee(LocalDate join) {
        String unique = code();
        return id("""
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
                    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','Cycle',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,
                    (select id from employee_types where code='REGULAR'),?,?,'ACTIVE') returning id
                """, unique, unique.toLowerCase() + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2), join, join);
    }
    private String member() {
        long employee = employee(LocalDate.of(2020, 1, 1)); String username = code().toLowerCase() + "@peoplebase.test";
        jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username, employee);
        return username;
    }
    private long grant(String username, String scope, String permission) {
        long role = id("insert into roles(code,name,default_scope) values (?,'Synthetic Cycle role',?) returning id", code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from user_accounts where username=?", role, ownerId, username);
        return role;
    }
    private long theoreticalCredit(long schedule, LocalDate date, boolean seal) {
        long period = id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values (?,'CYCLE_TEST',?,?,?,?) returning id", code(), date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()), date.withDayOfMonth(date.lengthOfMonth()), payrollPolicyId);
        long snapshot = id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values (?,1,?,?,?,?) returning id", period, payrollPolicyId, workPolicyId, basisPolicyId, ownerId);
        jdbc.update("""
                insert into payroll_work_credit_results(snapshot_id,period_id,employee_id,work_date,slot,schedule_id,shift_id,shift_revision_id,
                    work_credit_policy_id,standard_minutes,payable_normal_minutes,reason_code)
                values (?,?,?,?,'MORNING_SHIFT',?,?,?,?,240,0,'OUTSIDE_EMPLOYMENT')
                """, snapshot, period, employee(date.plusDays(10)), date, schedule, shiftId, shiftRevisionId, workPolicyId);
        if (seal) {
            jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=CURRENT_TIMESTAMP where id=?", ownerId, snapshot);
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", snapshot, period);
        }
        return snapshot;
    }
    private void createPolicyFixtures() {
        long asset = id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values (?,?,'application/pdf',1,'INTERNAL',?,CURRENT_TIMESTAMP) returning id", code(), "a".repeat(64), ownerId);
        workPolicyId = id("insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        basisPolicyId = id("insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        payrollPolicyId = id("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values ('CYCLE_TEST',1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,?,?,CURRENT_TIMESTAMP) returning id", workPolicyId, basisPolicyId, asset, ownerId);
    }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "CY" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT); }
    private TransactionTemplate tx() { return new TransactionTemplate(transactions); }
    private void await(CountDownLatch latch) {
        try { if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture lock timed out"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
    }
    private void awaitBlocked(int blocker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (jdbc.queryForObject("select exists(select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))", Boolean.class, blocker)) return;
            Thread.sleep(25);
        }
        fail("Expected a PostgreSQL waiter blocked by PID " + blocker);
    }
}
