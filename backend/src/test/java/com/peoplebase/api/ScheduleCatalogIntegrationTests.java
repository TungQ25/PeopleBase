package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import com.peoplebase.api.attendance.service.ScheduleCatalogService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import jakarta.validation.ConstraintViolationException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Guarded disposable PostgreSQL only. No test transaction: service/API writes must really COMMIT. */
@EnabledIfSystemProperty(named = "schedule.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-dev2-schedule-test:5432)/peoplebase_schedule_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false", "logging.level.org.hibernate.SQL=WARN",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class ScheduleCatalogIntegrationTests {
    private static final LocalDate START = LocalDate.of(2030, 1, 1);
    private static final String OWNER = "schedule.owner@peoplebase.test";
    private static final String PERMISSION = ScheduleCatalogService.MANAGE_SCHEDULE;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("schedule.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-dev2-schedule-test:5432/peoplebase_schedule_test", "jdbc:postgresql://localhost:55444/peoplebase_schedule_test").contains(url))
            throw new IllegalStateException("Requires the dedicated disposable schedule test database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "schedule_test");
        properties.add("spring.datasource.password", () -> "");
    }

    @Autowired ScheduleCatalogService catalogs;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    private long ownerId;

    @BeforeAll
    void verifyIsolatedDatabaseAndPermissionOnlyMigration() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_schedule_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from permissions where code=? and active", PERMISSION)).isEqualTo(1);
        assertThat(count("select count(*) from role_permissions rp join permissions p on p.id=rp.permission_id where p.code=?", PERMISSION)).isZero();
        assertThat(count("select count(*) from management_level_permissions m join permissions p on p.id=m.permission_id where p.code=?", PERMISSION)).isZero();
        ownerId = jdbc.queryForObject("""
                insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at)
                values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id
                """, Long.class, OWNER);
    }

    @Test
    void commitsCatalogAndAuditWithHalfOpenDateQueriesAndExactReferences() {
        String code = code();
        var morning = catalogs.createShift(shift(code, MORNING_SHIFT, START, START.plusDays(10)), OWNER);
        var afternoon = catalogs.createShift(shift(code(), AFTERNOON_SHIFT, START, null), OWNER);
        var schedule = catalogs.createSchedule(schedule(code(), List.of(day(1, MORNING_SHIFT, morning.id()),
                day(1, AFTERNOON_SHIFT, afternoon.id()), day(6, MORNING_SHIFT, morning.id()))), OWNER);
        assertThat(morning.revisions()).singleElement().satisfies(r -> {
            assertThat(r.createdAt()).isNotNull();
            assertThat(r.createdById()).isEqualTo(ownerId);
            assertThat(r.revisionNo()).isEqualTo(1);
            assertThat(r.lateGraceMinutes()).isZero();
        });
        assertThat(catalogs.getShift(morning.id(), START, OWNER).revisions()).hasSize(1);
        assertThat(catalogs.getShift(morning.id(), START.plusDays(10), OWNER).revisions()).isEmpty();
        assertThat(catalogs.listShifts(START.minusDays(1), OWNER)).extracting(ShiftResponse::id).doesNotContain(morning.id());
        assertThat(catalogs.listShifts(START, OWNER)).extracting(ShiftResponse::id).contains(morning.id());
        assertThat(catalogs.getSchedule(schedule.id(), OWNER).days()).hasSize(3);
        assertThat(catalogs.listSchedules(OWNER)).extracting(WorkScheduleResponse::id).contains(schedule.id());
        assertThat(count("select count(*) from audit_logs where entity_type='Shift' and entity_id=? and reason='Synthetic catalog fixture'", morning.id())).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='WorkSchedule' and entity_id=? and actor_id=?", schedule.id(), ownerId)).isEqualTo(1);
        assertThat(count("select count(*) from scheduled_shifts")).isZero();
        assertThat(count("select count(*) from employee_schedule_assignments")).isZero();
    }

    @Test
    void apiCreatesAndReadsCommittedCatalog() throws Exception {
        var result = mvc.perform(post("/api/attendance/shifts").with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(shift(code(), MORNING_SHIFT, START, null))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.revisions[0].revisionNo").value(1)).andReturn();
        long id = json.readTree(result.getResponse().getContentAsString()).get("id").longValue();
        var response = mvc.perform(post("/api/attendance/work-schedules").with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(schedule(code(), List.of(day(1, MORNING_SHIFT, id))))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.days[0].shiftId").value(id)).andReturn();
        long scheduleId = json.readTree(response.getResponse().getContentAsString()).get("id").longValue();
        mvc.perform(get("/api/attendance/work-schedules/{id}", scheduleId).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days[0].weekday").value(1));
        mvc.perform(get("/api/attendance/shifts/{id}", id).param("effectiveOn", START.toString()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revisions[0].effectiveFrom").value(START.toString()));
        assertThat(count("select count(*) from work_schedule_days where schedule_id=?", scheduleId)).isEqualTo(1);
    }

    @Test
    void apiReturnsAuthenticationValidationNotFoundAndConflictContracts() throws Exception {
        mvc.perform(get("/api/attendance/shifts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attendance/shifts/9223372036854775807").with(user(OWNER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        mvc.perform(post("/api/attendance/shifts").with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.code").exists());
        mvc.perform(get("/api/attendance/shifts").param("effectiveOn", "invalid-date").with(user(OWNER)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(post("/api/attendance/shifts").with(user(OWNER)).contentType("application/json")
                .content("{\"slot\":\"NIGHT_SHIFT\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        var request = shift(code(), MORNING_SHIFT, START, null);
        catalogs.createShift(request, OWNER);
        mvc.perform(post("/api/attendance/shifts").with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void onlySameGrantWithOrganizationScopeCanReadOrCreateSharedCatalogs() throws Exception {
        String allowed = member();
        grant(allowed, "ORGANIZATION", PERMISSION);
        catalogs.createShift(shift(code(), MORNING_SHIFT, START, null), allowed);
        mvc.perform(get("/api/attendance/shifts").with(user(allowed))).andExpect(status().isOk());

        String split = member();
        grant(split, "SELF", PERMISSION);
        grant(split, "ORGANIZATION", "attendance.view");
        var request = shift(code(), MORNING_SHIFT, START, null);
        assertThatThrownBy(() -> catalogs.createShift(request, split)).isInstanceOf(AccessDeniedException.class);
        mvc.perform(get("/api/attendance/shifts").with(user(split))).andExpect(status().isForbidden());
        assertThat(count("select count(*) from shifts where code=?", request.code())).isZero();
        String unprivileged = member();
        mvc.perform(post("/api/attendance/work-schedules").with(user(unprivileged)).contentType("application/json")
                .content(json.writeValueAsString(schedule(code(), List.of())))).andExpect(status().isForbidden());
    }

    @Test
    void revokedRoleAndInactiveActorCannotUseOldAuthority() {
        String revoked = member();
        long role = grant(revoked, "ORGANIZATION", PERMISSION);
        jdbc.update("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?", ownerId, role);
        assertThatThrownBy(() -> catalogs.listShifts(null, revoked)).isInstanceOf(AccessDeniedException.class);
        String locked = member();
        grant(locked, "ORGANIZATION", PERMISSION);
        jdbc.update("update user_accounts set status='LOCKED' where username=?", locked);
        assertThatThrownBy(() -> catalogs.createShift(shift(code(), MORNING_SHIFT, START, null), locked))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rejectsInvalidWindowsDatesPrecisionAndGraceWithoutPartialCatalog() {
        var normal = shift(code(), MORNING_SHIFT, START, null);
        var overnight = times(normal, "22:00", "06:00", "21:00", "23:00", "05:00", "07:00");
        assertThatThrownBy(() -> catalogs.createShift(overnight, OWNER)).isInstanceOf(BusinessRuleException.class);
        var wrongWindow = times(normal, "08:00", "12:00", "08:01", "09:00", "11:30", "12:30");
        assertThatThrownBy(() -> catalogs.createShift(wrongWindow, OWNER)).isInstanceOf(BusinessRuleException.class);
        var precision = times(normal, "08:00:00.000000001", "12:00", "07:30", "08:30", "11:30", "12:30");
        assertThatThrownBy(() -> catalogs.createShift(precision, OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> catalogs.createShift(shift(code(), MORNING_SHIFT, START, START), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> catalogs.createShift(shift(code(), MORNING_SHIFT, LocalDate.MAX, null), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var grace = new ShiftCreateRequest(normal.code(), normal.name(), normal.slot(), START, null,
                normal.startTime(), normal.endTime(), normal.checkinFrom(), normal.checkinTo(), normal.checkoutFrom(), normal.checkoutTo(),
                (short) -1, (short) 0, normal.reason());
        assertThatThrownBy(() -> catalogs.createShift(grace, OWNER)).isInstanceOf(ConstraintViolationException.class);
        assertThat(count("select count(*) from shifts where code=?", normal.code())).isZero();
    }

    @Test
    void rejectsSundayDuplicateSlotsWrongSourceAndMissingRevision() {
        var morning = catalogs.createShift(shift(code(), MORNING_SHIFT, START, null), OWNER);
        String scheduleCode = code();
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(scheduleCode, List.of(day(7, MORNING_SHIFT, morning.id()))), OWNER))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(scheduleCode, List.of(day(1, MORNING_SHIFT, morning.id()), day(1, MORNING_SHIFT, morning.id()))), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(scheduleCode, List.of(day(1, AFTERNOON_SHIFT, morning.id()))), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        long incomplete = jdbc.queryForObject("insert into shifts(code,name,slot) values (?,'Incomplete fixture','MORNING_SHIFT') returning id", Long.class, code());
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(scheduleCode, List.of(day(1, MORNING_SHIFT, incomplete))), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from work_schedules where code=?", scheduleCode)).isZero();
    }

    @Test
    void rejectsSharedMatchingEndpointButAllowsDifferentEventTypesAndAdjacentDateRanges() {
        var morning = catalogs.createShift(shift(code(), MORNING_SHIFT, START, START.plusDays(10)), OWNER);
        var request = times(shift(code(), AFTERNOON_SHIFT, START, null), "13:00", "17:00", "08:30", "13:30", "16:30", "17:30");
        var ambiguous = catalogs.createShift(request, OWNER);
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(code(), List.of(day(1, MORNING_SHIFT, morning.id()),
                day(1, AFTERNOON_SHIFT, ambiguous.id()))), OWNER)).isInstanceOf(BusinessRuleException.class);
        var later = catalogs.createShift(times(shift(code(), AFTERNOON_SHIFT, START.plusDays(10), null),
                "13:00", "17:00", "08:30", "13:30", "16:30", "17:30"), OWNER);
        assertThat(catalogs.createSchedule(schedule(code(), List.of(day(1, MORNING_SHIFT, morning.id()),
                day(1, AFTERNOON_SHIFT, later.id()))), OWNER).days()).hasSize(2);
        // Morning OUT and afternoon IN may overlap: event types differ.
        var afternoon = catalogs.createShift(shift(code(), AFTERNOON_SHIFT, START, null), OWNER);
        assertThat(catalogs.createSchedule(schedule(code(), List.of(day(1, MORNING_SHIFT, morning.id()),
                day(1, AFTERNOON_SHIFT, afternoon.id()))), OWNER).days()).hasSize(2);
    }

    @Test
    void commitTimeAuditFailureRollsBackShiftRevisionScheduleAndDays() {
        var morning = catalogs.createShift(shift(code(), MORNING_SHIFT, START, null), OWNER);
        jdbc.execute("""
                create function schedule_test_reject_audit() returns trigger language plpgsql as $$
                begin if NEW.reason='FAIL_COMMIT' then
                    raise exception using errcode='23514',message='SCHEDULE_TEST_COMMIT_FAILURE';
                end if; return NEW; end $$
                """);
        jdbc.execute("""
                create constraint trigger schedule_test_audit_commit after insert on audit_logs
                deferrable initially deferred for each row execute function schedule_test_reject_audit()
                """);
        String shiftCode = code();
        String scheduleCode = code();
        try {
            var normal = shift(shiftCode, MORNING_SHIFT, START, null);
            var failShift = new ShiftCreateRequest(normal.code(), normal.name(), normal.slot(), START, null,
                    normal.startTime(), normal.endTime(), normal.checkinFrom(), normal.checkinTo(), normal.checkoutFrom(), normal.checkoutTo(),
                    normal.lateGraceMinutes(), normal.earlyGraceMinutes(), "FAIL_COMMIT");
            assertThatThrownBy(() -> catalogs.createShift(failShift, OWNER)).hasStackTraceContaining("SCHEDULE_TEST_COMMIT_FAILURE");
            assertThatThrownBy(() -> catalogs.createSchedule(new WorkScheduleCreateRequest(scheduleCode, "Fixture",
                    List.of(day(1, MORNING_SHIFT, morning.id())), "FAIL_COMMIT"), OWNER)).hasStackTraceContaining("SCHEDULE_TEST_COMMIT_FAILURE");
            assertThat(count("select count(*) from shifts where code=?", shiftCode)).isZero();
            assertThat(count("select count(*) from shift_revisions r left join shifts s on s.id=r.shift_id where s.id is null")).isZero();
            assertThat(count("select count(*) from work_schedules where code=?", scheduleCode)).isZero();
            assertThat(count("select count(*) from work_schedule_days d left join work_schedules s on s.id=d.schedule_id where s.id is null")).isZero();
            assertThat(count("select count(*) from audit_logs where reason='FAIL_COMMIT'")).isZero();
        } finally {
            jdbc.execute("drop trigger schedule_test_audit_commit on audit_logs");
            jdbc.execute("drop function schedule_test_reject_audit()");
        }
    }

    @Test
    void selectsEffectiveRevisionAndChecksHistoricalWindowsInsteadOfOnlyLatest() {
        var morning = catalogs.createShift(shift(code(), MORNING_SHIFT, START, START.plusDays(10)), OWNER);
        jdbc.update("""
                insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,
                    checkin_from,checkin_to,checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id)
                values (?,2,?,TIME '10:00',TIME '12:00',TIME '09:30',TIME '10:30',TIME '11:30',TIME '12:30',0,0,?)
                """, morning.id(), START.plusDays(10), ownerId);
        assertThat(catalogs.getShift(morning.id(), START, OWNER).revisions())
                .extracting(ShiftRevisionResponse::revisionNo).containsExactly(1);
        assertThat(catalogs.getShift(morning.id(), START.plusDays(10), OWNER).revisions())
                .extracting(ShiftRevisionResponse::revisionNo).containsExactly(2);
        var afternoon = catalogs.createShift(times(shift(code(), AFTERNOON_SHIFT, START, null),
                "09:00", "17:00", "08:30", "09:15", "16:30", "17:30"), OWNER);
        // Only the older morning revision collides; testing just the latest would miss this.
        assertThatThrownBy(() -> catalogs.createSchedule(schedule(code(), List.of(day(1, MORNING_SHIFT, morning.id()),
                day(1, AFTERNOON_SHIFT, afternoon.id()))), OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void revalidatesAuthorityAfterWaitingForPolicyWriterLock() throws Exception {
        String actor = member();
        long role = grant(actor, "ORGANIZATION", PERMISSION);
        String shiftCode = code();
        var workers = Executors.newSingleThreadExecutor();
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int blocker;
            try (var statement = connection.createStatement(); var rows = statement.executeQuery(
                    "select pg_backend_pid() from user_accounts where account_type='SYSTEM_OWNER' for update")) {
                assertThat(rows.next()).isTrue();
                blocker = rows.getInt(1);
            }
            var command = workers.submit(() -> {
                try { catalogs.createShift(shift(shiftCode, MORNING_SHIFT, START, null), actor); return true; }
                catch (AccessDeniedException expected) { return false; }
            });
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                boolean blocked = false;
                while (System.nanoTime() < deadline && !blocked) {
                    blocked = jdbc.queryForObject("select exists(select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))", Boolean.class, blocker);
                    if (!blocked) Thread.sleep(25);
                }
                assertThat(blocked).as("command waits on the actual policy writer lock").isTrue();
                try (var update = connection.prepareStatement("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?")) {
                    update.setLong(1, ownerId); update.setLong(2, role); update.executeUpdate();
                }
                connection.commit();
                assertThat(command.get(10, TimeUnit.SECONDS)).isFalse();
                assertThat(count("select count(*) from shifts where code=?", shiftCode)).isZero();
            } finally {
                connection.rollback();
            }
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void concurrentCreatesHaveOneEffectForBothCatalogs() throws Exception {
        String shiftCode = code();
        race(() -> catalogs.createShift(shift(shiftCode, MORNING_SHIFT, START, null), OWNER));
        assertThat(count("select count(*) from shifts where code=?", shiftCode)).isEqualTo(1);
        long shiftId = jdbc.queryForObject("select id from shifts where code=?", Long.class, shiftCode);
        assertThat(count("select count(*) from shift_revisions where shift_id=?", shiftId)).isEqualTo(1);
        String scheduleCode = code();
        race(() -> catalogs.createSchedule(schedule(scheduleCode, List.of(day(1, MORNING_SHIFT, shiftId))), OWNER));
        assertThat(count("select count(*) from work_schedules where code=?", scheduleCode)).isEqualTo(1);
        long scheduleId = jdbc.queryForObject("select id from work_schedules where code=?", Long.class, scheduleCode);
        assertThat(count("select count(*) from work_schedule_days where schedule_id=?", scheduleId)).isEqualTo(1);
        assertThat(count("select count(*) from audit_logs where entity_type='WorkSchedule' and entity_id=?", scheduleId)).isEqualTo(1);
    }

    private void race(Runnable create) throws Exception {
        try (var workers = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> command = () -> {
                start.await();
                try { create.run(); return true; }
                catch (ConflictException expected) { return false; }
            };
            var first = workers.submit(command);
            var second = workers.submit(command);
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
    }

    private String member() {
        String unique = code();
        long employee = jdbc.queryForObject("""
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,
                    personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','Schedule',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',
                    decode(repeat('00',29),'hex'),?,(select id from employee_types where code='REGULAR'),
                    DATE '2020-01-01',DATE '2020-01-01','ACTIVE') returning id
                """, Long.class, unique, unique.toLowerCase() + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2));
        String username = unique.toLowerCase() + "@peoplebase.test";
        jdbc.update("""
                insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at)
                values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, username, employee);
        return username;
    }

    private long grant(String username, String scope, String permission) {
        long role = jdbc.queryForObject("insert into roles(code,name,default_scope) values (?,'Synthetic role',?) returning id", Long.class, code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("""
                insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
                select id,?,CURRENT_TIMESTAMP - interval '1 day',?,'Synthetic test grant' from user_accounts where username=?
                """, role, ownerId, username);
        return role;
    }

    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "SC" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(); }
    private WorkScheduleDayRequest day(int weekday, AttendanceSlot slot, long shift) { return new WorkScheduleDayRequest((short) weekday, slot, shift); }
    private WorkScheduleCreateRequest schedule(String code, List<WorkScheduleDayRequest> pattern) {
        return new WorkScheduleCreateRequest(code, "Synthetic schedule", pattern, "Synthetic catalog fixture");
    }
    private ShiftCreateRequest shift(String code, AttendanceSlot slot, LocalDate from, LocalDate to) {
        var empty = new ShiftCreateRequest(code, "Synthetic shift", slot, from, to, null, null, null, null, null, null,
                (short) 0, (short) 0, "Synthetic catalog fixture");
        return slot == MORNING_SHIFT ? times(empty, "08:00", "12:00", "07:30", "08:30", "11:30", "12:30")
                : times(empty, "13:00", "17:00", "12:00", "13:30", "16:30", "17:30");
    }
    private ShiftCreateRequest times(ShiftCreateRequest r, String start, String end, String inFrom, String inTo, String outFrom, String outTo) {
        return new ShiftCreateRequest(r.code(), r.name(), r.slot(), r.effectiveFrom(), r.effectiveTo(), LocalTime.parse(start), LocalTime.parse(end),
                LocalTime.parse(inFrom), LocalTime.parse(inTo), LocalTime.parse(outFrom), LocalTime.parse(outTo), r.lateGraceMinutes(), r.earlyGraceMinutes(), r.reason());
    }
}
