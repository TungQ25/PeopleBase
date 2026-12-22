package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
import com.peoplebase.api.attendance.enums.CalendarDayType;
import com.peoplebase.api.attendance.repository.WorkCalendarRepository;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.sql.Connection;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;
import static com.peoplebase.api.attendance.enums.CalendarDayType.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Fresh disposable PostgreSQL only. Source fixtures exercise guards, not consumer engines. */
@EnabledIfSystemProperty(named = "calendar.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-calendar-test:5432)/peoplebase_calendar_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false", "logging.level.org.hibernate.SQL=WARN",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@Import(WorkCalendarIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class WorkCalendarIntegrationTests {
    private static final String OWNER = "calendar.owner@peoplebase.test";
    private static final String ZONE = "Asia/Ho_Chi_Minh";
    private static final String PERMISSION = WorkCalendarService.MANAGE_CALENDAR;
    private static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z"); // Jan 2 in the business zone.
    private final AtomicInteger sequence = new AtomicInteger();

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
        private final Queue<Instant> readings = new ConcurrentLinkedQueue<>();
        void set(Instant value) { readings.clear(); time.set(value); }
        void script(Instant... values) { set(values[values.length - 1]); readings.addAll(List.of(values)); }
        @Override public Instant instant() { Instant next = readings.poll(); return next == null ? time.get() : next; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean @Primary MutableClock calendarTestClock() { return new MutableClock(); }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("calendar.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-calendar-test:5432/peoplebase_calendar_test", "jdbc:postgresql://localhost:55444/peoplebase_calendar_test").contains(url))
            throw new IllegalStateException("Requires the dedicated disposable Calendar test database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "calendar_test");
        properties.add("spring.datasource.password", () -> "");
    }

    @Autowired WorkCalendarService calendar;
    @Autowired WorkCalendarDateLock dateLock;
    @Autowired WorkCalendarRepository calendarRows;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    private long ownerId, settingsId, employeeId, scheduleId, assignmentId, shiftId, shiftRevisionId;
    private long workPolicyId, basisPolicyId, payrollPolicyId, otPolicyId, otWindowId;

    @BeforeEach void resetClock() { clock.set(NOW); }

    @BeforeAll
    void migrateValidateAndCreateConstraintValidSyntheticSources() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_calendar_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from permissions where code=? and active", PERMISSION)).isEqualTo(1);
        assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code=?", PERMISSION)).isZero();
        assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code=?", PERMISSION)).isZero();
        ownerId = id("""
                insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at)
                values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id
                """, OWNER);
        settingsId = id("""
                insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at)
                values (1,1,?,DATE '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id
                """, ZONE, ownerId, ownerId);
        employeeId = employee(LocalDate.of(2020, 1, 1));
        var morning = catalogs.createShift(new ShiftCreateRequest(code(), "Synthetic morning", MORNING_SHIFT,
                LocalDate.of(2020, 1, 1), null, LocalTime.of(8, 0), LocalTime.NOON,
                LocalTime.of(7, 30), LocalTime.of(8, 30), LocalTime.of(11, 30), LocalTime.of(12, 30),
                (short) 0, (short) 0, "Synthetic source fixture"), OWNER);
        shiftId = morning.id();
        shiftRevisionId = morning.revisions().getFirst().id();
        var pattern = new ArrayList<WorkScheduleDayRequest>();
        for (short weekday = 1; weekday <= 6; weekday++) pattern.add(new WorkScheduleDayRequest(weekday, MORNING_SHIFT, shiftId));
        scheduleId = catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Synthetic source schedule", pattern, "Synthetic source fixture"), OWNER).id();
        assignmentId = id("""
                insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,created_by_id,reason)
                values (?,?,DATE '2020-01-01',?,'Synthetic source fixture') returning id
                """, employeeId, scheduleId, ownerId);
        createPolicyFixtures();
    }

    @Test
    void createsReadsFiltersAndAuditsFullDayEntriesThroughApi() throws Exception {
        LocalDate date = freshDate();
        long scheduledBefore = count("select count(*) from scheduled_shifts");
        var created = mvc.perform(post("/api/attendance/calendar-days").with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(request(date, PUBLIC_HOLIDAY))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.date").value(date.toString()))
                .andExpect(jsonPath("$.createdById").value(ownerId)).andReturn();
        long calendarId = json.readTree(created.getResponse().getContentAsString()).get("id").longValue();
        calendar.create(request(date.plusDays(1), COMPANY_DAY_OFF), OWNER);
        mvc.perform(get("/api/attendance/calendar-days/{id}", calendarId).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dayType").value("PUBLIC_HOLIDAY"));
        mvc.perform(get("/api/attendance/calendar-days").param("from", date.toString()).param("to", date.plusDays(1).toString()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        assertThat(calendar.list(date, date.plusDays(1), COMPANY_DAY_OFF, OWNER)).singleElement()
                .satisfies(day -> assertThat(day.date()).isEqualTo(date.plusDays(1)));
        assertThat(count("select count(*) from audit_logs where entity_type='WorkCalendarDay' and entity_id=? and actor_id=?", calendarId, ownerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select after_data->'values'->>'businessTimezone' from audit_logs where entity_type='WorkCalendarDay' and entity_id=?", String.class, calendarId))
                .isEqualTo(ZONE);
        assertThat(count("select count(*) from scheduled_shifts")).isEqualTo(scheduledBefore);
        LocalDate leapDay = LocalDate.of(2032, 2, 29);
        calendar.create(request(leapDay, COMPANY_DAY_OFF), OWNER);
        assertThat(calendar.list(leapDay, leapDay, null, OWNER)).singleElement()
                .satisfies(day -> assertThat(day.date()).isEqualTo(leapDay));
    }

    @Test
    void apiUsesConsistentAuthenticationValidationNotFoundAndConflictErrors() throws Exception {
        mvc.perform(get("/api/attendance/calendar-days")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attendance/calendar-days").with(user(OWNER)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.from").exists());
        mvc.perform(get("/api/attendance/calendar-days").with(user(OWNER)).param("from", "bad-date").param("to", "2030-01-03"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(post("/api/attendance/calendar-days").with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.date").exists());
        mvc.perform(post("/api/attendance/calendar-days").with(user(OWNER)).contentType("application/json").content("{\"dayType\":\"HALF_DAY\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(get("/api/attendance/calendar-days/9223372036854775807").with(user(OWNER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        LocalDate date = freshDate();
        calendar.create(request(date, PUBLIC_HOLIDAY), OWNER);
        mvc.perform(post("/api/attendance/calendar-days").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(request(date, COMPANY_DAY_OFF))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        assertThatThrownBy(() -> calendar.list(date.plusDays(1), date, null, OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> calendar.create(request(LocalDate.MAX, PUBLIC_HOLIDAY), OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void requiresCalendarPermissionWithOrganizationInTheSameGrant() throws Exception {
        String allowed = member();
        grant(allowed, "ORGANIZATION", PERMISSION);
        calendar.create(request(freshDate(), PUBLIC_HOLIDAY), allowed);
        String onlySchedule = member();
        grant(onlySchedule, "ORGANIZATION", ScheduleCatalogService.MANAGE_SCHEDULE);
        assertThatThrownBy(() -> calendar.list(LocalDate.of(2030, 1, 1), LocalDate.of(2030, 12, 31), null, onlySchedule)).isInstanceOf(AccessDeniedException.class);
        String split = member();
        grant(split, "SELF", PERMISSION);
        grant(split, "ORGANIZATION", "attendance.view");
        mvc.perform(post("/api/attendance/calendar-days").with(user(split)).contentType("application/json")
                .content(json.writeValueAsString(request(freshDate(), PUBLIC_HOLIDAY)))).andExpect(status().isForbidden());
        String locked = member();
        grant(locked, "ORGANIZATION", PERMISSION);
        jdbc.update("update user_accounts set status='LOCKED' where username=?", locked);
        assertThatThrownBy(() -> calendar.create(request(freshDate(), PUBLIC_HOLIDAY), locked)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void usesApprovedBusinessDateInsteadOfUtcAndDoesNotCreateSundayWork() {
        // At NOW the UTC date is Jan 1, but the approved business date is Jan 2.
        assertThatThrownBy(() -> calendar.create(request(LocalDate.of(2030, 1, 2), PUBLIC_HOLIDAY), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> calendar.create(request(LocalDate.of(2029, 12, 31), PUBLIC_HOLIDAY), OWNER)).isInstanceOf(BusinessRuleException.class);
        LocalDate sunday = freshDate().plusDays(6);
        long before = count("select count(*) from scheduled_shifts");
        assertThat(calendar.create(request(sunday, PUBLIC_HOLIDAY), OWNER).date()).isEqualTo(sunday);
        assertThat(count("select count(*) from scheduled_shifts")).isEqualTo(before);
    }

    @Test
    void missingApprovedSettingsFailsClosedWhileHistoricalReadsRemainAvailable() {
        clock.set(Instant.parse("2010-01-01T00:00:00Z"));
        LocalDate date = LocalDate.of(2011, 1, 1);
        assertThatThrownBy(() -> calendar.create(request(date, PUBLIC_HOLIDAY), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
        assertThat(calendar.list(LocalDate.of(2000, 1, 1), LocalDate.of(2012, 1, 1), null, OWNER)).isEmpty();
    }

    @Test
    void concurrentDuplicateCreatesHaveOneRowAndOneAudit() throws Exception {
        LocalDate date = freshDate();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> command = () -> {
                start.await();
                try { calendar.create(request(date, PUBLIC_HOLIDAY), OWNER); return true; }
                catch (ConflictException expected) { return false; }
            };
            var first = workers.submit(command); var second = workers.submit(command); start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
        }
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='WorkCalendarDay' and after_data->'values'->>'date'=?", date.toString())).isEqualTo(1);
    }

    @Test
    void materializedWorkWithNullCalendarReferenceBlocksLateInsertion() {
        LocalDate date = freshDate();
        long source = scheduledShift(date, null);
        assertUsedDate(date);
        assertThat(jdbc.queryForObject("select calendar_day_id from scheduled_shifts where id=?", Long.class, source)).isNull();
    }

    @Test
    void overtimeContextWithNullCalendarReferenceBlocksLateInsertion() {
        LocalDate date = freshDate();
        tx().executeWithoutResult(status -> {
            long workflow = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id) values (?,'OVERTIME',?,?) returning id", code(), ownerId, employeeId);
            jdbc.update("insert into overtime_requests(request_id,employee_id,policy_id,max_details,compensation_type) values (?,?,?,2,'PAID')", workflow, employeeId, otPolicyId);
            jdbc.update("""
                    insert into overtime_request_details(request_id,employee_id,work_date,detail_no,policy_id,max_details,compensation_type,
                        schedule_assignment_id,schedule_id,day_context,window_id,window_start,window_end,settings_id,business_timezone,requested_start,requested_end)
                    values (?,?,?,1,?,2,'PAID',?,?,'NORMAL_WORKING_DAY',?,TIME '18:00',TIME '20:00',?,?,TIME '18:00',TIME '19:00')
                    """, workflow, employeeId, date, otPolicyId, assignmentId, scheduleId, otWindowId, settingsId, ZONE);
        });
        assertUsedDate(date);
    }

    @Test
    void payrollTheoreticalCreditWithoutScheduledShiftOrCalendarBlocksInsertion() {
        LocalDate date = LocalDate.of(2040, 3, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY));
        var source = payrollSource(date);
        // Synthetic pre-join denominator row; no operational Payroll capture is claimed.
        long preJoin = employee(date.plusDays(10));
        jdbc.update("""
                insert into payroll_work_credit_results(snapshot_id,period_id,employee_id,work_date,slot,schedule_id,shift_id,shift_revision_id,
                    work_credit_policy_id,standard_minutes,payable_normal_minutes,reason_code)
                values (?,?,?,?,'MORNING_SHIFT',?,?,?,?,240,0,'OUTSIDE_EMPLOYMENT')
                """, source.snapshot(), source.period(), preJoin, date, scheduleId, shiftId, shiftRevisionId, workPolicyId);
        assertUsedDate(date);
        assertThat(count("select count(*) from scheduled_shifts where work_date=?", date)).isZero();
    }

    @Test
    void lockedPayrollScopeWithoutPerDayRowsBlocksInsertion() {
        LocalDate date = LocalDate.of(2040, 4, 15);
        var source = payrollSource(date);
        tx().executeWithoutResult(status -> {
            jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=CURRENT_TIMESTAMP where id=?", ownerId, source.snapshot());
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", source.snapshot(), source.period());
        });
        assertThat(count("select count(*) from payroll_work_credit_results where work_date=?", date)).isZero();
        assertUsedDate(date);
    }

    @Test
    void sealedAttendanceScopeWithoutPerDayRowsBlocksInsertion() {
        LocalDate date = LocalDate.of(2041, 1, 15);
        tx().executeWithoutResult(status -> {
            long cycle = id("""
                    insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,organization_settings_id,business_timezone,created_by_id)
                    values (?,1,1,0,DATE '2020-01-01',?,?,?) returning id
                    """, code(), settingsId, ZONE, ownerId);
            long period = id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values (?,?,?,?) returning id", cycle, date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()), ownerId);
            jdbc.update("update attendance_periods set state='REVIEWING',version=version+1 where id=?", period);
            long version = id("insert into attendance_period_versions(period_id,version_no,reviewed_by_id,reviewed_at,created_by_id) values (?,1,?,CURRENT_TIMESTAMP,?) returning id", period, ownerId, ownerId);
            jdbc.update("update attendance_period_versions set finalized_by_id=?,finalized_at=CURRENT_TIMESTAMP where id=?", ownerId, version);
            jdbc.update("update attendance_periods set state='FINALIZED',current_finalized_version_no=1,version=version+1 where id=?", period);
        });
        assertThat(count("select count(*) from scheduled_shifts where work_date=?", date)).isZero();
        assertUsedDate(date);
    }

    @Test
    void rawAndRevisedEvidenceUsesHalfOpenBusinessDayBounds() {
        LocalDate rawDate = freshDate();
        manualLog(rawDate.atStartOfDay(ZoneId.of(ZONE)).toInstant());
        assertUsedDate(rawDate);
        LocalDate revisedDate = freshDate();
        long log = manualLog(revisedDate.minusDays(2).atTime(8, 0).atZone(ZoneId.of(ZONE)).toInstant());
        jdbc.update("insert into attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason) values (?,1,?,false,?,'Synthetic revision')",
                log, revisedDate.atTime(8, 0).atZone(ZoneId.of(ZONE)).toOffsetDateTime(), ownerId);
        assertUsedDate(revisedDate);
        LocalDate boundary = freshDate();
        manualLog(boundary.plusDays(1).atStartOfDay(ZoneId.of(ZONE)).toInstant());
        assertThat(calendar.create(request(boundary, COMPANY_DAY_OFF), OWNER).date()).isEqualTo(boundary);
    }

    @Test
    void deferredAuditFailureRollsBackTheCalendarAtCommit() {
        LocalDate date = freshDate();
        jdbc.execute("""
                create function calendar_test_audit_failure() returns trigger language plpgsql as $$
                begin if NEW.reason='CALENDAR_FAIL_COMMIT' then
                    raise exception using errcode='23514',message='CALENDAR_TEST_COMMIT_FAILURE';
                end if; return NEW; end $$
                """);
        jdbc.execute("create constraint trigger calendar_test_audit_commit after insert on audit_logs deferrable initially deferred for each row execute function calendar_test_audit_failure()");
        try {
            assertThatThrownBy(() -> calendar.create(new CreateCalendarDayRequest(date, PUBLIC_HOLIDAY, "Synthetic", "CALENDAR_FAIL_COMMIT"), OWNER))
                    .hasStackTraceContaining("CALENDAR_TEST_COMMIT_FAILURE");
            assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
            assertThat(count("select count(*) from audit_logs where reason='CALENDAR_FAIL_COMMIT'")).isZero();
        } finally {
            jdbc.execute("drop trigger calendar_test_audit_commit on audit_logs");
            jdbc.execute("drop function calendar_test_audit_failure()");
        }
    }

    @Test
    void waitingCalendarRechecksUsageAfterConsumerCommit() throws Exception {
        LocalDate date = freshDate();
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var source = workers.submit(() -> tx().execute(status -> {
                dateLock.lock(date);
                blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                scheduledShift(date, null);
                locked.countDown(); await(release);
                return true;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> {
                try { calendar.create(request(date, PUBLIC_HOLIDAY), OWNER); return true; }
                catch (ConflictException expected) { return false; }
            });
            try { awaitBlocked(blocker.get()); }
            finally { release.countDown(); }
            assertThat(source.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
    }

    @Test
    void consumerWaitsForCalendarCommitAndPinsTheNewReference() throws Exception {
        LocalDate date = freshDate();
        var created = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var command = workers.submit(() -> tx().execute(status -> {
                var day = calendar.create(request(date, PUBLIC_HOLIDAY), OWNER);
                blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                created.countDown(); await(release);
                return day.id();
            }));
            assertThat(created.await(10, TimeUnit.SECONDS)).isTrue();
            var source = workers.submit(() -> tx().execute(status -> {
                dateLock.lock(date);
                long calendarId = calendarRows.findByCalendarDate(date).orElseThrow().getId();
                return scheduledShift(date, calendarId);
            }));
            try { awaitBlocked(blocker.get()); }
            finally { release.countDown(); }
            long calendarId = command.get(15, TimeUnit.SECONDS);
            long sourceId = source.get(15, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("select calendar_day_id from scheduled_shifts where id=?", Long.class, sourceId)).isEqualTo(calendarId);
        }
    }

    @Test
    void rejectsAnOuterRepeatableReadTransactionWithAStaleSnapshot() {
        LocalDate date = freshDate();
        var repeatable = tx();
        repeatable.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> repeatable.execute(status -> calendar.create(request(date, PUBLIC_HOLIDAY), OWNER)))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
    }

    @Test
    void checksBusinessDateAfterWaitingAcrossMidnight() throws Exception {
        clock.set(Instant.parse("2030-01-01T16:59:59Z"));
        LocalDate date = LocalDate.of(2030, 1, 2);
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                dateLock.lock(date); blocker.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                locked.countDown(); await(release); return true;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var command = workers.submit(() -> {
                try { calendar.create(request(date, PUBLIC_HOLIDAY), OWNER); return true; }
                catch (BusinessRuleException expected) { return false; }
            });
            try { awaitBlocked(blocker.get()); clock.set(NOW); }
            finally { release.countDown(); }
            assertThat(holder.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
        }
    }

    @Test
    void settingsCutoverWhileWaitingCannotRetainAnOlderTimezoneContext() throws Exception {
        clock.set(Instant.parse("2090-01-01T16:30:00Z")); // Jan 1 in HCM, Jan 2 in Tokyo.
        LocalDate date = LocalDate.of(2090, 1, 2);
        var workers = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int blocker;
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("select pg_backend_pid() from organization_settings where id=" + settingsId + " for update")) {
                assertThat(rows.next()).isTrue(); blocker = rows.getInt(1);
            }
            var command = workers.submit(() -> {
                try { calendar.create(request(date, PUBLIC_HOLIDAY), OWNER); return true; }
                catch (ConflictException expected) { return false; }
            });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update organization_settings set effective_to=?,version=version+1 where id=?")) {
                    update.setObject(1, date); update.setLong(2, settingsId); update.executeUpdate();
                }
                try (var insert = connection.prepareStatement("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,2,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP)")) {
                    insert.setObject(1, date); insert.setLong(2, ownerId); insert.setLong(3, ownerId); insert.executeUpdate();
                }
                connection.commit();
                assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { workers.shutdownNow(); }
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
        assertThatThrownBy(() -> calendar.create(request(date, PUBLIC_HOLIDAY), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThat(calendar.create(request(date.plusDays(1), PUBLIC_HOLIDAY), OWNER).date()).isEqualTo(date.plusDays(1));
        // Tokyo's next revision becomes effective before midnight in the old HCM zone.
        Instant before = Instant.parse("2090-01-01T14:59:59Z"), after = Instant.parse("2090-01-01T15:00:00Z");
        clock.script(before, before, after, after);
        LocalDate anotherDay = date.plusDays(2);
        assertThatThrownBy(() -> calendar.create(request(anotherDay, COMPANY_DAY_OFF), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", anotherDay)).isZero();
    }

    @Test
    void revokedAuthorityWhileWaitingCannotCreateCalendar() throws Exception {
        String actor = member(); long role = grant(actor, "ORGANIZATION", PERMISSION);
        LocalDate date = freshDate();
        var workers = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int blocker;
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("select pg_backend_pid() from user_accounts where account_type='SYSTEM_OWNER' for update")) {
                assertThat(rows.next()).isTrue(); blocker = rows.getInt(1);
            }
            var command = workers.submit(() -> {
                try { calendar.create(request(date, PUBLIC_HOLIDAY), actor); return true; }
                catch (AccessDeniedException expected) { return false; }
            });
            try {
                awaitBlocked(blocker);
                try (var update = connection.prepareStatement("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?")) {
                    update.setLong(1, ownerId); update.setLong(2, role); update.executeUpdate();
                }
                connection.commit();
                assertThat(command.get(15, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { workers.shutdownNow(); }
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
    }

    @Test
    void acceptedCalendarRowsRemainImmutableInPostgres() {
        var day = calendar.create(request(freshDate(), PUBLIC_HOLIDAY), OWNER);
        assertThatThrownBy(() -> jdbc.update("update work_calendar_days set name='Changed' where id=?", day.id()))
                .rootCause().isInstanceOfSatisfying(java.sql.SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23514"));
        assertThatThrownBy(() -> jdbc.update("delete from work_calendar_days where id=?", day.id()))
                .rootCause().isInstanceOfSatisfying(java.sql.SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23514"));
        assertThat(calendar.get(day.id(), OWNER).name()).isEqualTo("Synthetic full-day holiday");
    }

    private void assertUsedDate(LocalDate date) {
        assertThatThrownBy(() -> calendar.create(request(date, PUBLIC_HOLIDAY), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from work_calendar_days where calendar_date=?", date)).isZero();
    }
    private LocalDate freshDate() { return LocalDate.of(2030, 2, 4).plusWeeks(sequence.getAndIncrement()); }
    private CreateCalendarDayRequest request(LocalDate date, CalendarDayType type) { return new CreateCalendarDayRequest(date, type, "Synthetic full-day holiday", "Synthetic Calendar fixture"); }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "WC" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(); }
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
        fail("Expected a real PostgreSQL waiter blocked by PID " + blocker);
    }
    private long scheduledShift(LocalDate date, Long calendarId) {
        return id("""
                insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,shift_id,shift_revision_id,
                    organization_settings_id,business_timezone,calendar_day_id,created_by_id)
                values (?,?,'MORNING_SHIFT',1,?,?,?,?,?,?,?,?) returning id
                """, employeeId, date, assignmentId, scheduleId, shiftId, shiftRevisionId, settingsId, ZONE, calendarId, ownerId);
    }
    private long manualLog(Instant time) {
        return id("insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key) values (?,'MANUAL','CHECK_IN',?,?,'Synthetic future evidence',?) returning id",
                employeeId, time.atOffset(ZoneOffset.UTC), ownerId, code());
    }
    private long employee(LocalDate join) {
        String unique = code();
        return id("""
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
                    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','Calendar',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,
                    (select id from employee_types where code='REGULAR'),?,?,'ACTIVE') returning id
                """, unique, unique.toLowerCase() + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2), join, join);
    }
    private String member() {
        long employee = employee(LocalDate.of(2020, 1, 1)); String username = code().toLowerCase() + "@peoplebase.test";
        jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username, employee);
        return username;
    }
    private long grant(String username, String scope, String permission) {
        long role = id("insert into roles(code,name,default_scope) values (?,'Synthetic Calendar role',?) returning id", code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from user_accounts where username=?", role, ownerId, username);
        return role;
    }
    private record PayrollSource(long period, long snapshot) {}
    private PayrollSource payrollSource(LocalDate date) {
        long period = id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values (?,'CALENDAR_TEST',?,?,?,?) returning id",
                code(), date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()), date.withDayOfMonth(date.lengthOfMonth()), payrollPolicyId);
        long snapshot = id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values (?,1,?,?,?,?) returning id", period, payrollPolicyId, workPolicyId, basisPolicyId, ownerId);
        return new PayrollSource(period, snapshot);
    }
    private void createPolicyFixtures() {
        long asset = id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values (?,?,'application/pdf',1,'INTERNAL',?,CURRENT_TIMESTAMP) returning id", code(), "a".repeat(64), ownerId);
        workPolicyId = id("insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        basisPolicyId = id("insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        payrollPolicyId = id("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values ('CALENDAR_TEST',1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,?,?,CURRENT_TIMESTAMP) returning id", workPolicyId, basisPolicyId, asset, ownerId);
        otPolicyId = id("""
                insert into overtime_policies(code,revision_no,name,effective_from,backdate_days,confirmation_deadline_minutes,max_details,
                    normal_day_limit_minutes,scheduled_day_off_limit_minutes,holiday_limit_minutes,week_limit_minutes,attendance_cycle_limit_minutes,approved_by_id,approved_at)
                values (?,1,'Synthetic guard policy',DATE '2020-01-01',0,60,2,240,480,480,800,2400,?,CURRENT_TIMESTAMP) returning id
                """, code(), ownerId);
        otWindowId = id("insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,end_time,paid_multiplier) values (?,?,'NORMAL_WORKING_DAY','PAID',TIME '18:00',TIME '20:00',1.5) returning id", otPolicyId, scheduleId);
    }
}
