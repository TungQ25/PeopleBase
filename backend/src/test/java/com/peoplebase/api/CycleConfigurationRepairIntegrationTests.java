package com.peoplebase.api;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.common.exception.*;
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

/** Real ASG writer anchors. Lifecycle/Payroll fixtures are facts, not engine E2E. */
@EnabledIfSystemProperty(named = "cycle.repair.test.url", matches = "jdbc:postgresql://(localhost:55444|peoplebase-cycle-repair-test:5432)/peoplebase_cycle_repair_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.show-sql=false",
        "logging.level.org.hibernate.SQL=WARN", "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.auth.rate-limit.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@Import(CycleConfigurationRepairIntegrationTests.TestTime.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
@Tag("lab")
class CycleConfigurationRepairIntegrationTests {
    private static final String OWNER = "repair.owner@peoplebase.test";
    private static final String REPAIR = CycleConfigurationRepairService.REPAIR;
    private static final String PROTECTED = CycleConfigurationRepairService.REPAIR_PROTECTED;
    private static final String MANAGE = AttendanceCycleService.MANAGE_CYCLE;
    private static final String URL = "/api/attendance/cycle-configuration-repairs";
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
    static class TestTime { @Bean @Primary MutableClock repairTestClock() { return new MutableClock(); } }
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("cycle.repair.test.url", "");
        if (!java.util.Set.of("jdbc:postgresql://peoplebase-cycle-repair-test:5432/peoplebase_cycle_repair_test", "jdbc:postgresql://localhost:55444/peoplebase_cycle_repair_test").contains(url))
            throw new IllegalStateException("Requires disposable Cycle repair database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "cycle_repair_test");
        properties.add("spring.datasource.password", () -> "");
    }
    @Autowired CycleConfigurationRepairService repairs;
    @Autowired ScheduleAssignmentService assignments;
    @Autowired AttendanceCycleService cycles;
    @Autowired ScheduleCatalogService catalogs;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired MutableClock clock;
    private long ownerId, settingsId, shiftId, shiftRevisionId, positionId, departmentId, teamId;
    private long workPolicyId, basisPolicyId, payrollPolicyId;

    @BeforeEach void resetClock() { clock.set(NOW); }
    @BeforeAll void fixtures() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_cycle_repair_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate(); assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT); assertThat(flyway.migrate().migrationsExecuted).isZero();
        for (String permission : List.of(REPAIR, PROTECTED)) {
            assertThat(count("select count(*) from permissions where code=? and active", permission)).isEqualTo(1);
            assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
            assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code=?", permission)).isZero();
        }
        ownerId = id("insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values (?,'SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id", OWNER);
        settingsId = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,CURRENT_TIMESTAMP) returning id", ownerId, ownerId);
        var shift = catalogs.createShift(new ShiftCreateRequest(code(), "Synthetic repair shift", MORNING_SHIFT,
                LocalDate.of(2020, 1, 1), null, LocalTime.of(8, 0), LocalTime.NOON,
                LocalTime.of(7, 30), LocalTime.of(8, 30), LocalTime.of(11, 30), LocalTime.of(12, 30),
                (short) 0, (short) 0, "Synthetic fixture"), OWNER);
        shiftId = shift.id(); shiftRevisionId = shift.revisions().getFirst().id();
        positionId = id("insert into positions(code,name) values (?,?) returning id", code(), code());
        departmentId = id("insert into departments(code,name) values (?,?) returning id", code(), code());
        teamId = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), departmentId);
        policyFixtures();
    }

    @Test void apiCreatesNewCycleAndResolvesOnlyTheAnchoredIssueToCommit() throws Exception {
        Fixture f = fixture(); String details = jdbc.queryForObject("select details from attendance_issues where id=?", String.class, f.issue());
        long shifts = count("select count(*) from scheduled_shifts"), periods = count("select count(*) from attendance_periods");
        var result = mvc.perform(post(URL).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(request(f))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("RESOLVED"))
                .andExpect(jsonPath("$.resolution").value("SOURCE_RESOLVED")).andReturn();
        long cycle = json.readTree(result.getResponse().getContentAsString()).get("cycleId").longValue();
        assertThat(cycles.get(cycle, OWNER).effectiveFrom()).isEqualTo(f.from());
        assertThat(cycles.get(cycle, OWNER).effectiveTo()).isEqualTo(f.to());
        assertThat(cycles.get(cycle, OWNER).inclusions()).singleElement().satisfies(i -> assertThat(i.scheduleId()).isEqualTo(f.schedule()));
        assertThat(assignments.list(f.employee(), null, OWNER)).singleElement().satisfies(a -> {
            assertThat(a.effectiveTo()).isNull(); assertThat(a.configurationIssues()).singleElement().satisfies(i -> {
                assertThat(i.state()).isEqualTo("RESOLVED"); assertThat(i.blocking()).isTrue(); assertThat(i.details()).isEqualTo(details);
            });
        });
        assertThat(audits(f)).isEqualTo(1); assertThat(count("select count(*) from scheduled_shifts")).isEqualTo(shifts);
        assertThat(count("select count(*) from attendance_periods")).isEqualTo(periods);
        assertThat(jdbc.queryForObject("select after_data->'values'->>'cycleId' from audit_logs where action='ATTENDANCE_CYCLE_CONFIGURATION_REPAIRED' and entity_id=?", String.class, f.issue())).isEqualTo(Long.toString(cycle));
    }

    @Test void approvedInactivePlanWithoutPublishedCoverageBlocksRepair() {
        Fixture f = fixture(); inactivePlan(f, false);
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void publishedInactiveSourceInsideRangeIsMetadataAndDoesNotGenerateWork() {
        Fixture f = fixture(); inactivePlan(f, true);
        assertThat(repairs.repair(request(f), OWNER).state()).isEqualTo("RESOLVED");
        assertThat(count("select count(*) from scheduled_shifts where employee_id=?", f.employee())).isZero();
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, f.employee())).isEqualTo("ACTIVE");
    }

    @Test void appendsToAnExplicitExistingCycleWithoutEditingOldMetadata() {
        Fixture f = fixture(); var cycle = emptyTarget(f.from(), f.to());
        var result = repairs.repair(existing(f, cycle.id()), OWNER);
        assertThat(result.configuration().createsCycle()).isFalse(); assertThat(result.configuration().createsInclusion()).isTrue();
        assertThat(cycles.get(cycle.id(), OWNER).inclusions()).hasSize(2);
        assertThat(cycles.get(cycle.id(), OWNER).code()).isEqualTo(cycle.code());
        assertThat(cycles.get(cycle.id(), OWNER).organizationSettingsId()).isEqualTo(cycle.organizationSettingsId());
    }

    @Test void adjacentMembershipsAreAddedWithoutClosingOrExtendingOldRows() {
        Fixture f = fixture(); long other = employee(); LocalDate split = f.from().plusDays(5);
        var second = assignments.create(other, new AssignmentCreateRequest(f.schedule(), split, "Synthetic later anchor"), OWNER);
        var cycle = emptyTarget(f.from(), f.to());
        var first = repairs.repair(new RepairRequest(f.issue(), split, cycle.id(), null, "Explicit first half"), OWNER);
        var next = repairs.repair(new RepairRequest(second.configurationIssues().getFirst().id(), f.to(), cycle.id(), null, "Explicit adjacent half"), OWNER);
        assertThat(next.inclusion().id()).isNotEqualTo(first.inclusion().id());
        assertThat(cycles.get(cycle.id(), OWNER).inclusions().stream().filter(i -> i.scheduleId().equals(f.schedule())))
                .extracting(InclusionResponse::effectiveTo).containsExactly(split, f.to());
    }

    @Test void partialExistingCoverageCannotBeExtendedOrMovedToAnotherCycle() {
        Fixture f = fixture(); long other = employee();
        var second = assignments.create(other, new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic same start"), OWNER);
        var cycle = emptyTarget(f.from(), f.to()); LocalDate split = f.from().plusDays(5);
        var first = repairs.repair(new RepairRequest(f.issue(), split, cycle.id(), null, "Explicit partial interval"), OWNER);
        long issue = second.configurationIssues().getFirst().id();
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(issue, f.to(), cycle.id(), null, "Cannot extend"), OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(issue, f.to(), null, request(f).newCycle(), "Cannot replace"), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(jdbc.queryForObject("select effective_to from attendance_cycle_schedules where id=?", LocalDate.class, first.inclusion().id())).isEqualTo(split);
        assertThat(jdbc.queryForObject("select state from attendance_issues where id=?", String.class, issue)).isEqualTo("OPEN");
    }

    @Test void periodLinkedIssueIsNotTreatedAsAnInitialAssignmentRepair() {
        Fixture f = fixture(); var cycle = emptyTarget(f.from(), f.to());
        long period = id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values (?,?,?,?) returning id", cycle.id(), f.from(), f.to().minusDays(1), ownerId);
        jdbc.update("update attendance_issues set period_id=? where id=?", period, f.issue());
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void catalogPermissionAloneDoesNotExpandToUsedConfigurationRepair() {
        Fixture f = fixture(); String member = member(); grant(member, "ORGANIZATION", MANAGE);
        assertThatThrownBy(() -> repairs.preview(request(f), member)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> repairs.repair(request(f), member)).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void commandDoesNotTrustAFormerPreviewAfterNewProtectedImpactAppears() {
        Fixture f = fixture(); String actor = authorized(); var request = request(f);
        assertThat(repairs.preview(request, actor).affectedAssignments()).hasSize(1);
        long other = employee(); rawAssignment(other, f.schedule(), f.from(), f.to());
        placement(other, "CEO", null, null, f.from().plusDays(3), f.from().plusDays(4));
        assertThatThrownBy(() -> repairs.repair(request, actor)).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void currentCeoIsProtectedEvenWhenItsAppointmentEndsBeforeTheSourceDate() {
        Fixture f = fixture(); placement(f.employee(), "CEO", null, null, LocalDate.of(2020, 1, 1), LocalDate.of(2030, 1, 1));
        String actor = authorized();
        assertThatThrownBy(() -> repairs.preview(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", PROTECTED); assertThat(repairs.repair(request(f), actor).state()).isEqualTo("RESOLVED");
    }

    @Test void deferredAuditFailureRollsBackNewCycleMembershipAndIssueResolution() {
        Fixture f = fixture(); String code = code();
        jdbc.execute("create function repair_test_failure() returns trigger language plpgsql as $$ begin if NEW.reason='REPAIR_FAIL_COMMIT' then raise exception using errcode='23514',message='REPAIR_TEST_COMMIT_FAILURE'; end if; return NEW; end $$");
        jdbc.execute("create constraint trigger repair_test_commit after insert on audit_logs deferrable initially deferred for each row execute function repair_test_failure()");
        try {
            var request = new RepairRequest(f.issue(), f.to(), null, new NewCycle(code, (short) 1, null, (short) 0), "REPAIR_FAIL_COMMIT");
            assertThatThrownBy(() -> repairs.repair(request, OWNER)).hasStackTraceContaining("REPAIR_TEST_COMMIT_FAILURE");
            assertThat(count("select count(*) from attendance_cycles where code=?", code)).isZero();
            assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", f.schedule())).isZero(); assertOpen(f);
        } finally { jdbc.execute("drop trigger repair_test_commit on audit_logs"); jdbc.execute("drop function repair_test_failure()"); }
    }

    @Test void directMaterializedShiftBlocksRepairWithoutChangingItsSources() {
        Fixture f = fixture(); long shift = scheduledShift(f);
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
        assertThat(count("select count(*) from scheduled_shifts where id=?", shift)).isEqualTo(1);
    }

    @Test void emptyLockedPayrollScopeBlocksEvenWithoutEmployeeRows() {
        Fixture f = fixture();
        tx().executeWithoutResult(status -> {
            var source = payrollSource(f.from());
            jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=CURRENT_TIMESTAMP where id=?", ownerId, source.snapshot());
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", source.snapshot(), source.period());
        });
        assertThat(count("select count(*) from payroll_work_credit_results where employee_id=?", f.employee())).isZero();
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void halfOpenImpactExcludesEmployeesWhoseAssignmentStartsAtTheEnd() {
        Fixture f = fixture(); long other = employee(); rawAssignment(other, f.schedule(), f.to(), null);
        placement(other, "CEO", null, null, f.from().plusDays(4), f.from().plusDays(5));
        assertThat(repairs.preview(request(f), authorized()).affectedAssignments()).extracting(AffectedAssignment::employeeId).containsExactly(f.employee());
    }

    @Test void hrHeadRequiresItsOwnProtectedPermission() {
        Fixture f = fixture();
        long hr = id("insert into departments(code,name,is_hr_department) values (?,?,true) returning id", code(), code());
        long team = id("insert into teams(code,name,department_id) values (?,?,?) returning id", code(), code(), hr);
        placement(f.employee(), "DEPARTMENT_MANAGER", hr, team, LocalDate.of(2020, 1, 1), null);
        jdbc.update("insert into manager_assignments(manager_id,department_id,management_level,effective_from) values (?,?,'DEPARTMENT_MANAGER',DATE '2020-01-01')", f.employee(), hr);
        assertThatThrownBy(() -> repairs.preview(request(f), authorized())).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void invalidSelectionRangeMarkersAndRequiredReasonAreRejected() {
        Fixture f = fixture();
        assertThatThrownBy(() -> repairs.preview(new RepairRequest(f.issue(), f.to(), null, null, null), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> repairs.preview(new RepairRequest(f.issue(), f.to(), 1L, request(f).newCycle(), null), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(f.issue(), f.from(), null, request(f).newCycle(), "Reason"), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> repairs.preview(new RepairRequest(f.issue(), f.to(), null, new NewCycle(code(), (short) 25, (short) 1, (short) 0), null), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(f.issue(), f.to(), null, request(f).newCycle(), "  "), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(f.issue(), f.to(), null, request(f).newCycle(), null), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertOpen(f);
    }

    @Test void legacyIssueWithoutExactAsgAuditCannotBeResolvedByGuessingDetails() {
        Fixture f = fixture(); long issue = id("insert into attendance_issues(employee_id,schedule_assignment_id,code,blocking,details,created_by_id) values (?,?,'ATTENDANCE_CYCLE_CONFIGURATION_ISSUE',true,'effectiveFrom=synthetic legacy text',?) returning id", f.employee(), f.assignment(), ownerId);
        assertThatThrownBy(() -> repairs.repair(new RepairRequest(issue, f.to(), null, request(f).newCycle(), "Reason"), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void lockedActorAndMissingGeneralCyclePermissionAreDenied() {
        Fixture f = fixture(); String actor = member(); grant(actor, "ORGANIZATION", REPAIR);
        assertThatThrownBy(() -> repairs.preview(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", MANAGE); jdbc.update("update user_accounts set status='LOCKED' where username=?", actor);
        assertThatThrownBy(() -> repairs.repair(request(f), actor)).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void openAttendancePeriodOfSelectedCycleBlocksAddingMembership() {
        Fixture f = fixture(); var cycle = emptyTarget(f.from(), f.to()); period(cycle.id(), f.from(), f.to(), false);
        assertThatThrownBy(() -> repairs.repair(existing(f, cycle.id()), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void pastOrStartedAssignmentAndClosedEmployeeSourcesFailClosed() {
        Fixture f = fixture(); clock.set(f.from().atTime(8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
        clock.set(f.from().plusDays(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(BusinessRuleException.class); clock.set(NOW);
        jdbc.update("update employees set status='RESIGNED',termination_date=? where id=?", f.from().minusDays(1), f.employee());
        assertThatThrownBy(() -> repairs.preview(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void previewIsReadOnlyAndIncludesSharedAssignmentsWithoutIssues() throws Exception {
        Fixture f = fixture(); long other = employee(); rawAssignment(other, f.schedule(), f.from().plusDays(2), f.to().minusDays(1));
        long cycles = count("select count(*) from attendance_cycles"), audits = count("select count(*) from audit_logs");
        mvc.perform(post(URL + "/preview").with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(new RepairRequest(f.issue(), f.to(), null, request(f).newCycle(), null))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedAssignments.length()").value(2))
                .andExpect(jsonPath("$.createsCycle").value(true)).andExpect(jsonPath("$.createsInclusion").value(true));
        assertThat(count("select count(*) from attendance_cycles")).isEqualTo(cycles); assertThat(count("select count(*) from audit_logs")).isEqualTo(audits); assertOpen(f);
    }

    @Test void protectedTargetOnlyInTheMiddleOfSharedRangeIsNotMissed() {
        Fixture f = fixture(); long other = employee(); rawAssignment(other, f.schedule(), f.from(), f.to());
        placement(other, "CEO", null, null, f.from().plusDays(3), f.from().plusDays(4));
        String actor = authorized();
        assertThatThrownBy(() -> repairs.preview(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> repairs.repair(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", PROTECTED);
        assertThatThrownBy(() -> repairs.repair(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", PROTECTED);
        assertThat(repairs.repair(request(f), actor).configuration().affectedAssignments()).hasSize(2);
    }

    @Test void wholeImpactAuthorityIsCheckedBeforeReportingEmployeeSourceFacts() {
        Fixture f = fixture(); long other = employee(); rawAssignment(other, f.schedule(), f.from(), f.to());
        placement(other, "CEO", null, null, f.from().plusDays(2), f.from().plusDays(3));
        jdbc.update("update employees set status='RESIGNED',termination_date=? where id=?", f.from().minusDays(1), f.employee());
        String actor = authorized();
        assertThatThrownBy(() -> repairs.preview(request(f), actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> repairs.repair(request(f), actor)).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void rawAndRevisedEvidenceUseTheSourceDayAndKeepOldLogs() {
        Fixture raw = fixture(); Instant boundary = raw.from().atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        manualLog(raw.employee(), boundary);
        assertThatThrownBy(() -> repairs.repair(request(raw), OWNER)).isInstanceOf(ConflictException.class); assertOpen(raw);
        Fixture revised = fixture(); Instant revisedBoundary = revised.from().atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        long old = manualLog(revised.employee(), revisedBoundary.minusSeconds(1));
        jdbc.update("insert into attendance_log_revisions(log_id,revision_no,event_at,is_voided,actor_id,reason) values (?,1,?,false,?,'Synthetic revision')", old, revisedBoundary.atOffset(ZoneOffset.UTC), ownerId);
        assertThatThrownBy(() -> repairs.repair(request(revised), OWNER)).isInstanceOf(ConflictException.class); assertOpen(revised);
        Fixture past = fixture(); long preserved = manualLog(past.employee(), past.from().atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().minusSeconds(1));
        assertThat(repairs.repair(request(past), OWNER).state()).isEqualTo("RESOLVED");
        assertThat(count("select count(*) from attendance_logs where id=?", preserved)).isEqualTo(1);
    }

    @Test void repeatableReadOuterCommandIsRejected() {
        Fixture f = fixture(); var tx = tx(); tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> tx.execute(status -> repairs.repair(request(f), OWNER))).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void reuseCoverageResolvesOneIssueAndPreservesEveryOtherIssueUntilReviewed() {
        Fixture f = fixture(); long other = employee(); var second = assignments.create(other, new AssignmentCreateRequest(f.schedule(), f.from().plusDays(1), "Synthetic second ASG"), OWNER);
        long secondIssue = second.configurationIssues().getFirst().id();
        var first = repairs.repair(request(f), OWNER);
        assertThat(jdbc.queryForObject("select state from attendance_issues where id=?", String.class, secondIssue)).isEqualTo("OPEN");
        var resolved = repairs.repair(new RepairRequest(secondIssue, f.to(), first.cycleId(), null, "Review same coverage for second issue"), OWNER);
        assertThat(resolved.configuration().createsInclusion()).isFalse(); assertThat(resolved.inclusion().id()).isEqualTo(first.inclusion().id());
        assertThat(resolved.configuration().affectedAssignments()).extracting(AffectedAssignment::employeeId).containsExactly(other);
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", f.schedule())).isEqualTo(1);
        assertThatThrownBy(() -> repairs.repair(existing(f, first.cycleId()), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(audits(f)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("update attendance_issues set details='Cannot rewrite resolved history' where id=?", f.issue())).hasStackTraceContaining("immutable");
    }

    @Test void sealedAttendancePeriodAlsoBlocksMembershipExpansion() {
        Fixture f = fixture(); var cycle = emptyTarget(f.from(), f.to()); period(cycle.id(), f.from(), f.to(), true);
        assertThatThrownBy(() -> repairs.repair(existing(f, cycle.id()), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void splitPermissionAndScopeCannotBeCombined() {
        Fixture f = fixture(); String actor = member(); grant(actor, "SELF", REPAIR); grant(actor, "ORGANIZATION", MANAGE);
        assertThatThrownBy(() -> repairs.preview(request(f), actor)).isInstanceOf(AccessDeniedException.class); assertOpen(f);
    }

    @Test void theoreticalPayrollRowWithNoAssignmentOrShiftStillBlocksBySchedule() {
        Fixture f = fixture(); long other = employee();
        tx().executeWithoutResult(status -> {
            var source = payrollSource(f.from());
            jdbc.update("insert into payroll_work_credit_results(snapshot_id,period_id,employee_id,work_date,slot,schedule_id,shift_id,shift_revision_id,work_credit_policy_id,standard_minutes,payable_normal_minutes,reason_code) values (?,?,?,?,'MORNING_SHIFT',?,?,?,?,0,0,'NOT_REQUIRED')", source.snapshot(), source.period(), other, f.from(), f.schedule(), shiftId, shiftRevisionId, workPolicyId);
        });
        assertThat(count("select count(*) from employee_schedule_assignments where employee_id=?", other)).isZero();
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); assertOpen(f);
    }

    @Test void unknownAndServerOwnedFieldsUseApiErrors() throws Exception {
        mvc.perform(post(URL + "/preview").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors").isMap());
        Fixture f = fixture();
        String unknown = json.writeValueAsString(request(f)).replace("\"issueId\":", "\"employeeId\":1,\"issueId\":");
        mvc.perform(post(URL).with(user(OWNER)).contentType("application/json").content(unknown)).andExpect(status().isBadRequest());
        assertThatThrownBy(() -> repairs.preview(new RepairRequest(Long.MAX_VALUE, f.to(), null, request(f).newCycle(), null), OWNER)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> repairs.preview(existing(f, Long.MAX_VALUE), OWNER)).isInstanceOf(ResourceNotFoundException.class); assertOpen(f);
    }

    @Test void concurrentRepairsOfSameIssueCreateExactlyOneCycleMembershipAndAudit() throws Exception {
        Fixture f = fixture(); var request = request(f); var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> repairAfter(start, request)); var two = workers.submit(() -> repairAfter(start, request)); start.countDown();
            assertThat((one.get(20, TimeUnit.SECONDS) ? 1 : 0) + (two.get(20, TimeUnit.SECONDS) ? 1 : 0)).isEqualTo(1);
        }
        assertThat(audits(f)).isEqualTo(1); assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", f.schedule())).isEqualTo(1);
    }

    @Test void concurrentDifferentIssuesReuseOneMembershipInTheChosenCycle() throws Exception {
        Fixture f = fixture(); long other = employee();
        var second = assignments.create(other, new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic second anchor"), OWNER);
        var cycle = emptyTarget(f.from(), f.to()); var start = new CountDownLatch(1);
        var firstRequest = existing(f, cycle.id()); var secondRequest = new RepairRequest(second.configurationIssues().getFirst().id(), f.to(), cycle.id(), null, "Synthetic second review");
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> { await(start); return repairs.repair(firstRequest, OWNER); });
            var two = workers.submit(() -> { await(start); return repairs.repair(secondRequest, OWNER); }); start.countDown();
            assertThat(one.get(20, TimeUnit.SECONDS).inclusion().id()).isEqualTo(two.get(20, TimeUnit.SECONDS).inclusion().id());
        }
        assertThat(count("select count(*) from attendance_cycle_schedules where schedule_id=?", f.schedule())).isEqualTo(1);
        assertThat(count("select count(*) from attendance_issues where schedule_assignment_id in (?,?) and state='RESOLVED'", f.assignment(), second.id())).isEqualTo(2);
    }

    @Test void repairCommitsBeforeWaitingRealAssignmentReadsCoverage() throws Exception {
        Fixture f = fixture(); long other = employee(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> { var result = repairs.repair(request(f), OWNER); blocker.set(pid()); locked.countDown(); await(release); return result; }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var assignment = workers.submit(() -> assignments.create(other, new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic waiting ASG"), OWNER));
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(20, TimeUnit.SECONDS).state()).isEqualTo("RESOLVED"); assertThat(assignment.get(20, TimeUnit.SECONDS).configurationIssues()).isEmpty();
        }
    }

    @Test void realAssignmentCommitsBeforeWaitingRepairRecalculatesAllImpacts() throws Exception {
        Fixture f = fixture(); long other = employee(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                var result = assignments.create(other, new AssignmentCreateRequest(f.schedule(), f.from(), "Synthetic racing ASG"), OWNER);
                blocker.set(pid()); locked.countDown(); await(release); return result;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue(); var repair = workers.submit(() -> repairs.repair(request(f), OWNER));
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            var created = holder.get(20, TimeUnit.SECONDS); assertThat(repair.get(20, TimeUnit.SECONDS).configuration().affectedAssignments()).hasSize(2);
            assertThat(jdbc.queryForObject("select state from attendance_issues where id=?", String.class, created.configurationIssues().getFirst().id())).isEqualTo("OPEN");
        }
    }

    @Test void ordinaryCycleCreateCommitsBeforeRepairRechecksTheSelectedNewCode() throws Exception {
        Fixture f = fixture(); long unused = schedule(); String code = code(); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        var request = new RepairRequest(f.issue(), f.to(), null, new NewCycle(code, (short) 1, null, (short) 0), "Synthetic explicit new Cycle");
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> {
                var result = cycles.create(new CycleCreateRequest(code, (short) 1, null, (short) 0, f.from(), f.to(), List.of(new InclusionCreateRequest(unused, f.from(), f.to())), "Synthetic catalog race"), OWNER);
                blocker.set(pid()); locked.countDown(); await(release); return result;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue(); var repair = workers.submit(() -> { try { repairs.repair(request, OWNER); return true; } catch (ConflictException expected) { return false; } });
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(20, TimeUnit.SECONDS).id()).isPositive(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse();
        }
        assertOpen(f);
    }

    @Test void repairCommitsBeforeOrdinaryCycleCreateRechecksNewCode() throws Exception {
        Fixture f = fixture(); long unused = schedule(); var request = request(f); var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var blocker = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var holder = workers.submit(() -> tx().execute(status -> { var result = repairs.repair(request, OWNER); blocker.set(pid()); locked.countDown(); await(release); return result; }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            var create = workers.submit(() -> {
                try { cycles.create(new CycleCreateRequest(request.newCycle().code(), (short) 1, null, (short) 0, f.from(), f.to(), List.of(new InclusionCreateRequest(unused, f.from(), f.to())), "Synthetic catalog race"), OWNER); return true; }
                catch (ConflictException expected) { return false; }
            });
            try { awaitBlocked(blocker.get()); } finally { release.countDown(); }
            assertThat(holder.get(20, TimeUnit.SECONDS).state()).isEqualTo("RESOLVED"); assertThat(create.get(20, TimeUnit.SECONDS)).isFalse();
        }
    }

    @Test void newImpactInsertedWhileScheduleIsLockedRequiresAFreshAttempt() throws Exception {
        Fixture f = fixture(); long other = employee(); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockRow(connection, "work_schedules", f.schedule());
            var repair = worker.submit(() -> { try { repairs.repair(request(f), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var statement = connection.prepareStatement("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values (?,?,?,?,?,'Synthetic racing FK source')")) {
                    statement.setQueryTimeout(10); statement.setLong(1, other); statement.setLong(2, f.schedule()); statement.setObject(3, f.from()); statement.setObject(4, f.to()); statement.setLong(5, ownerId); statement.executeUpdate();
                }
                connection.commit(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertOpen(f); assertThat(repairs.repair(request(f), OWNER).configuration().affectedAssignments()).hasSize(2);
    }

    @Test void workflowSourceInsertedWhileEmployeeWaitsRequiresFreshRetry() throws Exception {
        Fixture f = fixture(); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockRow(connection, "employees", f.employee());
            var repair = worker.submit(() -> { try { repairs.repair(request(f), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try {
                awaitBlocked(blocker); long source;
                try (var statement = connection.prepareStatement("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'RESIGNATION',?,?,'Synthetic new source') returning id")) {
                    statement.setQueryTimeout(10); statement.setString(1, code()); statement.setLong(2, ownerId); statement.setLong(3, f.employee());
                    try (var result = statement.executeQuery()) { assertThat(result.next()).isTrue(); source = result.getLong(1); }
                }
                try (var statement = connection.prepareStatement("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date) values (?,?,?)")) {
                    statement.setLong(1, source); statement.setLong(2, f.employee()); statement.setObject(3, f.to()); statement.executeUpdate();
                }
                connection.commit(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertOpen(f); assertThat(repairs.repair(request(f), OWNER).state()).isEqualTo("RESOLVED");
    }

    @Test void lwdApprovedWhileWaitingForWorkflowIsReRead() throws Exception {
        Fixture f = fixture(); LocalDate lwd = f.from().minusDays(1);
        long workflow = tx().execute(status -> {
            long source = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'RESIGNATION',?,?,'Synthetic draft resignation') returning id", code(), ownerId, f.employee());
            jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values (?,?,?,?)", source, f.employee(), lwd, lwd); return source;
        });
        var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockRow(connection, "workflow_requests", workflow);
            var repair = worker.submit(() -> { try { repairs.repair(request(f), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var statement = connection.prepareStatement("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?")) {
                    statement.setObject(1, lwd.plusDays(1)); statement.setLong(2, workflow); statement.executeUpdate();
                }
                connection.commit(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertOpen(f);
    }

    @Test void revokedAuthorityWhileWaitingForOwnerPolicyCannotUsePreviewApproval() throws Exception {
        Fixture f = fixture(); String actor = member(); grant(actor, "ORGANIZATION", MANAGE); long role = grant(actor, "ORGANIZATION", REPAIR);
        repairs.preview(request(f), actor); var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockRow(connection, "user_accounts", ownerId);
            var repair = worker.submit(() -> { try { repairs.repair(request(f), actor); return true; } catch (AccessDeniedException expected) { return false; } });
            try {
                awaitBlocked(blocker);
                try (var statement = connection.prepareStatement("update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where role_id=?")) {
                    statement.setLong(1, ownerId); statement.setLong(2, role); statement.executeUpdate();
                }
                connection.commit(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse();
            } finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertOpen(f);
    }

    @Test void zzSettingsPartitionsUseEveryApprovedSourceZone() {
        Fixture f = fixture(); LocalDate cut = f.from().plusDays(3);
        tx().executeWithoutResult(status -> {
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", cut, settingsId);
            long future = id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,2,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP) returning id", cut, ownerId, ownerId);
            var preview = repairs.preview(request(f), OWNER);
            assertThat(preview.sourceSettings()).hasSize(2).extracting(SourceSettings::settingsId).containsExactly(settingsId, future);
            manualLog(f.employee(), cut.plusDays(1).atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant());
            assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(ConflictException.class); status.setRollbackOnly();
        });
        assertOpen(f);
    }

    @Test void zzzMidnightAfterWaitingForSourceSettingsInvalidatesTheCommand() throws Exception {
        Fixture f = fixture();
        long future = tx().execute(status -> {
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where id=?", f.from(), settingsId);
            return id("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id,approved_by_id,approved_at) values (1,2,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP) returning id", f.from(), ownerId, ownerId);
        });
        var worker = Executors.newSingleThreadExecutor();
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false); int blocker = lockRow(connection, "organization_settings", future);
            var repair = worker.submit(() -> { try { repairs.repair(request(f), OWNER); return true; } catch (ConflictException expected) { return false; } });
            try { awaitBlocked(blocker); clock.set(f.from().atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant()); connection.commit(); assertThat(repair.get(20, TimeUnit.SECONDS)).isFalse(); }
            finally { connection.rollback(); }
        } finally { worker.shutdownNow(); }
        assertOpen(f);
    }

    @Test void zzzzMissingApprovedSourceSettingsDoesNotResolveTheIssue() {
        LocalDate from = LocalDate.of(2090, 1, 1); long employee = employee(), schedule = schedule();
        var a = assignments.create(employee, new AssignmentCreateRequest(schedule, from, "Synthetic source before Settings closure"), OWNER);
        var f = new Fixture(employee, schedule, a.id(), a.configurationIssues().getFirst().id(), from, from.plusDays(5));
        tx().executeWithoutResult(status -> {
            jdbc.update("update organization_settings set effective_to=?,version=version+1 where effective_to is null", from);
            jdbc.update("insert into organization_settings(singleton_key,revision,business_timezone,effective_from,created_by_id) values (1,3,'Asia/Tokyo',?,?)", from, ownerId);
        });
        assertThatThrownBy(() -> repairs.repair(request(f), OWNER)).isInstanceOf(BusinessRuleException.class); assertOpen(f);
    }

    private boolean repairAfter(CountDownLatch start, RepairRequest request) { await(start); try { repairs.repair(request, OWNER); return true; } catch (ConflictException expected) { return false; } }
    private int pid() { return jdbc.queryForObject("select pg_backend_pid()", Integer.class); }
    private int lockRow(Connection connection, String table, long id) throws Exception {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("select pg_backend_pid() from " + table + " where id=" + id + " for update")) { assertThat(result.next()).isTrue(); return result.getInt(1); }
    }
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

    private record Fixture(long employee, long schedule, long assignment, long issue, LocalDate from, LocalDate to) {}
    private Fixture fixture() {
        long employee = employee(), schedule = schedule(); LocalDate from = date();
        var a = assignments.create(employee, new AssignmentCreateRequest(schedule, from, "Synthetic real ASG anchor"), OWNER);
        return new Fixture(employee, schedule, a.id(), a.configurationIssues().getFirst().id(), from, from.plusDays(10));
    }
    private RepairRequest request(Fixture f) { return new RepairRequest(f.issue(), f.to(), null, new NewCycle(code(), (short) 1, null, (short) 0), "Synthetic explicit configuration repair"); }
    private RepairRequest existing(Fixture f, long cycle) { return new RepairRequest(f.issue(), f.to(), cycle, null, "Synthetic explicit existing Cycle repair"); }
    private CycleResponse emptyTarget(LocalDate from, LocalDate to) { return cycles.create(new CycleCreateRequest(code(), (short) 1, null, (short) 0, from, to, List.of(new InclusionCreateRequest(schedule(), from, to)), "Synthetic existing Cycle"), OWNER); }
    private LocalDate date() { return LocalDate.of(2031, 1, 1).plusMonths(sequence.getAndIncrement() * 2L).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)); }
    private long schedule() {
        List<WorkScheduleDayRequest> pattern = new ArrayList<>();
        for (short weekday = 1; weekday <= 6; weekday++) pattern.add(new WorkScheduleDayRequest(weekday, MORNING_SHIFT, shiftId));
        return catalogs.createSchedule(new WorkScheduleCreateRequest(code(), "Synthetic repair schedule", pattern, "Synthetic fixture"), OWNER).id();
    }
    private long employee() {
        String unique = code();
        return id("insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status) values (?,?,'Synthetic','Repair',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,(select id from employee_types where code='REGULAR'),DATE '2020-01-01',DATE '2020-01-01','ACTIVE') returning id", unique, unique.toLowerCase(Locale.ROOT) + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2));
    }
    private void placement(long employee, String level, Long department, Long team, LocalDate from, LocalDate to) {
        jdbc.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,reason,provenance) values (?,?,?,?,?,?,?,'Synthetic placement','INITIAL_ONBOARDING')", employee, department, team, positionId, level, from, to);
    }
    private long rawAssignment(long employee, long schedule, LocalDate from, LocalDate to) { return id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values (?,?,?,?,?,'Synthetic source assignment') returning id", employee, schedule, from, to, ownerId); }
    private String member() {
        long employee = employee(); String username = code().toLowerCase(Locale.ROOT) + "@peoplebase.test";
        jdbc.update("insert into user_accounts(username,account_type,employee_id,status,password_hash,activated_at,password_changed_at) values (?,'MEMBER',?,'ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", username, employee); return username;
    }
    private String authorized() { String actor = member(); grant(actor, "ORGANIZATION", MANAGE); grant(actor, "ORGANIZATION", REPAIR); return actor; }
    private long grant(String username, String scope, String permission) {
        long role = id("insert into roles(code,name,default_scope) values (?,'Synthetic repair role',?) returning id", code(), scope);
        jdbc.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=?", role, permission);
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select id,?,CURRENT_TIMESTAMP-interval '1 day',?,'Synthetic grant' from user_accounts where username=?", role, ownerId, username); return role;
    }
    private long scheduledShift(Fixture f) { return id("insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,shift_id,shift_revision_id,organization_settings_id,business_timezone,created_by_id) values (?,?,'MORNING_SHIFT',1,?,?,?,?,?,'Asia/Ho_Chi_Minh',?) returning id", f.employee(), f.from(), f.assignment(), f.schedule(), shiftId, shiftRevisionId, settingsId, ownerId); }
    private long manualLog(long employee, Instant time) { return id("insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key) values (?,'MANUAL','CHECK_IN',?,?,'Synthetic source evidence',?) returning id", employee, time.atOffset(ZoneOffset.UTC), ownerId, code()); }
    private void period(long cycle, LocalDate from, LocalDate to, boolean sealed) {
        tx().executeWithoutResult(status -> {
            long period = id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values (?,?,?,?) returning id", cycle, from, to.minusDays(1), ownerId);
            if (sealed) {
                jdbc.update("update attendance_periods set state='REVIEWING',version=version+1 where id=?", period);
                long version = id("insert into attendance_period_versions(period_id,version_no,reviewed_by_id,reviewed_at,created_by_id) values (?,1,?,CURRENT_TIMESTAMP,?) returning id", period, ownerId, ownerId);
                jdbc.update("update attendance_period_versions set finalized_by_id=?,finalized_at=CURRENT_TIMESTAMP where id=?", ownerId, version);
                jdbc.update("update attendance_periods set state='FINALIZED',current_finalized_version_no=1,version=version+1 where id=?", period);
            }
        });
    }
    private record PayrollSource(long period, long snapshot) {}
    private PayrollSource payrollSource(LocalDate date) {
        long period = id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values (?,'REPAIR_TEST',?,?,?,?) returning id", code(), date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()), date.withDayOfMonth(date.lengthOfMonth()), payrollPolicyId);
        long snapshot = id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values (?,1,?,?,?,?) returning id", period, payrollPolicyId, workPolicyId, basisPolicyId, ownerId); return new PayrollSource(period, snapshot);
    }
    private void policyFixtures() {
        long asset = id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values (?,?,'application/pdf',1,'INTERNAL',?,CURRENT_TIMESTAMP) returning id", code(), "a".repeat(64), ownerId);
        workPolicyId = id("insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        basisPolicyId = id("insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at) values (1,daterange(DATE '2020-01-01',NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],?,?,CURRENT_TIMESTAMP) returning id", asset, ownerId);
        payrollPolicyId = id("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values ('REPAIR_TEST',1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,?,?,CURRENT_TIMESTAMP) returning id", workPolicyId, basisPolicyId, asset, ownerId);
    }
    private void inactivePlan(Fixture f, boolean published) {
        tx().executeWithoutResult(status -> {
            LocalDate from = f.from().plusDays(3), end = f.from().plusDays(5);
            long source = id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'TEMPORARY_INACTIVE',?,?,'Synthetic future inactive plan') returning id", code(), ownerId, f.employee());
            jdbc.update("insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date) values (?,?,?,?)", source, f.employee(), from, end);
            jdbc.update("update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?", from, source);
            if (published) jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,effective_to,source_request_id,actor_username) values (?,'TEMPORARILY_INACTIVE',?,?,?,?)", f.employee(), from, end.plusDays(1), source, OWNER);
        });
    }
    private void assertOpen(Fixture f) { assertThat(jdbc.queryForObject("select state from attendance_issues where id=?", String.class, f.issue())).isEqualTo("OPEN"); assertThat(audits(f)).isZero(); }
    private long audits(Fixture f) { return count("select count(*) from audit_logs where action='ATTENDANCE_CYCLE_CONFIGURATION_REPAIRED' and entity_id=?", f.issue()); }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "RP" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT); }
    private TransactionTemplate tx() { return new TransactionTemplate(transactions); }
}
