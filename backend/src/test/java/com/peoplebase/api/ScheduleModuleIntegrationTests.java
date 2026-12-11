package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleChangeDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeService;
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

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;
import static com.peoplebase.api.attendance.enums.CalendarDayType.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Only the named disposable database. Lifecycle facts beyond confirmJoin remain fixtures. */
@EnabledIfSystemProperty(
        named = "schedule.module.test.url",
        matches =
                "jdbc:postgresql://(localhost:55439|peoplebase-schedule-module-test:5432)/peoplebase_schedule_module_test")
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
@Import(ScheduleModuleIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScheduleModuleIntegrationTests {
    private static final String OWNER = "schedule.module.owner@peoplebase.test";
    private static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z");
    private final AtomicInteger sequence = new AtomicInteger();

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(NOW);

        void set(Instant value) {
            time.set(value);
        }

        @Override
        public Instant instant() {
            return time.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean
        @Primary
        MutableClock scheduleModuleClock() {
            return new MutableClock();
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry p) {
        String url = System.getProperty("schedule.module.test.url", "");
        if (!Set.of(
                        "jdbc:postgresql://localhost:55439/peoplebase_schedule_module_test",
                        "jdbc:postgresql://peoplebase-schedule-module-test:5432/peoplebase_schedule_module_test")
                .contains(url))
            throw new IllegalStateException("Requires disposable schedule module database");
        p.add("spring.datasource.url", () -> url);
        p.add("spring.datasource.username", () -> "schedule_module_test");
        p.add("spring.datasource.password", () -> "");
    }

    @Autowired ScheduleGenerationService generation;
    @Autowired ScheduleChangeService changes;
    @Autowired WorkCalendarAdjustmentService calendarChanges;
    @Autowired ScheduleSourceCorrectionService sourceCorrections;
    @Autowired ScheduledShiftPreviewService previews;
    @Autowired ScheduleAssignmentService assignments;
    @Autowired AttendanceCycleService cycles;
    @Autowired CycleConfigurationRepairService repairs;
    @Autowired WorkCalendarService calendars;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired EmployeeService employeeService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    private long ownerId, settingsId, shiftId, shiftRevisionId, positionId, departmentId, teamId;

    @BeforeEach
    void resetClock() {
        clock.set(NOW);
    }

    @BeforeAll
    void setup() {
        assertThat(jdbc.queryForObject("select current_database()", String.class))
                .isEqualTo("peoplebase_schedule_module_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        for (String permission :
                List.of(
                        ScheduleGenerationService.GENERATE,
                        ScheduleGenerationService.GENERATE_PROTECTED,
                        ScheduleChangeService.MANAGE_PROTECTED,
                        WorkCalendarAdjustmentService.MANAGE_PROTECTED,
                        ScheduleSourceCorrectionService.CORRECT,
                        ScheduleSourceCorrectionService.PROTECTED,
                        ScheduledShiftPreviewService.VIEW_SOURCE,
                        ScheduledShiftPreviewService.VIEW_SOURCE_PROTECTED)) {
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
                            + " values (1,1,'Asia/Ho_Chi_Minh',DATE"
                            + " '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id",
                        ownerId,
                        ownerId);
        var shift = shift(LocalDate.of(2020, 1, 1), null);
        shiftId = shift.id();
        shiftRevisionId = shift.revisions().getFirst().id();
        positionId =
                id("insert into positions(code,name) values (?,?) returning id", code(), code());
        departmentId =
                id("insert into departments(code,name) values (?,?) returning id", code(), code());
        teamId =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        departmentId);
    }

    @Test
    void generatesFromRealWritersAndRetryHasNoSecondEffect() throws Exception {
        Fixture f = fixture(true);
        var holiday =
                calendars.create(
                        new CreateCalendarDayRequest(
                                f.from(), PUBLIC_HOLIDAY, "Synthetic holiday", "Synthetic reason"),
                        OWNER);
        var result =
                mvc.perform(
                                post(url(f.employee()))
                                        .with(user(OWNER))
                                        .contentType("application/json")
                                        .content(json.writeValueAsString(request(f))))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.shifts.length()").value(6))
                        .andExpect(jsonPath("$.shifts[0].calendarId").value(holiday.id()))
                        .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password", "salary");
        long[] before = counts();
        var retry = generation.generate(f.employee(), request(f), OWNER);
        assertThat(retry.shifts()).hasSize(6).allSatisfy(s -> assertThat(s.created()).isFalse());
        assertThat(counts()).containsExactly(before);
        assertThat(
                        count(
                                "select count(*) from scheduled_shifts where employee_id=? and"
                                        + " extract(isodow from work_date)=7",
                                f.employee()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from scheduled_shifts where employee_id=? and"
                                        + " organization_settings_id=? and shift_revision_id=?",
                                f.employee(),
                                settingsId,
                                shiftRevisionId))
                .isEqualTo(6);
    }

    @Test
    void missingCycleOrRevisionRollsBackWholeBatch() {
        Fixture missing = fixture(false);
        long[] before = counts();
        assertThatThrownBy(() -> generation.generate(missing.employee(), request(missing), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
        Fixture f = fixture(true);
        jdbc.update(
                "update attendance_cycle_schedules set effective_to=? where schedule_id=?",
                f.from().plusDays(3),
                f.schedule());
        before = counts();
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void todayBeforeStartAllowedAndStartedSlotRollsBack() {
        Fixture f = fixture(true);
        clock.set(f.from().atTime(7, 59).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThat(
                        generation
                                .generate(
                                        f.employee(),
                                        new GenerateRequest(
                                                f.from(), f.from().plusDays(1), "Synthetic today"),
                                        OWNER)
                                .shifts())
                .hasSize(1);
        Fixture started = fixture(true);
        clock.set(started.from().atTime(8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        long[] before = counts();
        assertThatThrownBy(() -> generation.generate(started.employee(), request(started), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void protectedTargetNeedsIndependentPermissionAndWrongScopeCannotBeCombined() {
        Fixture f = fixture(true);
        String actor = member();
        grant(actor, "SELF", ScheduleGenerationService.GENERATE);
        grant(actor, "ORGANIZATION", ScheduleCatalogService.MANAGE_SCHEDULE);
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleGenerationService.GENERATE);
        LocalDate from = f.from().plusDays(2), to = from.plusDays(1);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                from,
                f.employee());
        placement(f.employee(), "CEO", null, null, from, to);
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, to, null);
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleGenerationService.GENERATE_PROTECTED);
        assertThat(generation.generate(f.employee(), request(f), actor).shifts()).hasSize(6);
    }

    @Test
    void malformedInputAndAnonymousRequestsAreRejected() throws Exception {
        Fixture f = fixture(true);
        mvc.perform(
                        post(url(f.employee()))
                                .contentType("application/json")
                                .content(json.writeValueAsString(request(f))))
                .andExpect(status().isUnauthorized());
        for (String body :
                List.of(
                        "{}",
                        "{\"from\":\"2031-01-01\",\"to\":\"2031-01-02\",\"reason\":\"x\",\"actor\":1}"))
            mvc.perform(
                            post(url(f.employee()))
                                    .with(user(OWNER))
                                    .contentType("application/json")
                                    .content(body))
                    .andExpect(status().isBadRequest());
    }

    @Test
    void outsideEmploymentAndStaleStoredSourcesFailClosed() {
        Fixture f = fixture(true);
        jdbc.update(
                "update employee_status_periods set effective_to=? where employee_id=?",
                f.from().plusDays(2),
                f.employee());
        long[] before = counts();
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void concurrentRetriesReturnSameIds() throws Exception {
        Fixture f = fixture(true);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> generation.generate(f.employee(), request(f), OWNER));
            var second = pool.submit(() -> generation.generate(f.employee(), request(f), OWNER));
            assertThat(first.get(20, TimeUnit.SECONDS).shifts())
                    .extracting(GeneratedShift::id)
                    .containsExactlyElementsOf(
                            second.get(20, TimeUnit.SECONDS).shifts().stream()
                                    .map(GeneratedShift::id)
                                    .toList());
            assertThat(
                            count(
                                    "select count(*) from scheduled_shifts where employee_id=?",
                                    f.employee()))
                    .isEqualTo(6);
            assertThat(
                            count(
                                    "select count(*) from audit_logs where"
                                        + " action='SCHEDULED_SHIFTS_GENERATED' and entity_id=?",
                                    f.employee()))
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void deferredAuditFailureRollsBackGeneratedRows() {
        Fixture f = fixture(true);
        jdbc.execute(
                "create function test_schedule_module_audit_failure() returns trigger language"
                    + " plpgsql as $$ begin if NEW.action='SCHEDULED_SHIFTS_GENERATED' then raise"
                    + " exception 'Synthetic audit failure'; end if; return NEW; end $$");
        jdbc.execute(
                "create constraint trigger test_schedule_module_audit_failure after insert on"
                        + " audit_logs deferrable initially deferred for each row execute function"
                        + " test_schedule_module_audit_failure()");
        try {
            long[] before = counts();
            assertThatThrownBy(() -> generation.generate(f.employee(), request(f), OWNER))
                    .hasStackTraceContaining("Synthetic audit failure");
            assertThat(counts()).containsExactly(before);
        } finally {
            jdbc.execute("drop trigger test_schedule_module_audit_failure on audit_logs");
            jdbc.execute("drop function test_schedule_module_audit_failure()");
        }
    }

    @Test
    void effectiveShiftChangePreservesOldRevisionAndGenerationSelectsEachDay() {
        var own = shift(LocalDate.of(2020, 1, 1), null);
        long schedule = schedule(own.id());
        LocalDate from = LocalDate.of(2038, 1, 4), cut = from.plusDays(2);
        long employee = joined();
        var assignment =
                assignments.create(
                        employee,
                        new AssignmentCreateRequest(schedule, from, "Synthetic assignment"),
                        OWNER);
        repairs.repair(
                new RepairRequest(
                        assignment.configurationIssues().getFirst().id(),
                        from.plusDays(7),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic repair"),
                OWNER);
        var old = own.revisions().getFirst();
        var definition =
                new ShiftCreateRequest(
                        own.code(),
                        own.name(),
                        own.slot(),
                        cut,
                        null,
                        LocalTime.of(9, 0),
                        LocalTime.of(13, 0),
                        LocalTime.of(8, 30),
                        LocalTime.of(9, 30),
                        LocalTime.of(12, 30),
                        LocalTime.of(13, 30),
                        (short) 5,
                        (short) 3,
                        "Synthetic change");
        var changed =
                changes.changeShift(own.id(), new ShiftChangeRequest(old.id(), definition), OWNER);
        assertThat(changed.revisions()).hasSize(2);
        assertThat(changed.revisions().getFirst().effectiveTo()).isEqualTo(cut);
        assertThat(changed.revisions().getFirst().startTime()).isEqualTo(LocalTime.of(8, 0));
        var generated =
                generation.generate(
                        employee,
                        new GenerateRequest(from, from.plusDays(7), "Synthetic generate"),
                        OWNER);
        assertThat(generated.shifts().getFirst().shiftRevisionId()).isEqualTo(old.id());
        assertThat(generated.shifts().get(2).shiftRevisionId())
                .isEqualTo(changed.revisions().getLast().id());
        long[] before = counts();
        assertThatThrownBy(
                        () ->
                                changes.changeShift(
                                        own.id(),
                                        new ShiftChangeRequest(old.id(), definition),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void materializedFutureShiftCannotBeCutOffByNormalChange() {
        var own = shift(LocalDate.of(2020, 1, 1), null);
        long schedule = schedule(own.id()), employee = joined();
        LocalDate from = LocalDate.of(2040, 1, 2);
        var a =
                assignments.create(
                        employee,
                        new AssignmentCreateRequest(schedule, from, "Synthetic assignment"),
                        OWNER);
        repairs.repair(
                new RepairRequest(
                        a.configurationIssues().getFirst().id(),
                        from.plusDays(7),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic repair"),
                OWNER);
        generation.generate(
                employee, new GenerateRequest(from, from.plusDays(7), "Synthetic generate"), OWNER);
        var r = own.revisions().getFirst();
        var definition =
                new ShiftCreateRequest(
                        own.code(),
                        own.name(),
                        own.slot(),
                        from,
                        null,
                        r.startTime(),
                        r.endTime(),
                        r.checkinFrom(),
                        r.checkinTo(),
                        r.checkoutFrom(),
                        r.checkoutTo(),
                        r.lateGraceMinutes(),
                        r.earlyGraceMinutes(),
                        "Synthetic change");
        long[] before = counts();
        assertThatThrownBy(
                        () ->
                                changes.changeShift(
                                        own.id(),
                                        new ShiftChangeRequest(r.id(), definition),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(catalogs.getShift(own.id(), null, OWNER).revisions().getFirst().effectiveTo())
                .isNull();
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void immutableScheduleRevisionHasAvailabilityAndDoesNotReassignEmployees() {
        Fixture f = fixture(true);
        var revised =
                changes.reviseSchedule(
                        f.schedule(),
                        new ScheduleRevisionRequest(
                                f.from().plusDays(2),
                                "Synthetic revision",
                                List.of(
                                        new WorkScheduleDayRequest(
                                                (short) 3, MORNING_SHIFT, shiftId)),
                                "Synthetic revision"),
                        OWNER);
        assertThat(revised.revisionNo()).isEqualTo(2);
        assertThat(revised.availableFrom()).isEqualTo(f.from().plusDays(2));
        assertThat(
                        assignments
                                .list(f.employee(), f.from().plusDays(3), OWNER)
                                .getFirst()
                                .scheduleId())
                .isEqualTo(f.schedule());
        assertThat(catalogs.getSchedule(f.schedule(), OWNER).days()).hasSize(6);
        assertThatThrownBy(
                        () ->
                                assignments.create(
                                        joined(),
                                        new AssignmentCreateRequest(
                                                revised.id(), f.from(), "Synthetic too early"),
                                        OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(
                        () ->
                                changes.reviseSchedule(
                                        f.schedule(),
                                        new ScheduleRevisionRequest(
                                                f.from().plusDays(3),
                                                "Stale",
                                                List.of(),
                                                "Synthetic stale"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void calendarAdjustmentCancelsAndRestoresWithoutMutatingOriginal() {
        Fixture f = fixture(true);
        var original =
                calendars.create(
                        new CreateCalendarDayRequest(
                                f.from(), PUBLIC_HOLIDAY, "Original synthetic", "Synthetic create"),
                        OWNER);
        var cancelled =
                calendarChanges.adjust(
                        original.id(),
                        new AdjustCalendarDayRequest(
                                0,
                                false,
                                PUBLIC_HOLIDAY,
                                "Cancelled synthetic",
                                "Synthetic cancellation"),
                        OWNER);
        assertThat(cancelled.active()).isFalse();
        assertThat(calendars.list(f.from(), f.from(), null, OWNER)).isEmpty();
        var restored =
                calendarChanges.adjust(
                        original.id(),
                        new AdjustCalendarDayRequest(
                                1,
                                true,
                                COMPANY_DAY_OFF,
                                "Restored synthetic",
                                "Synthetic restore"),
                        OWNER);
        assertThat(restored.revisionNo()).isEqualTo(2);
        assertThat(restored.dayType()).isEqualTo(COMPANY_DAY_OFF);
        assertThat(
                        jdbc.queryForObject(
                                "select name from work_calendar_days where id=?",
                                String.class,
                                original.id()))
                .isEqualTo("Original synthetic");
        var generated = generation.generate(f.employee(), request(f), OWNER);
        assertThat(generated.shifts().getFirst().calendarId()).isEqualTo(original.id());
        assertThatThrownBy(
                        () ->
                                calendarChanges.adjust(
                                        original.id(),
                                        new AdjustCalendarDayRequest(
                                                2,
                                                false,
                                                COMPANY_DAY_OFF,
                                                "Used synthetic",
                                                "Synthetic used"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from work_calendar_adjustments where"
                                                + " calendar_day_id=?",
                                        original.id()))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void assignmentChangeSplitsOnlySelectedIntervalAndKeepsCycleIndependent() {
        Fixture f = fixture(true);
        LocalDate cut = f.from().plusDays(2);
        long replacement = schedule(shiftId);
        var cycle =
                cycles.create(
                        new CycleCreateRequest(
                                code(),
                                (short) 1,
                                null,
                                (short) 0,
                                cut,
                                f.to(),
                                List.of(new InclusionCreateRequest(replacement, cut, f.to())),
                                "Synthetic replacement cycle"),
                        OWNER);
        var changed =
                changes.changeAssignment(
                        f.employee(),
                        new AssignmentChangeRequest(
                                f.assignment(), replacement, cut, "Synthetic change"),
                        OWNER);
        assertThat(changed.scheduleId()).isEqualTo(replacement);
        assertThat(changed.effectiveTo()).isNull();
        var timeline = assignments.list(f.employee(), null, OWNER);
        assertThat(timeline).hasSize(2);
        assertThat(timeline.getFirst().effectiveTo()).isEqualTo(cut);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        assertThat(generated.shifts().getFirst().assignmentId()).isEqualTo(f.assignment());
        assertThat(generated.shifts().get(2).assignmentId()).isEqualTo(changed.id());
        assertThat(count("select count(*) from attendance_periods where cycle_id=?", cycle.id()))
                .isZero();
        assertThatThrownBy(
                        () ->
                                changes.changeAssignment(
                                        f.employee(),
                                        new AssignmentChangeRequest(
                                                f.assignment(),
                                                replacement,
                                                cut,
                                                "Synthetic retry"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void correctionReplacesDaySnapshotAndOffDayNeverFallsBackToOriginal() throws Exception {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        List<Long> base =
                generated.shifts().stream()
                        .filter(s -> s.workDate().equals(f.from()))
                        .map(GeneratedShift::id)
                        .toList();
        var first =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, base, replacement, "Synthetic correction"),
                        OWNER);
        var effective =
                previews.effective(
                                f.employee(),
                                new PreviewRequest(f.from(), f.from().plusDays(1)),
                                OWNER)
                        .days()
                        .getFirst();
        assertThat(effective.sourceCorrectionId()).isEqualTo(first.id());
        assertThat(effective.scheduleId()).isEqualTo(replacement);
        assertThat(effective.storedShifts()).hasSize(1);
        assertThat(effective.diagnostics()).isEmpty();
        long off =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(), "Synthetic off", List.of(), "Synthetic off"),
                                OWNER)
                        .id();
        addCycle(off, f.from(), f.to());
        var second =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 1, base, off, "Synthetic off correction"),
                        OWNER);
        assertThat(second.slots()).isEmpty();
        assertThat(
                        previews.effective(
                                        f.employee(),
                                        new PreviewRequest(f.from(), f.from().plusDays(1)),
                                        OWNER)
                                .days()
                                .getFirst()
                                .candidates())
                .isEmpty();
        assertThat(
                        count(
                                "select count(*) from effective_schedule_source_slots where"
                                        + " employee_id=? and work_date=?",
                                f.employee(),
                                f.from()))
                .isZero();
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", f.employee()))
                .isEqualTo(6);
        assertThat(
                        count(
                                "select count(*) from schedule_source_corrections where"
                                        + " employee_id=?",
                                f.employee()))
                .isEqualTo(2);
        assertThatThrownBy(
                        () ->
                                sourceCorrections.correct(
                                        f.employee(),
                                        new CorrectSourceRequest(
                                                f.from(), 1, base, replacement, "Synthetic stale"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        mvc.perform(
                        get("/api/attendance/employees/"
                                        + f.employee()
                                        + "/scheduled-shifts/effective")
                                .with(user(OWNER))
                                .param("from", f.from().toString())
                                .param("to", f.from().plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].sourceCorrectionId").value(second.id()));
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from schedule_source_corrections where id=?",
                                        first.id()))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void lateHolidayCorrectionCapturesAbsenceAndEveryMaterializedEmployeeAtomically() {
        Fixture f = fixture(true);
        long other = joined();
        var secondAssignment =
                assignments.create(
                        other,
                        new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic second"),
                        OWNER);
        assertThat(secondAssignment.configurationIssues()).isEmpty();
        generation.generate(f.employee(), request(f), OWNER);
        generation.generate(other, request(f), OWNER);
        var result =
                sourceCorrections.correctCalendar(
                        new CorrectCalendarRequest(
                                f.from(),
                                -1,
                                true,
                                PUBLIC_HOLIDAY,
                                "Synthetic late holiday",
                                "Synthetic late correction"),
                        OWNER);
        assertThat(result.corrections()).hasSize(2);
        for (long employee : List.of(f.employee(), other)) {
            var day =
                    previews.effective(
                                    employee,
                                    new PreviewRequest(f.from(), f.from().plusDays(1)),
                                    OWNER)
                            .days()
                            .getFirst();
            assertThat(day.calendar().id()).isEqualTo(result.calendarId());
            assertThat(day.contexts()).contains("HOLIDAY", "SOURCE_CORRECTED");
            assertThat(
                            jdbc.queryForObject(
                                    "select calendar_day_id from scheduled_shifts where"
                                            + " employee_id=? and work_date=?",
                                    Long.class,
                                    employee,
                                    f.from()))
                    .isNull();
        }
        var cancelled =
                sourceCorrections.correctCalendar(
                        new CorrectCalendarRequest(
                                f.from(),
                                0,
                                false,
                                PUBLIC_HOLIDAY,
                                "Synthetic cancellation",
                                "Synthetic correction"),
                        OWNER);
        assertThat(cancelled.corrections()).hasSize(2);
        assertThat(
                        previews.effective(
                                        other,
                                        new PreviewRequest(f.from(), f.from().plusDays(1)),
                                        OWNER)
                                .days()
                                .getFirst()
                                .calendar())
                .isNull();
        assertThat(
                        count(
                                "select count(*) from schedule_source_corrections where"
                                        + " work_date=?",
                                f.from()))
                .isEqualTo(4);
    }

    @Test
    void deferredCorrectionAuditFailureRollsBackCalendarAndEverySnapshot() {
        Fixture f = fixture(true);
        generation.generate(f.employee(), request(f), OWNER);
        jdbc.execute(
                "create function test_correction_audit_failure() returns trigger language plpgsql"
                        + " as $$ begin if NEW.action='WORK_CALENDAR_SOURCE_CORRECTED' then raise"
                        + " exception 'Synthetic correction audit failure'; end if; return NEW; end"
                        + " $$");
        jdbc.execute(
                "create constraint trigger test_correction_audit_failure after insert on audit_logs"
                        + " deferrable initially deferred for each row execute function"
                        + " test_correction_audit_failure()");
        try {
            long snapshots = count("select count(*) from schedule_source_corrections");
            long[] before = counts();
            assertThatThrownBy(
                            () ->
                                    sourceCorrections.correctCalendar(
                                            new CorrectCalendarRequest(
                                                    f.from(),
                                                    -1,
                                                    true,
                                                    COMPANY_DAY_OFF,
                                                    "Synthetic rollback",
                                                    "Synthetic rollback"),
                                            OWNER))
                    .hasStackTraceContaining("Synthetic correction audit failure");
            assertThat(
                            count(
                                    "select count(*) from work_calendar_days where calendar_date=?",
                                    f.from()))
                    .isZero();
            assertThat(count("select count(*) from schedule_source_corrections"))
                    .isEqualTo(snapshots);
            assertThat(counts()).containsExactly(before);
        } finally {
            jdbc.execute("drop trigger test_correction_audit_failure on audit_logs");
            jdbc.execute("drop function test_correction_audit_failure()");
        }
    }

    @Test
    void correctionSnapshotCannotBeExtendedAfterCommitOrLoseTemporalCoverage() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var corrected =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(generated.shifts().getFirst().id()),
                                replacement,
                                "Synthetic pin"),
                        OWNER);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_cycle_schedules set effective_to=? where"
                                                + " id=?",
                                        f.from(),
                                        corrected.cycleInclusionId()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update organization_settings set effective_to=? where"
                                                + " id=?",
                                        f.from(),
                                        settingsId))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void supersededSourceRejectsLegacyConsumersAndConsumerFirstPreventsCorrection() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        sourceCorrections.correct(
                f.employee(),
                new CorrectSourceRequest(
                        f.from(),
                        0,
                        List.of(generated.shifts().getFirst().id()),
                        replacement,
                        "Synthetic correction"),
                OWNER);
        assertThatThrownBy(
                        () ->
                                missingRequest(
                                        f.employee(), generated.shifts().getFirst().id(), f.from()))
                .hasStackTraceContaining("SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD");
        Fixture used = fixture(true);
        var original = generation.generate(used.employee(), request(used), OWNER);
        long next = schedule(shiftId);
        addCycle(next, used.from(), used.to());
        missingRequest(used.employee(), original.shifts().getFirst().id(), used.from());
        long before = count("select count(*) from schedule_source_corrections");
        assertThatThrownBy(
                        () ->
                                sourceCorrections.correct(
                                        used.employee(),
                                        new CorrectSourceRequest(
                                                used.from(),
                                                0,
                                                List.of(original.shifts().getFirst().id()),
                                                next,
                                                "Synthetic consumed"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from schedule_source_corrections")).isEqualTo(before);
    }

    @Test
    void correctionPermissionIsIndependentAndProtectedTargetIsCheckedBeforeFacts() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long next = schedule(shiftId);
        addCycle(next, f.from(), f.to());
        String actor = member();
        var request =
                new CorrectSourceRequest(
                        f.from(),
                        0,
                        List.of(generated.shifts().getFirst().id()),
                        next,
                        "Synthetic permission");
        grant(actor, "ORGANIZATION", ScheduleAssignmentService.MANAGE_ASSIGNMENT);
        assertThatThrownBy(() -> sourceCorrections.correct(f.employee(), request, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceCorrectionService.CORRECT);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                f.from(),
                f.employee());
        placement(f.employee(), "CEO", null, null, f.from(), f.from().plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, f.from().plusDays(1), null);
        assertThatThrownBy(() -> sourceCorrections.correct(f.employee(), request, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceCorrectionService.PROTECTED);
        assertThat(sourceCorrections.correct(f.employee(), request, actor).revisionNo())
                .isEqualTo(1);
    }

    @Test
    void simultaneousCorrectionsCannotForkSourceHistory() throws Exception {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long next = schedule(shiftId);
        addCycle(next, f.from(), f.to());
        var request =
                new CorrectSourceRequest(
                        f.from(),
                        0,
                        List.of(generated.shifts().getFirst().id()),
                        next,
                        "Synthetic competing correction");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> call =
                    () -> {
                        try {
                            sourceCorrections.correct(f.employee(), request, OWNER);
                            return true;
                        } catch (ConflictException conflict) {
                            return false;
                        }
                    };
            var first = pool.submit(call);
            var second = pool.submit(call);
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(
                            count(
                                    "select count(*) from schedule_source_corrections where"
                                            + " employee_id=?",
                                    f.employee()))
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void generationRechecksPermissionAfterObservedAuthorityWait() throws Exception {
        Fixture f = fixture(true);
        String actor = member();
        grant(actor, "ORGANIZATION", ScheduleGenerationService.GENERATE);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (var holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            int pid;
            try (var statement = holder.createStatement();
                    var result = statement.executeQuery("select pg_backend_pid()")) {
                result.next();
                pid = result.getInt(1);
            }
            try (var statement =
                    holder.prepareStatement("select id from user_accounts where id=? for update")) {
                statement.setLong(1, ownerId);
                statement.executeQuery().close();
            }
            var command = pool.submit(() -> generation.generate(f.employee(), request(f), actor));
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean blocked = false;
            while (System.nanoTime() < until) {
                if (count(
                                "select count(*) from pg_stat_activity where"
                                        + " ?=any(pg_blocking_pids(pid))",
                                pid)
                        > 0) {
                    blocked = true;
                    break;
                }
                Thread.sleep(20);
            }
            assertThat(blocked).isTrue();
            assertThat(command.isDone()).isFalse();
            try (var statement =
                    holder.prepareStatement(
                            "update user_accounts set status='LOCKED',version=version+1 where"
                                    + " username=?")) {
                statement.setString(1, actor);
                statement.executeUpdate();
            }
            holder.commit();
            assertThatThrownBy(() -> command.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(AccessDeniedException.class);
            assertThat(
                            count(
                                    "select count(*) from scheduled_shifts where employee_id=?",
                                    f.employee()))
                    .isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void futurePreviewGrantDoesNotAuthorizeHistoricalReader() {
        Fixture f = fixture(true);
        String actor = member();
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW);
        assertThatThrownBy(
                        () ->
                                previews.effective(
                                        f.employee(), new PreviewRequest(f.from(), f.to()), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.VIEW_SOURCE);
        assertThat(
                        previews.effective(
                                        f.employee(), new PreviewRequest(f.from(), f.to()), actor)
                                .days())
                .hasSize(7);
    }

    @Test
    void assignmentChangeIgnoresUsageOutsideSelectedIntervalAndByCoworkers() {
        Fixture f = fixture(true);
        LocalDate cut = f.from().plusDays(2), nextDate = f.from().plusDays(4);
        long tailSchedule = schedule(shiftId);
        addCycle(tailSchedule, nextDate, f.to());
        var tail =
                changes.changeAssignment(
                        f.employee(),
                        new AssignmentChangeRequest(
                                f.assignment(),
                                tailSchedule,
                                nextDate,
                                "Synthetic future timeline"),
                        OWNER);
        generation.generate(
                f.employee(), new GenerateRequest(nextDate, f.to(), "Synthetic tail usage"), OWNER);
        long coworker = joined();
        assignments.create(
                coworker,
                new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic coworker"),
                OWNER);
        generation.generate(
                coworker,
                new GenerateRequest(cut, cut.plusDays(1), "Synthetic coworker usage"),
                OWNER);
        long replacement = schedule(shiftId);
        addCycle(replacement, cut, nextDate);
        var changed =
                changes.changeAssignment(
                        f.employee(),
                        new AssignmentChangeRequest(
                                f.assignment(), replacement, cut, "Synthetic bounded change"),
                        OWNER);
        assertThat(changed.effectiveTo()).isEqualTo(nextDate);
        assertThat(assignments.list(f.employee(), nextDate, OWNER).getFirst().id())
                .isEqualTo(tail.id());
        assertThat(
                        generation
                                .generate(
                                        f.employee(),
                                        new GenerateRequest(
                                                cut, nextDate, "Synthetic bounded generation"),
                                        OWNER)
                                .shifts())
                .hasSize(2);
    }

    @Test
    void consumerCommitWinsObservedCorrectionRace() throws Exception {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long next = schedule(shiftId);
        addCycle(next, f.from(), f.to());
        var input =
                new CorrectSourceRequest(
                        f.from(),
                        0,
                        List.of(generated.shifts().getFirst().id()),
                        next,
                        "Synthetic consumer race");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger pid = new AtomicInteger();
        try {
            var consumer =
                    pool.submit(
                            () ->
                                    tx().execute(
                                                    status -> {
                                                        pid.set(
                                                                jdbc.queryForObject(
                                                                        "select pg_backend_pid()",
                                                                        Integer.class));
                                                        long workflow =
                                                                missingRequest(
                                                                        f.employee(),
                                                                        generated
                                                                                .shifts()
                                                                                .getFirst()
                                                                                .id(),
                                                                        f.from());
                                                        ready.countDown();
                                                        awaitRelease(release);
                                                        return workflow;
                                                    }));
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            var correction =
                    pool.submit(() -> sourceCorrections.correct(f.employee(), input, OWNER));
            assertBlockedBy(pid.get());
            release.countDown();
            consumer.get(15, TimeUnit.SECONDS);
            assertThatThrownBy(() -> correction.get(15, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(ConflictException.class);
            assertThat(
                            count(
                                    "select count(*) from schedule_source_corrections where"
                                        + " employee_id=?",
                                    f.employee()))
                    .isZero();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void correctionCommitWinsObservedConsumerRace() throws Exception {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long next = schedule(shiftId);
        addCycle(next, f.from(), f.to());
        var input =
                new CorrectSourceRequest(
                        f.from(),
                        0,
                        List.of(generated.shifts().getFirst().id()),
                        next,
                        "Synthetic correction race");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger pid = new AtomicInteger();
        try {
            var correction =
                    pool.submit(
                            () ->
                                    tx().execute(
                                                    status -> {
                                                        pid.set(
                                                                jdbc.queryForObject(
                                                                        "select pg_backend_pid()",
                                                                        Integer.class));
                                                        var result =
                                                                sourceCorrections.correct(
                                                                        f.employee(), input, OWNER);
                                                        ready.countDown();
                                                        awaitRelease(release);
                                                        return result;
                                                    }));
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            var consumer =
                    pool.submit(
                            () ->
                                    missingRequest(
                                            f.employee(),
                                            generated.shifts().getFirst().id(),
                                            f.from()));
            assertBlockedBy(pid.get());
            release.countDown();
            correction.get(15, TimeUnit.SECONDS);
            assertThatThrownBy(() -> consumer.get(15, TimeUnit.SECONDS))
                    .hasStackTraceContaining("SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD");
            assertThat(
                            count(
                                    "select count(*) from schedule_source_corrections where"
                                        + " employee_id=?",
                                    f.employee()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from missing_attendance_requests where"
                                        + " target_employee_id=?",
                                    f.employee()))
                    .isZero();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private void awaitRelease(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS))
                throw new IllegalStateException("Synthetic holder timeout");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private void assertBlockedBy(int pid) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            if (count(
                            "select count(*) from pg_stat_activity where"
                                + " ?=any(pg_blocking_pids(pid))",
                            pid)
                    > 0) return;
            Thread.sleep(20);
        }
        fail("No PostgreSQL wait observed for holder " + pid);
    }

    private record Fixture(
            long employee,
            long schedule,
            long assignment,
            long issue,
            LocalDate from,
            LocalDate to) {}

    private Fixture fixture(boolean repair) {
        long employee = joined(), schedule = schedule(shiftId);
        LocalDate from = LocalDate.of(2031, 1, 6).plusWeeks(sequence.getAndIncrement() * 2L);
        var a =
                assignments.create(
                        employee,
                        new AssignmentCreateRequest(schedule, from, "Synthetic assignment"),
                        OWNER);
        long issue = a.configurationIssues().getFirst().id();
        if (repair)
            repairs.repair(
                    new RepairRequest(
                            issue,
                            from.plusDays(7),
                            null,
                            new NewCycle(code(), (short) 1, null, (short) 0),
                            "Synthetic repair"),
                    OWNER);
        return new Fixture(employee, schedule, a.id(), issue, from, from.plusDays(7));
    }

    private GenerateRequest request(Fixture f) {
        return new GenerateRequest(f.from(), f.to(), "Synthetic generation");
    }

    private void addCycle(long schedule, LocalDate from, LocalDate to) {
        cycles.create(
                new CycleCreateRequest(
                        code(),
                        (short) 1,
                        null,
                        (short) 0,
                        from,
                        to,
                        List.of(new InclusionCreateRequest(schedule, from, to)),
                        "Synthetic cycle"),
                OWNER);
    }

    private long missingRequest(long employee, long shift, LocalDate date) {
        return tx().execute(
                        status -> {
                            long workflow =
                                    id(
                                            "insert into"
                                                + " workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)"
                                                + " values (?,'MISSING_ATTENDANCE',?,?,'Synthetic"
                                                + " pending consumer') returning id",
                                            code(),
                                            ownerId,
                                            employee);
                            jdbc.update(
                                    "insert into"
                                        + " missing_attendance_requests(request_id,target_employee_id,scheduled_shift_id,event_type,proposed_event_at,intake_source,received_at)"
                                        + " values"
                                        + " (?,?,?,'CHECK_IN',?,'HR_ON_BEHALF',CURRENT_TIMESTAMP)",
                                    workflow,
                                    employee,
                                    shift,
                                    java.sql.Timestamp.from(
                                            date.atTime(8, 0)
                                                    .atZone(ZoneId.of("Asia/Ho_Chi_Minh"))
                                                    .toInstant()));
                            return workflow;
                        });
    }

    private String url(long employee) {
        return "/api/attendance/employees/" + employee + "/scheduled-shifts/generate";
    }

    private ShiftResponse shift(LocalDate from, LocalDate to) {
        return catalogs.createShift(
                new ShiftCreateRequest(
                        code(),
                        "Synthetic shift",
                        MORNING_SHIFT,
                        from,
                        to,
                        LocalTime.of(8, 0),
                        LocalTime.NOON,
                        LocalTime.of(7, 30),
                        LocalTime.of(8, 30),
                        LocalTime.of(11, 30),
                        LocalTime.of(12, 30),
                        (short) 0,
                        (short) 0,
                        "Synthetic fixture"),
                OWNER);
    }

    private long schedule(long shift) {
        List<WorkScheduleDayRequest> days = new ArrayList<>();
        for (short d = 1; d <= 6; d++)
            days.add(new WorkScheduleDayRequest(d, MORNING_SHIFT, shift));
        return catalogs.createSchedule(
                        new WorkScheduleCreateRequest(
                                code(), "Synthetic schedule", days, "Synthetic fixture"),
                        OWNER)
                .id();
    }

    private long joined() {
        String unique = code();
        long employee =
                id(
                        "insert into"
                            + " employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,status)"
                            + " values (?,?,'Synthetic','Module',DATE"
                            + " '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,(select"
                            + " id from employee_types where code='REGULAR'),DATE"
                            + " '2020-01-01','PENDING_ONBOARDING') returning id",
                        unique,
                        unique.toLowerCase(Locale.ROOT) + "@peoplebase.test",
                        UUID.randomUUID().toString().replace("-", "").repeat(2));
        placement(employee, "EMPLOYEE", departmentId, teamId, LocalDate.of(2020, 1, 1), null);
        employeeService.confirmJoin(
                employee,
                LocalDate.of(2020, 1, 1),
                "Synthetic HR confirmation",
                null,
                UsernamePasswordAuthenticationToken.authenticated(OWNER, "", List.of()));
        return employee;
    }

    private void placement(
            long employee, String level, Long department, Long team, LocalDate from, LocalDate to) {
        jdbc.update(
                "insert into"
                    + " employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,reason,provenance)"
                    + " values (?,?,?,?,?,?,?,'Synthetic placement','INITIAL_ONBOARDING')",
                employee,
                department,
                team,
                positionId,
                level,
                from,
                to);
    }

    private String member() {
        long employee = joined();
        String username = code().toLowerCase(Locale.ROOT) + "@peoplebase.test";
        jdbc.update(
                "insert into"
                    + " user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at)"
                    + " values"
                    + " (?,'MEMBER',?,'ACTIVE','fixture',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                username,
                employee);
        return username;
    }

    private void grant(String username, String scope, String permission) {
        long role =
                id(
                        "insert into roles(code,name,default_scope) values (?,'Synthetic role',?)"
                                + " returning id",
                        code(),
                        scope);
        jdbc.update(
                "insert into role_permissions(role_id,permission_id) select ?,id from permissions"
                        + " where code=?",
                role,
                permission);
        jdbc.update(
                "insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)"
                        + " select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from"
                        + " user_accounts where username=?",
                role,
                ownerId,
                username);
    }

    private long[] counts() {
        return new long[] {
            count("select count(*) from scheduled_shifts"),
            count("select count(*) from attendance_issues"),
            count("select count(*) from audit_logs"),
            count("select count(*) from attendance_results"),
            count("select count(*) from attendance_periods")
        };
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String code() {
        return "SM"
                + UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .substring(0, 16)
                        .toUpperCase(Locale.ROOT);
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactions);
    }
}
