package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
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

import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;
import static com.peoplebase.api.attendance.enums.CalendarDayType.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Separate PostgreSQL only. Prospective Lifecycle facts are fixtures, not a Lifecycle apply engine. */
@EnabledIfSystemProperty(named = "schedule.preview.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-schedule-preview-test:5432)/peoplebase_schedule_preview_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.show-sql=false",
        "logging.level.org.hibernate.SQL=WARN", "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@Import(ScheduledShiftPreviewIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
@Tag("lab")
class ScheduledShiftPreviewIntegrationTests {
    private static final String OWNER = "preview.owner@peoplebase.test";
    private static final Instant NOW = Instant.parse("2030-01-01T17:00:00Z");
    private final AtomicInteger sequence = new AtomicInteger();
    static class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
        private final AtomicReference<Runnable> nextRead = new AtomicReference<>();
        void set(Instant value) { time.set(value); nextRead.set(null); }
        void onNextRead(Runnable action) { nextRead.set(action); }
        @Override public Instant instant() { Runnable action = nextRead.getAndSet(null); if (action != null) action.run(); return time.get(); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime { @Bean @Primary MutableClock previewTestClock() { return new MutableClock(); } }
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("schedule.preview.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-schedule-preview-test:5432/peoplebase_schedule_preview_test", "jdbc:postgresql://localhost:55444/peoplebase_schedule_preview_test").contains(url))
            throw new IllegalStateException("Requires disposable schedule preview database");
        properties.add("spring.datasource.url", () -> url); properties.add("spring.datasource.username", () -> "schedule_preview_test");
        properties.add("spring.datasource.password", () -> "");
    }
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

    @BeforeEach void resetClock() { clock.set(NOW); }
    @BeforeAll void fixtures() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_schedule_preview_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate(); assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT); assertThat(flyway.migrate().migrationsExecuted).isZero();
        for (String permission : List.of(ScheduledShiftPreviewService.PREVIEW, ScheduledShiftPreviewService.PREVIEW_PROTECTED)) {
            assertThat(count("select count(*) from permissions where code=? and active", permission)).isEqualTo(1);
            assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
            assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
        }
        ownerId = id("insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id", OWNER);
        settingsId = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id", ownerId, ownerId);
        var shift = shift(LocalDate.of(2020, 1, 1), null); shiftId = shift.id(); shiftRevisionId = shift.revisions().getFirst().id();
        positionId = id("insert into positions(code,name) values (?,?) returning id", code(), code());
        departmentId = id("insert into departments(code,name) values (?,?) returning id", code(), code());
        teamId = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), departmentId);
    }

    @Test void apiPreviewsRealConfirmedEmployeeCatalogAssignmentAndCycleWithoutWriting() throws Exception {
        Fixture f = fixture(); var cycle = repairs.repair(new RepairRequest(f.issue(), f.to(), null, new NewCycle(code(), (short) 1, null, (short) 0), "Synthetic real repair"), OWNER);
        long[] before = counts();
        var response = mvc.perform(post(url(f.employee())).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(new PreviewRequest(f.from(), f.to()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("PREVIEW_ONLY"))
                .andExpect(jsonPath("$.days[0].assignmentId").value(f.assignment()))
                .andExpect(jsonPath("$.days[0].candidates[0].revision.id").value(shiftRevisionId))
                .andExpect(jsonPath("$.days[0].cycle.inclusionId").value(cycle.inclusion().id()))
                .andExpect(jsonPath("$.canMaterialize").doesNotExist()).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("password", "cccd", "salary", "resolutionReason", "completion", "payable", "approvalToken");
        assertThat(counts()).containsExactly(before);
        var result = preview(f); assertThat(result.days().getFirst().employment().joinHistoryId()).isNotNull();
        assertThat(result.days().getFirst().diagnostics()).isEmpty();
    }

    @Test void approvedInactivePlanWithoutPublishedStatusIsReportedWithoutFallback() {
        Fixture f = fixture(); long source = inactive(f, false, false); var result = preview(f);
        var day = result.days().get(2); assertThat(codes(day)).contains("UNPUBLISHED_INACTIVE_PLAN");
        assertThat(day.diagnostics()).anyMatch(d -> Objects.equals(source, d.sourceId()));
        assertThat(day.candidates()).isNotEmpty(); assertThat(day.contexts()).doesNotContain("TEMPORARILY_INACTIVE");
    }

    @Test void approvedPersonnelChangeIsReportedOnItsEffectiveDateWithoutApplyingIt() {
        Fixture f = fixture(); LocalDate effective = f.from().plusDays(2);
        long request = tx().execute(status -> {
            long source = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'PERSONNEL_CHANGE',?,?,'Synthetic approved plan') returning id", code(), ownerId, f.employee());
            long destination = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), departmentId);
            long action = id("insert into personnel_change_actions(request_id,target_employee_id,sequence_no,action_type,new_department_id,new_team_id) values (?,?,1,'TEAM_TRANSFER',?,?) returning id", source, f.employee(), departmentId, destination);
            long placement = id("select id from employee_assignments where employee_id=?", f.employee());
            jdbc.update("insert into personnel_change_requests(request_id,target_employee_id,from_assignment_id,old_department_id,old_team_id,old_position_id,old_management_level,proposed_effective_date,primary_action_id) values (?,?,?,?,?,?,'EMPLOYEE',?,?)", source, f.employee(), placement, departmentId, teamId, positionId, effective, action);
            approve(source, effective); return source;
        });
        long[] before = counts(); var result = preview(f);
        assertThat(codes(result.days().get(1))).doesNotContain("UNPUBLISHED_PERSONNEL_CHANGE");
        assertThat(result.days().get(2).diagnostics()).anyMatch(d -> d.code().equals("UNPUBLISHED_PERSONNEL_CHANGE") && Objects.equals(d.sourceId(), request));
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=?", String.class, request)).isEqualTo("APPROVED");
        assertThat(count("select count(*) from employee_assignments where employee_id=?", f.employee())).isEqualTo(1);
        assertThat(counts()).containsExactly(before);
    }

    @Test void assignmentGapDoesNotUseTheCurrentOrNextSchedule() {
        Fixture f = fixture(); LocalDate cut = f.from().plusDays(1), resume = cut.plusDays(1);
        jdbc.update("update employee_schedule_assignments set effective_to=? where id=?", cut, f.assignment());
        long next = rawAssignment(f.employee(), schedule(shiftId), resume, null);
        var result = preview(f); assertThat(codes(result.days().get(1))).contains("ASSIGNMENT_MISSING");
        assertThat(result.days().get(1).candidates()).isEmpty(); assertThat(result.days().get(2).assignmentId()).isEqualTo(next);
    }

    @Test void beforeActualJoinAndPendingOnboardingAreContextNotNormalObligation() {
        long employee = pending(); LocalDate from = date();
        var result = previews.preview(employee, new PreviewRequest(from, from.plusDays(1)), OWNER);
        assertThat(result.days().getFirst().contexts()).contains("ACTUAL_JOIN_UNCONFIRMED");
        assertThat(result.days().getFirst().employment().status()).isNull();
        jdbc.update("update employees set actual_join_date=?,status='ACTIVE' where id=?", from.plusDays(1), employee);
        result = previews.preview(employee, new PreviewRequest(from, from.plusDays(1)), OWNER);
        assertThat(result.days().getFirst().contexts()).contains("BEFORE_ACTUAL_JOIN");
        assertThat(codes(result.days().getFirst())).contains("JOIN_CONFIRMATION_HISTORY_UNRESOLVED", "STATUS_SOURCE_MISSING");
    }

    @Test void currentCeoRemainsProtectedEvenWhenOfficeEndsBeforePreviewRange() {
        Fixture f = fixture(); ceo(f.employee(), LocalDate.of(2020, 1, 1), LocalDate.of(2030, 1, 1));
        String actor = authorized();
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW_PROTECTED);
        assertThat(previews.preview(f.employee(), range(f), actor).days()).hasSize(7);
    }

    @Test void dayWithoutConfiguredSlotIsOffButMissingRevisionIsNotOff() {
        Fixture f = fixture(); var result = preview(f);
        assertThat(result.days().getFirst().candidates()).extracting(Candidate::slot).containsExactly(MORNING_SHIFT);
        LocalDate start = f.from(); var limited = shift(start, start.plusDays(1));
        long schedule = schedule(limited.id()); long employee = joined(); rawAssignment(employee, schedule, start, null);
        var gap = previews.preview(employee, new PreviewRequest(start, start.plusDays(2)), OWNER).days().get(1);
        assertThat(gap.patternContext()).isEqualTo("CONFIGURED_PATTERN"); assertThat(gap.candidates()).singleElement().satisfies(c -> assertThat(c.revision()).isNull());
        assertThat(codes(gap)).contains("SHIFT_REVISION_MISSING");
    }

    @Test void existingShiftsAreReadWithEveryRevisionAndNeverReplaced() {
        Fixture f = fixture(); long stored = stored(f, 1); long next = stored(f, 2); long[] before = counts();
        var result = preview(f).days().getFirst();
        assertThat(result.storedShifts()).extracting(StoredShift::id).containsExactly(stored, next);
        assertThat(result.storedShifts()).allSatisfy(s -> assertThat(s.matchesPreviewSources()).isTrue());
        assertThat(counts()).containsExactly(before);
    }

    @Test void explicitFutureRangeIsRequiredAndResourceLimitIsNotAHorizon() {
        long employee = joined();
        for (PreviewRequest request : List.of(new PreviewRequest(LocalDate.of(2030, 1, 2), LocalDate.of(2030, 1, 3)),
                new PreviewRequest(LocalDate.of(2030, 1, 1), LocalDate.of(2030, 1, 2)),
                new PreviewRequest(LocalDate.of(2031, 1, 1), LocalDate.of(2031, 1, 1)),
                new PreviewRequest(LocalDate.of(2031, 1, 2), LocalDate.of(2031, 1, 1)),
                new PreviewRequest(LocalDate.of(2031, 1, 1), LocalDate.of(2031, 1, 1).plusDays(367)),
                new PreviewRequest(LocalDate.of(10000, 1, 1), LocalDate.of(10000, 1, 2))))
            assertThatThrownBy(() -> previews.preview(employee, request, OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThat(previews.preview(employee, new PreviewRequest(LocalDate.of(2032, 1, 1), LocalDate.of(2033, 1, 1)), OWNER).days()).hasSize(366);
    }

    @Test void futureCeoOnlyInMiddleOfRangeNeedsIndependentProtectedScope() {
        Fixture f = fixture(); ceo(f.employee(), f.from().plusDays(2), f.from().plusDays(3)); String actor = authorized();
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", ScheduledShiftPreviewService.PREVIEW_PROTECTED);
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW_PROTECTED);
        assertThat(previews.preview(f.employee(), range(f), actor).days()).hasSize(7);
    }

    @Test void halfOpenRangeIncludesLeapDayAndExcludesTheEnd() {
        long employee = joined();
        var result = previews.preview(employee, new PreviewRequest(LocalDate.of(2032, 2, 28), LocalDate.of(2032, 3, 1)), OWNER);
        assertThat(result.days()).extracting(DayPreview::workDate).containsExactly(LocalDate.of(2032, 2, 28), LocalDate.of(2032, 2, 29));
    }

    @Test void holidayKeepsPatternTraceForBothPublicAndCompanyDayOff() {
        Fixture f = fixture();
        for (var type : List.of(PUBLIC_HOLIDAY, COMPANY_DAY_OFF)) {
            LocalDate day = type == PUBLIC_HOLIDAY ? f.from() : f.from().plusDays(1);
            var holiday = calendars.create(new CreateCalendarDayRequest(day, type, "Synthetic full-day holiday", "Synthetic fixture"), OWNER);
            var result = preview(f).days().get(type == PUBLIC_HOLIDAY ? 0 : 1);
            assertThat(result.calendar().id()).isEqualTo(holiday.id()); assertThat(result.contexts()).contains("HOLIDAY");
            assertThat(result.candidates()).hasSize(1); assertThat(result.calendar().type()).isEqualTo(type.name());
        }
    }

    @Test void hrHeadOnlyInMiddleOfRangeIsProtected() {
        Fixture f = fixture(); long hr = id("insert into departments(code,name,is_hr_department) values (?,?,true) returning id", code(), code());
        long team = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), hr);
        LocalDate from = f.from().plusDays(2), to = from.plusDays(1);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", from, f.employee());
        placement(f.employee(), "DEPARTMENT_MANAGER", hr, team, from, to); placement(f.employee(), "EMPLOYEE", departmentId, teamId, to, null);
        jdbc.update("insert into manager_assignments(manager_id,department_id,management_level,effective_from,effective_to) values (?,?,'DEPARTMENT_MANAGER',?,?)", f.employee(), hr, from, to);
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), authorized())).isInstanceOf(AccessDeniedException.class);
    }

    @Test void lwdIsInclusiveEvenBeforeTheLifecycleJobRuns() {
        Fixture f = fixture(); long source = resignation(f.employee(), f.from().plusDays(2)); var result = preview(f);
        assertThat(result.days().get(2).contexts()).doesNotContain("AFTER_APPROVED_LWD");
        assertThat(result.days().get(3).contexts()).contains("AFTER_APPROVED_LWD");
        assertThat(result.days().get(3).employment().resignationRequestId()).isEqualTo(source);
        assertThat(codes(result.days().get(3))).contains("RESIGNATION_NOT_APPLIED");
        assertThat(result.days().get(3).candidates()).hasSize(1);
    }

    @Test void missingClockSettingsFailsClosedInsteadOfUsingUtc() {
        long employee = joined(); clock.set(Instant.parse("2010-01-01T00:00:00Z"));
        assertThatThrownBy(() -> previews.preview(employee, new PreviewRequest(date(), date().plusDays(1)), OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void missingCycleDoesNotOmitCandidatesOrResolveTheOriginalIssue() {
        Fixture f = fixture(); long[] before = counts(); var result = preview(f);
        assertThat(result.days().getFirst().candidates()).hasSize(1);
        assertThat(codes(result.days().getFirst())).contains("CYCLE_COVERAGE_MISSING", "OPEN_CONFIGURATION_ISSUE");
        assertThat(result.days().getFirst().configurationIssues()).singleElement().satisfies(i -> assertThat(i.id()).isEqualTo(f.issue()));
        assertThat(counts()).containsExactly(before); assertThat(jdbc.queryForObject("select state from attendance_issues where id=?", String.class, f.issue())).isEqualTo("OPEN");
    }

    @Test void newReadOnlySnapshotIsUsedEvenInsideAnOuterWriterTransaction() {
        Fixture f = fixture(); var observed = new AtomicReference<String>(); var innerPid = new AtomicInteger();
        var transaction = tx(); transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.executeWithoutResult(status -> {
            int outer = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
            clock.onNextRead(() -> { observed.set(jdbc.queryForObject("show transaction_isolation", String.class) + "/" + jdbc.queryForObject("show transaction_read_only", String.class)); innerPid.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class)); });
            assertThat(preview(f).days()).hasSize(7); assertThat(innerPid.get()).isNotEqualTo(outer);
            assertThat(observed.get()).isEqualTo("repeatable read/on"); status.setRollbackOnly();
        });
    }

    @Test void previewDoesNotWaitForSettingsOrEmployeeRowLocks() throws Exception {
        Fixture f = fixture(); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("select id from organization_settings where id=" + settingsId + " for update").close();
                statement.executeQuery("select id from employees where id=" + f.employee() + " for update").close();
            }
            try { assertThat(worker.submit(() -> preview(f)).get(8, TimeUnit.SECONDS).days()).hasSize(7); }
            finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
    }

    @Test void publishedInactiveStatusKeepsPatternAndNeverTurnsIntoAbsence() {
        Fixture f = fixture(); long source = inactive(f, true, false); long[] before = counts();
        var day = preview(f).days().get(2); assertThat(day.contexts()).contains("TEMPORARILY_INACTIVE");
        assertThat(day.employment().statusRequestId()).isEqualTo(source); assertThat(day.employment().statusPeriodId()).isNotNull();
        assertThat(day.candidates()).hasSize(1); assertThat(codes(day)).doesNotContain("UNPUBLISHED_INACTIVE_PLAN"); assertThat(counts()).containsExactly(before);
    }

    @Test void readPermissionDoesNotComeFromAssignmentCatalogOrRepairGrants() {
        Fixture f = fixture(); String actor = member();
        for (String permission : List.of("attendance.manage_assignment", "attendance.manage_schedule", "attendance.manage_cycle", "attendance.repair_cycle_configuration", "attendance.view")) grant(actor, "ORGANIZATION", permission);
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW); assertThat(previews.preview(f.employee(), range(f), actor).days()).hasSize(7);
        jdbc.update("update user_accounts set status='LOCKED' where username=?", actor);
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void resolvedIssueDoesNotClaimCycleCoverageForLaterDays() {
        Fixture f = fixture(); LocalDate end = f.from().plusDays(2);
        var repair = repairs.repair(new RepairRequest(f.issue(), end, null, new NewCycle(code(), (short) 1, null, (short) 0), "Synthetic limited repair"), OWNER);
        var result = preview(f); assertThat(result.days().get(1).cycle().cycleId()).isEqualTo(repair.cycleId());
        assertThat(result.days().get(2).cycle()).isNull(); assertThat(codes(result.days().get(2))).contains("CYCLE_COVERAGE_MISSING").doesNotContain("OPEN_CONFIGURATION_ISSUE");
        assertThat(result.days().get(2).configurationIssues()).singleElement().satisfies(i -> assertThat(i.state()).isEqualTo("RESOLVED"));
    }

    @Test void returnedActiveSourceMustBePublishedRatherThanInferredFromPlannedEnd() {
        Fixture f = fixture(); long source = inactive(f, true, true); var result = preview(f);
        assertThat(result.days().get(4).employment().status()).isEqualTo("ACTIVE");
        assertThat(result.days().get(4).employment().statusRequestId()).isEqualTo(source);
        assertThat(codes(result.days().get(4))).doesNotContain("RETURN_NOT_CONFIRMED", "RETURN_SOURCE_UNCONFIRMED", "STATUS_SOURCE_MISSING");
    }

    @Test void scalarStatusCannotFillAGapOrProveReturnFromInactive() {
        Fixture f = fixture(); inactive(f, true, false);
        var day = preview(f).days().get(4); assertThat(day.employment().status()).isNull();
        assertThat(codes(day)).contains("STATUS_SOURCE_MISSING", "RETURN_NOT_CONFIRMED");
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, f.employee())).isEqualTo("ACTIVE");
    }

    @Test void shiftRevisionIsSelectedByWorkDateRatherThanHighestRevisionNumber() {
        Fixture f = fixture(); LocalDate cut = f.from().plusDays(2); var shift = shift(f.from(), cut);
        long schedule = schedule(shift.id()), employee = joined(); rawAssignment(employee, schedule, f.from(), null);
        long next = id("insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,checkin_from,checkin_to,checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id) values (?,2,?,TIME '09:00',TIME '12:00',TIME '08:30',TIME '09:30',TIME '11:30',TIME '12:30',0,0,?) returning id", shift.id(), cut, ownerId);
        var result = previews.preview(employee, range(f), OWNER);
        assertThat(result.days().getFirst().candidates().getFirst().revision().id()).isEqualTo(shift.revisions().getFirst().id());
        assertThat(result.days().get(2).candidates().getFirst().revision().id()).isEqualTo(next);
        assertThat(result.days().get(2).candidates().getFirst().revision().startTime()).isEqualTo(LocalTime.of(9, 0));
    }

    @Test void snapshotNeverMixesAssignmentsAndCalendarFromDifferentCommittedVersions() throws Exception {
        Fixture f = fixture(); long nextSchedule = schedule(shiftId); LocalDate cut = f.from().plusDays(2);
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var worker = Executors.newSingleThreadExecutor();
        clock.onNextRead(() -> { entered.countDown(); await(release); });
        var reading = worker.submit(() -> preview(f));
        try {
            assertThat(entered.await(8, TimeUnit.SECONDS)).isTrue();
            tx().executeWithoutResult(status -> {
                jdbc.update("update employee_schedule_assignments set effective_to=? where id=?", cut, f.assignment());
                rawAssignment(f.employee(), nextSchedule, cut, null);
                jdbc.update("insert into work_calendar_days(calendar_date,day_type,name,created_by_id) values (?,'PUBLIC_HOLIDAY','Synthetic concurrent day',?)", cut, ownerId);
            });
        } finally { release.countDown(); }
        try {
            var old = reading.get(12, TimeUnit.SECONDS); assertThat(old.days().get(2).assignmentId()).isEqualTo(f.assignment()); assertThat(old.days().get(2).calendar()).isNull();
            var current = preview(f); assertThat(current.days().get(2).scheduleId()).isEqualTo(nextSchedule); assertThat(current.days().get(2).calendar()).isNotNull();
        } finally { worker.shutdownNow(); }
    }

    @Test void splitPermissionScopeCannotSupplyOrganizationAuthority() {
        Fixture f = fixture(); String actor = member(); grant(actor, "SELF", ScheduledShiftPreviewService.PREVIEW); grant(actor, "ORGANIZATION", "attendance.manage_schedule");
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), actor)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void sundayAndMissingPatternDaysDoNotCreateCandidates() {
        Fixture f = fixture(); var result = preview(f); assertThat(result.days().get(6).patternContext()).isEqualTo("SUNDAY_OFF"); assertThat(result.days().get(6).candidates()).isEmpty();
        long schedule = catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Monday only", List.of(new WorkScheduleDayRequest((short) 1, MORNING_SHIFT, shiftId)), "Synthetic off days"), OWNER).id();
        long employee = joined(); rawAssignment(employee, schedule, f.from(), null);
        var off = previews.preview(employee, range(f), OWNER).days().get(1); assertThat(off.patternContext()).isEqualTo("PATTERN_OFF"); assertThat(off.candidates()).isEmpty();
    }

    @Test void unknownInputTargetAndAuthenticationUseStandardApiErrors() throws Exception {
        Fixture f = fixture();
        mvc.perform(post(url(f.employee())).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post(url(f.employee())).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        mvc.perform(post(url(f.employee())).with(user(OWNER)).contentType("application/json").content("{\"from\":\"bad-date\",\"to\":\"2031-01-01\"}")) .andExpect(status().isBadRequest());
        mvc.perform(post(url(f.employee())).with(user(OWNER)).contentType("application/json").content("{\"from\":\"2031-01-01\",\"to\":\"2031-01-02\",\"scheduleId\":1}")) .andExpect(status().isBadRequest());
        mvc.perform(post(url(Long.MAX_VALUE)).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(range(f)))).andExpect(status().isNotFound());
    }

    @Test void wholeRangeAuthorizationPrecedesMissingSourceDiagnostics() {
        Fixture f = fixture(); ceo(f.employee(), f.from().plusDays(2), f.from().plusDays(3));
        jdbc.update("delete from employee_status_periods where employee_id=? and source_request_id is null", f.employee());
        assertThatThrownBy(() -> previews.preview(f.employee(), range(f), authorized())).isInstanceOf(AccessDeniedException.class);
    }

    @Test void zzSettingsCutoversPreserveStoredCoverageAndReportMissingApprovalsAndGaps() {
        Fixture original = fixture(); LocalDate from = LocalDate.of(2090, 1, 2).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        Fixture f = new Fixture(original.employee(), original.schedule(), original.assignment(), original.issue(), from, from.plusDays(7));
        long stored = stored(f, 1);
        assertThatThrownBy(() -> tx().executeWithoutResult(status ->
                jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", from, settingsId)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("fk_scheduled_shift_settings_period");
        assertThat(jdbc.queryForObject("select effective_to from organization_settings where id=?", LocalDate.class, settingsId)).isNull();
        tx().executeWithoutResult(status -> {
            // A half-open cutover on the following day keeps the stored work_day covered.
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", from.plusDays(1), settingsId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,created_by_id,approved_by_id,approved_at) values (1,2,'Asia/Tokyo',?,?,?,?,CURRENT_TIMESTAMP)", from.plusDays(1), from.plusDays(2), ownerId, ownerId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,created_by_id) values (1,3,'Asia/Tokyo',?,?,?)", from.plusDays(2), from.plusDays(3), ownerId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,created_by_id,approved_by_id,approved_at) values (1,4,'Asia/Tokyo',?,?,?,?,TIMESTAMPTZ '2035-01-01 00:00:00+00')", from.plusDays(3), from.plusDays(4), ownerId, ownerId);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,5,'Asia/Ho_Chi_Minh',?,?,?,CURRENT_TIMESTAMP)", from.plusDays(5), ownerId, ownerId);
        });
        var result = preview(f); assertThat(result.clockTimezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(result.days().getFirst().settings().timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(result.days().getFirst().storedShifts()).singleElement().satisfies(s -> { assertThat(s.id()).isEqualTo(stored); assertThat(s.matchesPreviewSources()).isTrue(); });
        assertThat(codes(result.days().getFirst())).doesNotContain("STORED_SOURCE_DIFFERS");
        assertThat(result.days().get(1).settings().timezone()).isEqualTo("Asia/Tokyo");
        for (int index : List.of(2, 3, 4)) { assertThat(result.days().get(index).settings()).isNull(); assertThat(codes(result.days().get(index))).contains("APPROVED_SETTINGS_MISSING"); }
        assertThat(result.days().get(5).settings().timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(jdbc.queryForObject("select organization_settings_id from scheduled_shifts where id=?", Long.class, stored)).isEqualTo(settingsId);
    }

    private record Fixture(long employee, long schedule, long assignment, long issue, LocalDate from, LocalDate to) {}
    private Fixture fixture() {
        long employee = joined(), schedule = schedule(shiftId); LocalDate from = date();
        var a = assignments.create(employee, new AssignmentCreateRequest(schedule, from, "Synthetic real assignment"), OWNER);
        return new Fixture(employee, schedule, a.id(), a.configurationIssues().getFirst().id(), from, from.plusDays(7));
    }
    private SchedulePreview preview(Fixture f) { return previews.preview(f.employee(), range(f), OWNER); }
    private PreviewRequest range(Fixture f) { return new PreviewRequest(f.from(), f.to()); }
    private LocalDate date() { return LocalDate.of(2031, 1, 6).plusWeeks(sequence.getAndIncrement() * 2L); }
    private List<String> codes(DayPreview day) { return day.diagnostics().stream().map(Diagnostic::code).toList(); }
    private String url(long employee) { return "/api/attendance/employees/" + employee + "/scheduled-shifts/preview"; }
    private ShiftResponse shift(LocalDate from, LocalDate to) { return catalogs.createShift(new ShiftCreateRequest(code(), "Synthetic preview shift", MORNING_SHIFT, from, to, LocalTime.of(8, 0), LocalTime.NOON, LocalTime.of(7, 30), LocalTime.of(8, 30), LocalTime.of(11, 30), LocalTime.of(12, 30), (short) 0, (short) 0, "Synthetic fixture"), OWNER); }
    private long schedule(long shift) {
        List<WorkScheduleDayRequest> days = new ArrayList<>(); for (short weekday = 1; weekday <= 6; weekday++) days.add(new WorkScheduleDayRequest(weekday, MORNING_SHIFT, shift));
        return catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Synthetic preview schedule", days, "Synthetic fixture"), OWNER).id();
    }
    private long pending() {
        String unique = code();
        return id("insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,status) values (?,?,'Synthetic','Preview',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,(select id from employee_types where code='REGULAR'),DATE '2020-01-01','PENDING_ONBOARDING') returning id", unique, unique.toLowerCase(Locale.ROOT) + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2));
    }
    private long joined() {
        long employee = pending(); placement(employee, "EMPLOYEE", departmentId, teamId, LocalDate.of(2020, 1, 1), null);
        employeeService.confirmJoin(employee, LocalDate.of(2020, 1, 1), "Synthetic real HR confirmation", null, UsernamePasswordAuthenticationToken.authenticated(OWNER, "", List.of())); return employee;
    }
    private void placement(long employee, String level, Long department, Long team, LocalDate from, LocalDate to) { jdbc.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,reason,provenance) values (?,?,?,?,?,?,?,'Synthetic placement','INITIAL_ONBOARDING')", employee, department, team, positionId, level, from, to); }
    private void ceo(long employee, LocalDate from, LocalDate to) {
        if (from.equals(LocalDate.of(2020, 1, 1))) jdbc.update("delete from employee_assignments where employee_id=?", employee);
        else jdbc.update("update employee_assignments set effective_to=? where employee_id=?", from, employee);
        placement(employee, "CEO", null, null, from, to); placement(employee, "EMPLOYEE", departmentId, teamId, to, null);
    }
    private long rawAssignment(long employee, long schedule, LocalDate from, LocalDate to) { return id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values (?,?,?,?,?,'Synthetic source timeline') returning id", employee, schedule, from, to, ownerId); }
    private String member() { long employee = joined(); String username = code().toLowerCase(Locale.ROOT) + "@peoplebase.test"; jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username, employee); return username; }
    private String authorized() { String actor = member(); grant(actor, "ORGANIZATION", ScheduledShiftPreviewService.PREVIEW); return actor; }
    private void grant(String username, String scope, String permission) {
        long role = id("insert into roles(code,name,default_scope) values (?,'Synthetic preview role',?) returning id", code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from user_accounts where username=?", role, ownerId, username);
    }
    private long stored(Fixture f, int revision) { return id("insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,shift_id,shift_revision_id,organization_settings_id,business_timezone,created_by_id) values (?,?,'MORNING_SHIFT',?,?,?,?,?,?,'Asia/Ho_Chi_Minh',?) returning id", f.employee(), f.from(), revision, f.assignment(), f.schedule(), shiftId, shiftRevisionId, settingsId, ownerId); }
    private long resignation(long employee, LocalDate lwd) { return tx().execute(status -> { long source = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'RESIGNATION',?,?,'Synthetic LWD') returning id", code(), ownerId, employee); jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values (?,?,?,?)", source, employee, lwd, lwd); approve(source, lwd.plusDays(1)); return source; }); }
    private void approve(long source, LocalDate effective) { jdbc.update("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?", effective, source); }
    private long inactive(Fixture f, boolean published, boolean returned) {
        return tx().execute(status -> {
            LocalDate from = f.from().plusDays(2), end = f.from().plusDays(3);
            long source = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'TEMPORARY_INACTIVE',?,?,'Synthetic inactive source') returning id", code(), ownerId, f.employee());
            jdbc.update("insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date) values (?,?,?,?)", source, f.employee(), from, end); approve(source, from);
            if (published) {
                jdbc.update("update employee_status_periods set effective_to=? where employee_id=? and source_request_id is null", from, f.employee());
                jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,effective_to,source_request_id,actor_username) values (?,'TEMPORARILY_INACTIVE',?,?,?,?)", f.employee(), from, end.plusDays(1), source, OWNER);
            }
            if (returned) {
                jdbc.update("update temporary_inactive_requests set actual_end_date=?,end_reason='Synthetic actual return',ended_by_id=?,ended_at=CURRENT_TIMESTAMP where request_id=?", end, ownerId, source);
                jdbc.update("update workflow_requests set status='COMPLETED' where id=?", source);
                jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username) values (?,'ACTIVE',?,?,?)", f.employee(), end.plusDays(1), source, OWNER);
            }
            return source;
        });
    }
    private long[] counts() { return new long[]{count("select count(*) from scheduled_shifts"), count("select count(*) from attendance_issues"), count("select count(*) from audit_logs"), count("select count(*) from attendance_results"), count("select count(*) from attendance_periods")}; }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "PV" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT); }
    private TransactionTemplate tx() { return new TransactionTemplate(transactions); }
    private void await(CountDownLatch latch) { try { if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Snapshot test timeout"); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); } }
}
