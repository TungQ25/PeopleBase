package com.peoplebase.api;

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;
import static com.peoplebase.api.attendance.enums.CalendarDayType.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.dto.CycleCoverageDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleChangeDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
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
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Only the named disposable database. Lifecycle facts beyond confirmJoin remain fixtures. */
@EnabledIfSystemProperty(
        named = "schedule.module.test.url",
        matches =
                "jdbc:postgresql://(localhost:55439|localhost:55441|peoplebase-schedule-module-test:5432)/peoplebase_schedule_module_test")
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
@Tag("lab")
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
                        "jdbc:postgresql://localhost:55441/peoplebase_schedule_module_test",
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
    @Autowired ScheduleSourceHistoryService sourceHistory;
    @Autowired ScheduleSourceReconciliationService reconciliation;
    @Autowired AttendancePolicyService attendancePolicies;
    @Autowired AttendanceCalculationService calculations;
    @Autowired ScheduleAssignmentService assignments;
    @Autowired AttendanceCycleService cycles;
    @Autowired CycleConfigurationRepairService repairs;
    @Autowired CycleCoverageService coverages;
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
                        AttendanceCalculationService.CALCULATE,
                        AttendanceCalculationService.PROTECTED,
                        ScheduleGenerationService.GENERATE_PROTECTED,
                        ScheduleChangeService.MANAGE_PROTECTED,
                        WorkCalendarAdjustmentService.MANAGE_PROTECTED,
                        ScheduleSourceCorrectionService.CORRECT,
                        ScheduleSourceCorrectionService.PROTECTED,
                        ScheduledShiftPreviewService.VIEW_SOURCE,
                        ScheduledShiftPreviewService.VIEW_SOURCE_PROTECTED,
                        CycleCoverageService.CONFIGURE,
                        CycleCoverageService.PROTECTED,
                        ScheduleSourceReconciliationService.RECONCILE,
                        ScheduleSourceReconciliationService.PROTECTED,
                        ScheduleSourceReconciliationService.VIEW,
                        ScheduleSourceReconciliationService.VIEW_PROTECTED)) {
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

    @Test
    void assignmentChangeWithoutCycleCommitsIssueThenRepairsAndGenerates() throws Exception {
        Fixture f = fixture(true);
        LocalDate cut = f.from().plusDays(2);
        long replacement = schedule(shiftId);
        var input =
                new AssignmentChangeRequest(
                        f.assignment(), replacement, cut, "Synthetic missing-Cycle change");
        var response =
                mvc.perform(
                                post("/api/attendance/employees/"
                                                + f.employee()
                                                + "/schedule-assignments/change")
                                        .with(user(OWNER))
                                        .contentType("application/json")
                                        .content(json.writeValueAsString(input)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.scheduleId").value(replacement))
                        .andExpect(jsonPath("$.configurationIssues[0].state").value("OPEN"))
                        .andExpect(jsonPath("$.configurationIssues[0].blocking").value(true))
                        .andReturn();
        long assignmentId =
                json.readTree(response.getResponse().getContentAsString()).get("id").longValue();
        long issueId =
                assignments
                        .list(f.employee(), cut, OWNER)
                        .getFirst()
                        .configurationIssues()
                        .getFirst()
                        .id();
        assertThat(
                        jdbc.queryForObject(
                                "select after_data->'values'->>'configurationIssueId' from"
                                        + " audit_logs where action='EMPLOYEE_SCHEDULE_CHANGED' and"
                                        + " entity_id=?",
                                String.class,
                                assignmentId))
                .isEqualTo(Long.toString(issueId));
        assertThat(
                        count(
                                "select count(*) from attendance_cycle_schedules where"
                                        + " schedule_id=?",
                                replacement))
                .isZero();
        long[] before = counts();
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
        var repair =
                new RepairRequest(
                        issueId,
                        f.to(),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic changed-source repair");
        assertThat(repairs.preview(repair, OWNER).assignmentId()).isEqualTo(assignmentId);
        assertThat(repairs.repair(repair, OWNER).state()).isEqualTo("RESOLVED");
        var generated = generation.generate(f.employee(), request(f), OWNER);
        assertThat(generated.shifts()).hasSize(6);
        assertThat(generated.shifts().get(2).assignmentId()).isEqualTo(assignmentId);
        before = counts();
        assertThatThrownBy(() -> changes.changeAssignment(f.employee(), input, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
    }

    @Test
    void sameDayChangeWithoutCycleCanBeRepairedOnlyBeforeShiftStarts() {
        Fixture f = fixture(true);
        LocalDate cut = f.from().plusDays(2);
        long replacement = schedule(shiftId);
        clock.set(cut.atTime(7, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var changed =
                changes.changeAssignment(
                        f.employee(),
                        new AssignmentChangeRequest(
                                f.assignment(), replacement, cut, "Synthetic same-day change"),
                        OWNER);
        long issue = changed.configurationIssues().getFirst().id();
        var request =
                new RepairRequest(
                        issue,
                        f.to(),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic same-day repair");
        assertThat(repairs.preview(request, OWNER).effectiveFrom()).isEqualTo(cut);
        clock.set(cut.atTime(8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(() -> repairs.repair(request, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        jdbc.queryForObject(
                                "select state from attendance_issues where id=?",
                                String.class,
                                issue))
                .isEqualTo("OPEN");
        assertThat(
                        count(
                                "select count(*) from attendance_cycle_schedules where"
                                        + " schedule_id=?",
                                replacement))
                .isZero();
        clock.set(cut.atTime(7, 59).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThat(repairs.repair(request, OWNER).state()).isEqualTo("RESOLVED");
        assertThat(
                        generation
                                .generate(
                                        f.employee(),
                                        new GenerateRequest(
                                                cut, f.to(), "Synthetic same-day generation"),
                                        OWNER)
                                .shifts())
                .hasSize(4);
    }

    @Test
    void deferredAuditFailureRollsBackMissingCycleAssignmentChangeAndIssue() {
        Fixture f = fixture(true);
        long replacement = schedule(shiftId);
        jdbc.execute(
                "create function test_changed_assignment_audit_failure() returns trigger language"
                    + " plpgsql as $$ begin if NEW.action='EMPLOYEE_SCHEDULE_CHANGED' then raise"
                    + " exception 'Synthetic change audit failure'; end if; return NEW; end $$");
        jdbc.execute(
                "create constraint trigger test_changed_assignment_audit_failure after insert on"
                        + " audit_logs deferrable initially deferred for each row execute function"
                        + " test_changed_assignment_audit_failure()");
        try {
            long[] before = counts();
            long assignmentCount =
                    count(
                            "select count(*) from employee_schedule_assignments where"
                                    + " employee_id=?",
                            f.employee());
            assertThatThrownBy(
                            () ->
                                    changes.changeAssignment(
                                            f.employee(),
                                            new AssignmentChangeRequest(
                                                    f.assignment(),
                                                    replacement,
                                                    f.from().plusDays(2),
                                                    "Synthetic rollback"),
                                            OWNER))
                    .hasStackTraceContaining("Synthetic change audit failure");
            assertThat(counts()).containsExactly(before);
            assertThat(
                            count(
                                    "select count(*) from employee_schedule_assignments where"
                                            + " employee_id=?",
                                    f.employee()))
                    .isEqualTo(assignmentCount);
            assertThat(assignments.list(f.employee(), null, OWNER).getFirst().effectiveTo())
                    .isNull();
        } finally {
            jdbc.execute("drop trigger test_changed_assignment_audit_failure on audit_logs");
            jdbc.execute("drop function test_changed_assignment_audit_failure()");
        }
    }

    @Test
    void assignmentChangeDoesNotRequireProtectedAccessBeyondItsAffectedInterval() {
        Fixture f = fixture(true);
        LocalDate boundary = f.from().plusDays(4), cut = f.from().plusDays(2);
        long tail = schedule(shiftId), replacement = schedule(shiftId);
        addCycle(tail, boundary, f.to());
        changes.changeAssignment(
                f.employee(),
                new AssignmentChangeRequest(
                        f.assignment(), tail, boundary, "Synthetic bounded timeline"),
                OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                boundary,
                f.employee());
        placement(f.employee(), "CEO", null, null, boundary, boundary.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, boundary.plusDays(1), null);
        String actor = member();
        grant(actor, "ORGANIZATION", ScheduleAssignmentService.MANAGE_ASSIGNMENT);
        var changed =
                changes.changeAssignment(
                        f.employee(),
                        new AssignmentChangeRequest(
                                f.assignment(),
                                replacement,
                                cut,
                                "Synthetic exact authorized interval"),
                        actor);
        assertThat(changed.effectiveTo()).isEqualTo(boundary);
        assertThat(changed.configurationIssues())
                .singleElement()
                .satisfies(i -> assertThat(i.state()).isEqualTo("OPEN"));
    }

    @Test
    void companyCalendarCorrectionPreservesRetainedTraceAfterApprovedLwd() {
        Fixture f = fixture(true);
        long coworker = joined();
        assignments.create(
                coworker,
                new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic coworker"),
                OWNER);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        generation.generate(coworker, request(f), OWNER);
        LocalDate date = f.from().plusDays(2), lwd = f.from().plusDays(1);
        tx().executeWithoutResult(
                        status -> {
                            long source =
                                    id(
                                            "insert into"
                                                + " workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)"
                                                + " values (?,'RESIGNATION',?,?,'Synthetic approved"
                                                + " LWD') returning id",
                                            code(),
                                            ownerId,
                                            f.employee());
                            jdbc.update(
                                    "insert into"
                                        + " resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)"
                                        + " values (?,?,?,?)",
                                    source,
                                    f.employee(),
                                    lwd,
                                    lwd);
                            jdbc.update(
                                    "update workflow_requests set"
                                        + " status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval"
                                        + " '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=?"
                                        + " where id=?",
                                    lwd.plusDays(1),
                                    source);
                        });
        var corrected =
                sourceCorrections.correctCalendar(
                        new CorrectCalendarRequest(
                                date,
                                -1,
                                true,
                                PUBLIC_HOLIDAY,
                                "Synthetic company holiday",
                                "Synthetic retained-trace correction"),
                        OWNER);
        assertThat(corrected.corrections()).hasSize(2);
        var trace =
                previews.effective(f.employee(), new PreviewRequest(date, date.plusDays(1)), OWNER)
                        .days()
                        .getFirst();
        assertThat(trace.contexts()).contains("AFTER_APPROVED_LWD", "HOLIDAY", "SOURCE_CORRECTED");
        assertThat(trace.employment().approvedLastWorkingDate()).isEqualTo(lwd);
        assertThat(trace.candidates()).hasSize(1);
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", f.employee()))
                .isEqualTo(6);
        assertThat(
                        count(
                                "select count(*) from attendance_results where employee_id=?",
                                f.employee()))
                .isZero();
        long replacement = schedule(shiftId);
        addCycle(replacement, date, f.to());
        long sourceId =
                generated.shifts().stream()
                        .filter(s -> s.workDate().equals(date))
                        .findFirst()
                        .orElseThrow()
                        .id();
        assertThatThrownBy(
                        () ->
                                sourceCorrections.correct(
                                        f.employee(),
                                        new CorrectSourceRequest(
                                                date,
                                                1,
                                                List.of(sourceId),
                                                replacement,
                                                "Synthetic forbidden schedule change after LWD"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        count(
                                "select count(*) from schedule_source_corrections where"
                                        + " employee_id=? and work_date=?",
                                f.employee(),
                                date))
                .isEqualTo(1);
        ensurePolicy();
        clock.set(date.plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var correctionSource =
                corrected.corrections().stream()
                        .filter(c -> c.employeeId().equals(f.employee()))
                        .findFirst()
                        .orElseThrow();
        var recalculated =
                reconciliation.reconcile(
                        f.employee(),
                        date,
                        new ReconcileRequest(
                                correctionSource.id(), "Reconcile retained trace after LWD"),
                        OWNER);
        assertThat(recalculated.results())
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.requirement()).isEqualTo("NOT_REQUIRED");
                            assertThat(r.coveringReason()).isEqualTo("AFTER_APPROVED_LWD");
                            assertThat(r.normalWorkingSeconds()).isZero();
                        });
    }

    @Test
    void nextCycleCoverageContinuesGenerationAfterInitialRepairWindow() throws Exception {
        Fixture f = fixture(true);
        long periodCount = count("select count(*) from attendance_periods");
        generation.generate(f.employee(), request(f), OWNER);
        clock.set(f.to().minusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var nextRange = new GenerateRequest(f.to(), f.to().plusDays(7), "Synthetic next window");
        assertThatThrownBy(() -> generation.generate(f.employee(), nextRange, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        jdbc.queryForObject(
                                "select state from attendance_issues where id=?",
                                String.class,
                                f.issue()))
                .isEqualTo("RESOLVED");
        var input =
                new CoverageRequest(
                        f.schedule(),
                        f.to(),
                        f.to().plusDays(7),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic next coverage");
        long[] before = counts();
        assertThat(coverages.preview(input, OWNER).affectedAssignments())
                .singleElement()
                .satisfies(a -> assertThat(a.assignmentId()).isEqualTo(f.assignment()));
        assertThat(counts()).containsExactly(before);
        mvc.perform(
                        post("/api/attendance/cycle-coverages")
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(json.writeValueAsString(input)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inclusion.effectiveFrom").value(f.to().toString()));
        assertThat(generation.generate(f.employee(), nextRange, OWNER).shifts()).hasSize(6);
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", f.employee()))
                .isEqualTo(12);
        assertThat(
                        jdbc.queryForObject(
                                "select effective_to from attendance_cycle_schedules where"
                                        + " schedule_id=? and effective_from=?",
                                LocalDate.class,
                                f.schedule(),
                                f.from()))
                .isEqualTo(f.to());
        assertThat(count("select count(*) from attendance_periods")).isEqualTo(periodCount);
        assertThatThrownBy(() -> coverages.configure(input, OWNER))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void coverageUsesExplicitExistingCycleAndDoesNotResolveAssignmentIssue() {
        Fixture f = fixture(false);
        long support = schedule(shiftId);
        var cycle =
                cycles.create(
                        new CycleCreateRequest(
                                code(),
                                (short) 1,
                                null,
                                (short) 0,
                                f.from(),
                                f.to(),
                                List.of(new InclusionCreateRequest(support, f.from(), f.to())),
                                "Synthetic target cycle"),
                        OWNER);
        var configured =
                coverages.configure(
                        new CoverageRequest(
                                f.schedule(),
                                f.from(),
                                f.to(),
                                cycle.id(),
                                null,
                                "Synthetic explicit inclusion"),
                        OWNER);
        assertThat(configured.configuration().createsCycle()).isFalse();
        assertThat(configured.cycleId()).isEqualTo(cycle.id());
        assertThat(
                        jdbc.queryForObject(
                                "select state from attendance_issues where id=?",
                                String.class,
                                f.issue()))
                .isEqualTo("OPEN");
        assertThatThrownBy(() -> generation.generate(f.employee(), request(f), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        repairs.repair(
                                        new RepairRequest(
                                                f.issue(),
                                                f.to(),
                                                cycle.id(),
                                                null,
                                                "Synthetic explicit issue resolution"),
                                        OWNER)
                                .configuration()
                                .createsInclusion())
                .isFalse();
        assertThat(generation.generate(f.employee(), request(f), OWNER).shifts()).hasSize(6);
        assertThat(cycles.get(cycle.id(), OWNER).inclusions()).hasSize(2);
    }

    @Test
    void coverageRequiresIndependentPermissionAndChecksProtectedSharedImpact() {
        Fixture f = fixture(true);
        LocalDate from = f.to(), to = from.plusDays(7);
        long other = joined();
        assignments.create(
                other,
                new AssignmentCreateRequest(f.schedule(), from, "Synthetic shared assignment"),
                OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                from.plusDays(2),
                other);
        placement(other, "CEO", null, null, from.plusDays(2), from.plusDays(3));
        placement(other, "EMPLOYEE", departmentId, teamId, from.plusDays(3), null);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceCycleService.MANAGE_CYCLE);
        grant(actor, "ORGANIZATION", CycleConfigurationRepairService.REPAIR);
        var input =
                new CoverageRequest(
                        f.schedule(),
                        from,
                        to,
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic authorization");
        assertThatThrownBy(() -> coverages.preview(input, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", CycleCoverageService.CONFIGURE);
        assertThatThrownBy(() -> coverages.configure(input, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CycleCoverageService.CONFIGURE);
        assertThatThrownBy(() -> coverages.configure(input, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CycleCoverageService.PROTECTED);
        assertThat(coverages.configure(input, actor).configuration().affectedAssignments())
                .hasSize(2);
    }

    @Test
    void coveragePreviewDoesNotAuthorizeAWriteAfterRawEvidenceArrives() {
        Fixture f = fixture(true);
        var input = nextCoverage(f);
        coverages.preview(input, OWNER);
        jdbc.update(
                "insert into"
                    + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                    + " values (?,'MANUAL','CHECK_IN',?,?,'Synthetic new evidence',?)",
                f.employee(),
                input.from().atTime(7, 50).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime(),
                ownerId,
                code());
        long[] before = counts();
        assertThatThrownBy(() -> coverages.configure(input, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(counts()).containsExactly(before);
        assertThat(
                        count(
                                "select count(*) from attendance_cycles where code=?",
                                input.newCycle().code()))
                .isZero();
    }

    @Test
    void coverageCannotModifyOverlapOrASelectedCyclesOpenPeriod() {
        Fixture f = fixture(true);
        var overlap =
                new CoverageRequest(
                        f.schedule(),
                        f.to().minusDays(1),
                        f.to().plusDays(3),
                        null,
                        new NewCycle(code(), (short) 1, null, (short) 0),
                        "Synthetic overlap");
        assertThatThrownBy(() -> coverages.configure(overlap, OWNER))
                .isInstanceOf(ConflictException.class);
        long support = schedule(shiftId);
        var cycle =
                cycles.create(
                        new CycleCreateRequest(
                                code(),
                                (short) 1,
                                null,
                                (short) 0,
                                f.to(),
                                f.to().plusDays(7),
                                List.of(
                                        new InclusionCreateRequest(
                                                support, f.to(), f.to().plusDays(7))),
                                "Synthetic open period cycle"),
                        OWNER);
        jdbc.update(
                "insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values"
                        + " (?,?,?,?)",
                cycle.id(),
                f.to(),
                f.to().plusDays(6),
                ownerId);
        assertThatThrownBy(
                        () ->
                                coverages.configure(
                                        new CoverageRequest(
                                                f.schedule(),
                                                f.to(),
                                                f.to().plusDays(7),
                                                cycle.id(),
                                                null,
                                                "Synthetic period guard"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        count(
                                "select count(*) from attendance_cycle_schedules where"
                                        + " schedule_id=?",
                                f.schedule()))
                .isEqualTo(1);
    }

    @Test
    void deferredCoverageAuditFailureRollsBackCycleAndInclusion() {
        Fixture f = fixture(true);
        var input = nextCoverage(f);
        jdbc.execute(
                "create function test_coverage_audit_failure() returns trigger language plpgsql as"
                    + " $$ begin if NEW.action='ATTENDANCE_CYCLE_COVERAGE_CONFIGURED' then raise"
                    + " exception 'Synthetic coverage audit failure'; end if; return NEW; end $$");
        jdbc.execute(
                "create constraint trigger test_coverage_audit_failure after insert on audit_logs"
                        + " deferrable initially deferred for each row execute function"
                        + " test_coverage_audit_failure()");
        try {
            long[] before = counts();
            assertThatThrownBy(() -> coverages.configure(input, OWNER))
                    .hasStackTraceContaining("Synthetic coverage audit failure");
            assertThat(counts()).containsExactly(before);
            assertThat(
                            count(
                                    "select count(*) from attendance_cycles where code=?",
                                    input.newCycle().code()))
                    .isZero();
            assertThat(
                            count(
                                    "select count(*) from attendance_cycle_schedules where"
                                            + " schedule_id=?",
                                    f.schedule()))
                    .isEqualTo(1);
        } finally {
            jdbc.execute("drop trigger test_coverage_audit_failure on audit_logs");
            jdbc.execute("drop function test_coverage_audit_failure()");
        }
    }

    @Test
    void concurrentCoverageCommandsKeepOneInclusionAndAudit() throws Exception {
        Fixture f = fixture(true);
        var input = nextCoverage(f);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> operation =
                    () -> {
                        try {
                            coverages.configure(input, OWNER);
                            return true;
                        } catch (ConflictException conflict) {
                            return false;
                        }
                    };
            var first = pool.submit(operation);
            var second = pool.submit(operation);
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(
                            count(
                                    "select count(*) from attendance_cycle_schedules where"
                                            + " schedule_id=? and effective_from=?",
                                    f.schedule(),
                                    f.to()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from audit_logs where"
                                            + " action='ATTENDANCE_CYCLE_COVERAGE_CONFIGURED' and"
                                            + " after_data->'values'->>'scheduleId'=?",
                                    Long.toString(f.schedule())))
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void coverageOnCurrentDayRequiresAnUnstartedShift() {
        Fixture f = fixture(true);
        var input = nextCoverage(f);
        clock.set(input.from().atTime(8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(() -> coverages.configure(input, OWNER))
                .isInstanceOf(ConflictException.class);
        clock.set(input.from().atTime(7, 59).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThat(coverages.configure(input, OWNER).inclusion().effectiveFrom())
                .isEqualTo(input.from());
        assertThat(
                        generation
                                .generate(
                                        f.employee(),
                                        new GenerateRequest(
                                                input.from(),
                                                input.to(),
                                                "Synthetic current-day continuation"),
                                        OWNER)
                                .shifts())
                .hasSize(6);
    }

    private CoverageRequest nextCoverage(Fixture f) {
        return new CoverageRequest(
                f.schedule(),
                f.to(),
                f.to().plusDays(7),
                null,
                new NewCycle(code(), (short) 1, null, (short) 0),
                "Synthetic next coverage");
    }

    @Test
    void openAttendanceConsumersAreInvalidatedWithoutRewritingHistory() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long base = generated.shifts().getFirst().id();
        long match = matchedFixture(f.employee(), base, f.from());
        long result = attendanceResultFixture(base, 1, match);
        String oldResult =
                jdbc.queryForObject(
                        "select row_to_json(r)::text from attendance_results r where id=?",
                        String.class,
                        result);
        String oldMatch =
                jdbc.queryForObject(
                        "select row_to_json(m)::text from attendance_log_matches m where id=?",
                        String.class,
                        match);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var corrected =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Synthetic consumed-source correction"),
                        OWNER);
        assertThat(corrected.pendingCorrectionIssueIds()).hasSize(1);
        long issue = corrected.pendingCorrectionIssueIds().getFirst();
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " correction_id=? and issue_id=?",
                                corrected.id(),
                                issue))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "select row_to_json(r)::text from attendance_results r where id=?",
                                String.class,
                                result))
                .isEqualTo(oldResult);
        assertThat(
                        jdbc.queryForObject(
                                "select row_to_json(m)::text from attendance_log_matches m where"
                                        + " id=?",
                                String.class,
                                match))
                .isEqualTo(oldMatch);
        var effective =
                previews.effective(
                                f.employee(),
                                new PreviewRequest(f.from(), f.from().plusDays(1)),
                                OWNER)
                        .days()
                        .getFirst();
        assertThat(effective.pendingCorrectionIssueIds()).containsExactly(issue);
        assertThat(effective.diagnostics())
                .anySatisfy(d -> assertThat(d.code()).isEqualTo("PENDING_SOURCE_RECONCILIATION"));
        assertThatThrownBy(() -> attendanceResultFixture(base, 2, match))
                .hasStackTraceContaining("SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_issues set"
                                            + " state='RESOLVED',resolution='SOURCE_RESOLVED',resolution_reason='Synthetic"
                                            + " fake"
                                            + " reconciliation',resolved_by_id=?,resolved_at=CURRENT_TIMESTAMP"
                                            + " where id=?",
                                        ownerId,
                                        issue))
                .hasStackTraceContaining("SCHEDULE_SOURCE_RECONCILIATION_ENGINE_HOLD");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from schedule_source_invalidations where"
                                                + " correction_id=?",
                                        corrected.id()))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void correctionCapturesCurrentResultRevisionAndKeepsOldRevisions() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long first = attendanceResultFixture(base, 1, null),
                current = attendanceResultFixture(base, 2, null);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var corrected =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Synthetic current-result invalidation"),
                        OWNER);
        assertThat(
                        count(
                                "select count(*) from schedule_source_invalidations where"
                                        + " correction_id=? and result_id=?",
                                corrected.id(),
                                current))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from schedule_source_invalidations where"
                                        + " correction_id=? and result_id=?",
                                corrected.id(),
                                first))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from attendance_results where"
                                        + " scheduled_shift_id=?",
                                base))
                .isEqualTo(2);
    }

    @Test
    void calendarCorrectionRecordsReconciliationOnlyForImpactedConsumers() {
        Fixture f = fixture(true);
        long other = joined();
        assignments.create(
                other,
                new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic shared date"),
                OWNER);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        generation.generate(other, request(f), OWNER);
        long match = matchedFixture(f.employee(), base, f.from());
        var corrected =
                sourceCorrections.correctCalendar(
                        new CorrectCalendarRequest(
                                f.from(),
                                -1,
                                true,
                                PUBLIC_HOLIDAY,
                                "Synthetic used holiday",
                                "Synthetic shared reconciliation"),
                        OWNER);
        assertThat(corrected.corrections())
                .filteredOn(c -> c.employeeId().equals(f.employee()))
                .singleElement()
                .satisfies(c -> assertThat(c.pendingCorrectionIssueIds()).hasSize(1));
        assertThat(corrected.corrections())
                .filteredOn(c -> c.employeeId().equals(other))
                .singleElement()
                .satisfies(c -> assertThat(c.pendingCorrectionIssueIds()).isEmpty());
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " employee_id=? and match_id=?",
                                f.employee(),
                                match))
                .isEqualTo(1);
        assertThat(count("select count(*) from attendance_log_matches where id=?", match))
                .isEqualTo(1);
    }

    @Test
    void deferredSourceAuditFailureRollsBackInvalidationAndBlockingIssue() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        matchedFixture(f.employee(), base, f.from());
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        jdbc.execute(
                "create function test_invalidation_audit_failure() returns trigger language plpgsql"
                    + " as $$ begin if NEW.action='SCHEDULE_SOURCE_CORRECTED' then raise exception"
                    + " 'Synthetic invalidation audit failure'; end if; return NEW; end $$");
        jdbc.execute(
                "create constraint trigger test_invalidation_audit_failure after insert on"
                        + " audit_logs deferrable initially deferred for each row execute function"
                        + " test_invalidation_audit_failure()");
        try {
            long[] before = counts();
            long invalidations = count("select count(*) from schedule_source_invalidations"),
                    snapshots = count("select count(*) from schedule_source_corrections");
            assertThatThrownBy(
                            () ->
                                    sourceCorrections.correct(
                                            f.employee(),
                                            new CorrectSourceRequest(
                                                    f.from(),
                                                    0,
                                                    List.of(base),
                                                    replacement,
                                                    "Synthetic atomic invalidation"),
                                            OWNER))
                    .hasStackTraceContaining("Synthetic invalidation audit failure");
            assertThat(counts()).containsExactly(before);
            assertThat(count("select count(*) from schedule_source_invalidations"))
                    .isEqualTo(invalidations);
            assertThat(count("select count(*) from schedule_source_corrections"))
                    .isEqualTo(snapshots);
        } finally {
            jdbc.execute("drop trigger test_invalidation_audit_failure on audit_logs");
            jdbc.execute("drop function test_invalidation_audit_failure()");
        }
    }

    @Test
    void consumerMatchCommittedDuringObservedWaitIsCapturedByCorrection() throws Exception {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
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
                                                        long match =
                                                                matchedFixture(
                                                                        f.employee(),
                                                                        base,
                                                                        f.from());
                                                        ready.countDown();
                                                        awaitRelease(release);
                                                        return match;
                                                    }));
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            var correction =
                    pool.submit(
                            () ->
                                    sourceCorrections.correct(
                                            f.employee(),
                                            new CorrectSourceRequest(
                                                    f.from(),
                                                    0,
                                                    List.of(base),
                                                    replacement,
                                                    "Synthetic matching-source race"),
                                            OWNER));
            assertBlockedBy(pid.get());
            release.countDown();
            long match = consumer.get(15, TimeUnit.SECONDS);
            var corrected = correction.get(15, TimeUnit.SECONDS);
            assertThat(corrected.pendingCorrectionIssueIds()).hasSize(1);
            assertThat(
                            count(
                                    "select count(*) from schedule_source_invalidations where"
                                            + " correction_id=? and match_id=?",
                                    corrected.id(),
                                    match))
                    .isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /** Schema-valid source fixtures; these helpers do not implement matching/calculation. */
    private long matchedFixture(long employee, long shift, LocalDate date) {
        long log =
                id(
                        "insert into"
                            + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                            + " values (?,'MANUAL','CHECK_IN',?,?,'Synthetic source match',?)"
                            + " returning id",
                        employee,
                        date.atTime(8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime(),
                        ownerId,
                        code());
        return id(
                "insert into"
                    + " attendance_log_matches(log_id,employee_id,event_type,event_at,match_revision,match_status,scheduled_shift_id,actor_id)"
                    + " select id,employee_id,event_type,event_at,1,'MATCHED',?,? from"
                    + " attendance_logs where id=? returning id",
                shift,
                ownerId,
                log);
    }

    private long attendanceResultFixture(long shift, int revision, Long match) {
        List<Long> policies =
                jdbc.queryForList(
                        "select id from attendance_policy_versions order by id", Long.class);
        long policy =
                policies.isEmpty()
                        ? id(
                                "insert into"
                                    + " attendance_policy_versions(revision_no,missing_cutoff_days,effective_from,approved_by_id,approved_at)"
                                    + " values (1,3,DATE '2020-01-01',?,CURRENT_TIMESTAMP)"
                                    + " returning id",
                                ownerId)
                        : policies.getFirst();
        return id(
                """
insert into attendance_results(scheduled_shift_id,employee_id,work_date,slot,schedule_id,is_holiday,revision_no,policy_id,
    requirement,completion,presence,effective_in_match_id,effective_check_in,late_minutes,early_leave_minutes,
    late_violation,early_leave_violation,normal_working_minutes,calculated_by_id)
select id,employee_id,work_date,slot,schedule_id,is_holiday,?,?, 'REQUIRED',?,?,cast(? as bigint),
    (select event_at from attendance_log_matches where id=cast(? as bigint)),0,0,false,false,0,?
from scheduled_shifts where id=? returning id
""",
                revision,
                policy,
                match == null ? "NO_ATTENDANCE" : "INCOMPLETE",
                match == null ? "ABSENT" : "INCOMPLETE",
                match,
                match,
                ownerId,
                shift);
    }

    @Test
    void correctionHistoryIncludesEveryRevisionAndPendingLineageWithoutWrites() throws Exception {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long match = matchedFixture(f.employee(), base, f.from());
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var first =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Synthetic first history reason"),
                        OWNER);
        long off =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(),
                                        "Synthetic off history",
                                        List.of(),
                                        "Synthetic off history"),
                                OWNER)
                        .id();
        addCycle(off, f.from(), f.to());
        var second =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 1, List.of(base), off, "Synthetic second history reason"),
                        OWNER);
        long[] before = counts();
        long invalidations = count("select count(*) from schedule_source_invalidations");
        var history =
                sourceHistory.history(f.employee(), new PreviewRequest(f.from(), f.to()), OWNER);
        assertThat(history).hasSize(2);
        assertThat(history.getFirst().id()).isEqualTo(first.id());
        assertThat(history.getFirst().previousRevisionNo()).isNull();
        assertThat(history.getFirst().reason()).isEqualTo("Synthetic first history reason");
        assertThat(history.getFirst().slots()).hasSize(1);
        assertThat(history.getFirst().invalidations())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.matchId()).isEqualTo(match);
                            assertThat(i.issueState()).isEqualTo("OPEN");
                            assertThat(i.blocking()).isTrue();
                        });
        assertThat(history.getLast().id()).isEqualTo(second.id());
        assertThat(history.getLast().previousRevisionNo()).isEqualTo(1);
        assertThat(history.getLast().slots()).isEmpty();
        assertThat(history.getLast().createdById()).isEqualTo(ownerId);
        assertThat(history.getLast().createdAt()).isNotNull();
        mvc.perform(
                        get("/api/attendance/employees/"
                                        + f.employee()
                                        + "/scheduled-shifts/corrections")
                                .with(user(OWNER))
                                .param("from", f.from().toString())
                                .param("to", f.to().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].previousRevisionNo").value(1))
                .andExpect(jsonPath("$[0].invalidations[0].matchId").value(match));
        assertThat(counts()).containsExactly(before);
        assertThat(count("select count(*) from schedule_source_invalidations"))
                .isEqualTo(invalidations);
    }

    @Test
    void correctionHistoryRequiresHistoricalPermissionAndWholeRangeProtectedAccess() {
        Fixture f = fixture(true);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                f.from().plusDays(2),
                f.employee());
        placement(f.employee(), "CEO", null, null, f.from().plusDays(2), f.from().plusDays(3));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, f.from().plusDays(3), null);
        String actor = member();
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW);
        var range = new PreviewRequest(f.from(), f.to());
        assertThatThrownBy(() -> sourceHistory.history(f.employee(), range, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", ScheduledShiftPreviewService.VIEW_SOURCE);
        assertThatThrownBy(() -> sourceHistory.history(f.employee(), range, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.VIEW_SOURCE);
        assertThatThrownBy(() -> sourceHistory.history(f.employee(), range, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.VIEW_SOURCE_PROTECTED);
        assertThat(sourceHistory.history(f.employee(), range, actor)).isEmpty();
    }

    @Test
    void correctedShiftIsReallyRematchedAndCalculatedBeforeSourceIssuesResolve() throws Exception {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long base = generated.shifts().getFirst().id();
        long oldMatch = matchedFixture(f.employee(), base, f.from());
        long oldResult = attendanceResultFixture(base, 1, oldMatch);
        long oldIncomplete =
                id(
                        "insert into"
                            + " attendance_issues(employee_id,scheduled_shift_id,result_id,code,blocking,details,created_by_id)"
                            + " values (?,?,?,'INCOMPLETE',true,'Old calculated exception',?)"
                            + " returning id",
                        f.employee(),
                        base,
                        oldResult,
                        ownerId);
        long log =
                jdbc.queryForObject(
                        "select log_id from attendance_log_matches where id=?",
                        Long.class,
                        oldMatch);
        jdbc.update(
                "insert into"
                    + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                    + " values (?,1,?,false,?,'Corrected input')",
                log,
                at(f.from(), 8, 20, 30),
                ownerId);
        raw(f.employee(), f.from(), "CHECK_IN", 8, 25, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        long lastOut = raw(f.employee(), f.from(), "CHECK_OUT", 12, 10, 0);
        var shift =
                catalogs.createShift(
                        new ShiftCreateRequest(
                                code(),
                                "Corrected historical shift",
                                MORNING_SHIFT,
                                LocalDate.of(2020, 1, 1),
                                null,
                                LocalTime.of(8, 15),
                                LocalTime.of(12, 15),
                                LocalTime.of(7, 30),
                                LocalTime.of(9, 0),
                                LocalTime.of(11, 30),
                                LocalTime.of(13, 0),
                                (short) 5,
                                (short) 5,
                                "Historical correction"),
                        OWNER);
        long replacement = schedule(shift.id());
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correct applied shift"),
                        OWNER);
        assertThat(correction.pendingCorrectionIssueIds()).hasSize(1);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var run =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "Recalculate corrected sources"),
                        OWNER);
        assertThat(run.current()).isTrue();
        assertThat(run.resolvedSourceIssueIds())
                .containsAll(correction.pendingCorrectionIssueIds())
                .contains(oldIncomplete);
        assertThat(run.blockingIssueIds()).isEmpty();
        assertThat(run.results()).hasSize(1);
        var result = run.results().getFirst();
        assertThat(result.presence()).isEqualTo("ATTENDED");
        assertThat(result.inLogId()).isEqualTo(log);
        assertThat(result.outLogId()).isEqualTo(lastOut);
        assertThat(result.lateSeconds()).isEqualByComparingTo("330");
        assertThat(result.earlyLeaveSeconds()).isEqualByComparingTo("300");
        assertThat(result.lateViolation()).isTrue();
        assertThat(result.earlyLeaveViolation()).isFalse();
        assertThat(result.normalWorkingSeconds()).isEqualByComparingTo("13770");
        assertThat(count("select count(*) from attendance_results where id=?", oldResult))
                .isEqualTo(1);
        assertThat(count("select count(*) from attendance_log_matches where id=?", oldMatch))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " employee_id=? and work_date=?",
                                f.employee(),
                                f.from()))
                .isZero();
        assertThat(
                        reconciliation
                                .reconcile(
                                        f.employee(),
                                        f.from(),
                                        new ReconcileRequest(correction.id(), "Retry"),
                                        OWNER)
                                .id())
                .isEqualTo(run.id());
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='SCHEDULE_SOURCE_RECONCILED' and entity_id=?",
                                run.id()))
                .isEqualTo(1);
        mvc.perform(
                        get("/api/attendance/employees/"
                                        + f.employee()
                                        + "/scheduled-shifts/corrections/reconciliation")
                                .param("workDate", f.from().toString())
                                .with(user(OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current").value(true));
    }

    @Test
    void reconciliationReplacesIncompleteIssuesAndNeverReusesAStaleOrVoidedInput() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long base = generated.shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Change materialized schedule"),
                        OWNER);
        long in = raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var input = new ReconcileRequest(correction.id(), "Reconcile");
        var first = reconciliation.reconcile(f.employee(), f.from(), input, OWNER);
        assertThat(first.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(first.blockingIssueIds()).hasSize(1);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), OWNER))
                .isInstanceOf(ConflictException.class);
        var second = reconciliation.reconcile(f.employee(), f.from(), input, OWNER);
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(second.results().getFirst().presence()).isEqualTo("ATTENDED");
        assertThat(second.blockingIssueIds()).isEmpty();
        assertThat(second.resolvedSourceIssueIds())
                .containsExactlyElementsOf(first.blockingIssueIds());
        jdbc.update(
                "insert into"
                    + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                    + " values (?,1,?,true,?,'Void evidence')",
                in,
                at(f.from(), 8, 0, 0),
                ownerId);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), OWNER))
                .isInstanceOf(ConflictException.class);
        var third = reconciliation.reconcile(f.employee(), f.from(), input, OWNER);
        assertThat(third.matches())
                .anySatisfy(
                        m -> {
                            assertThat(m.logId()).isEqualTo(in);
                            assertThat(m.status()).isEqualTo("VOIDED");
                        });
        assertThat(third.results().getFirst().inLogId()).isNull();
        assertThat(third.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(third.results().getFirst().normalWorkingSeconds()).isZero();
        assertThat(third.blockingIssueIds()).hasSize(1);
    }

    @Test
    void correctedOffDayKeepsLogsAsUnscheduledInsteadOfNormalWork() {
        Fixture f = fixture(true);
        var generated = generation.generate(f.employee(), request(f), OWNER);
        long base = generated.shifts().getFirst().id();
        long off =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(),
                                        "Off day",
                                        List.of(),
                                        "Historical pattern correction"),
                                OWNER)
                        .id();
        addCycle(off, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), off, "Correct to off day"),
                        OWNER);
        long log = raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var run =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "Reconcile off day"),
                        OWNER);
        assertThat(run.results()).isEmpty();
        assertThat(run.matches())
                .singleElement()
                .satisfies(
                        m -> {
                            assertThat(m.logId()).isEqualTo(log);
                            assertThat(m.status()).isEqualTo("UNSCHEDULED_ATTENDANCE");
                        });
        assertThat(run.blockingIssueIds()).hasSize(1);
        assertThatThrownBy(() -> attendanceResultFixture(base, 1, null))
                .hasStackTraceContaining("SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD");
    }

    @Test
    void reconciliationAuditFailureRollsBackRunResultsAndSourceIssueResolution() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        matchedFixture(f.employee(), base, f.from());
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        jdbc.execute(
                "create function test_reconciliation_audit_failure() returns trigger language"
                    + " plpgsql as $$ begin if NEW.action='SCHEDULE_SOURCE_RECONCILED' then raise"
                    + " exception 'Synthetic reconciliation rollback'; end if; return NEW; end $$");
        jdbc.execute(
                "create constraint trigger test_reconciliation_audit_failure after insert on"
                        + " audit_logs deferrable initially deferred for each row execute function"
                        + " test_reconciliation_audit_failure()");
        try {
            assertThatThrownBy(
                            () ->
                                    reconciliation.reconcile(
                                            f.employee(),
                                            f.from(),
                                            new ReconcileRequest(correction.id(), "Must roll back"),
                                            OWNER))
                    .hasStackTraceContaining("Synthetic reconciliation rollback");
            assertThat(
                            count(
                                    "select count(*) from schedule_source_reconciliations where"
                                            + " correction_id=?",
                                    correction.id()))
                    .isZero();
            assertThat(
                            count(
                                    "select count(*) from pending_schedule_source_reconciliation"
                                            + " where correction_id=?",
                                    correction.id()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from"
                                            + " schedule_source_reconciliation_resolutions where"
                                            + " issue_id=?",
                                    correction.pendingCorrectionIssueIds().getFirst()))
                    .isZero();
        } finally {
            jdbc.execute("drop trigger test_reconciliation_audit_failure on audit_logs");
            jdbc.execute("drop function test_reconciliation_audit_failure()");
        }
    }

    @Test
    void reconciliationRejectsFutureSourceStaleRequestsAndUnrelatedGrants() throws Exception {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        var input = new ReconcileRequest(correction.id(), "Reconcile");
        assertThatThrownBy(() -> reconciliation.reconcile(f.employee(), f.from(), input, OWNER))
                .isInstanceOf(ConflictException.class);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(
                        () ->
                                reconciliation.reconcile(
                                        f.employee(),
                                        f.from(),
                                        new ReconcileRequest(correction.id() + 100000, "Stale"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        String actor = member();
        grant(actor, "ORGANIZATION", ScheduleSourceCorrectionService.CORRECT);
        assertThatThrownBy(() -> reconciliation.reconcile(f.employee(), f.from(), input, actor))
                .isInstanceOf(AccessDeniedException.class);
        String path =
                "/api/attendance/employees/"
                        + f.employee()
                        + "/scheduled-shifts/corrections/reconcile";
        mvc.perform(
                        post(path)
                                .param("workDate", f.from().toString())
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(
                                        "{\"expectedCorrectionId\":"
                                                + correction.id()
                                                + ",\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        assertThat(
                        count(
                                "select count(*) from schedule_source_reconciliations where"
                                        + " correction_id=?",
                                correction.id()))
                .isZero();
    }

    private java.sql.Timestamp at(LocalDate date, int hour, int minute, int second) {
        return java.sql.Timestamp.from(
                date.atTime(hour, minute, second)
                        .atZone(ZoneId.of("Asia/Ho_Chi_Minh"))
                        .toInstant());
    }

    @Test
    void reconciliationCapturesRawEvidenceCommittedDuringObservedAuthorityWait() throws Exception {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger pid = new AtomicInteger();
        try {
            var writer =
                    pool.submit(
                            () ->
                                    tx().execute(
                                                    s -> {
                                                        pid.set(
                                                                jdbc.queryForObject(
                                                                        "select pg_backend_pid()",
                                                                        Integer.class));
                                                        long log =
                                                                raw(
                                                                        f.employee(),
                                                                        f.from(),
                                                                        "CHECK_IN",
                                                                        8,
                                                                        0,
                                                                        0);
                                                        ready.countDown();
                                                        awaitRelease(release);
                                                        return log;
                                                    }));
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            var calculating =
                    pool.submit(
                            () ->
                                    reconciliation.reconcile(
                                            f.employee(),
                                            f.from(),
                                            new ReconcileRequest(
                                                    correction.id(), "Observed input wait"),
                                            OWNER));
            assertBlockedBy(pid.get());
            release.countDown();
            long log = writer.get(15, TimeUnit.SECONDS);
            assertThat(calculating.get(15, TimeUnit.SECONDS).results().getFirst().inLogId())
                    .isEqualTo(log);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void rawEvidenceAfterCommittedReconciliationInvalidatesCurrentAndHistoryIsRetained()
            throws Exception {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger pid = new AtomicInteger();
        var input = new ReconcileRequest(correction.id(), "Observed calculation wait");
        try {
            var calculating =
                    pool.submit(
                            () ->
                                    tx().execute(
                                                    s -> {
                                                        pid.set(
                                                                jdbc.queryForObject(
                                                                        "select pg_backend_pid()",
                                                                        Integer.class));
                                                        var run =
                                                                reconciliation.reconcile(
                                                                        f.employee(),
                                                                        f.from(),
                                                                        input,
                                                                        OWNER);
                                                        ready.countDown();
                                                        awaitRelease(release);
                                                        return run;
                                                    }));
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            var writer = pool.submit(() -> raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0));
            assertBlockedBy(pid.get());
            release.countDown();
            var first = calculating.get(15, TimeUnit.SECONDS);
            writer.get(15, TimeUnit.SECONDS);
            assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), OWNER))
                    .isInstanceOf(ConflictException.class);
            var second = reconciliation.reconcile(f.employee(), f.from(), input, OWNER);
            assertThat(second.results().getFirst().presence()).isEqualTo("ATTENDED");
            var history =
                    reconciliation.history(f.employee(), f.from(), f.from().plusDays(1), OWNER);
            assertThat(history).hasSize(2);
            assertThat(history.getFirst().id()).isEqualTo(first.id());
            assertThat(history.getFirst().current()).isFalse();
            assertThat(history.getLast().id()).isEqualTo(second.id());
            assertThat(history.getLast().current()).isTrue();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void incompleteReconciliationCannotCommitOrBeExtendedAfterCommit() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        Long policy =
                jdbc.queryForObject(
                        "select id from attendance_policy_versions order by id limit 1",
                        Long.class);
        assertThatThrownBy(
                        () ->
                                tx().execute(
                                                s -> {
                                                    jdbc.update(
                                                            "insert into"
                                                                + " schedule_source_reconciliations(correction_id,employee_id,work_date,revision_no,policy_id,input_key,match_count,result_count,reason,actor_id)"
                                                                + " values"
                                                                + " (?,?,?,1,?,schedule_reconciliation_input_key(?),0,1,'Incomplete"
                                                                + " snapshot',?)",
                                                            correction.id(),
                                                            f.employee(),
                                                            f.from(),
                                                            policy,
                                                            correction.id(),
                                                            ownerId);
                                                    return null;
                                                }))
                .hasStackTraceContaining("SCHEDULE_RECONCILIATION_INCOMPLETE_OR_STALE");
        assertThat(
                        count(
                                "select count(*) from schedule_source_reconciliations where"
                                        + " correction_id=?",
                                correction.id()))
                .isZero();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var run =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "Complete snapshot"),
                        OWNER);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update schedule_source_reconciliation_results set"
                                                + " late_seconds=1 where run_id=?",
                                        run.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from schedule_source_reconciliations where id=?",
                                        run.id()))
                .isInstanceOf(RuntimeException.class);
    }

    private long raw(long employee, LocalDate date, String type, int hour, int minute, int second) {
        return id(
                "insert into"
                    + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                    + " values (?,'MANUAL',?,?,?,'Synthetic raw evidence',?) returning id",
                employee,
                type,
                at(date, hour, minute, second),
                ownerId,
                code());
    }

    @Test
    void prospectivePolicyRevisionPreservesCurrentHistoricalReconciliation() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Policy source regression"),
                        OWNER);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var result =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "Policy source regression"),
                        OWNER);
        long policy =
                id("select policy_id from schedule_source_reconciliations where id=?", result.id());
        String inputKey =
                jdbc.queryForObject(
                        "select input_key from schedule_source_reconciliations where id=?",
                        String.class,
                        result.id());
        Fixture normal = calculationFixture();
        var normalRun = calculate(normal);
        String normalKey =
                jdbc.queryForObject(
                        "select input_key from attendance_calculation_runs where id=?",
                        String.class,
                        normalRun.id());

        clock.set(f.from().minusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(
                        () ->
                                attendancePolicies.revise(
                                        policy,
                                        new com.peoplebase.api.attendance.dto.AttendancePolicyDtos
                                                .PolicyWriteRequest(
                                                (short) 5, f.from(), null, "Consumed date"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        jdbc.queryForObject(
                                "select effective_to from attendance_policy_versions where id=?",
                                LocalDate.class,
                                policy))
                .isNull();

        var next =
                attendancePolicies.revise(
                        policy,
                        new com.peoplebase.api.attendance.dto.AttendancePolicyDtos
                                .PolicyWriteRequest(
                                (short) 5, LocalDate.of(9000, 1, 1), null, "Prospective policy"),
                        OWNER);
        assertThat(next.revisionNo()).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "select attendance_calculation_input_key(?,cast(? as"
                                        + " date),'Asia/Ho_Chi_Minh')",
                                String.class,
                                normal.employee(),
                                normal.from()))
                .isEqualTo(normalKey);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                normalRun.id()))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "select schedule_reconciliation_input_key(?)",
                                String.class,
                                correction.id()))
                .isEqualTo(inputKey);
        assertThat(reconciliation.current(f.employee(), f.from(), OWNER).id())
                .isEqualTo(result.id());
        assertThat(reconciliation.history(f.employee(), f.from(), f.from().plusDays(1), OWNER))
                .anyMatch(r -> r.id().equals(result.id()));
    }

    @Test
    void baseCalculationSelectsEarliestInLatestOutAndPreservesFractionalMinutes() {
        Fixture f = calculationFixture();
        long in = raw(f.employee(), f.from(), "CHECK_IN", 8, 5, 30);
        raw(f.employee(), f.from(), "CHECK_IN", 8, 10, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 11, 50, 0);
        long out = raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        var result = calculate(f);
        assertThat(result.sourceType()).isEqualTo("BASE");
        assertThat(result.current()).isTrue();
        assertThat(result.matches()).hasSize(4);
        var slot = result.results().getFirst();
        assertThat(slot.inLogId()).isEqualTo(in);
        assertThat(slot.outLogId()).isEqualTo(out);
        assertThat(slot.lateSeconds()).isEqualByComparingTo("330");
        assertThat(slot.normalWorkingSeconds()).isEqualByComparingTo("14070");
        assertThat(slot.lateViolation()).isTrue();
        assertThat(slot.presence()).isEqualTo("ATTENDED");
        assertThat(
                        count(
                                "select count(*) from attendance_results where employee_id=?",
                                f.employee()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from audit_logs where"
                                        + " action='ATTENDANCE_CALCULATED' and entity_id=?",
                                result.id()))
                .isEqualTo(1);
        assertThat(calculate(f).id()).isEqualTo(result.id());
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isEqualTo(1);
    }

    @Test
    void baseIncompleteRecalculationResolvesOldIssueAndKeepsBothVersions() {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        var first = calculate(f);
        assertThat(first.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(first.blockingIssueIds()).hasSize(1);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                first.id()))
                .isZero();
        var second = calculate(f);
        assertThat(second.revisionNo()).isEqualTo(2);
        assertThat(second.results().getFirst().presence()).isEqualTo("ATTENDED");
        assertThat(second.blockingIssueIds()).isEmpty();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id"
                                        + " in (?,?)",
                                first.id(),
                                second.id()))
                .isEqualTo(2);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_resolutions where"
                                        + " issue_id=? and run_id=?",
                                first.blockingIssueIds().getFirst(),
                                second.id()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from attendance_issues where id=? and"
                                        + " state='RESOLVED'",
                                first.blockingIssueIds().getFirst()))
                .isEqualTo(1);
    }

    @Test
    void absenceRequiresAFinishedShiftAndPendingDoesNotPublishAResult() {
        Fixture f = calculationFixture();
        clock.set(at(f.from(), 9, 0, 0).toInstant());
        var pending = calculate(f);
        assertThat(pending.status()).isEqualTo("PENDING_SHIFT_END");
        assertThat(pending.id()).isNull();
        assertThat(pending.results()).isEmpty();
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isZero();
        clock.set(at(f.from(), 12, 0, 0).toInstant());
        assertThat(calculate(f).results().getFirst().presence()).isEqualTo("ABSENT");
    }

    @Test
    void pendingCalculationMatchesActualLogWithoutClaimingAbsence() {
        Fixture f = calculationFixture();
        long log = raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        clock.set(at(f.from(), 9, 0, 0).toInstant());
        var pending = calculate(f);
        assertThat(pending.matches()).extracting(Match::logId).containsExactly(log);
        assertThat(pending.matches().getFirst().status()).isEqualTo("MATCHED");
        assertThat(pending.results()).isEmpty();
        assertThat(count("select count(*) from attendance_logs where id=?", log)).isEqualTo(1);
    }

    @Test
    void unmatchedLogDoesNotCreateFalseAttendanceAndSundayRemainsUnscheduled() {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 7, 0, 0);
        var result = calculate(f);
        assertThat(result.matches().getFirst().status()).isEqualTo("UNMATCHED");
        assertThat(result.results().getFirst().presence()).isEqualTo("ABSENT");
        assertThat(result.blockingIssueIds()).hasSize(1);
        LocalDate sunday = f.from().plusDays(6);
        raw(f.employee(), sunday, "CHECK_IN", 8, 0, 0);
        clock.set(at(sunday.plusDays(1), 0, 0, 0).toInstant());
        var off =
                calculations.calculate(
                        f.employee(), new CalculateRequest(sunday, "Off-day evidence"), OWNER);
        assertThat(off.matches().getFirst().status()).isEqualTo("UNSCHEDULED_ATTENDANCE");
        assertThat(off.results()).isEmpty();
        assertThat(off.blockingIssueIds()).hasSize(1);
    }

    @Test
    void holidayHasNoObligationAndActualLogsRemainUnscheduledEvidence() {
        Fixture f = fixture(true);
        calendars.create(
                new CreateCalendarDayRequest(
                        f.from(), PUBLIC_HOLIDAY, "Synthetic holiday", "Holiday calculation"),
                OWNER);
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        clock.set(at(f.from().plusDays(1), 0, 0, 0).toInstant());
        var result = calculate(f);
        assertThat(result.results().getFirst().presence()).isEqualTo("NOT_REQUIRED");
        assertThat(result.results().getFirst().normalWorkingSeconds()).isEqualByComparingTo("0");
        assertThat(result.matches().getFirst().status()).isEqualTo("UNSCHEDULED_ATTENDANCE");
    }

    @Test
    void latestVoidedManualRevisionNeverFallsBackToRawInput() {
        Fixture f = calculationFixture();
        long in = raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        var first = calculate(f);
        jdbc.update(
                "insert into"
                    + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                    + " values (?,1,?,true,?,'Voided fixture')",
                in,
                at(f.from(), 8, 0, 0),
                ownerId);
        var second = calculate(f);
        assertThat(second.matches())
                .anyMatch(
                        m ->
                                m.logId().equals(in)
                                        && m.status().equals("VOIDED")
                                        && m.logRevisionId() != null);
        assertThat(second.results().getFirst().inLogId()).isNull();
        assertThat(second.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                        + " and presence='ATTENDED'",
                                first.id()))
                .isEqualTo(1);
    }

    @Test
    void movedManualEvidenceStaysInOldDayLineageAndIsCalculatedOnNewDay() {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        long out = raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        var first = calculate(f);
        LocalDate next = f.from().plusDays(1);
        jdbc.update(
                "insert into"
                    + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                    + " values (?,1,?,false,?,'Moved fixture')",
                out,
                at(next, 12, 0, 0),
                ownerId);
        clock.set(at(next.plusDays(1), 0, 0, 0).toInstant());
        var old = calculate(f);
        var newer =
                calculations.calculate(
                        f.employee(),
                        new CalculateRequest(next, "Moved input recalculation"),
                        OWNER);
        assertThat(old.matches())
                .anyMatch(m -> m.logId().equals(out) && m.status().equals("OUT_OF_DAY"));
        assertThat(old.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(newer.results().getFirst().outLogId()).isEqualTo(out);
        assertThat(newer.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_matches where"
                                        + " run_id=?",
                                first.id()))
                .isEqualTo(2);
    }

    @Test
    void baseCalculationIsInvalidatedByCorrectionAndOnlyRealReconciliationResolvesIssues() {
        Fixture f = fixture(true);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        clock.set(at(f.from().plusDays(1), 0, 0, 0).toInstant());
        var first = calculate(f);
        long base =
                id(
                        "select id from scheduled_shifts where employee_id=? and work_date=?",
                        f.employee(),
                        f.from());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Correct calculated base source"),
                        OWNER);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                first.id()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from schedule_source_invalidations where"
                                        + " calculation_run_id=?",
                                first.id()))
                .isEqualTo(1);
        var corrected = calculate(f);
        assertThat(corrected.sourceType()).isEqualTo("CORRECTED");
        assertThat(corrected.sourceCorrectionId()).isEqualTo(correction.id());
        assertThat(
                        count(
                                "select count(*) from attendance_issues where id=? and"
                                        + " state='RESOLVED'",
                                first.blockingIssueIds().getFirst()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " employee_id=?",
                                f.employee()))
                .isZero();
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        assertThat(calculate(f).results().getFirst().presence()).isEqualTo("ATTENDED");
    }

    @Test
    void selfCalculationDoesNotNeedOrganizationOrScheduleReaderGrantAndCannotTargetCoworker()
            throws Exception {
        Fixture f = calculationFixture();
        String actor = calculationActor(f.employee());
        grant(actor, "SELF", AttendanceCalculationService.CALCULATE);
        assertThat(
                        calculations
                                .calculate(
                                        f.employee(),
                                        new CalculateRequest(f.from(), "Self calculation"),
                                        actor)
                                .id())
                .isNotNull();
        Fixture other = calculationFixture();
        assertThatThrownBy(
                        () ->
                                calculations.calculate(
                                        other.employee(),
                                        new CalculateRequest(other.from(), "Wrong self scope"),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        mvc.perform(
                        get(
                                        "/api/attendance/employees/{id}/scheduled-shifts/effective",
                                        f.employee())
                                .with(user(actor))
                                .param("from", f.from().toString())
                                .param("to", f.to().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void correctedCalculationHonorsSelfGrantWithoutExpandingLegacyReconciliationGrant()
            throws Exception {
        Fixture f = fixture(true);
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        clock.set(at(f.from().plusDays(1), 0, 0, 0).toInstant());
        long base =
                id(
                        "select id from scheduled_shifts where employee_id=? and work_date=?",
                        f.employee(),
                        f.from());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Scoped correction calculation"),
                        OWNER);
        String actor = calculationActor(f.employee());
        grant(actor, "SELF", AttendanceCalculationService.CALCULATE);
        assertThat(
                        calculations
                                .calculate(
                                        f.employee(),
                                        new CalculateRequest(
                                                f.from(), "Scoped corrected calculation"),
                                        actor)
                                .sourceType())
                .isEqualTo("CORRECTED");
        mvc.perform(
                        post(
                                        "/api/attendance/employees/{id}/scheduled-shifts/corrections/reconcile",
                                        f.employee())
                                .with(user(actor))
                                .param("workDate", f.from().toString())
                                .contentType("application/json")
                                .content(
                                        json.writeValueAsString(
                                                new ReconcileRequest(
                                                        correction.id(), "No legacy grant"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void pendingCorrectedShiftKeepsSourceIssuesOpenAndDoesNotPublishAbsence() {
        Fixture f = fixture(true);
        var extended =
                catalogs.createShift(
                        new ShiftCreateRequest(
                                code(),
                                "Extended fixture",
                                MORNING_SHIFT,
                                LocalDate.of(2020, 1, 1),
                                null,
                                LocalTime.of(8, 0),
                                LocalTime.of(13, 0),
                                LocalTime.of(7, 30),
                                LocalTime.of(8, 30),
                                LocalTime.of(12, 30),
                                LocalTime.of(13, 30),
                                (short) 0,
                                (short) 0,
                                "Correction pending fixture"),
                        OWNER);
        long replacement = schedule(extended.id());
        addCycle(replacement, f.from(), f.to());
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        clock.set(at(f.from(), 12, 15, 0).toInstant());
        var first = calculate(f);
        long base =
                id(
                        "select id from scheduled_shifts where employee_id=? and work_date=?",
                        f.employee(),
                        f.from());
        sourceCorrections.correct(
                f.employee(),
                new CorrectSourceRequest(
                        f.from(), 0, List.of(base), replacement, "Changed end time"),
                OWNER);
        var pending = calculate(f);
        assertThat(pending.sourceType()).isEqualTo("CORRECTED");
        assertThat(pending.status()).isEqualTo("PENDING_SHIFT_END");
        assertThat(pending.results()).isEmpty();
        assertThat(pending.blockingIssueIds()).hasSize(1);
        assertThat(
                        count(
                                "select count(*) from current_attendance_calculations where id=?",
                                first.id()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from schedule_source_reconciliations where"
                                        + " employee_id=?",
                                f.employee()))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from pending_schedule_source_reconciliation where"
                                        + " employee_id=?",
                                f.employee()))
                .isEqualTo(1);
    }

    @Test
    void calculationPermissionAndScopeCannotBeCombinedAcrossGrantsAndProtectedTargetIsSeparate() {
        Fixture f = calculationFixture();
        String actor = member();
        grant(actor, "SELF", AttendanceCalculationService.CALCULATE);
        grant(actor, "ORGANIZATION", "attendance.view");
        assertThatThrownBy(
                        () ->
                                calculations.calculate(
                                        f.employee(),
                                        new CalculateRequest(f.from(), "Split scope"),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceCalculationService.CALCULATE);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                f.from(),
                f.employee());
        placement(f.employee(), "CEO", null, null, f.from(), f.from().plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, f.from().plusDays(1), null);
        assertThatThrownBy(
                        () ->
                                calculations.calculate(
                                        f.employee(),
                                        new CalculateRequest(f.from(), "Protected"),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceCalculationService.PROTECTED);
        assertThat(
                        calculations
                                .calculate(
                                        f.employee(),
                                        new CalculateRequest(f.from(), "Protected allowed"),
                                        actor)
                                .id())
                .isNotNull();
    }

    @Test
    void calculationApiValidatesAuthenticationUnknownFieldsFutureAndCommittedResponse()
            throws Exception {
        Fixture f = calculationFixture();
        String endpoint = "/api/attendance/employees/" + f.employee() + "/calculations";
        mvc.perform(post(endpoint).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.workDate").exists());
        mvc.perform(
                        post(endpoint)
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(
                                        "{\"workDate\":\""
                                                + f.from()
                                                + "\",\"reason\":\"x\",\"actorId\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        post(endpoint)
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(
                                        json.writeValueAsString(
                                                new CalculateRequest(
                                                        f.from(), "Committed API calculation"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceType").value("BASE"))
                .andExpect(jsonPath("$.current").value(true));
        clock.set(NOW);
        mvc.perform(
                        post(endpoint)
                                .with(user(OWNER))
                                .contentType("application/json")
                                .content(
                                        json.writeValueAsString(
                                                new CalculateRequest(f.from(), "Future"))))
                .andExpect(status().isConflict());
    }

    @Test
    void calculationMissingConsumerHoldDoesNotCreatePartialResult() {
        Fixture f = calculationFixture();
        long shift =
                id(
                        "select id from scheduled_shifts where employee_id=? and work_date=?",
                        f.employee(),
                        f.from());
        missingRequest(f.employee(), shift, f.from());
        assertThatThrownBy(() -> calculate(f)).isInstanceOf(ConflictException.class);
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isZero();
    }

    @Test
    void calculationNeedsMaterializedBaseAndRejectsFutureEvidence() {
        Fixture unmaterialized = fixture(true);
        ensurePolicy();
        clock.set(at(unmaterialized.from().plusDays(1), 0, 0, 0).toInstant());
        assertThatThrownBy(() -> calculate(unmaterialized)).isInstanceOf(ConflictException.class);
        clock.set(NOW);
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        clock.set(at(f.from(), 7, 59, 0).toInstant());
        assertThatThrownBy(() -> calculate(f)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_logs where employee_id=?", f.employee()))
                .isEqualTo(1);
    }

    @Test
    void concurrentCalculationReplaysOneRealRunAndOneAudit() throws Exception {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Long> command =
                    () -> {
                        start.await();
                        return calculate(f).id();
                    };
            var first = pool.submit(command);
            var second = pool.submit(command);
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(second.get(20, TimeUnit.SECONDS));
        }
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from audit_logs a join attendance_calculation_runs"
                                        + " r on r.id=a.entity_id where"
                                        + " a.action='ATTENDANCE_CALCULATED' and r.employee_id=?",
                                f.employee()))
                .isEqualTo(1);
    }

    @Test
    void deferredCalculationAuditFailureRollsBackNewRunResultsAndOldIssueResolution() {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        var first = calculate(f);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        jdbc.execute(
                "create function test_calculation_audit_failure() returns trigger language plpgsql"
                    + " as $$ begin if NEW.action='ATTENDANCE_CALCULATED' and"
                    + " NEW.reason='FAIL_CALC_COMMIT' then raise exception using"
                    + " errcode='23514',message='CALC_TEST_COMMIT_FAILURE'; end if; return NEW; end"
                    + " $$");
        jdbc.execute(
                "create constraint trigger test_calculation_audit_failure after insert on"
                        + " audit_logs deferrable initially deferred for each row execute function"
                        + " test_calculation_audit_failure()");
        try {
            assertThatThrownBy(
                            () ->
                                    calculations.calculate(
                                            f.employee(),
                                            new CalculateRequest(f.from(), "FAIL_CALC_COMMIT"),
                                            OWNER))
                    .hasStackTraceContaining("CALC_TEST_COMMIT_FAILURE");
            assertThat(
                            count(
                                    "select count(*) from attendance_calculation_runs where"
                                            + " employee_id=?",
                                    f.employee()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from attendance_calculation_results where"
                                            + " run_id=?",
                                    first.id()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from attendance_issues where id=? and"
                                            + " state='OPEN'",
                                    first.blockingIssueIds().getFirst()))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    "select count(*) from attendance_calculation_resolutions where"
                                            + " issue_id=?",
                                    first.blockingIssueIds().getFirst()))
                    .isZero();
        } finally {
            jdbc.execute("drop trigger test_calculation_audit_failure on audit_logs");
            jdbc.execute("drop function test_calculation_audit_failure()");
        }
    }

    @Test
    void calculationHistoryIsImmutableAndIncompleteNativeRunCannotCommit() {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        var first = calculate(f);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "update attendance_calculation_runs set reason='Rewritten'"
                                                + " where id=?",
                                        first.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "delete from attendance_calculation_results where run_id=?",
                                        first.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.execute("truncate attendance_calculation_matches"))
                .isInstanceOf(RuntimeException.class);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        assertThatThrownBy(
                        () ->
                                tx().execute(
                                                status -> {
                                                    jdbc.update(
                                                            """
insert into attendance_calculation_runs(employee_id,work_date,revision_no,schedule_assignment_id,schedule_id,organization_settings_id,business_timezone,
    policy_id,input_key,match_count,result_count,evaluated_at,actor_id,reason)
select employee_id,work_date,revision_no+1,schedule_assignment_id,schedule_id,organization_settings_id,business_timezone,policy_id,
    attendance_calculation_input_key(employee_id,work_date,business_timezone),0,0,evaluated_at,actor_id,'Incomplete native fixture' from attendance_calculation_runs where id=?
""",
                                                            first.id());
                                                    return null;
                                                }))
                .hasStackTraceContaining("ATTENDANCE_CALCULATION_INCOMPLETE_OR_STALE");
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isEqualTo(1);
    }

    @Test
    void baseCalculationReReadsEvidenceCommittedWhileWaitingForOwnerLock() throws Exception {
        Fixture f = calculationFixture();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int pid;
            try (var s = connection.createStatement();
                    var rows =
                            s.executeQuery(
                                    "select pg_backend_pid() from user_accounts where"
                                            + " account_type='SYSTEM_OWNER' for update")) {
                assertThat(rows.next()).isTrue();
                pid = rows.getInt(1);
            }
            var future = pool.submit(() -> calculate(f));
            try {
                assertBlockedBy(pid);
                try (var s =
                        connection.prepareStatement(
                                "insert into"
                                    + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                                    + " values (?,'MANUAL','CHECK_OUT',?,?,'Concurrent source"
                                    + " fixture',?)")) {
                    s.setLong(1, f.employee());
                    s.setTimestamp(2, at(f.from(), 12, 0, 0));
                    s.setLong(3, ownerId);
                    s.setString(4, code());
                    s.executeUpdate();
                }
            } finally {
                connection.commit();
            }
            var result = future.get(20, TimeUnit.SECONDS);
            assertThat(result.matches()).hasSize(2);
            assertThat(result.results().getFirst().presence()).isEqualTo("ATTENDED");
            assertThat(result.current()).isTrue();
        }
    }

    @Test
    void calculationCannotUseRoleRevokedWhileWaitingForOwnerLock() throws Exception {
        Fixture f = calculationFixture();
        String actor = member();
        long role = grant(actor, "ORGANIZATION", AttendanceCalculationService.CALCULATE);
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int pid;
            try (var s = connection.createStatement();
                    var rows =
                            s.executeQuery(
                                    "select pg_backend_pid() from user_accounts where"
                                            + " account_type='SYSTEM_OWNER' for update")) {
                assertThat(rows.next()).isTrue();
                pid = rows.getInt(1);
            }
            var future =
                    pool.submit(
                            () ->
                                    catchThrowable(
                                            () ->
                                                    calculations.calculate(
                                                            f.employee(),
                                                            new CalculateRequest(
                                                                    f.from(),
                                                                    "Revoked calculation"),
                                                            actor)));
            try {
                assertBlockedBy(pid);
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
            assertThat(future.get(20, TimeUnit.SECONDS)).isInstanceOf(AccessDeniedException.class);
        }
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                        + " employee_id=?",
                                f.employee()))
                .isZero();
    }

    @Test
    void baseHolidayAfterApprovedLwdKeepsHolidaySourceWithoutCreatingObligation() {
        Fixture f = fixture(true);
        LocalDate date = f.from().plusDays(2), lwd = f.from().plusDays(1);
        calendars.create(
                new CreateCalendarDayRequest(
                        date, PUBLIC_HOLIDAY, "Retained holiday", "Holiday before LWD source"),
                OWNER);
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        // Approved Lifecycle source is a fixture; no Lifecycle apply engine is claimed.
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
                                            f.employee());
                            jdbc.update(
                                    "insert into"
                                        + " resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)"
                                        + " values (?,?,?,?)",
                                    source,
                                    f.employee(),
                                    lwd,
                                    lwd);
                            jdbc.update(
                                    "update workflow_requests set"
                                        + " status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval"
                                        + " '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=?"
                                        + " where id=?",
                                    date,
                                    source);
                        });
        clock.set(at(date.plusDays(1), 0, 0, 0).toInstant());
        var result =
                calculations.calculate(
                        f.employee(),
                        new CalculateRequest(date, "Historical retained holiday"),
                        OWNER);
        assertThat(result.results().getFirst().presence()).isEqualTo("NOT_REQUIRED");
        assertThat(result.results().getFirst().coveringReason()).isEqualTo("AFTER_APPROVED_LWD");
        assertThat(result.results().getFirst().normalWorkingSeconds()).isEqualByComparingTo("0");
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_results where run_id=?"
                                    + " and is_holiday",
                                result.id()))
                .isEqualTo(1);
    }

    @Test
    void nativeCalculationCannotInventAfterLwdCoverWithoutApprovedSource() {
        Fixture f = calculationFixture();
        var first = calculate(f);
        long log = raw(f.employee(), f.from(), "CHECK_IN", 7, 0, 0);
        assertThatThrownBy(
                        () ->
                                tx().execute(
                                                status -> {
                                                    long run =
                                                            id(
                                                                    """
insert into attendance_calculation_runs(employee_id,work_date,revision_no,schedule_assignment_id,schedule_id,organization_settings_id,business_timezone,
    policy_id,input_key,match_count,result_count,evaluated_at,actor_id,reason)
select employee_id,work_date,revision_no+1,schedule_assignment_id,schedule_id,organization_settings_id,business_timezone,policy_id,
    attendance_calculation_input_key(employee_id,work_date,business_timezone),1,1,evaluated_at,actor_id,'Invalid cover fixture' from attendance_calculation_runs where id=? returning id
""",
                                                                    first.id());
                                                    jdbc.update(
                                                            "insert into"
                                                                + " attendance_calculation_matches(run_id,employee_id,log_id,event_type,event_at,voided,excluded,status)"
                                                                + " values"
                                                                + " (?,?,?,'CHECK_IN',?,false,false,'UNMATCHED')",
                                                            run,
                                                            f.employee(),
                                                            log,
                                                            at(f.from(), 7, 0, 0));
                                                    jdbc.update(
                                                            """
insert into attendance_calculation_results(run_id,employee_id,work_date,slot,shift_revision_id,scheduled_shift_id,schedule_id,is_holiday,
    requirement,completion,presence,covering_reason,late_seconds,early_leave_seconds,late_violation,early_leave_violation,normal_working_seconds)
select ?,employee_id,work_date,slot,shift_revision_id,scheduled_shift_id,schedule_id,is_holiday,
    'NOT_REQUIRED','NO_ATTENDANCE','NOT_REQUIRED','AFTER_APPROVED_LWD',0,0,false,false,0 from attendance_calculation_results where run_id=?
""",
                                                            run,
                                                            first.id());
                                                    return null;
                                                }))
                .hasStackTraceContaining("ATTENDANCE_CALCULATION_COVER_SOURCE_INVALID");
        assertThat(
                        count(
                                "select count(*) from attendance_calculation_runs where"
                                    + " employee_id=?",
                                f.employee()))
                .isEqualTo(1);
    }

    private Fixture calculationFixture() {
        Fixture f = fixture(true);
        generation.generate(f.employee(), request(f), OWNER);
        ensurePolicy();
        clock.set(at(f.from().plusDays(1), 0, 0, 0).toInstant());
        return f;
    }

    private Calculation calculate(Fixture f) {
        return calculations.calculate(
                f.employee(),
                new CalculateRequest(f.from(), "Synthetic Attendance calculation"),
                OWNER);
    }

    private String calculationActor(long employee) {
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

    private void ensurePolicy() {
        if (count("select count(*) from attendance_policy_versions") == 0)
            id(
                    "insert into"
                        + " attendance_policy_versions(revision_no,missing_cutoff_days,effective_from,approved_by_id,approved_at)"
                        + " values (1,3,DATE '2020-01-01',?,CURRENT_TIMESTAMP) returning id",
                    ownerId);
    }

    @Test
    void correctedDayCanAddAnAfternoonSlotWithoutRewritingTheMorningBase() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        var afternoon =
                catalogs.createShift(
                        new ShiftCreateRequest(
                                code(),
                                "Afternoon correction",
                                AFTERNOON_SHIFT,
                                LocalDate.of(2020, 1, 1),
                                null,
                                LocalTime.of(13, 0),
                                LocalTime.of(17, 0),
                                LocalTime.of(12, 30),
                                LocalTime.of(13, 30),
                                LocalTime.of(16, 30),
                                LocalTime.of(17, 30),
                                (short) 0,
                                (short) 0,
                                "Add slot"),
                        OWNER);
        List<WorkScheduleDayRequest> days = new ArrayList<>();
        for (short d = 1; d <= 6; d++) {
            days.add(new WorkScheduleDayRequest(d, MORNING_SHIFT, shiftId));
            days.add(new WorkScheduleDayRequest(d, AFTERNOON_SHIFT, afternoon.id()));
        }
        long replacement =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(), "Two slots", days, "Correct pattern"),
                                OWNER)
                        .id();
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correct to two slots"),
                        OWNER);
        ensurePolicy();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        raw(f.employee(), f.from(), "CHECK_IN", 13, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 17, 0, 0);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var run =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "Calculate each effective slot"),
                        OWNER);
        assertThat(run.results())
                .hasSize(2)
                .allSatisfy(
                        r -> {
                            assertThat(r.presence()).isEqualTo("ATTENDED");
                            assertThat(r.normalWorkingSeconds()).isEqualByComparingTo("14400");
                        });
        assertThat(run.matches())
                .hasSize(4)
                .allSatisfy(m -> assertThat(m.status()).isEqualTo("MATCHED"));
        assertThat(
                        count(
                                "select count(*) from scheduled_shifts where employee_id=? and"
                                        + " work_date=?",
                                f.employee(),
                                f.from()))
                .isEqualTo(1);
        assertThat(run.blockingIssueIds()).isEmpty();
    }

    @Test
    void reconciliationPermissionCannotBorrowOrganizationScopeOrProtectedAuthority() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        String actor = member();
        grant(actor, "SELF", ScheduleSourceReconciliationService.RECONCILE);
        grant(actor, "ORGANIZATION", ScheduleSourceCorrectionService.CORRECT);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var request = new ReconcileRequest(correction.id(), "Authorized reconciliation");
        assertThatThrownBy(() -> reconciliation.reconcile(f.employee(), f.from(), request, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceReconciliationService.RECONCILE);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                f.from(),
                f.employee());
        placement(f.employee(), "CEO", null, null, f.from(), f.from().plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, f.from().plusDays(1), null);
        assertThatThrownBy(() -> reconciliation.reconcile(f.employee(), f.from(), request, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceReconciliationService.PROTECTED);
        assertThat(reconciliation.reconcile(f.employee(), f.from(), request, actor).current())
                .isTrue();
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.VIEW_SOURCE);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.VIEW_SOURCE_PROTECTED);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceReconciliationService.VIEW);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduleSourceReconciliationService.VIEW_PROTECTED);
        assertThat(reconciliation.current(f.employee(), f.from(), actor).current()).isTrue();
    }

    @Test
    void overlappingNormalIntervalsCannotBeCountedTwiceDuringReconciliation() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        var overlap =
                catalogs.createShift(
                        new ShiftCreateRequest(
                                code(),
                                "Overlapping normal interval",
                                AFTERNOON_SHIFT,
                                LocalDate.of(2020, 1, 1),
                                null,
                                LocalTime.of(11, 0),
                                LocalTime.of(15, 0),
                                LocalTime.of(10, 30),
                                LocalTime.of(11, 30),
                                LocalTime.of(14, 30),
                                LocalTime.of(15, 30),
                                (short) 0,
                                (short) 0,
                                "Source fixture"),
                        OWNER);
        List<WorkScheduleDayRequest> days =
                List.of(
                        new WorkScheduleDayRequest((short) 1, MORNING_SHIFT, shiftId),
                        new WorkScheduleDayRequest((short) 1, AFTERNOON_SHIFT, overlap.id()));
        long replacement =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(), "Overlapping intervals", days, "Source fixture"),
                                OWNER)
                        .id();
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(
                        () ->
                                reconciliation.reconcile(
                                        f.employee(),
                                        f.from(),
                                        new ReconcileRequest(
                                                correction.id(), "Must not double count"),
                                        OWNER))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("chồng lấn");
        assertThat(
                        count(
                                "select count(*) from schedule_source_reconciliations where"
                                        + " correction_id=?",
                                correction.id()))
                .isZero();
    }

    @Test
    void laterCorrectionInvalidatesThePreviousCalculatedSourceVersion() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        long off =
                catalogs.createSchedule(
                                new WorkScheduleCreateRequest(
                                        code(), "Off-day revision", List.of(), "Source fixture"),
                                OWNER)
                        .id();
        addCycle(off, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "First correction"),
                        OWNER);
        ensurePolicy();
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var first =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(correction.id(), "First calculation"),
                        OWNER);
        var next =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 1, List.of(base), off, "Correct again after calculation"),
                        OWNER);
        assertThat(next.pendingCorrectionIssueIds()).hasSize(1);
        assertThat(
                        count(
                                "select count(*) from schedule_source_invalidations where"
                                        + " correction_id=? and reconciliation_run_id=?",
                                next.id(),
                                first.id()))
                .isEqualTo(1);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(
                        () ->
                                reconciliation.reconcile(
                                        f.employee(),
                                        f.from(),
                                        new ReconcileRequest(correction.id(), "Stale source"),
                                        OWNER))
                .isInstanceOf(ConflictException.class);
        var second =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(next.id(), "Calculate latest correction"),
                        OWNER);
        assertThat(second.results()).isEmpty();
        assertThat(second.resolvedSourceIssueIds())
                .containsExactlyElementsOf(next.pendingCorrectionIssueIds());
        assertThat(second.blockingIssueIds()).hasSize(2);
        assertThat(
                        sourceHistory
                                .history(
                                        f.employee(),
                                        new PreviewRequest(f.from(), f.from().plusDays(1)),
                                        OWNER)
                                .getLast()
                                .invalidations())
                .singleElement()
                .satisfies(i -> assertThat(i.reconciliationRunId()).isEqualTo(first.id()));
    }

    @Test
    void movingAnInputToAnotherDateRetainsItsOutOfDayLineage() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var correction =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(), 0, List.of(base), replacement, "Correction"),
                        OWNER);
        ensurePolicy();
        long in = raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        clock.set(f.from().plusDays(3).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var request = new ReconcileRequest(correction.id(), "Recalculate current inputs");
        reconciliation.reconcile(f.employee(), f.from(), request, OWNER);
        jdbc.update(
                "insert into"
                    + " attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason)"
                    + " values (?,1,?,false,?,'Correct input date')",
                in,
                at(f.from().plusDays(2), 8, 0, 0),
                ownerId);
        assertThatThrownBy(() -> reconciliation.current(f.employee(), f.from(), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(
                        previews.effective(
                                        f.employee(),
                                        new PreviewRequest(f.from(), f.from().plusDays(1)),
                                        OWNER)
                                .days()
                                .getFirst()
                                .diagnostics())
                .anySatisfy(d -> assertThat(d.code()).isEqualTo("STALE_SOURCE_RECONCILIATION"));
        var run = reconciliation.reconcile(f.employee(), f.from(), request, OWNER);
        assertThat(run.matches())
                .anySatisfy(
                        m -> {
                            assertThat(m.logId()).isEqualTo(in);
                            assertThat(m.status()).isEqualTo("OUT_OF_DAY");
                        });
        assertThat(run.results().getFirst().presence()).isEqualTo("INCOMPLETE");
        assertThat(run.results().getFirst().normalWorkingSeconds()).isZero();
    }

    @Test
    void lateHolidayReconciliationDoesNotConvertItsLogsIntoNormalWork() {
        Fixture f = fixture(true);
        generation.generate(f.employee(), request(f), OWNER);
        raw(f.employee(), f.from(), "CHECK_IN", 8, 0, 0);
        raw(f.employee(), f.from(), "CHECK_OUT", 12, 0, 0);
        var corrected =
                sourceCorrections.correctCalendar(
                        new CorrectCalendarRequest(
                                f.from(),
                                -1,
                                true,
                                PUBLIC_HOLIDAY,
                                "Late holiday",
                                "Correct calendar classification"),
                        OWNER);
        var source =
                corrected.corrections().stream()
                        .filter(c -> c.employeeId().equals(f.employee()))
                        .findFirst()
                        .orElseThrow();
        ensurePolicy();
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        var run =
                reconciliation.reconcile(
                        f.employee(),
                        f.from(),
                        new ReconcileRequest(source.id(), "Reconcile holiday"),
                        OWNER);
        assertThat(run.results())
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.presence()).isEqualTo("NOT_REQUIRED");
                            assertThat(r.coveringReason()).isEqualTo("HOLIDAY");
                            assertThat(r.normalWorkingSeconds()).isZero();
                        });
        assertThat(run.matches())
                .hasSize(2)
                .allSatisfy(m -> assertThat(m.status()).isEqualTo("UNSCHEDULED_ATTENDANCE"));
        assertThat(run.blockingIssueIds()).hasSize(2);
    }

    @Test
    void firstAssignmentCanReuseAScheduleCorrectedForAnotherEmployee() {
        Fixture f = fixture(true);
        long base = generation.generate(f.employee(), request(f), OWNER).shifts().getFirst().id();
        long replacement = schedule(shiftId);
        addCycle(replacement, f.from(), f.to());
        var corrected =
                sourceCorrections.correct(
                        f.employee(),
                        new CorrectSourceRequest(
                                f.from(),
                                0,
                                List.of(base),
                                replacement,
                                "Correct one employee source"),
                        OWNER);
        long coworker = joined();
        var assigned =
                assignments.create(
                        coworker,
                        new AssignmentCreateRequest(replacement, f.from(), "Reuse shared schedule"),
                        OWNER);
        assertThat(assigned.scheduleId()).isEqualTo(replacement);
        assertThat(assigned.employeeId()).isEqualTo(coworker);
        assertThat(assigned.configurationIssues()).isEmpty();
        assertThat(
                        previews.effective(
                                        f.employee(),
                                        new PreviewRequest(f.from(), f.from().plusDays(1)),
                                        OWNER)
                                .days()
                                .getFirst()
                                .sourceCorrectionId())
                .isEqualTo(corrected.id());
        assertThat(
                        count(
                                "select count(*) from schedule_source_corrections where"
                                        + " employee_id=?",
                                coworker))
                .isZero();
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

    private long grant(String username, String scope, String permission) {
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
        return role;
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
