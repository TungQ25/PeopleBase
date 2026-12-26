package com.peoplebase.api;

import static com.peoplebase.api.attendance.enums.AttendanceEventType.*;
import static com.peoplebase.api.attendance.enums.AttendanceSlot.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.ReviewAction;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.ReviewRequest;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.CreateRequest;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.StartReview;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.FinalizeRequest;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReopenRequest;
import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.*;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.SelfRequest;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.OnBehalfRequest;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.Operation;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.Receipt;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.WorkflowCommand;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import com.peoplebase.api.attendance.repository.AttendanceReadRepository;
import com.peoplebase.api.attendance.repository.AttendancePeriodCoverageRepository;
import com.peoplebase.api.attendance.repository.MissingAttendanceRequestRepository;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.attendance.repository.AttendancePayrollSource;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollFoundation;
import com.peoplebase.api.payroll.service.PayrollInputFoundation;
import com.peoplebase.api.payroll.service.PayrollInputValidation;
import com.peoplebase.api.payroll.service.PayrollInputService;
import com.peoplebase.api.payroll.service.PayrollInputConfirmationService;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.ConfirmInput;
import com.peoplebase.api.payroll.service.PayrollImportService;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.ImportRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.EnterDeductions;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.EnterManual;
import com.peoplebase.api.payroll.service.CompensationFoundation;
import com.peoplebase.api.payroll.service.PayrollPlanFoundation;
import com.peoplebase.api.payroll.service.PayrollEmploymentResolver;
import com.peoplebase.api.payroll.service.PayrollContractResolver;
import com.peoplebase.api.payroll.service.PayrollParticipationResolver;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Blocker;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.Outcome;
import com.peoplebase.api.payroll.service.PayrollParticipationResolver.Day;
import static com.peoplebase.api.payroll.service.PayrollParticipationResolver.Result.*;
import static com.peoplebase.api.payroll.service.PayrollContractResolver.Result.*;
import com.peoplebase.api.payroll.service.PayrollEmploymentResolver.Result;
import com.peoplebase.api.payroll.service.PayrollPlanAssignmentService;
import com.peoplebase.api.payroll.dto.PayrollPlanDtos;
import com.peoplebase.api.payroll.service.CompensationEligibility;
import com.peoplebase.api.payroll.service.CompensationService;
import com.peoplebase.api.payroll.dto.CompensationDtos.Assign;
import com.peoplebase.api.payroll.dto.CompensationDtos.AllowanceCode;
import com.peoplebase.api.payroll.dto.CompensationDtos.End;
import com.peoplebase.api.payroll.dto.CompensationDtos.Revise;
import java.math.BigDecimal;
import com.peoplebase.api.payroll.service.WorkCreditPolicyService;
import com.peoplebase.api.payroll.dto.WorkCreditDecisionDtos;
import com.peoplebase.api.payroll.service.WorkCreditDecisionService;
import com.peoplebase.api.payroll.service.PayrollOvertimeBasisService;
import com.peoplebase.api.payroll.service.PayrollOvertimeFoundation;
import com.peoplebase.api.payroll.service.PayrollKpiBonusFoundation;
import com.peoplebase.api.payroll.service.PayrollKpiBonusSourceResolver;
import com.peoplebase.api.payroll.service.PayrollKpiBonusEligibilityService;
import com.peoplebase.api.payroll.service.PayrollKpiBonusCutoffService;
import com.peoplebase.api.payroll.service.PayrollKpiBonusAmountService;
import com.peoplebase.api.payroll.service.PayrollKpiBonusReconciliationService;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.service.PayrollKpiBonusCutoffService.Timing;
import com.peoplebase.api.payroll.service.WorkCreditFoundation;
import com.peoplebase.api.payroll.service.PayableWorkMinutesService;
import com.peoplebase.api.payroll.service.StandardWorkMinutesService;
import com.peoplebase.api.payroll.service.WorkCreditSourceService;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver;
import com.peoplebase.api.payroll.service.WorkCreditScheduleResolver.Pattern;
import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
import com.peoplebase.api.attendance.enums.CalendarDayType;
import com.peoplebase.api.payroll.service.PayrollPolicyService;
import com.peoplebase.api.payroll.service.PayrollPeriodService;
import com.peoplebase.api.payroll.service.PayrollReadinessService;
import com.peoplebase.api.payroll.service.PayrollEmployeeSnapshotService;
import com.peoplebase.api.payroll.service.PayrollWorkCreditSnapshotService;
import com.peoplebase.api.payroll.service.PayrollInputSnapshotService;
import com.peoplebase.api.payroll.service.PayrollSnapshotSealService;
import com.peoplebase.api.payroll.dto.PayrollInputLockDtos;
import com.peoplebase.api.payroll.service.PayrollEmployeeSnapshotService.Kind;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.Create;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.UpdateMetadata;
import com.peoplebase.api.payroll.dto.PayrollPolicyDtos;
import com.peoplebase.api.payroll.service.OvertimeBasisPolicyService;
import com.peoplebase.api.payroll.dto.OvertimeBasisPolicyDtos;
import com.peoplebase.api.payroll.dto.WorkCreditPolicyDtos.Register;
import com.peoplebase.api.payroll.service.PayrollFoundation.Command;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.Target;
import com.peoplebase.api.attendance.entity.AttendancePeriod.State;
import com.peoplebase.api.leave.dto.LeaveRequestDtos;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos;
import com.peoplebase.api.leave.service.LeaveRequestService;
import com.peoplebase.api.leave.service.LeaveWorkflowService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
@Import(ManualAttendanceIntegrationTests.TestTime.class)
@Tag("lab")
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
        p.add("app.payroll.input.archive-root", () -> archive.toString());
        p.add("app.payroll.payslip.archive-root", () -> payslipArchive.toString());
        p.add("app.attendance.self-checkin.enabled", () -> "true");
        p.add("app.attendance.self-checkin.audit-secret", () -> {byte[] fake=new byte[32];Arrays.fill(fake,(byte)2);return Base64.getEncoder().encodeToString(fake);});
        if (!URL.equals(System.getProperty("manual.entry.test.url")))
            throw new IllegalStateException("Requires isolated MANUAL fixture");
        p.add("spring.datasource.url", () -> URL);
        p.add("spring.datasource.username", () -> "manual_entry_test");
        p.add("spring.datasource.password", () -> "");
    }

    @Autowired ManualAttendanceService manual;
    @Autowired AttendanceExceptionFoundation exceptions;
    @Autowired AttendancePeriodFoundation periods;
    @Autowired PayrollFoundation payroll;
    @Autowired CompensationFoundation compensation;
    @Autowired PayrollInputFoundation inputAccess;
    @Autowired PayrollPlanFoundation plans;
    @Autowired PayrollEmploymentResolver employment;
    @Autowired PayrollContractResolver payrollContracts;
    @Autowired PayrollParticipationResolver participation;
    @Autowired PayrollPlanEligibilityService planEligibility;
    @Autowired PayrollPlanAssignmentService planAssignments;
    @Autowired PayrollInputValidation inputValidation;
    @Autowired PayrollInputService payrollInputs;
    @Autowired PayrollInputConfirmationService inputConfirmations;
    @Autowired PayrollImportService payrollImports;
    @org.junit.jupiter.api.io.TempDir static Path archive;
    @org.junit.jupiter.api.io.TempDir static Path payslipArchive;
    @Autowired CompensationEligibility eligibility;
    @Autowired CompensationService compensationService;
    @Autowired WorkCreditPolicyService workCredit;
    @Autowired WorkCreditDecisionService creditDecisions;
    @Autowired PayrollOvertimeBasisService hourlyBasis;
    @Autowired PayrollOvertimeFoundation payrollOvertime;
    @Autowired PayrollKpiBonusFoundation kpiBonus;
    @Autowired PayrollKpiBonusSourceResolver bonusSources;
    @Autowired PayrollKpiBonusEligibilityService bonusEligibility;
    @Autowired PayrollKpiBonusCutoffService bonusCutoff;
    @Autowired PayrollKpiBonusAmountService bonusAmounts;
    @Autowired PayrollKpiBonusReconciliationService bonusReconciliation;
    @Autowired PayrollKpiBonusSourceStore bonusStore;
    @Autowired WorkCreditFoundation credits;
    @Autowired PayableWorkMinutesService payableWork;
    @Autowired StandardWorkMinutesService standardWork;
    @Autowired WorkCreditSourceService creditSources;
    @Autowired WorkCreditScheduleResolver creditSchedules;
    @Autowired WorkCalendarService workCalendar;
    @Autowired WorkCalendarAdjustmentService calendarAdjustments;
    @Autowired PayrollPolicyService payrollPolicies;
    @Autowired PayrollPeriodService salaryPeriods;
    @Autowired PayrollReadinessService payrollReadiness;
    @Autowired PayrollEmployeeSnapshotService employeeSnapshot;
    @Autowired PayrollWorkCreditSnapshotService workSnapshot;
    @Autowired PayrollInputSnapshotService inputSnapshot;
    @Autowired PayrollSnapshotSealService snapshotSeal;
    @Autowired com.peoplebase.api.payroll.repository.PayrollCalculationStore calculationStore;
    @Autowired com.peoplebase.api.payroll.service.PayrollOfficialWorkCreditService officialWorkCredit;
    @Autowired com.peoplebase.api.payroll.repository.PayrollRunCreditStore runCredits;
    @Autowired com.peoplebase.api.payroll.service.PayrollInputLockService inputLocks;
    @Autowired com.peoplebase.api.payroll.service.PayrollMealScheduleService mealSchedules;
    @Autowired com.peoplebase.api.payroll.service.PayrollCompensationCalculator compensationCalculator;
    @Autowired com.peoplebase.api.payroll.repository.PayrollCalculationItemStore calculationItems;
    @Autowired com.peoplebase.api.payroll.service.PayrollCalculationService calculationEngine;
    @Autowired com.peoplebase.api.payroll.service.PayrollRunQueryService payrollRuns;
    @Autowired com.peoplebase.api.payroll.service.PayrollRunService runCommands;
    @Autowired com.peoplebase.api.payroll.service.PayrollIssueService payrollIssues;
    @Autowired com.peoplebase.api.payroll.service.PayrollPayslipQueryService payslipQueries;
    @Autowired com.peoplebase.api.payroll.service.PayrollPayslipPublicationService payslipPublications;
    @Autowired com.peoplebase.api.payroll.service.PayrollEmployeePayslipService ownPayslips;
    @Autowired com.peoplebase.api.payroll.service.PayrollReportService payrollReports;
    @Autowired com.peoplebase.api.attendance.service.AttendanceDeviceManagementService deviceManagement;
    @Autowired com.peoplebase.api.attendance.service.AttendanceDeviceChangeService deviceChanges;
    @Autowired com.peoplebase.api.attendance.service.AttendanceSelfCheckinService selfCheckin;
    @Autowired com.peoplebase.api.overtime.service.OvertimePolicyService calculationOtPolicies;
    @Autowired com.peoplebase.api.overtime.service.OvertimeRequestService calculationOtRequests;
    @Autowired com.peoplebase.api.overtime.service.OvertimeWorkflowService calculationOtWorkflow;
    @Autowired com.peoplebase.api.overtime.service.OvertimeCalculationService calculationOt;
    @Autowired com.peoplebase.api.overtime.service.OvertimeConfirmationService calculationOtConfirm;
    @Autowired com.peoplebase.api.overtime.service.OvertimeCompensationService calculationOtPosting;
    @Autowired OvertimeBasisPolicyService overtimeBasis;
    @Autowired AttendancePeriodService periodService;
    @Autowired AttendancePeriodReadinessService periodReadiness;
    @Autowired AttendancePayrollSource payrollAttendance;
    @Autowired AttendancePeriodCoverageRepository periodCoverage;
    @Autowired ScheduleChangeService scheduleChanges;
    @Autowired AttendanceExceptionService reviews;
    @Autowired LeaveRequestService leaveRequests;
    @Autowired LeaveWorkflowService leaveWorkflow;
    @Autowired com.peoplebase.api.leave.service.LeaveCorrectionService leaveCorrections;
    @Autowired com.peoplebase.api.attendance.repository.AssignmentIssueRepository issueRows;
    @Autowired MissingAttendanceRequestRepository missingRequests;
    @Autowired MissingAttendanceService missing;
    @Autowired MissingAttendanceWorkflowService missingWorkflow;
    @Autowired MissingAttendanceQueryService missingQueries;
    @Autowired ManualAttendanceRevisionService revisions;
    @Autowired AttendanceReadService reader;
    @MockitoSpyBean AttendanceReadRepository readRepository;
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
    @Autowired com.peoplebase.api.attendance.service.AttendanceAutomationQueue automationQueue;
    @Autowired com.peoplebase.api.attendance.service.AttendanceAutomationService automation;
    @Autowired com.peoplebase.api.attendance.service.AttendanceAutomationProcessor automationProcessor;
    @Autowired com.peoplebase.api.overtime.service.OvertimeAutomationService overtimeAutomation;
    @Autowired com.peoplebase.api.attendance.service.ScheduleConsumerReconciliationService consumerReconciliation;
    @Autowired ScheduleSourceReconciliationService reconciliations;
    @Autowired com.peoplebase.api.payroll.service.PayrollSourceChangeService sourceChanges;
    @Autowired com.peoplebase.api.payroll.service.PayrollCorrectionWorkflowService correctionWorkflow;
    @Autowired com.peoplebase.api.payroll.service.PayrollApprovedReconciliationService approvedReconciliation;
    @Autowired com.peoplebase.api.payroll.service.PayrollFinanceHandoverService financeHandover;
    @Autowired com.peoplebase.api.employee.service.EmployeeIdentityService automationCalendar;
    @Autowired org.springframework.context.ApplicationContext automationContext;
    @Autowired com.peoplebase.api.auth.security.JwtTokenService deviceJwt;
    @Autowired com.peoplebase.api.auth.repository.UserAccountRepository deviceAccounts;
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
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        seedOrganization();
    }

    private void seedOrganization() {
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
                        ManualAttendanceService.ENTRY,
                        ManualAttendanceService.PROTECTED,
                        ManualAttendanceRevisionService.EDIT,
                        ManualAttendanceRevisionService.EDIT_PROTECTED,
                        ManualAttendanceRevisionService.VOID,
                        ManualAttendanceRevisionService.VOID_PROTECTED,
                        MissingAttendanceService.CREATE,
                        MissingAttendanceService.APPROVE,
                        AttendanceExceptionFoundation.RESOLVE,
                        AttendanceExceptionFoundation.PROTECTED,
                        Action.MANAGE.permission,
                        Action.MANAGE.protectedPermission,
                        Action.FINALIZE.permission,
                        Action.FINALIZE.protectedPermission,
                        Action.REOPEN.permission,
                        Action.REOPEN.protectedPermission,
                        "payroll.lock_input",
                        "payroll.unlock_input",
                        AttendanceReadService.PROTECTED)) {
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
    void overtimeBasisApiPinsComponentsAndRequiresDedicatedGrant() throws Exception {
        String path = "/api/payroll/overtime-basis-policies";
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long asset = payrollDecision(account);
        var codes = List.of("BASE_SALARY", "POSITION_ALLOWANCE");
        String body = json.writeValueAsString(new OvertimeBasisPolicyDtos.Register(
                0, DAY, DAY.plusMonths(1), codes, asset, "Approved basis"));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "SELF", Command.MANAGE_OVERTIME_BASIS_POLICY.permission);
        grant(actor, "ORGANIZATION", Command.MANAGE_WORK_CREDIT_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Command.MANAGE_OVERTIME_BASIS_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.versionNo").value(1))
                .andExpect(jsonPath("$.approvedById").value(account))
                .andExpect(jsonPath("$.basisComponentCodes[1]").value("POSITION_ALLOWANCE"));
        long policy = id("select id from overtime_basis_policies");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(path + "/" + policy).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.basisComponentCodes[0]").value("BASE_SALARY"));
        mvc.perform(get(path + "/999999").with(user(actor))).andExpect(status().isNotFound());
        mvc.perform(get(path).with(user(actor)).param("effectiveOn", DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(policy));
        mvc.perform(get(path).with(user(actor)).param("effectiveOn", DAY.plusMonths(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_MANAGE_OVERTIME_BASIS_POLICY'
                and entity_id=? and actor_id=? and reason='Approved basis'
                and after_data->'values'->>'basisComponentCodes'='BASE_SALARY,POSITION_ALLOWANCE'
                """, policy, account)).isOne();
    }

    @Test
    void overtimeBasisRejectsInvalidSetsAndDecisions() throws Exception {
        long asset = payrollDecision(ownerId);
        for (var codes : List.of(List.<String>of(), List.of("BASE_SALARY", "BASE_SALARY"),
                List.of("OVERTIME_PAY"), List.of("KPI_BONUS"), List.of("EMPLOYEE_INSURANCE"),
                List.of("MEAL_ALLOWANCE", "UNKNOWN"), Arrays.asList("PHONE_ALLOWANCE", null))) {
            var input = new OvertimeBasisPolicyDtos.Register(0, DAY, null, codes, asset, "Invalid");
            mvc.perform(post("/api/payroll/overtime-basis-policies").with(user(OWNER)).contentType("application/json")
                    .content(json.writeValueAsString(input))).andExpect(status().isBadRequest());
        }
        assertThatThrownBy(() -> overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(
                0, DAY, null, List.of("BASE_SALARY"), asset(ownerId), "Invalid document"), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from overtime_basis_policies")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='OvertimeBasisPolicy'")).isZero();
    }

    @Test
    void overtimeBasisSerializesRegistrationsAndKeepsHistory() throws Exception {
        long asset = payrollDecision(ownerId);
        var first = new OvertimeBasisPolicyDtos.Register(0, DAY, null, List.of("BASE_SALARY"), asset, "First");
        tx().executeWithoutResult(s -> {
            overtimeBasis.register(first, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from overtime_basis_policies")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='OvertimeBasisPolicy'")).isZero();
        var codes = List.of("MEAL_ALLOWANCE", "PHONE_ALLOWANCE", "TRANSPORT_ALLOWANCE");
        long nextAsset = payrollDecision(ownerId);
        var competing = new OvertimeBasisPolicyDtos.Register(0, DAY.plusDays(1), null, codes, nextAsset, "Second");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                overtimeBasis.register(first, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> overtimeBasis.register(competing, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        var original = overtimeBasis.list(null, OWNER).getFirst();
        assertThatThrownBy(() -> overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(
                1, DAY, null, codes, asset, "Same decision"), OWNER)).isInstanceOf(ConflictException.class);
        var second = overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(
                1, DAY.plusDays(1), null, codes, nextAsset, "Second"), OWNER);
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(second.basisComponentCodes()).isEqualTo(codes);
        assertThat(overtimeBasis.list(DAY.plusDays(1), OWNER)).containsExactly(second, original);
        assertThat(overtimeBasis.detail(original.id(), OWNER)).isEqualTo(original);
        assertThatThrownBy(() -> jdbc.update("delete from overtime_basis_policies where id=?", original.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void payrollMealScheduleRequiresIndependentPolicyGrantAndPreservesApprovalEvidence() throws Exception {
        long period=januaryCreditPeriod();
        var f=fixture(false,true,false);
        long policy=id("select v.work_credit_policy_id from payroll_periods p join payroll_policies v on v.id=p.policy_id where p.id=?",period);
        String actor=member();
        String path="/api/payroll/work-credit-policies/"+policy+"/meal-schedules";
        var request=new com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.Register(f.schedule(),true,
                payrollDecision(id("select id from user_accounts where username=?",actor)),"Approved full-time schedule");
        String body=json.writeValueAsString(request);
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor,"ORGANIZATION","payroll.view");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body)).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.manage_work_credit_policy");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullTime").value(true)).andExpect(jsonPath("$.scheduleId").value(f.schedule()));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body)).andExpect(status().isConflict());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_MANAGE_WORK_CREDIT_POLICY' and after_data->'values'->>'mealSchedulePolicyId' is not null"))
                .isOne();
        assertThatThrownBy(()->jdbc.update("update payroll_meal_schedule_policies set full_time=false"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void payrollLockCheckUsesWriterTransactionAndKeepsOperationalHolds() {
        long period = openSalaryPeriod();
        String actor = member();
        grant(actor, "ORGANIZATION", "payroll.view");
        assertThatThrownBy(() -> payrollReadiness.checkForLock(period, actor))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(() -> tx().execute(s -> payrollReadiness.checkForLock(period, actor)))
                .isInstanceOf(AccessDeniedException.class);
        grantLock(actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        tx().executeWithoutResult(s -> {
            jdbc.update("""
                    insert into payroll_issues(period_id,employee_id,code,blocking,details,recorded_by_id,recorded_at)
                    values (?,?,'SOURCE',true,'Pending source',?,current_timestamp)
                    """, period, employee, ownerId);
            var check = payrollReadiness.checkForLock(period, actor);
            assertThat(check.blockers()).contains("BLOCKING_PAYROLL_ISSUE", "INCOMPLETE_ATTENDANCE",
                    "INCOMPLETE_COMPENSATION", "INCOMPLETE_PAYROLL_INPUT", "INCOMPLETE_WORK_CREDIT");
            assertThat(check.report().holds()).containsExactly("WORK_CREDIT");
            assertThat(check.report().inputLockReady()).isFalse();
            assertThatThrownBy(check::requireReady).isInstanceOf(ConflictException.class);
            s.setRollbackOnly();
        });
        assertThat(payrollReadiness.read(period, actor).blockers()).doesNotContain("BLOCKING_PAYROLL_ISSUE");
    }

    private void grantLock(String actor) {
        grant(actor, "ORGANIZATION", "payroll.lock_input");
    }

    @Test
    void payrollLockCheckRequiresProtectedWriteAndDistinguishesHistoricalSeals() {
        long period = openSalaryPeriod();
        String actor = member();
        grantLock(actor);
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "ORGANIZATION", "payroll.view_protected");
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?", employee);
        // CEO is outside this plan. An unresolved issue still makes this employee a lock target.
        jdbc.update("""
                insert into payroll_issues(period_id,employee_id,code,blocking,details,recorded_by_id,recorded_at)
                values (?,?,'SOURCE',true,'Protected issue',?,current_timestamp)
                """, period, employee, ownerId);
        assertThatThrownBy(() -> tx().execute(s -> payrollReadiness.checkForLock(period, actor)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", "payroll.update_protected");
        long snapshot = sealedBonusSnapshot(period, 1);
        var initial = tx().execute(s -> payrollReadiness.checkForLock(period, actor));
        assertThat(initial.blockers()).contains("SEALED_SNAPSHOT");
        jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", snapshot, period);
        assertThatThrownBy(() -> tx().execute(s -> payrollReadiness.checkForLock(period, actor)))
                .isInstanceOf(ConflictException.class);
        jdbc.update("update payroll_periods set status='OPEN',input_snapshot_id=null where id=?", period);
        var retry = tx().execute(s -> payrollReadiness.checkForLock(period, actor));
        assertThat(retry.blockers()).contains("SEALED_SNAPSHOT", "UNVERIFIED_SNAPSHOT_HISTORY");
        assertThat(retry.authority().protectedGrant()).isNotNull();
        assertThat(retry.authority().context().period().firstLockedAt()).isNotNull();
        assertThatThrownBy(retry::requireReady).isInstanceOf(ConflictException.class);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void payrollInputSnapshotPinsConfirmedVersionsAndExactApprovedBonusInSameTransaction(boolean recordCalculation) throws Exception {
        long salary = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", salary);
        long other = salaryPolicy("B", 0, DAY, null,
                id("select work_credit_policy_id from payroll_policies where id=?", policy),
                id("select overtime_basis_policy_id from payroll_policies where id=?", policy));
        var f = fixture(false, true, false);
        long employee = f.employee();
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN,
                DAY, null, payrollDecision(ownerId), "Salary"), OWNER);
        var start = LocalDate.of(2031, 2, 1);
        var end = start.plusMonths(1);
        long cycle = id("select cycle_id from attendance_cycle_schedules where schedule_id=?", f.schedule());
        long period = periodService.create(new CreateRequest(cycle, start, "February"), OWNER).id();
        generation.generate(employee, new GenerateRequest(start, end, "February schedule"), OWNER);
        clock.time.set(at(end, 1, 0, 0));
        start.datesUntil(end).filter(d -> d.getDayOfWeek() != DayOfWeek.SUNDAY).forEach(d ->
                calculations.calculate(employee, new CalculateRequest(d, "February"), OWNER));
        periodService.review(period, new StartReview(0L, "Review"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Close"), OWNER);
        String maker = member();
        String approver = member();
        for (String user : List.of(maker, approver)) {
            long person = id("select employee_id from user_accounts where username=?", user);
            planAssignments.assign(new PayrollPlanDtos.Assign(person, other, DAY, null,
                    payrollDecision(ownerId), "Separate payroll plan"), OWNER);
        }
        var fixture = bonusFixture(employee, maker, approver);
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        long proposal = fixture.propose(award, review, 1, "FEB");
        jdbc.update("update kpi_bonus_proposals set proposed_amount=123456.50,adjustment_reason='Adjusted' where id=?", proposal);
        tx().executeWithoutResult(s -> {
            fixture.submit(proposal);
            fixture.approve(proposal);
        });
        grantLock(maker);
        var consistent = tx();
        consistent.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        var confirm = new ConfirmInput(employee, true, true);
        payrollInputs.enterDeductions(salary, deductionEntry(employee, 0, "Initial"), OWNER);
        inputConfirmations.deductions(salary, 1, confirm, OWNER);
        payrollInputs.enterDeductions(salary, deductionEntry(employee, 1, "Replacement"), OWNER);
        assertThatThrownBy(() -> consistent.execute(s -> inputSnapshot.prepare(salary, OWNER)))
                .isInstanceOf(ConflictException.class);
        inputConfirmations.deductions(salary, 2, confirm, OWNER);
        long manual = payrollInputs.enterManual(salary, new EnterManual(employee, "OTHER_DEDUCTIONS",
                BigDecimal.ZERO, "Confirmed zero", null, code()), OWNER).id();
        assertThatThrownBy(() -> consistent.execute(s -> inputSnapshot.prepare(salary, OWNER)))
                .isInstanceOf(ConflictException.class);
        inputConfirmations.manual(salary, manual, confirm, OWNER);
        for (String permission : List.of("payroll.view", "payroll.view_plan_assignment", "payroll.view_compensation"))
            grant(maker, "ORGANIZATION", permission);
        assertThatThrownBy(() -> consistent.execute(s -> inputSnapshot.prepare(salary, maker)))
                .isInstanceOf(AccessDeniedException.class);
        grant(maker, "ORGANIZATION", "payroll.view_input");
        var prepared = consistent.execute(s -> inputSnapshot.prepare(salary, maker));
        assertThat(prepared.inputs()).singleElement().satisfies(input -> {
            assertThat(input.employeeId()).isEqualTo(employee);
            assertThat(input.deduction().versionNo()).isEqualTo(2);
            assertThat(input.deduction().pitAmount()).isZero();
            assertThat(input.manual()).singleElement().satisfies(item -> {
                assertThat(item.id()).isEqualTo(manual);
                assertThat(item.decision().confirmed()).isTrue();
            });
        });
        assertThat(prepared.overtime()).isEmpty();
        assertThat(prepared.bonuses()).singleElement().satisfies(bonus -> {
            assertThat(bonus.source().proposalId()).isEqualTo(proposal);
            assertThat(bonus.source().awardId()).isEqualTo(award);
            assertThat(bonus.approvedAmount()).isEqualByComparingTo("123456.50");
            assertThat(bonus.previewVnd()).isEqualByComparingTo("123457");
            var approval = bonus.source().approvedAt();
            assertThatThrownBy(() -> prepared.verifyFirstLock(approval)).isInstanceOf(ConflictException.class);
            prepared.verifyFirstLock(approval.plusSeconds(1));
        });
        prepared.work().employees().check().requireReady();
        assertThat(prepared.work().employees().check().report().holds()).containsExactly("WORK_CREDIT");
        assertThat(count("select count(*) from payroll_source_references")).isZero();
        assertThat(count("select count(*) from payroll_earning_claims")).isZero();
        assertThatThrownBy(() -> consistent.execute(s -> snapshotSeal.seal(salary, maker, "No lock")))
                .hasStackTraceContaining("Payroll snapshot requires complete membership and input lock");
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_SNAPSHOT_SEAL'")).isZero();
        String path = "/api/payroll/periods/" + salary;
        String lock = path + "/input-lock";
        String unlock = path + "/input-unlock";
        String snapshots = path + "/snapshots";
        mvc.perform(get(snapshots).with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.inputState.historyComplete").value(true))
                .andExpect(jsonPath("$.inputState.reopened").value(false))
                .andExpect(jsonPath("$.inputState.blockingRun").value(false))
                .andExpect(jsonPath("$.inputState.currentSnapshotUsed").value(false));
        String initial = json.writeValueAsString(new PayrollInputLockDtos.Change(0, "Lock February"));
        String revision = json.writeValueAsString(new PayrollInputLockDtos.Change(1, "Correct February"));
        mvc.perform(post(lock).contentType("application/json").content(initial)).andExpect(status().isUnauthorized());
        mvc.perform(post(lock).with(user(maker)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(lock).with(user(maker)).contentType("application/json").content(revision))
                .andExpect(status().isConflict());
        jdbc.execute("""
                create function fail_lock_commit() returns trigger language plpgsql as $$
                begin
                    if new.action='PAYROLL_LOCK_INPUT' and new.reason='FAIL_COMMIT' then
                        raise exception using errcode='23514',message='LOCK_TEST_ROLLBACK';
                    end if;
                    return new;
                end $$
                """);
        jdbc.execute("""
                create constraint trigger fail_lock_commit after insert on audit_logs
                deferrable initially deferred for each row execute function fail_lock_commit()
                """);
        mvc.perform(post(lock).with(user(maker)).contentType("application/json")
                        .content(json.writeValueAsString(new PayrollInputLockDtos.Change(0, "FAIL_COMMIT"))))
                .andExpect(status().isConflict());
        assertThat(count("select count(*) from payroll_periods where id=? and status='OPEN' and first_input_locked_at is null",
                salary)).isOne();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from audit_logs where action in ('PAYROLL_SNAPSHOT_SEAL','PAYROLL_LOCK_INPUT')")).isZero();
        PayrollInputLockDtos.Receipt first;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CyclicBarrier(2);
            Callable<org.springframework.mock.web.MockHttpServletResponse> submit = () -> {
                gate.await(10, TimeUnit.SECONDS);
                return mvc.perform(post(lock).with(user(maker)).contentType("application/json").content(initial))
                        .andReturn().getResponse();
            };
            var a = pool.submit(submit);
            var b = pool.submit(submit);
            var responses = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            assertThat(responses).extracting(r -> r.getStatus()).containsExactlyInAnyOrder(200, 409);
            first = json.readValue(responses.stream().filter(r -> r.getStatus() == 200).findFirst().orElseThrow()
                    .getContentAsString(), PayrollInputLockDtos.Receipt.class);
        }
        assertThat(first.status().name()).isEqualTo("INPUT_LOCKED");
        assertThat(first.firstLockedAt()).isNotNull();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_LOCK_INPUT'")).isOne();
        mvc.perform(post(lock).with(user(maker)).contentType("application/json").content(initial))
                .andExpect(status().isConflict());
        mvc.perform(post(unlock).with(user(maker)).contentType("application/json").content(revision))
                .andExpect(status().isForbidden());
        assertThatThrownBy(() -> payrollInputs.enterDeductions(salary, deductionEntry(employee, 2, "Locked"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(first.version()).isOne();
        String fingerprint = fingerprint(first.snapshotId());
        assertThat(fingerprint).matches("[a-f0-9]{64}");
        byte[] payload = jdbc.queryForObject("select source_bytes from payroll_snapshot_manifests where snapshot_id=?",
                byte[].class, first.snapshotId());
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(payload)))
                .isEqualTo(fingerprint);
        var captured = consistent.execute(s -> calculationStore.load(salary, first.snapshotId()));
        assertThat(captured.source().periodCode()).isEqualTo("FEB");
        assertThat(captured.source().inputs().getFirst().deduction().versionNo()).isEqualTo(2);
        assertThat(captured.source().bonuses().getFirst().approvedAmount()).isEqualByComparingTo("123456.50");
        assertThatThrownBy(() -> com.peoplebase.api.payroll.repository.PayrollCalculationStore.decode(
                payload, new byte[32])).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_snapshot_attendance_days")).isEqualTo(28);
        assertThat(count("select count(*) from payroll_source_references")).isEqualTo(6);
        assertThat(count("select count(*) from payroll_source_references where bonus_proposal_id=?", proposal)).isOne();
        assertThat(count("select count(*) from payroll_source_references where deduction_version_no=2")).isOne();
        mvc.perform(get(snapshots).with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.inputState.historyComplete").value(true))
                .andExpect(jsonPath("$.inputState.currentSnapshotUsed").value(false));
        if(recordCalculation) {
            var serial=tx();
            serial.setIsolationLevel(TransactionTemplate.ISOLATION_SERIALIZABLE);
            long run=serial.execute(s->{
                long r=calculationFixtureRun(salary,first.snapshotId());
                var calculated=calculationEngine.write(r,1,"KPI calculation fixture",OWNER);
                assertThat(calculated.result().gross()).isEqualByComparingTo("123457");
                assertThat(calculated.result().deductions()).isEqualByComparingTo("12345689");
                assertThat(calculated.result().net()).isEqualByComparingTo("-12222232");
                return r;
            });
            assertThat(count("select amount from payroll_items where run_id=? and component_code='KPI_BONUS'",run)).isEqualTo(123457);
            assertThat(count("select count(*) from payroll_earning_claims")).isZero();
            assertThat(count("select count(*) from payroll_calculation_receipts")).isOne();
            mvc.perform(get(snapshots).with(user(maker))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.inputState.blockingRun").value(true))
                    .andExpect(jsonPath("$.inputState.currentSnapshotUsed").value(true));
            grant(maker, "ORGANIZATION", "payroll.unlock_input");
            mvc.perform(post(unlock).with(user(maker)).contentType("application/json").content(revision))
                    .andExpect(status().isConflict());
            return;
        }
        assertThatThrownBy(() -> jdbc.update("delete from payroll_snapshot_attendance_days where snapshot_id=?", first.snapshotId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update payroll_snapshot_manifests set source_bytes='x'::bytea"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        grant(maker, "ORGANIZATION", "payroll.unlock_input");
        var opened = changeInputs(unlock, maker, revision, "OPEN");
        assertThatThrownBy(() -> consistent.execute(s -> calculationStore.load(salary, first.snapshotId())))
                .isInstanceOf(ConflictException.class);
        assertThat(opened.firstLockedAt()).isEqualTo(first.firstLockedAt());
        mvc.perform(get(snapshots).with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.latestVersion").value(1))
                .andExpect(jsonPath("$.currentSnapshotId").doesNotExist())
                .andExpect(jsonPath("$.inputState.reopened").value(true))
                .andExpect(jsonPath("$.items[0].current").value(false))
                .andExpect(jsonPath("$.items[0].sealed").value(true));
        assertThat(payrollReadiness.read(salary, maker).inputLockReady()).isTrue();
        for (String zone : List.of("UTC", "Asia/Ho_Chi_Minh")) {
            consistent.executeWithoutResult(s -> {
                jdbc.queryForObject("select set_config('TimeZone',?,true)", String.class, zone);
                var candidate = snapshotSeal.seal(salary, maker, "Check source timezone");
                assertThat(candidate.fingerprint()).isEqualTo(fingerprint);
                s.setRollbackOnly();
            });
        }
        mvc.perform(post(lock).with(user(maker)).contentType("application/json").content(initial))
                .andExpect(status().isConflict());
        var next = changeInputs(lock, maker, revision, "INPUT_LOCKED");
        assertThat(next.version()).isEqualTo(2);
        assertThat(next.snapshotId()).isNotEqualTo(first.snapshotId());
        assertThat(next.firstLockedAt()).isEqualTo(first.firstLockedAt());
        assertThat(fingerprint(next.snapshotId())).isEqualTo(fingerprint);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_SNAPSHOT_SEAL'")).isEqualTo(2);
        mvc.perform(post(unlock).with(user(maker)).contentType("application/json").content(revision))
                .andExpect(status().isConflict());
        String second = json.writeValueAsString(new PayrollInputLockDtos.Change(2, "New statement"));
        changeInputs(unlock, maker, second, "OPEN");
        payrollInputs.enterDeductions(salary, deductionEntry(employee, 2, "Updated"), OWNER);
        mvc.perform(post(lock).with(user(maker)).contentType("application/json").content(second))
                .andExpect(status().isConflict());
        inputConfirmations.deductions(salary, 3, confirm, OWNER);
        var last = changeInputs(lock, maker, second, "INPUT_LOCKED");
        assertThat(last.version()).isEqualTo(3);
        assertThat(last.firstLockedAt()).isEqualTo(first.firstLockedAt());
        assertThat(fingerprint(last.snapshotId())).isNotEqualTo(fingerprint);
        assertThat(fingerprint(first.snapshotId())).isEqualTo(fingerprint);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_RELOCK_INPUT'")).isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_UNLOCK_INPUT'")).isEqualTo(2);
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
        mvc.perform(get(snapshots + "?limit=2").with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.latestVersion").value(3))
                .andExpect(jsonPath("$.currentSnapshotId").value(last.snapshotId()))
                .andExpect(jsonPath("$.items[0].current").value(true))
                .andExpect(jsonPath("$.items[1].version").value(2))
                .andExpect(jsonPath("$.nextBeforeVersion").value(2));
        mvc.perform(get(snapshots + "?beforeVersion=2").with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].fingerprint").value(fingerprint))
                .andExpect(jsonPath("$.nextBeforeVersion").doesNotExist());
        var detail = mvc.perform(get(snapshots + "/1").with(user(maker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.current").value(false))
                .andExpect(jsonPath("$.snapshot.referenceCount").value(6))
                .andExpect(jsonPath("$.attendance[0].employeeDays").value(28))
                .andExpect(jsonPath("$.events[0].action").value("PAYROLL_SNAPSHOT_SEAL"))
                .andExpect(jsonPath("$.events[1].action").value("PAYROLL_LOCK_INPUT"))
                .andExpect(jsonPath("$.events[2].action").value("PAYROLL_UNLOCK_INPUT"))
                .andReturn().getResponse().getContentAsString();
        assertThat(detail).doesNotContain("sourceBytes", "approvedAmount", "123456.50", "employeeCode",
                "sourceNote", "Lock February", "grant", "checkIn", "decisionAssetId");
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?", employee);
        for (String suffix : List.of("?beforeVersion=1", "/1")) {
            mvc.perform(get(snapshots + suffix).with(user(maker))).andExpect(status().isForbidden());
        }
        grant(maker, "ORGANIZATION", "payroll.view_protected");
        mvc.perform(get(snapshots + "/1").with(user(maker))).andExpect(status().isOk());
    }

    @Test
    void payrollSnapshotHistoryRequiresOrganizationViewAndBoundsCursor() throws Exception {
        long period = openSalaryPeriod();
        String path = "/api/payroll/periods/" + period + "/snapshots";
        String actor = member();
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "SELF", "payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(path + "/1").with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.latestVersion").doesNotExist());
        mvc.perform(get(path + "/1").with(user(actor))).andExpect(status().isNotFound());
        for (String suffix : List.of("?limit=0", "?limit=101", "?beforeVersion=0", "/0"))
            mvc.perform(get(path + suffix).with(user(actor))).andExpect(status().isBadRequest());
    }

    private String fingerprint(long id) {
        return jdbc.queryForObject("select encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id=?",
                String.class, id);
    }

    private PayrollInputLockDtos.Receipt changeInputs(String path, String actor, String body, String expected) throws Exception {
        var response = mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(expected))
                .andExpect(jsonPath("$.firstLockedAt").exists()).andReturn().getResponse();
        return json.readValue(response.getContentAsString(), PayrollInputLockDtos.Receipt.class);
    }

    @Test
    void payrollReadinessUsesOnlyCurrentFinalizedEmployeeDays() {
        long salary = openSalaryPeriod();
        var f = fixture(false, true, false);
        var start = LocalDate.of(2031, 2, 1);
        var end = start.plusMonths(1);
        long cycle = id("select cycle_id from attendance_cycle_schedules where schedule_id=?", f.schedule());
        long period = periodService.create(new CreateRequest(cycle, start, "February"), OWNER).id();
        generation.generate(f.employee(), new GenerateRequest(start, end, "February schedule"), OWNER);
        clock.time.set(at(end, 1, 0, 0));
        start.datesUntil(end).filter(d -> d.getDayOfWeek() != DayOfWeek.SUNDAY).forEach(d ->
                calculations.calculate(f.employee(), new CalculateRequest(d, "February"), OWNER));
        periodService.review(period, new StartReview(0L, "Review"), OWNER);
        var before = payrollReadiness.read(salary, OWNER);
        assertThat(before.requiredDays()).isEqualTo(28);
        assertThat(before.coveredDays()).isZero();
        var version = periodService.finalizePeriod(period, new FinalizeRequest(1L, "Close"), OWNER);
        var ready = payrollReadiness.read(salary, OWNER);
        assertThat(ready.attendanceComplete()).isTrue();
        assertThat(ready.coveredDays()).isEqualTo(28);
        assertThat(ready.workCreditComplete()).isFalse();
        assertThat(ready.workCreditPreviews()).singleElement().satisfies(p -> {
            assertThat(p.standardMinutes()).isEqualTo(5760);
            assertThat(p.payableMinutes()).isNull();
            assertThat(p.blockers()).contains("MISSING_PRIMARY_CONTRACT");
        });
        var sources = creditSources.read(OWNER, salary, f.employee());
        assertThat(sources.blockers()).isEmpty();
        assertThat(sources.days()).hasSize(28).allSatisfy(day -> {
            assertThat(day.required()).isTrue();
            assertThat(day.finalized().periodVersionId()).isEqualTo(version.periodVersionId());
            assertThat(day.shifts()).hasSameSizeAs(day.schedule().shifts());
        });
        assertThat(sources.days().get(1).shifts()).isEmpty();
        assertThat(ready.days()).allSatisfy(day -> {
            assertThat(day.employeeId()).isEqualTo(f.employee());
            assertThat(day.finalizedVersionId()).isEqualTo(version.periodVersionId());
        });
        assertThat(ready.blockers()).contains("MISSING_PRIMARY_CONTRACT", "MISSING_OR_OVERLAP_SALARY",
                "UNCONFIRMED_DEDUCTIONS").doesNotContain("MISSING_FINALIZED_ATTENDANCE");
        assertThat(ready.inputLockReady()).isFalse();
        var blocked = payableWork.preview(OWNER, salary, f.employee());
        assertThat(blocked.payableMinutes()).isNull();
        assertThat(blocked.blockers()).contains("MISSING_PRIMARY_CONTRACT", "MISSING_PLAN_ASSIGNMENT");
        var missing = hourlyBasis.preview(OWNER, salary, f.employee());
        assertThat(missing.hourlyRate()).isNull();
        assertThat(missing.blockers()).contains("MISSING_PRIMARY_CONTRACT", "MISSING_PLAN_ASSIGNMENT");
        periodService.reopen(period, new ReopenRequest(2L, "Correction"), OWNER);
        assertThat(payrollReadiness.read(salary, OWNER).coveredDays()).isZero();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from payroll_periods where status='OPEN'")).isOne();
    }

    @Test
    void payrollReadinessSecuresWholePeriodIncludingIssueOnlyTargets() throws Exception {
        long salary = openSalaryPeriod();
        String path = "/api/payroll/periods/" + salary + "/source-readiness";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        var empty = payrollReadiness.read(salary, OWNER);
        assertThat(empty.attendanceComplete()).isFalse();
        assertThat(empty.workCreditComplete()).isFalse();
        assertThat(empty.workCreditPreviews()).isEmpty();
        assertThat(empty.compensationComplete()).isFalse();
        assertThat(empty.inputComplete()).isFalse();
        assertThat(empty.inputRequiredEmployees()).isZero();
        assertThat(empty.blockers()).contains("NO_CONFIRMED_EMPLOYEE_DAYS");
        String actor = member();
        grant(actor, "SELF", "payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        long ceo = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?", ceo);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeCount").value(1)).andExpect(jsonPath("$.requiredDays").value(28))
                .andExpect(jsonPath("$.checkedSourcesReady").value(false));
        jdbc.update("""
                insert into payroll_issues(period_id,employee_id,code,blocking,details,recorded_by_id,recorded_at)
                values (?,?,'SOURCE',true,'Private detail',?,current_timestamp)
                """, salary, ceo, ownerId);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view_protected");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers").value(org.hamcrest.Matchers.hasItem("BLOCKING_PAYROLL_ISSUE")))
                .andExpect(jsonPath("$.employeeCount").value(1));
        mvc.perform(get("/api/payroll/periods/999999/source-readiness").with(user(actor)))
                .andExpect(status().isNotFound());
    }

    @Test
    void payrollReadinessCountsActualJoinWithoutAccountAndUsesLatestDeductions() {
        lockPayroll();
        long policy = id("select id from payroll_policies");
        var start = LocalDate.of(2025, 2, 15);
        long employee = joined(start, departmentId, teamId);
        long salary = salaryPeriods.create(new Create("HISTORY", "2025-02", policy, start.plusDays(15), "Check"), OWNER).id();
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at,confirmed_by_id,confirmed_at)
                values (?,?,1,0,0,0,0,'Confirmed zero',?,current_timestamp,?,current_timestamp)
                """, salary, employee, ownerId, ownerId);
        var result = payrollReadiness.read(salary, OWNER);
        assertThat(result.requiredDays()).isEqualTo(14);
        assertThat(result.days().getFirst().workDate()).isEqualTo(start);
        assertThat(result.days().getLast().workDate()).isEqualTo(start.plusDays(13));
        assertThat(result.blockers()).doesNotContain("UNCONFIRMED_DEDUCTIONS", "MISSING_EMPLOYMENT_CONTEXT");
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at)
                values (?,?,2,0,0,0,0,'Replacement',?,current_timestamp)
                """, salary, employee, ownerId);
        assertThat(payrollReadiness.read(salary, OWNER).blockers()).contains("UNCONFIRMED_DEDUCTIONS");
    }

    @Test
    void payrollOvertimeRequiresScopedPayrollViewAndRetainsPinnedBasis() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        String actor = member();
        grant(actor, "ORGANIZATION", Command.MANAGE_OVERTIME_BASIS_POLICY.permission);
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", PayrollOvertimeFoundation.VIEW);
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", PayrollOvertimeFoundation.VIEW);
        var context = tx().execute(s -> payrollOvertime.view(actor, period, employee));
        assertThat(context.authority().grant().roleId()).isEqualTo(role);
        assertThat(context.authority().target().from()).isEqualTo(LocalDate.of(2031, 2, 1));
        assertThat(context.authority().target().to()).isEqualTo(LocalDate.of(2031, 3, 1));
        assertThat(context.basis().planCode()).isEqualTo("A");
        assertThat(context.basis().basisVersion()).isOne();
        assertThat(context.basis().componentCodes()).containsExactly("BASE_SALARY");
        assertThatThrownBy(() -> hourlyBasis.preview(actor, period, employee)).isInstanceOf(AccessDeniedException.class);
        String url = "/api/payroll/periods/" + period + "/employees/" + employee + "/overtime-sources";
        mvc.perform(get(url).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.details").isEmpty()).andExpect(jsonPath("$.basisVersion").value(1))
                .andExpect(jsonPath("$.hourlyRate").doesNotExist());
        mvc.perform(get(url + "/basis").with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(url + "/history").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        for (var query : List.of("limit=101","limit=0","beforeId=0","workDate=2031-03-01"))
            mvc.perform(get(url + "/history?" + query).with(user(actor))).andExpect(status().isBadRequest());
        long next = overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(1, DAY.plusDays(1), null,
                List.of("BASE_SALARY", "POSITION_ALLOWANCE"), payrollDecision(ownerId), "Next"), OWNER).id();
        assertThat(context.basis().basisId()).isNotEqualTo(next);
        assertThat(tx().execute(s -> payrollOvertime.view(actor, period, employee)).basis()).isEqualTo(context.basis());
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(actor, 0, employee)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void payrollOvertimeProtectsInteriorDateAndRejectsUnverifiedBasis() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var mid = LocalDate.of(2031, 2, 12);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollOvertimeFoundation.VIEW);
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(overtimePayPreviewPath(period, employee)).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        var context = tx().execute(s -> payrollOvertime.view(actor, period, employee));
        assertThat(context.authority().protectedGrant()).isNotNull();
        mvc.perform(get(overtimePayPreviewPath(period, employee)).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").doesNotExist())
                .andExpect(jsonPath("$.blockers[0]").value("OT_NO_ELIGIBLE_PAID_SOURCE"));
        long invalid = id("""
                insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,
                    decision_asset_id,approved_by_id,approved_at)
                values (2,daterange(?,null,'[)'),array['BASE_SALARY'],?,?,current_timestamp) returning id
                """, DAY, asset(ownerId), ownerId);
        long policy = salaryPolicy("B", 0, DAY, null, id("select id from work_credit_policies"), invalid);
        long bad = salaryPeriods.create(new Create("BAD", "2031-02", policy, mid.plusMonths(1), "Legacy"), OWNER).id();
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(actor, bad, employee)))
                .isInstanceOf(ConflictException.class);
        mvc.perform(get(overtimePayPreviewPath(bad, employee)).with(user(actor))).andExpect(status().isConflict());
    }

    @Test
    void payrollKpiBonusScopesPayoutPeriodWithoutGrantingAccessFromCompensation() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        String actor = member();
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "SELF", PayrollKpiBonusFoundation.VIEW);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", PayrollKpiBonusFoundation.VIEW);
        var context = tx().execute(s -> kpiBonus.view(actor, period, employee));
        assertThat(context.authority().grant().roleId()).isEqualTo(role);
        assertThat(context.authority().target().employeeId()).isEqualTo(employee);
        assertThat(context.authority().target().from()).isEqualTo(LocalDate.of(2031, 2, 1));
        assertThat(context.authority().target().to()).isEqualTo(LocalDate.of(2031, 3, 1));
        assertThat(context.periodId()).isEqualTo(period);
        assertThat(context.payoutPeriodCode()).isEqualTo("FEB");
        assertThat(context.planCode()).isEqualTo("A");
        assertThat(context.policyId()).isEqualTo(id("select policy_id from payroll_periods where id=?", period));
        assertThat(context.status().name()).isEqualTo("OPEN");
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, 0, employee)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, period, -1)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, Long.MAX_VALUE, employee)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, period, Long.MAX_VALUE)))
                .isInstanceOf(AccessDeniedException.class);
    }

    private KpiBonusFixture bonusFixture(long employee, String maker, String approver) {
        jdbc.update("""
                insert into permissions(code,name,module) values
                    ('kpi.bonus_create','Fixture submit','kpi'),('kpi.bonus_approve','Fixture approve','kpi')
                on conflict (code) do nothing
                """);
        grant(maker, "ORGANIZATION", "kpi.review");
        grant(maker, "ORGANIZATION", "kpi.bonus_create");
        grant(approver, "ORGANIZATION", "kpi.approve");
        grant(approver, "ORGANIZATION", "kpi.bonus_approve");
        long actor = id("select id from user_accounts where username=?", maker);
        return new KpiBonusFixture(jdbc, employee, actor,
                id("select id from user_accounts where username=?", approver), asset(actor));
    }

    @Test
    void payrollKpiBonusReconcilesScopedIssuesWithoutChangingTheSource() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        laborContract(employee, DAY, null);
        var fixture = bonusFixture(employee, member(), member());
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        long first = fixture.propose(award, review, 1, "FEB");
        String viewer = member();
        assertThatThrownBy(() -> bonusReconciliation.reconcile(viewer, period, employee))
                .isInstanceOf(AccessDeniedException.class);
        grant(viewer, "ORGANIZATION", PayrollKpiBonusFoundation.VIEW);
        assertThat(bonusReconciliation.reconcile(viewer, period, employee).entries()).isEmpty();
        String path = "/api/payroll/periods/" + period + "/source-readiness";
        mvc.perform(get(path).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpiBonusComplete").value(true))
                .andExpect(jsonPath("$.kpiBonusSummaries").isEmpty());
        tx().executeWithoutResult(s -> {
            fixture.submit(first);
            fixture.approve(first);
        });
        var ready = bonusReconciliation.reconcile(viewer, period, employee);
        var baseline = payrollReadiness.read(period, viewer);
        assertThat(baseline.kpiBonusComplete()).isTrue();
        assertThat(baseline.kpiBonusSummaries()).singleElement().satisfies(summary -> {
            assertThat(summary.employeeId()).isEqualTo(employee);
            assertThat(summary.ready()).isOne();
            assertThat(summary.blocked()).isZero();
        });
        assertThat(ready.blockers()).isEmpty();
        assertThat(ready.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.status()).isEqualTo(PayrollKpiBonusReconciliationService.Status.READY);
            assertThat(entry.proposalId()).isEqualTo(first);
        });
        assertThatThrownBy(() -> bonusAmounts.validate(viewer, period, employee)).isInstanceOf(AccessDeniedException.class);
        long issue = id("""
                insert into performance_issues(cycle_id,employee_id,proposal_id,code,blocking,detail,created_by_id)
                select cycle_id,employee_id,id,'SOURCE_VERSION_CONFLICT',true,'Fixture',?
                from kpi_bonus_proposals where id=? returning id
                """, ownerId, first);
        var blocked = bonusReconciliation.reconcile(viewer, period, employee);
        String amountsUrl = "/api/payroll/periods/" + period + "/employees/" + employee + "/kpi-bonus-sources/amounts";
        mvc.perform(get(amountsUrl).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].approvedAmount").doesNotExist())
                .andExpect(jsonPath("$.entries[0].previewVnd").doesNotExist())
                .andExpect(jsonPath("$.entries[0].blockers[0]").value("KPI_BLOCKING_SOURCE_ISSUE"));
        assertThat(blocked.blockers()).containsExactly("KPI_BLOCKING_SOURCE_ISSUE");
        assertThat(blocked.entries().getFirst().status()).isEqualTo(PayrollKpiBonusReconciliationService.Status.BLOCKED);
        assertThat(bonusReconciliation.reconcile(viewer, period, employee)).isEqualTo(blocked);
        var response = mvc.perform(get(path).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpiBonusComplete").value(false))
                .andExpect(jsonPath("$.kpiBonusSummaries[0].blocked").value(1))
                .andExpect(jsonPath("$.kpiBonusSummaries[0].ready").value(0))
                .andExpect(jsonPath("$.kpiBonusSummaries[0].blockers[0]").value("KPI_BLOCKING_SOURCE_ISSUE"))
                .andExpect(jsonPath("$.checkedSourcesReady").value(false))
                .andExpect(jsonPath("$.inputLockReady").value(false)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain(
                "approvedAmount", "previewVnd", "proposalId", "reviewVersionId", "Fixture");
        var pending = payrollReadiness.read(period, viewer);
        assertThat(pending.blockers()).isEqualTo(baseline.blockers());
        assertThat(pending.days()).isEqualTo(baseline.days());
        grantLock(viewer);
        var check = tx().execute(s -> payrollReadiness.checkForLock(period, viewer));
        assertThat(check.blockers()).contains("INCOMPLETE_KPI_BONUS", "KPI_BLOCKING_SOURCE_ISSUE");
        assertThatThrownBy(check::requireReady).isInstanceOf(ConflictException.class);
        jdbc.update("update performance_issues set resolved_at=now(),resolved_by_id=?,resolution_reason='Fixed' where id=?",
                ownerId, issue);
        assertThat(bonusReconciliation.reconcile(viewer, period, employee)).isEqualTo(ready);
        assertThat(payrollReadiness.read(period, viewer)).isEqualTo(baseline);
        assertThat(count("select count(*) from payroll_earning_claims")).isZero();
        assertThat(count("select count(*) from payroll_issues")).isZero();
    }

    @Test
    void payrollKpiBonusReadinessProtectsEmployeeOutsidePayrollPopulation() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var fixture = bonusFixture(employee, member(), member());
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        long proposal = fixture.propose(award, review, 1, "FEB");
        String viewer = member();
        grant(viewer, "ORGANIZATION", PayrollKpiBonusFoundation.VIEW);
        tx().executeWithoutResult(s -> fixture.submit(proposal));
        assertThat(payrollReadiness.read(period, viewer).kpiBonusSummaries()).isEmpty();
        tx().executeWithoutResult(s -> fixture.approve(proposal));
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?", employee);
        assertThatThrownBy(() -> payrollReadiness.read(period, viewer)).isInstanceOf(AccessDeniedException.class);
        grant(viewer, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        var report = payrollReadiness.read(period, viewer);
        assertThat(report.days()).noneMatch(day -> day.employeeId() == employee);
        assertThat(report.kpiBonusComplete()).isFalse();
        assertThat(report.kpiBonusSummaries()).singleElement().satisfies(summary -> {
            assertThat(summary.employeeId()).isEqualTo(employee);
            assertThat(summary.blockers()).contains("KPI_CEO_EXCLUDED", "KPI_OUTSIDE_PAYROLL_POPULATION");
        });
    }

    @Test
    void payrollKpiBonusValidatesExactApprovalWithoutReplacingItWithSuggestion() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        laborContract(employee, DAY, null);
        var fixture = bonusFixture(employee, member(), member());
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        String viewer = member();
        grant(viewer, "ORGANIZATION", PayrollKpiBonusFoundation.VIEW);
        assertThatThrownBy(() -> bonusAmounts.validate(viewer, period, employee)).isInstanceOf(AccessDeniedException.class);
        String url = "/api/payroll/periods/" + period + "/employees/" + employee + "/kpi-bonus-sources";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url + "/amounts").with(user(viewer))).andExpect(status().isForbidden());
        mvc.perform(get(url + "/history").with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        for (String query : List.of("limit=0", "limit=101", "beforeId=0", "cycleId=-1"))
            mvc.perform(get(url + "/history?" + query).with(user(viewer))).andExpect(status().isBadRequest());
        grant(viewer, "ORGANIZATION", CompensationFoundation.VIEW);
        assertThat(bonusAmounts.validate(viewer, period, employee).checks()).isEmpty();
        long first = fixture.propose(award, review, 1, "FEB");
        jdbc.update("update kpi_bonus_proposals set proposed_amount=123456.50,adjustment_reason='Adjusted' where id=?", first);
        tx().executeWithoutResult(s -> {
            fixture.submit(first);
            fixture.approve(first);
        });
        var result = bonusAmounts.validate(viewer, period, employee);
        var valid = result.checks().getFirst();
        assertThat(valid.blockers()).isEmpty();
        assertThat(valid.approvedAmount()).isEqualByComparingTo("123456.50");
        assertThat(valid.previewVnd()).isEqualByComparingTo("123457");
        assertThat(bonusAmounts.validate(viewer, period, employee)).isEqualTo(result);
        var source = valid.detail().eligibility().source();
        var response = mvc.perform(get(url).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].proposalId").value(first))
                .andExpect(jsonPath("$.entries[0].status").value("READY"))
                .andExpect(jsonPath("$.entries[0].timing").value("BEFORE_FIRST_LOCK")).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("approvedAmount", "previewVnd", "123456");
        mvc.perform(get(url + "/amounts").with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].approvedAmount").value(123456.5))
                .andExpect(jsonPath("$.entries[0].previewVnd").value(123457));
        assertThat(bonusStore.amount(employee, "MAR", source)).isEmpty();
        long next = fixture.propose(award, review, 2, "FEB");
        tx().executeWithoutResult(s -> {
            fixture.submit(next);
            fixture.approve(next, new BigDecimal("100000.01"));
        });
        assertThat(bonusStore.amount(employee, "FEB", source)).isEmpty();
        var page = mvc.perform(get(url + "/history").with(user(viewer)).param("limit", "1")
                        .param("cycleId", Long.toString(source.cycleId()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].published").value(true))
                .andExpect(jsonPath("$.items[0].currentReview").value(true))
                .andExpect(jsonPath("$.items[0].claimed").value(false))
                .andExpect(jsonPath("$.nextBeforeId").value(next)).andReturn();
        assertThat(page.getResponse().getContentAsString()).doesNotContain(
                "approvedAmount", "proposedAmount", "reviewerComment", "eligibilityNote", "idempotencyKey", "finalKpiScore");
        mvc.perform(get(url + "/history").with(user(viewer)).param("beforeId", Long.toString(next)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].proposalId").value(first))
                .andExpect(jsonPath("$.items[0].published").value(false))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(url + "/history").with(user(viewer)).param("cycleId", Long.toString(Long.MAX_VALUE)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        var invalid = bonusAmounts.validate(viewer, period, employee).checks().getFirst();
        assertThat(invalid.blockers()).containsExactly("KPI_INVALID_APPROVED_AMOUNT");
        assertThat(bonusReconciliation.reconcile(viewer, period, employee).blockers())
                .containsExactly("KPI_INVALID_APPROVED_AMOUNT");
        assertThat(invalid.approvedAmount()).isNull();
        assertThat(invalid.previewVnd()).isNull();
        assertThat(count("select count(*) from payroll_items")).isZero();
    }

    @Test
    void payrollKpiBonusPreservesFirstLockAcrossRollbackUnlockAndRelock() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        laborContract(employee, DAY, null);
        var fixture = bonusFixture(employee, member(), member());
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        long first = fixture.propose(award, review, 1, "FEB");
        tx().executeWithoutResult(s -> {
            fixture.submit(first);
            fixture.approve(first);
        });
        long snapshot = sealedBonusSnapshot(period, 1);
        String lock = "update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?";
        String unlock = "update payroll_periods set status='OPEN',input_snapshot_id=null where id=?";
        tx().executeWithoutResult(s -> {
            jdbc.update(lock, snapshot, period);
            s.setRollbackOnly();
        });
        var open = bonusCutoff.resolve(OWNER, period, employee);
        assertThat(open.cutoff().firstLockedAt()).isNull();
        assertThat(open.details().getFirst().timing()).isEqualTo(Timing.BEFORE_FIRST_LOCK);
        assertThat(open.details().getFirst().candidate()).isTrue();
        jdbc.update(lock, snapshot, period);
        var locked = bonusCutoff.resolve(OWNER, period, employee);
        assertThat(locked.cutoff().firstLockedAt()).isAfter(locked.details().getFirst().eligibility().source().approvedAt());
        assertThat(locked.details().getFirst().timing()).isEqualTo(Timing.BEFORE_CUTOFF);
        assertThat(locked.details().getFirst().candidate()).isFalse();
        var held = bonusAmounts.validate(OWNER, period, employee).checks().getFirst();
        assertThat(held.blockers()).containsExactly("PERIOD_NOT_OPEN");
        assertThat(held.previewVnd()).isNull();
        jdbc.update(unlock, period);
        assertThat(bonusCutoff.resolve(OWNER, period, employee).details().getFirst().candidate()).isTrue();
        long late = fixture.propose(award, review, 2, "FEB");
        tx().executeWithoutResult(s -> {
            fixture.submit(late);
            fixture.approve(late);
        });
        var reopened = bonusCutoff.resolve(OWNER, period, employee);
        assertThat(reopened.details().getFirst().timing()).isEqualTo(Timing.MISSED_CUTOFF);
        assertThat(reopened.details().getFirst().candidate()).isFalse();
        assertThat(bonusAmounts.validate(OWNER, period, employee).checks().getFirst().blockers())
                .containsExactly("KPI_MISSED_CUTOFF");
        jdbc.update(lock, sealedBonusSnapshot(period, 2), period);
        var relocked = bonusCutoff.resolve(OWNER, period, employee);
        assertThat(relocked.cutoff()).isEqualTo(locked.cutoff());
        assertThat(relocked.details().getFirst().timing()).isEqualTo(Timing.MISSED_CUTOFF);
        assertThatThrownBy(() -> jdbc.update("update payroll_periods set first_input_locked_at=null where id=?", period))
                .hasStackTraceContaining("Input lock history is immutable");
    }

    private long sealedBonusSnapshot(long period, int version) {
        long snapshot = id("""
                insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,
                    overtime_basis_policy_id,prepared_by_id)
                select p.id,?,v.id,v.work_credit_policy_id,v.overtime_basis_policy_id,?
                from payroll_periods p join payroll_policies v on v.id=p.policy_id where p.id=? returning id
                """, version, ownerId, period);
        jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=clock_timestamp() where id=?",
                ownerId, snapshot);
        return snapshot;
    }

    @Test
    void payrollKpiBonusChecksPlanContractEmployeeTypeAndExitBeforePayout() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        String approver = member();
        var fixture = bonusFixture(employee, member(), approver);
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        assertThat(bonusEligibility.evaluate(OWNER, period, employee).details()).isEmpty();
        long proposal = fixture.propose(award, review, 1, "FEB");
        tx().executeWithoutResult(s -> {
            fixture.submit(proposal);
            fixture.approve(proposal);
        });
        assertThatThrownBy(() -> bonusEligibility.evaluate(approver, period, employee))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(bonusEligibility.evaluate(OWNER, period, employee).details().getFirst().blockers())
                .containsExactly("MISSING_PLAN_ASSIGNMENT", "MISSING_PRIMARY_CONTRACT");
        assignInputPlan(employee);
        assertThat(bonusEligibility.evaluate(OWNER, period, employee).details().getFirst().blockers())
                .containsExactly("MISSING_PRIMARY_CONTRACT");
        laborContract(employee, DAY, null);
        var eligible = bonusEligibility.evaluate(OWNER, period, employee).details().getFirst();
        assertThat(eligible.outcome()).isEqualTo(PayrollKpiBonusEligibilityService.Outcome.ELIGIBLE);
        assertThat(eligible.blockers()).isEmpty();
        assertThat(eligible.source().proposalId()).isEqualTo(proposal);
        String changeType = "update employees set employee_type_id=(select id from employee_types where code=?) where id=?";
        jdbc.update(changeType, "PART_TIME", employee);
        assertThat(bonusEligibility.evaluate(OWNER, period, employee).details().getFirst().blockers())
                .containsExactly("KPI_INELIGIBLE_EMPLOYEE_TYPE");
        jdbc.update(changeType, "REGULAR", employee);
        approveExit(employee, LocalDate.of(2031, 2, 28));
        var exit = bonusEligibility.evaluate(OWNER, period, employee).details().getFirst();
        assertThat(exit.blockers()).containsExactly("KPI_RESIGNED_REVIEW");
        assertThat(exit.outcome()).isEqualTo(PayrollKpiBonusEligibilityService.Outcome.BLOCKED);
        assertThat(exit.source().proposalId()).isEqualTo(proposal);
    }

    @Test
    void payrollKpiBonusResolvesOnlyPublishedApprovalForCurrentLockedReviewAndPayout() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        String maker = member();
        String approver = member();
        long actor = id("select id from user_accounts where username=?", maker);
        var fixture = bonusFixture(employee, maker, approver);
        long award = fixture.setup();
        long review = tx().execute(s -> fixture.lockReview(1));
        assertThat(bonusSources.resolve(OWNER, period, employee).sources()).isEmpty();
        long proposal = fixture.propose(award, review, 1, "FEB");
        tx().executeWithoutResult(s -> fixture.submit(proposal));
        assertThat(bonusSources.resolve(OWNER, period, employee).sources()).isEmpty();
        long decision = tx().execute(s -> fixture.approve(proposal));
        assertThatThrownBy(() -> bonusSources.resolve(approver, period, employee))
                .isInstanceOf(AccessDeniedException.class);
        var published = bonusSources.resolve(OWNER, period, employee).sources();
        assertThat(published).singleElement().satisfies(source -> {
            assertThat(source.awardId()).isEqualTo(award);
            assertThat(source.proposalId()).isEqualTo(proposal);
            assertThat(source.proposalVersion()).isOne();
            assertThat(source.reviewVersionId()).isEqualTo(review);
            assertThat(source.reviewVersion()).isOne();
            assertThat(source.approvalDecisionId()).isEqualTo(decision);
            assertThat(source.approvedAt()).isNotNull();
        });
        long other = id("select employee_id from user_accounts where id=?", actor);
        assertThat(bonusSources.resolve(OWNER, period, other).sources()).isEmpty();
        long march = salaryPeriods.create(new Create("MAR", "2031-03", id("select policy_id from payroll_periods"),
                LocalDate.of(2031, 4, 1), "March"), OWNER).id();
        long next = fixture.propose(award, review, 2, "MAR");
        assertThat(bonusSources.resolve(OWNER, period, employee).sources()).isEqualTo(published);
        tx().executeWithoutResult(s -> {
            fixture.submit(next);
            fixture.approve(next);
        });
        assertThat(bonusSources.resolve(OWNER, period, employee).sources()).isEmpty();
        assertThat(bonusSources.resolve(OWNER, march, employee).sources()).singleElement()
                .satisfies(source -> assertThat(source.proposalId()).isEqualTo(next));
        tx().executeWithoutResult(s -> fixture.lockReview(2));
        assertThat(bonusSources.resolve(OWNER, march, employee).sources()).isEmpty();
        assertThat(bonusReconciliation.reconcile(OWNER, period, employee).entries()).isEmpty();
        var stale = bonusReconciliation.reconcile(OWNER, march, employee);
        String history = "/api/payroll/periods/{period}/employees/{employee}/kpi-bonus-sources/history";
        mvc.perform(get(history, period, employee).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].proposalId").value(proposal))
                .andExpect(jsonPath("$.items[0].published").value(false));
        mvc.perform(get(history, march, employee).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].published").value(true))
                .andExpect(jsonPath("$.items[0].currentReview").value(false));
        mvc.perform(get(history, period, other).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        assertThat(payrollReadiness.read(period, OWNER).kpiBonusSummaries()).isEmpty();
        assertThat(payrollReadiness.read(march, OWNER).kpiBonusSummaries().getFirst().blockers())
                .containsExactly("KPI_STALE_REVIEW");
        assertThat(stale.blockers()).containsExactly("KPI_STALE_REVIEW");
        assertThat(stale.entries().getFirst().proposalId()).isEqualTo(next);
    }

    @Test
    void payrollKpiBonusChecksProtectedTargetInsidePayoutMonth() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var mid = LocalDate.of(2031, 2, 12);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollKpiBonusFoundation.VIEW);
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        String url = "/api/payroll/periods/" + period + "/employees/" + employee + "/kpi-bonus-sources";
        for (var suffix : List.of("", "/history", "/amounts"))
            mvc.perform(get(url + suffix).with(user(actor))).andExpect(status().isForbidden());
        long role = grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        var context = tx().execute(s -> kpiBonus.view(actor, period, employee));
        assertThat(context.authority().protectedGrant().roleId()).isEqualTo(role);
    }

    @Test
    void payrollReadinessRejectsPartialLegacyPeriod() {
        lockPayroll();
        long period = id("select id from payroll_periods");
        assertThatThrownBy(() -> tx().execute(s -> kpiBonus.view(OWNER, period, 1)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("trọn tháng");
        assertThatThrownBy(() -> tx().execute(s -> payrollOvertime.view(OWNER, period, 1)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("trọn tháng");
        assertThatThrownBy(() -> payrollReadiness.read(period, OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test
    void payrollQueryFiltersCalendarBoundariesAndChecksViewRole() throws Exception {
        long feb = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", feb);
        long march = salaryPeriods.create(new Create("MAR", "2031-03", policy,
                LocalDate.of(2031, 4, 1), "Next month"), OWNER).id();
        String actor = member();
        String root = "/api/payroll/periods";
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", Command.MANAGE_PERIOD.permission);
        grant(actor, "SELF", "payroll.view");
        for (String path : List.of(root, root + "/" + feb, root + "/" + feb + "/history"))
            mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(root).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value(march))
                .andExpect(jsonPath("$[1].revision").value(0));
        mvc.perform(get(root).with(user(actor)).param("planCode", " A ").param("status", "OPEN")
                .param("from", "2031-02-28").param("to", "2031-02-28")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(feb));
        for (String filter : List.of("planCode=B", "status=CLOSED", "from=2031-04-01", "to=2031-01-31"))
            mvc.perform(get(root + "?" + filter).with(user(actor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(root + "?from=2031-03-01&to=2031-02-28").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(root + "/0").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(root + "/999999/history").with(user(actor))).andExpect(status().isNotFound());
    }

    @Test
    void payrollQueryPreservesPolicyChainAndReturnsOnlyPeriodHistory() throws Exception {
        long period = openSalaryPeriod();
        long work = workCredit.register(new Register(1, DAY, null, payrollDecision(ownerId), "New work"), OWNER).id();
        long basis = overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(1, DAY, null,
                List.of("POSITION_ALLOWANCE"), payrollDecision(ownerId), "New OT"), OWNER).id();
        salaryPolicy("A", 1, DAY, null, work, basis);
        salaryPeriods.updateMetadata(period, new UpdateMetadata(0L, "First", "Draft", "Initial name"), OWNER);
        salaryPeriods.updateMetadata(period, new UpdateMetadata(1L, "Second", null, "Rename"), OWNER);
        String root = "/api/payroll/periods/" + period;
        mvc.perform(get(root).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.period.displayName").value("Second"))
                .andExpect(jsonPath("$.metadata.revision").value(2))
                .andExpect(jsonPath("$.policy.versionNo").value(1))
                .andExpect(jsonPath("$.workCreditPolicy.versionNo").value(1))
                .andExpect(jsonPath("$.overtimeBasisPolicy.versionNo").value(1))
                .andExpect(jsonPath("$.overtimeBasisPolicy.basisComponentCodes[0]").value("BASE_SALARY"));
        mvc.perform(get(root + "/history").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.revisions.length()").value(2))
                .andExpect(jsonPath("$.revisions[0].note").value("Draft"))
                .andExpect(jsonPath("$.revisions[1].displayName").value("Second"))
                .andExpect(jsonPath("$.events.length()").value(3))
                .andExpect(jsonPath("$.events[0].action").value("PAYROLL_CREATE_PERIOD"))
                .andExpect(jsonPath("$.events[1].revision").value(1))
                .andExpect(jsonPath("$.events[2].reason").value("Rename"))
                .andExpect(jsonPath("$.events[2].grant").doesNotExist())
                .andExpect(jsonPath("$.events[2].afterData").doesNotExist());
    }

    @Test
    void payrollQueryReadsLegacyLockedPeriodWithoutInventingHistory() throws Exception {
        lockPayroll();
        long id = id("select id from payroll_periods");
        String path = "/api/payroll/periods/" + id;
        mvc.perform(get(path).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.period.status").value("INPUT_LOCKED"))
                .andExpect(jsonPath("$.metadata.revision").value(0));
        mvc.perform(get(path + "/history").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.revisions.length()").value(0)).andExpect(jsonPath("$.events.length()").value(0));
        mvc.perform(get(path + "/snapshots/1").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.current").value(true))
                .andExpect(jsonPath("$.snapshot.fingerprint").doesNotExist())
                .andExpect(jsonPath("$.events.length()").value(0));
    }

    private long openSalaryPeriod() {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long policy = salaryPolicy("A", 0, DAY, null, work, registerBasis(DAY, null));
        return salaryPeriods.create(new Create("FEB", "2031-02", policy, LocalDate.of(2031, 3, 1), "Open"), OWNER).id();
    }

    @Test
    void payrollPeriodMetadataRequiresSeparateGrantsAndPreservesIdentity() throws Exception {
        long period = openSalaryPeriod();
        var original = jdbc.queryForMap("select * from payroll_periods where id=?", period);
        String path = "/api/payroll/periods/" + period + "/metadata";
        String actor = member();
        var input = new UpdateMetadata(0L, " February ", " Check attendance ", "Preparation");
        String body = json.writeValueAsString(input);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", Command.CREATE_PERIOD.permission);
        grant(actor, "SELF", Command.MANAGE_PERIOD.permission);
        mvc.perform(put(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Command.MANAGE_PERIOD.permission);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(0));
        mvc.perform(get("/api/payroll/periods/" + period).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.period.status").value("OPEN"))
                .andExpect(jsonPath("$.metadataEditable").value(true));
        for (var bad : List.of(body.replace("{", "{\"payoutTargetDate\":\"2031-04-01\","),
                body.replace("{", "{\"status\":\"CLOSED\","), body.replace("February", " "), body.replace("Preparation", "")))
            mvc.perform(put(path).with(user(actor)).contentType("application/json").content(bad))
                    .andExpect(status().isBadRequest());
        mvc.perform(put(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("February"))
                .andExpect(jsonPath("$.revision").value(1)).andExpect(jsonPath("$.note").value("Check attendance"));
        mvc.perform(put(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThatThrownBy(() -> salaryPeriods.updateMetadata(period,
                new UpdateMetadata(1L, "February", "Check attendance", "No change"), actor))
                .isInstanceOf(ConflictException.class);
        var second = salaryPeriods.updateMetadata(period, new UpdateMetadata(1L, "February", " ", "Clear"), actor);
        assertThat(second.note()).isNull();
        assertThat(salaryPeriods.metadata(period, actor)).isEqualTo(second);
        assertThat(jdbc.queryForMap("select * from payroll_periods where id=?", period)).isEqualTo(original);
        assertThat(count("""
                select count(*) from audit_logs where entity_type='PayrollPeriod' and action='PAYROLL_MANAGE_PERIOD'
                  and entity_id=? and actor_username=? and reason='Clear' and before_data->'values'->>'revision'='1'
                  and after_data->'values'->>'revision'='2'
                """, period, actor)).isOne();
        assertThatThrownBy(() -> jdbc.update("delete from payroll_period_metadata where period_id=?", period))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count("select count(*) from payroll_period_metadata where period_id=?", period)).isEqualTo(2);
    }

    @Test
    void payrollPeriodMetadataRejectsLockedOrMissingPeriod() throws Exception {
        lockPayroll();
        long period = id("select id from payroll_periods");
        var input = new UpdateMetadata(0L, "Locked", null, "Should fail");
        mvc.perform(get("/api/payroll/periods/" + period).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.period.status").value("INPUT_LOCKED"))
                .andExpect(jsonPath("$.metadataEditable").value(false));
        mvc.perform(put("/api/payroll/periods/" + period + "/metadata").with(user(OWNER))
                .contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isConflict());
        assertThatThrownBy(() -> salaryPeriods.updateMetadata(999999L, input, OWNER))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into payroll_period_metadata(period_id,revision,display_name,changed_by_id,changed_at)
                values (?,1,'Invalid',?,CURRENT_TIMESTAMP)
                """, period, ownerId)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count("select count(*) from payroll_period_metadata")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_MANAGE_PERIOD'")).isZero();
    }

    @Test
    void payrollPeriodMetadataSerializesCompetingRevisionsAndRollsBack() throws Exception {
        long period = openSalaryPeriod();
        var first = new UpdateMetadata(0L, "First", null, "Edit");
        tx().executeWithoutResult(s -> {
            salaryPeriods.updateMetadata(period, first, OWNER);
            s.setRollbackOnly();
        });
        assertThat(salaryPeriods.metadata(period, OWNER).revision()).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_MANAGE_PERIOD'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                salaryPeriods.updateMetadata(period, first, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> salaryPeriods.updateMetadata(period,
                        new UpdateMetadata(0L, "Second", null, "Concurrent"), OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(salaryPeriods.metadata(period, OWNER).displayName()).isEqualTo("First");
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_MANAGE_PERIOD'")).isOne();
    }

    private long salaryPolicy(String plan, int expected, LocalDate start, LocalDate end, long work, long basis) {
        return payrollPolicies.register(new PayrollPolicyDtos.Register(plan, expected, start, end, work, basis,
                payrollDecision(ownerId), "Policy"), OWNER).id();
    }

    @Test
    void payrollPeriodApiCreatesOnlyOpenCalendarMonthsWithDedicatedGrant() throws Exception {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        LocalDate leap = LocalDate.of(2032, 2, 29);
        long policy = salaryPolicy("MONTHLY", 0, leap.withDayOfMonth(1), leap.plusDays(1), work, registerBasis(DAY, null));
        String actor = member();
        String path = "/api/payroll/periods";
        String body = json.writeValueAsString(new Create(" FEB ", "2032-02", policy, leap, "Open February"));
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", Command.MANAGE_PERIOD.permission);
        grant(actor, "SELF", Command.CREATE_PERIOD.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Command.CREATE_PERIOD.permission);
        for (var bad : List.of(body.replace("2032-02\"", "2032-13\""),
                body.replace("2032-02-29", "2032-02-28"), body.replace("{", "{\"status\":\"INPUT_LOCKED\","),
                body.replace("{", "{\"planCode\":\"OTHER\","), body.replace("Open February", " ")))
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(bad))
                    .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(new Create("FEB", "2032-02", 999999L, leap, "Missing"))))
                .andExpect(status().isNotFound());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("FEB"))
                .andExpect(jsonPath("$.policyId").value(policy)).andExpect(jsonPath("$.policyVersionNo").value(1))
                .andExpect(jsonPath("$.startDate").value("2032-02-01")).andExpect(jsonPath("$.endDate").value("2032-02-29"))
                .andExpect(jsonPath("$.planCode").value("MONTHLY")).andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from payroll_periods p join audit_logs a on a.entity_id=p.id
                where a.entity_type='PayrollPeriod' and a.action='PAYROLL_CREATE_PERIOD' and a.actor_username=?
                and a.reason='Open February' and a.after_data->'values'->>'policyId'=?
                and p.status='OPEN' and p.input_snapshot_id is null and p.selected_run_id is null
                """, actor, Long.toString(policy))).isOne();
    }

    @Test
    void payrollPeriodRequiresExactCoverageAndSeparatesPlanFromPolicyVersion() {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long basis = registerBasis(DAY, null);
        var end = LocalDate.of(2031, 2, 28);
        long late = salaryPolicy("A", 0, end.withDayOfMonth(2), null, work, basis);
        long shortPolicy = salaryPolicy("A", 1, DAY, end, work, basis);
        long valid = salaryPolicy("A", 2, DAY, null, work, basis);
        long other = salaryPolicy("B", 0, DAY, null, work, basis);
        for (long invalid : List.of(late, shortPolicy))
            assertThatThrownBy(() -> salaryPeriods.create(new Create("FEB", "2031-02", invalid, end, "Gap"), OWNER))
                    .isInstanceOf(ConflictException.class);
        var feb = salaryPeriods.create(new Create("FEB", "2031-02", valid, end, "Valid"), OWNER);
        assertThat(feb.endDate()).isEqualTo(end);
        assertThat(feb.policyVersionNo()).isEqualTo(3);
        assertThatThrownBy(() -> salaryPeriods.create(new Create("FEB", "2031-02", other, end, "Code"), OWNER))
                .isInstanceOf(ConflictException.class);
        salaryPeriods.create(new Create("FEB-B", "2031-02", other, end, "Different plan"), OWNER);
        var march = new Create("MAR", "2031-03", late, end.plusDays(32), "Adjacent");
        assertThat(salaryPeriods.create(march, OWNER).policyId()).isEqualTo(late);
        assertThatThrownBy(() -> salaryPeriods.create(new Create("MAR2", "2031-03", valid, end.plusDays(32), "Overlap"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_periods")).isEqualTo(3);
    }

    @Test
    void payrollPeriodRollsBackAndSerializesConcurrentCreation() throws Exception {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long policy = salaryPolicy("A", 0, DAY, null, work, registerBasis(DAY, null));
        var payout = LocalDate.of(2032, 1, 5);
        var request = new Create("DEC", "2031-12", policy, payout, "Year end");
        tx().executeWithoutResult(s -> {
            salaryPeriods.create(request, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_periods")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_CREATE_PERIOD'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                salaryPeriods.create(request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> salaryPeriods.create(
                        new Create("DEC2", "2031-12", policy, payout, "Concurrent"), OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from payroll_periods")).isOne();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_CREATE_PERIOD'")).isOne();
    }

    private long registerBasis(LocalDate start, LocalDate end) {
        return overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(0, start, end,
                List.of("BASE_SALARY"), payrollDecision(ownerId), "OT basis"), OWNER).id();
    }

    @Test
    void payrollPolicyApiRequiresDedicatedGrantAndPinsSources() throws Exception {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long basis = registerBasis(DAY, null);
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long asset = payrollDecision(account);
        String path = "/api/payroll/policies";
        var input = new PayrollPolicyDtos.Register(" PLAN ", 0, DAY, DAY.plusMonths(1), work, basis, asset, "Decision");
        String body = json.writeValueAsString(input);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", Command.CREATE_PERIOD.permission);
        grant(actor, "SELF", Command.MANAGE_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Command.MANAGE_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("{", "{\"currency\":\"USD\","))).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.planCode").value("PLAN"))
                .andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.roundingRule").value("HALF_UP"))
                .andExpect(jsonPath("$.approvedById").value(account)).andExpect(jsonPath("$.versionNo").value(1));
        long policy = id("select id from payroll_policies");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(get(path + "/" + policy).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(path + "/" + policy).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.workCreditPolicyId").value(work))
                .andExpect(jsonPath("$.overtimeBasisPolicyId").value(basis));
        mvc.perform(get(path + "/999999").with(user(actor))).andExpect(status().isNotFound());
        mvc.perform(get(path).with(user(actor)).param("planCode", "PLAN").param("effectiveOn", DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(policy));
        mvc.perform(get(path).with(user(actor)).param("effectiveOn", DAY.plusMonths(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_MANAGE_POLICY' and actor_id=? and entity_id=?
                and after_data->'values'->>'workCreditPolicyId'=? and after_data->'values'->>'overtimeBasisPolicyId'=?
                """, account, policy, Long.toString(work), Long.toString(basis))).isOne();
    }

    @Test
    void payrollPolicyRequiresExactFullCoverageOfBothSources() {
        var end = DAY.plusMonths(1);
        long work = workCredit.register(new Register(0, DAY, end, payrollDecision(ownerId), "Work"), OWNER).id();
        long basis = registerBasis(DAY.plusDays(1), null);
        long asset = payrollDecision(ownerId);
        for (var request : List.of(
                new PayrollPolicyDtos.Register("A", 0, DAY, end, work, basis, asset, "OT starts late"),
                new PayrollPolicyDtos.Register("A", 0, DAY.plusDays(1), end.plusDays(1), work, basis, asset, "Work ends early"),
                new PayrollPolicyDtos.Register("A", 0, DAY.plusDays(1), null, work, basis, asset, "Unbounded"),
                new PayrollPolicyDtos.Register("A", 0, DAY.plusDays(1), end, 999999L, basis, asset, "Missing work"),
                new PayrollPolicyDtos.Register("A", 0, DAY.plusDays(1), end, work, 999999L, asset, "Missing OT")))
            assertThatThrownBy(() -> payrollPolicies.register(request, OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_policies")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollPolicy'")).isZero();
        var policy = payrollPolicies.register(new PayrollPolicyDtos.Register(
                "A", 0, DAY.plusDays(1), end, work, basis, asset, "Exact intersection"), OWNER);
        assertThat(policy.effectiveTo()).isEqualTo(end);
    }

    @Test
    void payrollPolicyVersionsAreAtomicAndIndependentPerPlan() throws Exception {
        long work = workCredit.register(new Register(0, DAY, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long basis = registerBasis(DAY, null);
        long asset = payrollDecision(ownerId);
        var first = new PayrollPolicyDtos.Register("A", 0, DAY, null, work, basis, asset, "First");
        tx().executeWithoutResult(s -> {
            payrollPolicies.register(first, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_policies")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollPolicy'")).isZero();
        long next = payrollDecision(ownerId);
        var competing = new PayrollPolicyDtos.Register("A", 0, DAY, null, work, basis, next, "Concurrent");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                payrollPolicies.register(first, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> payrollPolicies.register(competing, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        var original = payrollPolicies.list("A", null, OWNER).getFirst();
        assertThatThrownBy(() -> payrollPolicies.register(new PayrollPolicyDtos.Register(
                "A", 1, DAY, null, work, basis, asset, "Duplicate"), OWNER)).isInstanceOf(ConflictException.class);
        long revised = workCredit.register(new Register(1, DAY, null, payrollDecision(ownerId), "New work"), OWNER).id();
        var second = payrollPolicies.register(new PayrollPolicyDtos.Register(
                "A", 1, DAY, null, revised, basis, next, "Replacement"), OWNER);
        var other = payrollPolicies.register(new PayrollPolicyDtos.Register(
                "B", 0, DAY, null, work, basis, asset, "Separate plan"), OWNER);
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(other.versionNo()).isOne();
        assertThat(payrollPolicies.list("A", DAY, OWNER)).containsExactly(second, original);
        assertThat(payrollPolicies.detail(original.id(), OWNER).workCreditPolicyId()).isEqualTo(work);
        assertThatThrownBy(() -> jdbc.update("delete from payroll_policies where id=?", original.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void compensationRequiresIndependentRoleScopesAndPreventsSelfApproval() {
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        var own = new CompensationFoundation.Target(self, DAY, null);
        var other = new CompensationFoundation.Target(joined(LocalDate.of(2020, 1, 1), departmentId, teamId), DAY, null);
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "SELF", CompensationFoundation.CATALOG);
        grant(actor, "SELF", CompensationFoundation.MANAGE);
        assertThatThrownBy(() -> tx().execute(s -> compensation.view(actor, other)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> compensation.lockCatalog(actor)))
                .isInstanceOf(AccessDeniedException.class);
        long catalog = grant(actor, "ORGANIZATION", CompensationFoundation.CATALOG);
        var proof = tx().execute(s -> compensation.lockCatalog(actor));
        assertThat(proof.grant().roleId()).isEqualTo(catalog);
        assertThatThrownBy(() -> tx().execute(s -> compensation.lockAssignment(actor, other)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        assertThatThrownBy(() -> tx().execute(s -> compensation.lockAssignment(actor, own)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> compensation.view(actor, other)))
                .isInstanceOf(AccessDeniedException.class);
        var owner = tx().execute(s -> compensation.lockAssignment(OWNER, other));
        assertThat(owner.grant().source()).isEqualTo("SYSTEM_OWNER");
        assertThatThrownBy(() -> new CompensationFoundation.Target(self, DAY, DAY))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void compensationProtectsInteriorEffectiveDatesAndSeparatesReadFromWrite() {
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", DAY, employee);
        placement(employee, "CEO", null, null, DAY, DAY.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        var before = new CompensationFoundation.Target(employee, DAY.minusDays(1), DAY);
        var during = new CompensationFoundation.Target(employee, DAY.minusDays(1), null);
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        var normal = tx().execute(s -> compensation.view(actor, before));
        assertThat(normal.protectedGrant()).isNull();
        assertThatThrownBy(() -> tx().execute(s -> compensation.view(actor, during)))
                .isInstanceOf(AccessDeniedException.class);
        long read = grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        var viewer = tx().execute(s -> compensation.view(actor, during));
        assertThat(viewer.protectedGrant().roleId()).isEqualTo(read);
        assertThatThrownBy(() -> tx().execute(s -> compensation.lockAssignment(actor, during)))
                .isInstanceOf(AccessDeniedException.class);
        long write = grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        var writer = tx().execute(s -> compensation.lockAssignment(actor, during));
        assertThat(writer.protectedGrant().roleId()).isEqualTo(write);
    }

    @Test
    void compensationRechecksGrantAndLimitsAuditToAssignmentReferences() {
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var target = new CompensationFoundation.Target(employee, DAY, null);
        long role = grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        long assignment = id("""
                insert into compensation_assignments(employee_id,component_code,rate,effective_from,
                    decision_asset_id,decided_by_id,decided_at)
                values (?,'BASE_SALARY',12345678,?,?,?,current_timestamp) returning id
                """, employee, DAY, payrollDecision(ownerId), ownerId);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            var authority = compensation.lockAssignment(actor, target);
            jdbc.update("delete from role_permissions where role_id=?", role);
            compensation.audit(actor, authority, assignment, CompensationFoundation.Change.ASSIGN, "Revoked");
        })).isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isZero();
        tx().executeWithoutResult(s -> compensation.audit(actor, compensation.lockAssignment(actor, target),
                assignment, CompensationFoundation.Change.ASSIGN, "Approved decision"));
        assertThat(count("""
                select count(*) from audit_logs where entity_type='CompensationAssignment' and entity_id=?
                and action='COMPENSATION_ASSIGN' and actor_username=? and reason='Approved decision'
                and after_data->'values'->>'employeeId'=? and after_data::text not like '%12345678%'
                """, assignment, actor, Long.toString(employee))).isOne();
    }

    @Test
    void payComponentCatalogRequiresOrganizationPermissionForBothRoutes() throws Exception {
        String path = "/api/payroll/pay-components";
        String actor = member();
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "SELF", CompensationFoundation.CATALOG);
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(path + "/UNKNOWN").with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.CATALOG);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(13))
                .andExpect(jsonPath("$[0].code").value("ADVANCE_RECOVERY"));
        mvc.perform(get(path + "/BASE_SALARY").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.direction").value("EARNING"))
                .andExpect(jsonPath("$.calculationMethod").value("PRORATE_BY_PAYABLE_MINUTES"))
                .andExpect(jsonPath("$.rateBased").value(true));
        mvc.perform(get(path + "/UNKNOWN").with(user(actor))).andExpect(status().isNotFound());
        mvc.perform(get(path + "/bad-code").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("direction", "INVALID").with(user(actor))).andExpect(status().isBadRequest());
    }

    @Test
    void payComponentFiltersIntersectAndCatalogRemainsImmutable() throws Exception {
        String path = "/api/payroll/pay-components";
        mvc.perform(get(path).param("rateBased", "true").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].code").value("BASE_SALARY"))
                .andExpect(jsonPath("$[1].code").value("MEAL_ALLOWANCE"))
                .andExpect(jsonPath("$[2].code").value("PHONE_ALLOWANCE"))
                .andExpect(jsonPath("$[3].code").value("POSITION_ALLOWANCE"))
                .andExpect(jsonPath("$[4].code").value("TRANSPORT_ALLOWANCE"));
        mvc.perform(get(path).param("direction", "DEDUCTION").param("rateBased", "false").with(user(OWNER)))
                .andExpect(jsonPath("$.length()").value(4));
        mvc.perform(get(path).param("direction", "DEDUCTION").param("rateBased", "true").with(user(OWNER)))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(path).param("calculationMethod", "PER_ATTENDED_DAY").with(user(OWNER)))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].code").value("MEAL_ALLOWANCE"))
                .andExpect(jsonPath("$[1].code").value("TRANSPORT_ALLOWANCE"));
        assertThatThrownBy(() -> jdbc.update("update pay_components set rate_based=true where code='KPI_BONUS'"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from pay_components where code='PHONE_ALLOWANCE'"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void catalogAndPolicySummaryKeepIncomePermissionsSeparate() throws Exception {
        String actor = member();
        grant(actor,"DEPARTMENT",CompensationFoundation.CATALOG);
        grant(actor,"ORGANIZATION",CompensationFoundation.VIEW);
        mvc.perform(get("/api/payroll/pay-components").with(user(actor))).andExpect(status().isForbidden());
        String editor = member();
        grant(editor,"ORGANIZATION",CompensationFoundation.CATALOG);
        mvc.perform(get("/api/payroll/policies/effective-summary").with(user(editor))).andExpect(status().isForbidden());
        mvc.perform(get("/api/payroll/policies/effective-summary").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").isString()).andExpect(jsonPath("$.count").isNumber());
        mvc.perform(get("/api/payroll/compensation/assignments").param("employeeId","1").with(user(editor)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/payroll/pay-components").with(user(editor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(13));
    }

    private long laborContract(long employee, LocalDate start, LocalDate end) {
        long contract = id("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
                values (?,?,?,?,?,?,?) returning id
                """, code(), employee, end == null ? "INDEFINITE_TERM" : "FIXED_TERM", start, end, start, ownerId);
        jdbc.update("""
                update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=current_timestamp,
                    version=version+1 where id=?
                """, ownerId, contract);
        return contract;
    }

    @Test
    void compensationEligibilityChecksWholeRangeAndPinsContract() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        var target = new CompensationFoundation.Target(employee, DAY, DAY.plusDays(2));
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                BigDecimal.ONE, null, asset))).isInstanceOf(BusinessRuleException.class);
        long contract = laborContract(employee, DAY, DAY.plusDays(1));
        for (String code : List.of("BASE_SALARY", "MEAL_ALLOWANCE", "TRANSPORT_ALLOWANCE",
                "PHONE_ALLOWANCE", "POSITION_ALLOWANCE")) {
            var checked = tx().execute(s -> eligibility.lockNew(OWNER, target, code, BigDecimal.TEN, null, asset));
            assertThat(checked.contractId()).isEqualTo(contract);
        }
        for (var invalid : List.of(new CompensationFoundation.Target(employee, DAY.minusDays(1), DAY.plusDays(1)),
                new CompensationFoundation.Target(employee, DAY, DAY.plusDays(3)),
                new CompensationFoundation.Target(employee, DAY, null))) {
            assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, invalid, "BASE_SALARY",
                    BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
        }
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", DAY.plusDays(1), employee);
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void compensationEligibilityRejectsInvalidRatesSourcesAndOverlap() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        var target = new CompensationFoundation.Target(employee, DAY, null);
        for (String code : List.of("OVERTIME_PAY", "KPI_BONUS", "OTHER_DEDUCTIONS", "UNKNOWN"))
            assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, code,
                    BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
        for (var rate : List.of(new BigDecimal("0.01"), new BigDecimal("-1")))
            assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                    rate, contract, asset))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                BigDecimal.ONE, contract + 1, asset))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                BigDecimal.ONE, contract, -1))).isInstanceOf(BusinessRuleException.class);
        jdbc.update("""
                insert into compensation_assignments(employee_id,component_code,rate,effective_from,effective_to,
                    decision_asset_id,decided_by_id,decided_at)
                values (?,'BASE_SALARY',1,?,?,?,?,current_timestamp)
                """, employee, DAY, DAY.plusDays(1), asset, ownerId);
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, target, "BASE_SALARY",
                BigDecimal.ONE, contract, asset))).isInstanceOf(ConflictException.class);
        tx().executeWithoutResult(s -> eligibility.lockNew(OWNER,
                new CompensationFoundation.Target(employee, DAY.plusDays(1), null),
                "BASE_SALARY", BigDecimal.ONE, contract, asset));
        tx().executeWithoutResult(s -> eligibility.lockNew(OWNER, target, "PHONE_ALLOWANCE",
                BigDecimal.ONE, contract, asset));
    }

    @Test
    void compensationEligibilityRespectsEarlyTerminationPartTimeAndCeo() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, DAY.plusMonths(1));
        long asset = payrollDecision(ownerId);
        jdbc.update("""
                update contracts set status='TERMINATED',termination_date=?,termination_reason='Early exit',
                    terminated_by_id=?,terminated_at=current_timestamp,version=version+1 where id=?
                """, DAY, ownerId, contract);
        var lastDay = new CompensationFoundation.Target(employee, DAY, DAY.plusDays(1));
        var beyond = new CompensationFoundation.Target(employee, DAY, DAY.plusDays(2));
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, beyond, "BASE_SALARY",
                BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
        jdbc.update("update employees set employee_type_id=(select id from employee_types where code='PART_TIME') where id=?",
                employee);
        tx().executeWithoutResult(s -> eligibility.lockNew(OWNER, lastDay, "BASE_SALARY",
                BigDecimal.ONE, contract, asset));
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, lastDay, "MEAL_ALLOWANCE",
                BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                employee);
        assertThatThrownBy(() -> tx().execute(s -> eligibility.lockNew(OWNER, lastDay, "BASE_SALARY",
                BigDecimal.ONE, contract, asset))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void baseSalaryApiEnforcesWriteScopeAndPinsDecisionWithoutReturningRate() throws Exception {
        String path = "/api/payroll/compensation/base-salaries";
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(account);
        var input = new Assign(employee, null, new BigDecimal("12345678"), DAY, DAY.plusDays(2), asset, "Salary decision");
        String body = json.writeValueAsString(input);
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "SELF", CompensationFoundation.MANAGE);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("{", "{\"componentCode\":\"PHONE_ALLOWANCE\",")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("12345678", "12345678.5"))).andExpect(status().isBadRequest());
        assertThat(count("select count(*) from compensation_assignments")).isZero();
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$.id").isNumber());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from compensation_assignments c join audit_logs a
                    on a.entity_id=c.id and a.entity_type='CompensationAssignment'
                where c.employee_id=? and c.contract_id=? and c.component_code='BASE_SALARY' and c.rate=12345678
                    and c.effective_from=? and c.effective_to=? and c.decision_asset_id=? and c.decided_by_id=?
                    and a.action='COMPENSATION_ASSIGN' and a.actor_username=? and a.reason='Salary decision'
                    and a.after_data::text not like '%12345678%'
                """, employee, contract, DAY, DAY.plusDays(2), asset, account, actor)).isOne();
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN, DAY.plusDays(2),
                null, asset, "Next segment"), actor);
        assertThat(count("select count(*) from compensation_assignments")).isEqualTo(2);
    }

    @Test
    void baseSalaryProtectsSnapshotAndAllowsAdjacentRange() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        LocalDate start = jdbc.queryForObject("select start_date from payroll_periods where id=?", LocalDate.class, period);
        prepareSalarySnapshot(period);
        var input = new Assign(employee, contract, BigDecimal.TEN, DAY, start.plusDays(1), asset, "Blocked");
        assertThatThrownBy(() -> compensationService.assignBaseSalary(input, OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> compensationService.assignAllowance(AllowanceCode.PHONE_ALLOWANCE, input, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from compensation_assignments")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isZero();
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.ONE, DAY, start, asset,
                "Before snapshot"), OWNER);
    }

    private void prepareSalarySnapshot(long period) {
        jdbc.update("""
                insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,
                    overtime_basis_policy_id,prepared_by_id)
                select p.id,1,p.policy_id,v.work_credit_policy_id,v.overtime_basis_policy_id,?
                from payroll_periods p join payroll_policies v on v.id=p.policy_id where p.id=?
                """, ownerId, period);
    }

    @Test
    void baseSalaryRollsBackWithAuditAndSerializesCompetingAssignments() throws Exception {
        assertCompensationAtomicity(input -> compensationService.assignBaseSalary(input, OWNER));
    }

    @Test
    void allowanceRollsBackWithAuditAndSerializesCompetingAssignments() throws Exception {
        assertCompensationAtomicity(input -> compensationService.assignAllowance(AllowanceCode.POSITION_ALLOWANCE,
                input, OWNER));
    }

    private void assertCompensationAtomicity(java.util.function.Consumer<Assign> assign) throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        var input = new Assign(employee, contract, BigDecimal.TEN, DAY, null, payrollDecision(ownerId), "Approved");
        tx().executeWithoutResult(s -> {
            assign.accept(input);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from compensation_assignments")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                assign.accept(input);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> assign.accept(input)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from compensation_assignments")).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isOne();
    }

    @Test
    void allowanceApiSeparatesCodesAndRejectsDuplicateOrUnsupportedComponents() throws Exception {
        String path = "/api/payroll/compensation/allowances/";
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(account);
        var input = new Assign(employee, null, new BigDecimal("234567"), DAY, DAY.plusDays(7), asset, "Allowances");
        String body = json.writeValueAsString(input);
        mvc.perform(post(path + "PHONE_ALLOWANCE").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", CompensationFoundation.CATALOG);
        mvc.perform(post(path + "PHONE_ALLOWANCE").with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        for (String code : List.of("BASE_SALARY", "KPI_BONUS", "OTHER_DEDUCTIONS", "UNKNOWN"))
            mvc.perform(post(path + code).with(user(actor)).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from compensation_assignments")).isZero();
        for (String code : List.of("MEAL_ALLOWANCE", "TRANSPORT_ALLOWANCE", "PHONE_ALLOWANCE", "POSITION_ALLOWANCE")) {
            mvc.perform(post(path + code).with(user(actor)).contentType("application/json").content(body))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$.id").isNumber());
            mvc.perform(post(path + code).with(user(actor)).contentType("application/json").content(body))
                    .andExpect(status().isConflict());
            assertThat(count("""
                    select count(*) from compensation_assignments c join audit_logs a
                        on a.entity_id=c.id and a.entity_type='CompensationAssignment'
                    where c.employee_id=? and c.component_code=? and c.contract_id=? and c.rate=234567
                        and c.effective_from=? and c.effective_to=? and c.decision_asset_id=? and c.decided_by_id=?
                        and a.actor_username=? and a.action='COMPENSATION_ASSIGN' and a.after_data::text not like '%234567%'
                    """, employee, code, contract, DAY, DAY.plusDays(7), asset, account, actor)).isOne();
        }
        assertThat(count("select count(*) from compensation_assignments")).isEqualTo(4);
        compensationService.assignAllowance(AllowanceCode.MEAL_ALLOWANCE,
                new Assign(employee, contract, BigDecimal.TEN, DAY.plusDays(7), null, asset, "Next"), actor);
    }

    @Test
    void allowanceApiExcludesPartTimeMealsButAllowsTransport() throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        jdbc.update("update employees set employee_type_id=(select id from employee_types where code='PART_TIME') where id=?",
                employee);
        String body = json.writeValueAsString(new Assign(employee, contract, BigDecimal.TEN, DAY, null,
                payrollDecision(ownerId), "Daily rate"));
        String path = "/api/payroll/compensation/allowances/";
        mvc.perform(post(path + "MEAL_ALLOWANCE").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from compensation_assignments")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isZero();
        mvc.perform(post(path + "TRANSPORT_ALLOWANCE").with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void compensationRevisionPreservesOriginalDecisionAndLinksSuccessor() throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long original = payrollDecision(ownerId);
        long decision = payrollDecision(ownerId);
        long id = compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN,
                DAY, null, original, "Original"), OWNER).id();
        String path = "/api/payroll/compensation/assignments/" + id + "/revisions";
        var cut = DAY.plusDays(5);
        var next = new Assign(employee, contract, new BigDecimal("456789"), cut, null, decision, "Raise");
        String body = json.writeValueAsString(new Revise(DAY, next));
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user(member())).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        assertThatThrownBy(() -> compensationService.revise(id, new Revise(DAY.plusDays(1), next), OWNER))
                .isInstanceOf(ConflictException.class);
        var bad = new Assign(employee, contract, new BigDecimal("0.5"), cut, null, decision, "Invalid");
        assertThatThrownBy(() -> compensationService.revise(id, new Revise(DAY, bad), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from compensation_assignments where id=? and effective_to is null", id)).isOne();
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from compensation_assignments where id=? and rate=10 and effective_from=?
                    and effective_to=? and decision_asset_id=?
                """, id, DAY, cut, original)).isOne();
        assertThat(count("""
                select count(*) from compensation_assignments c join audit_logs a
                    on a.after_data->'values'->>'successorId'=c.id::text
                where a.entity_type='CompensationAssignment' and a.entity_id=? and a.action='COMPENSATION_REVISE'
                    and a.before_data->'values'->>'effectiveTo'='OPEN' and a.after_data->'values'->>'effectiveTo'=?
                    and a.after_data::text not like '%456789%' and c.component_code='BASE_SALARY'
                    and c.rate=456789 and c.contract_id=? and c.decision_asset_id=? and c.effective_from=?
                """, id, cut.toString(), contract, decision, cut)).isOne();
        assertThat(count("select count(*) from compensation_assignments")).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("delete from compensation_assignments where id=?", id))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void compensationEndValidatesDecisionAndOnlyClosesOnce() throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long original = payrollDecision(ownerId);
        long decision = payrollDecision(ownerId);
        long id = compensationService.assignAllowance(AllowanceCode.PHONE_ALLOWANCE,
                new Assign(employee, contract, BigDecimal.ONE, DAY, null, original, "Phone"), OWNER).id();
        String path = "/api/payroll/compensation/assignments/" + id + "/end";
        var cut = DAY.plusDays(2);
        for (End invalid : List.of(new End(employee, DAY, DAY, decision, "Empty"),
                new End(employee, DAY, cut, decision + 100, "Missing"))) {
            mvc.perform(post(path).with(user(OWNER)).contentType("application/json")
                    .content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
        }
        String body = json.writeValueAsString(new End(employee, DAY, cut, decision, "Stop phone"));
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from compensation_assignments c join audit_logs a on a.entity_id=c.id
                where c.id=? and c.effective_to=? and c.decision_asset_id=? and a.action='COMPENSATION_END'
                    and a.after_data->'values'->>'decisionAssetId'=? and a.after_data->'values'->>'effectiveTo'=?
                """, id, cut, original, Long.toString(decision), cut.toString())).isOne();
        assertThatThrownBy(() -> jdbc.update("update compensation_assignments set effective_to=? where id=?",
                cut.plusDays(1), id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void compensationRevisionProtectsRemovedTailBeyondReplacement() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        long id = compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.ONE, DAY,
                null, asset, "Salary"), OWNER).id();
        String workspace = "/api/payroll/compensation/workspace/" + id + "?employeeId=" + employee;
        mvc.perform(get(workspace).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canChange").value(true)).andExpect(jsonPath("$.lockedThrough").doesNotExist());
        prepareSalarySnapshot(period);
        LocalDate locked = jdbc.queryForObject("select end_date from payroll_periods where id=?", LocalDate.class, period);
        mvc.perform(get(workspace).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.lockedThrough").value(locked.toString()));
        String viewer = member();
        grant(viewer, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(workspace).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canChange").value(false)).andExpect(jsonPath("$.lockedThrough").doesNotExist());
        var next = new Assign(employee, contract, BigDecimal.TEN, DAY.plusDays(1), DAY.plusDays(3), asset, "Short");
        assertThatThrownBy(() -> compensationService.revise(id, new Revise(DAY, next), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> compensationService.end(id,
                new End(employee, DAY, DAY.plusDays(1), asset, "Stop"), OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from compensation_assignments where id=? and effective_to is null", id)).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isOne();
        compensationService.end(id, new End(employee, DAY, locked.plusDays(1), asset, "Adjacent to snapshot"), OWNER);
        mvc.perform(get(workspace).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.assignment.effectiveTo").value(locked.plusDays(1).toString()))
                .andExpect(jsonPath("$.canChange").value(false));
    }

    @Test
    void compensationRevisionSerializesAgainstConcurrentEnd() throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        long id = compensationService.assignAllowance(AllowanceCode.TRANSPORT_ALLOWANCE,
                new Assign(employee, contract, BigDecimal.ONE, DAY, null, asset, "Transport"), OWNER).id();
        var next = new Assign(employee, contract, BigDecimal.TEN, DAY.plusDays(1), null, asset, "Increase");
        var end = new End(employee, DAY, DAY.plusDays(2), asset, "Stop");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                compensationService.revise(id, new Revise(DAY, next), OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> compensationService.end(id, end, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from compensation_assignments where component_code='TRANSPORT_ALLOWANCE'"))
                .isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='COMPENSATION_END'")).isZero();
    }

    @Test
    void payrollEmployeeSnapshotPinsPlanContractAndEveryRateWithoutMultiplyingDays() {
        long period = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 1);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long plan = assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        var initial = new Assign(employee, contract, BigDecimal.TEN, start, null, asset, "Initial");
        long original = compensationService.assignBaseSalary(initial, OWNER).id();
        for (var code : AllowanceCode.values()) compensationService.assignAllowance(code, initial, OWNER);
        var cut = start.plusDays(10);
        var next = new Assign(employee, contract, new BigDecimal("87654321"), cut, null, asset, "Change");
        long replacement = compensationService.revise(original, new Revise(start, next), OWNER).id();
        var actor = account(employee);
        grantLock(actor);
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "ORGANIZATION", "payroll.view_plan_assignment");
        var consistent = tx();
        consistent.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> tx().execute(s -> employeeSnapshot.prepare(period, actor)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> consistent.execute(s -> employeeSnapshot.prepare(period, actor)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", "payroll.view_compensation");
        var result = consistent.execute(s -> employeeSnapshot.prepare(period, actor));
        assertThat(result.policy().version()).isEqualTo(1);
        String employeeCode = jdbc.queryForObject("select employee_code from employees where id=?", String.class, employee);
        assertThat(result.days()).hasSize(28).allSatisfy(day -> {
            assertThat(day.employeeId()).isEqualTo(employee);
            assertThat(day.placement().employeeCode()).isEqualTo(employeeCode);
            assertThat(day.planAssignmentId()).isEqualTo(plan);
            assertThat(day.sourcePolicyVersion()).isEqualTo(1);
            assertThat(day.contract().id()).isEqualTo(contract);
            assertThat(day.rates()).hasSize(5);
            var salary = day.rates().getFirst();
            assertThat(salary.component()).isEqualTo("BASE_SALARY");
            assertThat(salary.id()).isEqualTo(day.date().isBefore(cut) ? original : replacement);
            assertThat(salary.amount()).isEqualByComparingTo(day.date().isBefore(cut) ? "10" : "87654321");
        });
        assertThat(result.references()).hasSize(8).doesNotHaveDuplicates();
        assertThat(result.references()).filteredOn(r -> r.kind() == Kind.COMPENSATION).hasSize(6);
        assertThatThrownBy(result.check()::requireReady).isInstanceOf(ConflictException.class);
        compensationService.end(replacement, new End(employee, cut, cut.plusDays(4), asset, "Stop"), OWNER);
        assertThatThrownBy(() -> consistent.execute(s -> employeeSnapshot.prepare(period, actor)))
                .isInstanceOf(ConflictException.class);
        assertThat(result.days().getLast().rates().getFirst().toExclusive()).isNull();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void compensationCoverageTracksRevisionsGapsAndConcurrentAllowanceCodes() throws Exception {
        long period = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 1);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        var initial = new Assign(employee, contract, BigDecimal.TEN, start, null, asset, "Initial");
        long original = compensationService.assignBaseSalary(initial, OWNER).id();
        var before = payrollReadiness.read(period, OWNER);
        assertThat(before.compensationComplete()).isTrue();
        assertThat(before.compensationCoveredDays()).isEqualTo(28);
        assertThat(before.coveredDays()).isZero();
        for (var code : AllowanceCode.values()) compensationService.assignAllowance(code, initial, OWNER);
        var cut = start.plusDays(10);
        var next = new Assign(employee, contract, new BigDecimal("87654321"), cut, null, asset, "Change");
        long replacement = compensationService.revise(original, new Revise(start, next), OWNER).id();
        var complete = payrollReadiness.read(period, OWNER);
        assertThat(complete.days()).hasSize(28);
        assertThat(complete.compensationCoveredDays()).isEqualTo(28);
        assertThat(complete.blockers()).doesNotContain("MISSING_OR_OVERLAP_SALARY", "INVALID_ALLOWANCE_SOURCE");
        var gap = cut.plusDays(4);
        compensationService.end(replacement, new End(employee, cut, gap, asset, "Stop"), OWNER);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.ONE, gap.plusDays(1),
                null, asset, "Resume"), OWNER);
        var result = payrollReadiness.read(period, OWNER);
        assertThat(result.days().stream().filter(d -> d.blockers().contains("MISSING_OR_OVERLAP_SALARY"))
                .map(d -> d.workDate()).toList()).containsExactly(gap);
        assertThat(result.compensationCoveredDays()).isEqualTo(27);
        assertThat(result.compensationComplete()).isFalse();
        assertThat(result.inputLockReady()).isFalse();
        String viewer = member();
        grant(viewer, "ORGANIZATION", "payroll.view");
        var response = mvc.perform(get("/api/payroll/periods/" + period + "/source-readiness").with(user(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.compensationCoveredDays").value(27))
                .andExpect(jsonPath("$.compensationComplete").value(false)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("87654321", "decisionAssetId",
                "contractId", "componentCode", "PHONE_ALLOWANCE");
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void compensationCoverageRechecksContractEndAndInvalidAllowanceEvidenceByDate() {
        long period = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 1);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN,
                DAY, null, asset, "Initial"), OWNER);
        jdbc.update("""
                insert into compensation_assignments(employee_id,component_code,contract_id,rate,effective_from,
                    effective_to,decision_asset_id,decided_by_id,decided_at)
                select ?,'PHONE_ALLOWANCE',?,1,?,?,id,?,uploaded_at-interval '1 day' from document_assets where id=?
                """, employee, contract, start.plusDays(1), start.plusDays(2), ownerId, asset);
        jdbc.update("""
                update contracts set status='TERMINATED',termination_date=?,termination_reason='Early exit',
                    terminated_by_id=?,terminated_at=current_timestamp,version=version+1 where id=?
                """, start.plusDays(9), ownerId, contract);
        var result = payrollReadiness.read(period, OWNER);
        assertThat(result.requiredDays()).isEqualTo(28);
        assertThat(result.compensationCoveredDays()).isEqualTo(9);
        assertThat(result.days().stream().filter(d -> d.blockers().contains("INVALID_ALLOWANCE_SOURCE"))
                .map(d -> d.workDate()).toList()).containsExactly(start.plusDays(1));
        assertThat(result.days().get(9).blockers()).doesNotContain("MISSING_PRIMARY_CONTRACT", "MISSING_OR_OVERLAP_SALARY");
        assertThat(result.days().get(10).blockers()).contains("MISSING_PRIMARY_CONTRACT", "MISSING_OR_OVERLAP_SALARY");
        assertThat(result.checkedSourcesReady()).isFalse();
    }

    @Test
    void compensationQueryFiltersSegmentsAndReturnsOnlyMatchingHistory() throws Exception {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long contract = laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        var initial = new Assign(employee, contract, BigDecimal.TEN, DAY, null, asset, "Initial");
        long first = compensationService.assignBaseSalary(initial, OWNER).id();
        long phone = compensationService.assignAllowance(AllowanceCode.PHONE_ALLOWANCE, initial, OWNER).id();
        var cut = DAY.plusDays(5);
        long decision = payrollDecision(ownerId);
        var next = new Assign(employee, contract, BigDecimal.ONE, cut, null, decision, "Revision");
        long second = compensationService.revise(first, new Revise(DAY, next), OWNER).id();
        compensationService.end(phone, new End(employee, DAY, cut, decision, "Stop"), OWNER);
        String path = "/api/payroll/compensation/assignments";
        String history = path + "/" + first + "/history";
        String workspace = "/api/payroll/compensation/workspace";
        String actor = member();
        String emp = Long.toString(employee);
        mvc.perform(get(path).param("employeeId", emp)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "SELF", CompensationFoundation.VIEW);
        mvc.perform(get(workspace).with(user(actor))).andExpect(status().isForbidden());
        for (String url : List.of(path, history))
            mvc.perform(get(url).param("employeeId", emp).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(workspace).param("employeeId",emp).param("limit","1").with(user(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(0))
                .andExpect(jsonPath("$.future").value(3))
                .andExpect(jsonPath("$.items[0].assignment.id").value(second))
                .andExpect(jsonPath("$.items[0].employee.name").doesNotExist())
                .andExpect(jsonPath("$.items[0].rateText").value("1"))
                .andExpect(jsonPath("$.nextBeforeId").value(second));
        mvc.perform(get(workspace).param("search","#"+emp).param("beforeId",Long.toString(second))
                        .param("effectiveOn",DAY.toString()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get(workspace+"/"+first).param("employeeId",emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canChange").value(false))
                .andExpect(jsonPath("$.events[1].successorId").value(second));
        mvc.perform(get(workspace+"/"+second).param("employeeId",emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canChange").value(true))
                .andExpect(jsonPath("$.predecessorId").value(first));
        mvc.perform(get(path).param("employeeId", emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(second)).andExpect(jsonPath("$[1].id").value(first))
                .andExpect(jsonPath("$[2].id").value(phone));
        mvc.perform(get(path).param("employeeId", emp).param("effectiveOn", cut.toString()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].rate").value(1)).andExpect(jsonPath("$[0].id").value(second));
        mvc.perform(get(path).param("employeeId", emp).param("effectiveOn", DAY.toString())
                .param("componentCode", "PHONE_ALLOWANCE").with(user(actor)))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(phone));
        mvc.perform(get(path).param("employeeId", emp).param("componentCode", "KPI_BONUS").with(user(actor)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(history).param("employeeId", emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignment.rate").value(10))
                .andExpect(jsonPath("$.assignment.decisionAssetId").value(asset))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].action").value("COMPENSATION_ASSIGN"))
                .andExpect(jsonPath("$.events[1].action").value("COMPENSATION_REVISE"))
                .andExpect(jsonPath("$.events[1].effectiveTo").value(cut.toString()))
                .andExpect(jsonPath("$.events[1].successorId").value(second))
                .andExpect(jsonPath("$.events[1].decisionAssetId").value(decision))
                .andExpect(jsonPath("$.events[1].reason").value("Revision"))
                .andExpect(jsonPath("$.events[1].grant").doesNotExist());
        mvc.perform(get(path + "/" + phone + "/history").param("employeeId", emp).with(user(actor)))
                .andExpect(jsonPath("$.events[1].action").value("COMPENSATION_END"));
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        mvc.perform(get(history).param("employeeId", Long.toString(other)).with(user(actor)))
                .andExpect(status().isNotFound());
        mvc.perform(get(path).param("employeeId", Long.toString(other)).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(count("select count(*) from audit_logs where entity_type='CompensationAssignment'")).isEqualTo(5);
    }

    @Test
    void compensationQueryProtectsWholeLegacyRangeAndDoesNotInventEvents() throws Exception {
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", DAY, employee);
        placement(employee, "CEO", null, null, DAY, DAY.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        long id = id("""
                insert into compensation_assignments(employee_id,component_code,rate,effective_from,
                    decision_asset_id,decided_by_id,decided_at)
                values (?,'BASE_SALARY',10,?,?,?,current_timestamp) returning id
                """, employee, DAY.minusDays(1), payrollDecision(ownerId), ownerId);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        String path = "/api/payroll/compensation/assignments";
        String history = path + "/" + id + "/history";
        String emp = Long.toString(employee);
        String workspace = "/api/payroll/compensation/workspace";
        mvc.perform(get(workspace).param("employeeId",emp).param("limit","1").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.future").value(0)).andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(workspace+"/"+id).param("employeeId",emp).with(user(actor)))
                .andExpect(status().isNotFound());
        mvc.perform(get(path).param("employeeId", emp).param("effectiveOn", DAY.minusDays(1).toString())
                .with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(history).param("employeeId", emp).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        mvc.perform(get(workspace+"/"+id).param("employeeId",emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.row.assignment.id").value(id))
                .andExpect(jsonPath("$.canChange").value(false));
        mvc.perform(get(history).param("employeeId", emp).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignment.id").value(id)).andExpect(jsonPath("$.events.length()").value(0));
    }

    @Test
    void payrollPlanEligibilityRetainsIndependentReasonsAndReevaluatesWithoutWritingIssues() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var feb = LocalDate.of(2031, 2, 1);
        var missing = planEligibility.evaluate(period, employee);
        assertThat(missing.outcome()).isEqualTo(Outcome.BLOCKED);
        assertThat(missing.eligibleDays()).isZero();
        assertThat(missing.blockers()).containsExactly(Blocker.MISSING_PLAN_ASSIGNMENT, Blocker.MISSING_PRIMARY_CONTRACT);
        assertThat(missing.days()).hasSize(28).allSatisfy(d -> assertThat(d.blockers()).isEqualTo(missing.blockers()));

        long asset = payrollDecision(ownerId);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, feb.plusDays(1), null, asset, "Plan"), OWNER);
        var assigned = planEligibility.evaluate(period, employee);
        assertThat(assigned.days().get(1).blockers()).containsExactly(Blocker.MISSING_PRIMARY_CONTRACT);
        laborContract(employee, DAY, null);
        var partial = planEligibility.evaluate(period, employee);
        assertThat(partial.outcome()).isEqualTo(Outcome.BLOCKED);
        assertThat(partial.eligibleDays()).isEqualTo(27);
        assertThat(partial.blockers()).containsExactly(Blocker.MISSING_PLAN_ASSIGNMENT);
        assertThat(partial.days().getFirst().source().membership().date()).isEqualTo(feb);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, feb, feb.plusDays(1), asset, "Gap"), OWNER);
        approveExit(employee, feb.plusDays(14));
        var ready = planEligibility.evaluate(period, employee);
        assertThat(ready.outcome()).isEqualTo(Outcome.ELIGIBLE);
        assertThat(ready.eligibleDays()).isEqualTo(15);
        assertThat(ready.days().getLast().outcome()).isEqualTo(Outcome.EXCLUDED);
        assertThat(ready.blockers()).isEmpty();
        assertThat(planEligibility.evaluate(period, employee)).isEqualTo(ready);
        assertThat(count("select count(*) from payroll_issues")).isZero();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void payrollPlanEligibilityScopesExistingIssuesToEmployeeAndPeriod() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long march = salaryPeriods.create(new Create("MAR", "2031-03", policy,
                LocalDate.of(2031, 4, 1), "Next"), OWNER).id();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        laborContract(employee, DAY, null);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY, null,
                payrollDecision(ownerId), "Plan"), OWNER);
        String issue = """
                insert into payroll_issues(period_id,employee_id,code,blocking,details,recorded_by_id,recorded_at)
                values (?,?,'SOURCE',?,'Private details',?,current_timestamp)
                """;
        jdbc.update(issue, period, other, true, ownerId);
        jdbc.update(issue, period, employee, false, ownerId);
        jdbc.update(issue, march, null, true, ownerId);
        assertThat(planEligibility.evaluate(period, employee).outcome()).isEqualTo(Outcome.ELIGIBLE);
        assertThat(planEligibility.evaluate(march, employee).blockers()).containsExactly(Blocker.BLOCKING_PAYROLL_ISSUE);
        jdbc.update(issue, period, employee, true, ownerId);
        var blocked = planEligibility.evaluate(period, employee);
        assertThat(blocked.outcome()).isEqualTo(Outcome.BLOCKED);
        assertThat(blocked.blockers()).containsExactly(Blocker.BLOCKING_PAYROLL_ISSUE);
        assertThat(blocked.eligibleDays()).isEqualTo(28);
        assertThat(blocked.days()).allSatisfy(d -> assertThat(d.blockers()).isEmpty());
        assertThat(count("select count(*) from payroll_issues where resolved_at is null")).isEqualTo(4);
    }

    @Test
    void payrollPlanEligibilityDistinguishesOtherPlanFromUnconfirmedOnboarding() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long otherPolicy = salaryPolicy("B", 0, DAY, null,
                id("select work_credit_policy_id from payroll_policies where id=?", policy),
                id("select overtime_basis_policy_id from payroll_policies where id=?", policy));
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, otherPolicy, DAY, null,
                payrollDecision(ownerId), "Other plan"), OWNER);
        var excluded = planEligibility.evaluate(period, employee);
        assertThat(excluded.outcome()).isEqualTo(Outcome.EXCLUDED);
        assertThat(excluded.eligibleDays()).isZero();
        assertThat(excluded.blockers()).isEmpty();
        long pending = pendingEmployee(DAY);
        assertThat(planEligibility.evaluate(period, pending).blockers())
                .containsExactly(Blocker.MISSING_PLAN_ASSIGNMENT, Blocker.MISSING_EMPLOYMENT_CONTEXT);
        planAssignments.assign(new PayrollPlanDtos.Assign(pending, policy, DAY, null,
                payrollDecision(ownerId), "Pending"), OWNER);
        assertThat(planEligibility.evaluate(period, pending).blockers())
                .containsExactly(Blocker.MISSING_EMPLOYMENT_CONTEXT);
    }

    @Test
    void payrollParticipationKeepsOneDayAcrossPlanChangesAndAdjacentPeriods() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long work = id("select work_credit_policy_id from payroll_policies where id=?", policy);
        long basis = id("select overtime_basis_policy_id from payroll_policies where id=?", policy);
        var feb = LocalDate.of(2031, 2, 1);
        var mar = feb.plusMonths(1);
        long revision = salaryPolicy("A", 1, feb, null, work, basis);
        long march = salaryPeriods.create(new Create("MAR", "2031-03", revision, mar.plusMonths(1), "Next"), OWNER).id();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        laborContract(employee, DAY, null);
        long asset = payrollDecision(ownerId);
        long first = planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY,
                feb.plusDays(9), asset, "First"), OWNER).id();
        long second = planAssignments.assign(new PayrollPlanDtos.Assign(employee, revision, feb.plusDays(9),
                null, asset, "Next"), OWNER).id();
        var days = participation.resolve(period, employee);
        assertThat(days).hasSize(28).extracting(Day::result).containsOnly(PARTICIPATING);
        assertThat(days).extracting(d -> d.membership().date()).doesNotHaveDuplicates();
        assertThat(days.get(8).membership().assignmentId()).isEqualTo(first);
        assertThat(days.get(9).membership().assignmentId()).isEqualTo(second);
        assertThat(days.get(9).membership().sourcePolicyVersion()).isEqualTo(2);
        assertThat(days.get(9).membership().policyId()).isEqualTo(policy);
        assertThat(days.getLast().membership().date()).isEqualTo(mar.minusDays(1));
        var next = participation.resolve(march, employee);
        assertThat(next).hasSize(31);
        assertThat(next.getFirst().membership().date()).isEqualTo(mar);
        assertThat(next.getFirst().membership().policyId()).isEqualTo(revision);
        assertThat(next.getFirst().membership().assignmentId()).isEqualTo(second);
    }

    @Test
    void payrollParticipationSeparatesUnassignedDaysOtherPlansAndEmployeeSources() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        var feb = LocalDate.of(2031, 2, 1);
        long otherPolicy = salaryPolicy("B", 0, DAY, null,
                id("select work_credit_policy_id from payroll_policies where id=?", policy),
                id("select overtime_basis_policy_id from payroll_policies where id=?", policy));
        long otherPeriod = salaryPeriods.create(new Create("FEB-B", "2031-02", otherPolicy,
                feb.plusMonths(1), "Other"), OWNER).id();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        laborContract(employee, DAY, null);
        planAssignments.assign(new PayrollPlanDtos.Assign(other, policy, DAY, null, asset, "Other employee"), OWNER);
        long b = planAssignments.assign(new PayrollPlanDtos.Assign(employee, otherPolicy, feb.plusDays(1),
                feb.plusDays(3), asset, "B"), OWNER).id();
        long a = planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, feb.plusDays(2),
                feb.plusDays(4), asset, "A"), OWNER).id();
        var days = participation.resolve(period, employee);
        assertThat(days).hasSize(28);
        assertThat(days.subList(0, 5)).extracting(Day::result)
                .containsExactly(UNASSIGNED, OTHER_PLAN, PARTICIPATING, PARTICIPATING, UNASSIGNED);
        assertThat(days.get(1).membership().assignmentId()).isNull();
        assertThat(days.get(1).membership().sourcePolicyVersion()).isNull();
        assertThat(days.get(2).membership().assignmentId()).isEqualTo(a);
        var otherDays = participation.resolve(otherPeriod, employee);
        assertThat(otherDays.get(2).membership().assignmentId()).isEqualTo(b);
        assertThat(otherDays.get(3).result()).isEqualTo(OTHER_PLAN);
        assertThat(participation.resolve(period, other)).extracting(Day::result).containsOnly(CONTRACT_REVIEW);
    }

    @Test
    void payrollParticipationRequiresEmploymentAndContractAndStopsAfterLastWorkingDay() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        var feb = LocalDate.of(2031, 2, 1);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY, null, asset, "A"), OWNER);
        laborContract(employee, feb.plusDays(1), null);
        approveExit(employee, feb.plusDays(2));
        var days = participation.resolve(period, employee);
        assertThat(days.subList(0, 4)).extracting(Day::result)
                .containsExactly(CONTRACT_REVIEW, PARTICIPATING, PARTICIPATING, OUTSIDE_EMPLOYMENT);
        assertThat(days.get(3).context().employment().result()).isEqualTo(Result.AFTER_EXIT);
        long pending = pendingEmployee(DAY);
        planAssignments.assign(new PayrollPlanDtos.Assign(pending, policy, DAY, null, asset, "Planned"), OWNER);
        assertThat(participation.resolve(period, pending)).extracting(Day::result).containsOnly(EMPLOYMENT_REVIEW);
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void payrollContractTracksEarlyTerminationGapsAndSuccessorWithoutRewritingTerms() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var feb = LocalDate.of(2031, 2, 1);
        long first = laborContract(employee, feb.plusDays(1), feb.plusDays(27));
        jdbc.update("""
                update contracts set status='TERMINATED',termination_date=?,termination_reason='Early exit',
                    terminated_by_id=?,terminated_at=current_timestamp,version=version+1 where id=?
                """, feb.plusDays(9), ownerId, first);
        long next = laborContract(employee, feb.plusDays(11), null);
        var days = payrollContracts.resolve(period, employee);
        assertThat(days).hasSize(28);
        assertThat(days.getFirst().result()).isEqualTo(MISSING_PRIMARY_CONTRACT);
        assertThat(days.get(1).result()).isEqualTo(COVERED);
        var last = days.get(9).contract();
        assertThat(last.id()).isEqualTo(first);
        assertThat(last.version()).isEqualTo(2);
        assertThat(last.originalEnd()).isEqualTo(feb.plusDays(27));
        assertThat(last.terminationDate()).isEqualTo(feb.plusDays(9));
        assertThat(days.get(10).result()).isEqualTo(MISSING_PRIMARY_CONTRACT);
        assertThat(days.get(11).contract().id()).isEqualTo(next);
        assertThat(days.getLast().contract().type()).isEqualTo("INDEFINITE_TERM");
        assertThat(days.getLast().contract().originalEnd()).isNull();
    }

    @Test
    void payrollContractSeparatesProbationExpiryAndPendingFromActualEmployment() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var feb = LocalDate.of(2031, 2, 1);
        long trial = id("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
                values (?,?,'PROBATION',?,?,?,?) returning id
                """, code(), employee, DAY, feb.plusDays(4), DAY, ownerId);
        jdbc.update("""
                update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=current_timestamp,
                    version=version+1 where id=?
                """, ownerId, trial);
        jdbc.update("update contracts set status='EXPIRED',version=version+1 where id=?", trial);
        long pending = id("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,end_date,signed_date,
                    previous_contract_id,updated_by_id) values (?,?,'FIXED_TERM',?,?,?,?,?) returning id
                """, code(), employee, feb.plusDays(5), feb.plusMonths(3), DAY, trial, ownerId);
        jdbc.update("""
                update contracts set status='PENDING_EFFECTIVE',finalized_by_id=?,finalized_at=current_timestamp,
                    version=version+1 where id=?
                """, ownerId, pending);
        approveExit(employee, feb.plusDays(7));
        var days = payrollContracts.resolve(period, employee);
        assertThat(days.get(4).result()).isEqualTo(COVERED);
        assertThat(days.get(4).contract().type()).isEqualTo("PROBATION");
        assertThat(days.get(4).contract().status()).isEqualTo("EXPIRED");
        assertThat(days.get(5).result()).isEqualTo(PENDING_EFFECTIVE);
        assertThat(planEligibility.evaluate(period, employee).days().get(5).blockers())
                .containsExactly(Blocker.MISSING_PLAN_ASSIGNMENT, Blocker.CONTRACT_PENDING_EFFECTIVE);
        assertThat(days.get(7).contract().id()).isEqualTo(pending);
        assertThat(days.get(8).result()).isEqualTo(EMPLOYMENT_NOT_ACTIVE);
        assertThat(days.get(8).employment().result()).isEqualTo(Result.AFTER_EXIT);
        assertThat(days.get(8).contract()).isNull();
        assertThat(count("select count(*) from contracts where id=? and status='PENDING_EFFECTIVE'", pending)).isOne();
    }

    @Test
    void payrollContractIgnoresDraftCancelledAndOtherEmployeesAndRequiresActualJoin() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long unconfirmed = pendingEmployee(DAY);
        laborContract(other, DAY, null);
        laborContract(unconfirmed, DAY, null);
        String draft = """
                insert into contracts(contract_code,employee_id,contract_type,start_date,updated_by_id)
                values (?,?,'INDEFINITE_TERM',?,?) returning id
                """;
        long cancelled = id(draft, code(), employee, DAY, ownerId);
        jdbc.update("""
                update contracts set status='CANCELLED',cancellation_reason='Cancelled',cancelled_by_id=?,
                    cancelled_at=current_timestamp,version=version+1 where id=?
                """, ownerId, cancelled);
        id(draft, code(), employee, DAY, ownerId);
        assertThat(payrollContracts.resolve(period, employee)).extracting(PayrollContractResolver.Day::result)
                .containsOnly(MISSING_PRIMARY_CONTRACT);
        assertThat(payrollContracts.resolve(period, unconfirmed)).extracting(PayrollContractResolver.Day::result)
                .containsOnly(EMPLOYMENT_NOT_ACTIVE);
        assertThatThrownBy(() -> laborContract(other, DAY.plusDays(1), null))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(payrollContracts.resolve(period, other)).extracting(PayrollContractResolver.Day::result)
                .containsOnly(COVERED);
    }

    @Test
    void payrollEmploymentKeepsCalendarAndRequiresConfirmedJoinAndPlacement() {
        lockPayroll();
        var start = LocalDate.of(2025, 2, 15);
        long period = salaryPeriods.create(new Create("EMP", "2025-02", id("select id from payroll_policies"),
                start.plusDays(15), "Employment"), OWNER).id();
        long pending = pendingEmployee(start);
        var planned = employment.resolve(period, pending);
        assertThat(planned.get(13).result()).isEqualTo(Result.BEFORE_JOIN);
        assertThat(planned.get(14).result()).isEqualTo(Result.MISSING_EMPLOYMENT_CONTEXT);
        jdbc.update("update employees set onboarding_closed_at=CURRENT_TIMESTAMP where id=?", pending);
        assertThat(employment.resolve(period, pending)).extracting(PayrollEmploymentResolver.Day::result)
                .containsOnly(Result.ONBOARDING_CANCELLED);

        long employee = joined(start, departmentId, teamId);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", start.plusDays(1), employee);
        placement(employee, "CEO", null, null, start.plusDays(2), start.plusDays(3));
        placement(employee, "EMPLOYEE", departmentId, teamId, start.plusDays(3), null);
        var days = employment.resolve(period, employee);
        assertThat(days).hasSize(28);
        assertThat(days.get(14).date()).isEqualTo(start);
        assertThat(days.get(14).statusPeriodId()).isNotNull();
        assertThat(days.get(14).placementId()).isNotNull();
        assertThat(days.subList(13, 18)).extracting(PayrollEmploymentResolver.Day::result)
                .containsExactly(Result.BEFORE_JOIN, Result.ACTIVE, Result.MISSING_EMPLOYMENT_CONTEXT,
                        Result.CEO_EXCLUDED, Result.ACTIVE);
        assertThat(count("select count(*) from user_accounts where employee_id=?", employee)).isZero();
    }

    @Test
    void payrollEmploymentRespectsApprovedExitBeforeAndAfterLifecycleAndRequiresRehireEvidence() {
        long period = openSalaryPeriod();
        var lwd = LocalDate.of(2031, 2, 13);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        approveExit(employee, lwd);
        var days = employment.resolve(period, employee);
        assertThat(days.get(12).result()).isEqualTo(Result.ACTIVE);
        assertThat(days.get(13).result()).isEqualTo(Result.AFTER_EXIT);

        long former = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        resign(former, lwd);
        var history = employment.resolve(period, former);
        assertThat(history.get(12).result()).isEqualTo(Result.ACTIVE);
        assertThat(history.get(13).result()).isEqualTo(Result.AFTER_EXIT);
        var next = lwd.plusDays(3);
        jdbc.update("update employee_status_periods set effective_to=? where employee_id=? and status='RESIGNED'",
                next, former);
        jdbc.update("""
                insert into employee_status_periods(employee_id,status,effective_from,actor_username)
                values (?,'ACTIVE',?,?)
                """, former, next, OWNER);
        assertThat(employment.resolve(period, former).get(15).result()).isEqualTo(Result.REHIRE_REVIEW);
        assertThat(planEligibility.evaluate(period, former).days().get(15).blockers())
                .contains(Blocker.REHIRE_REVIEW);
    }

    @Test
    void payrollEmploymentDoesNotAssumePayOrAbsenceWhileInactive() {
        long period = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 10);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        tx().executeWithoutResult(s -> {
            long source = id("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                    values (?,'TEMPORARY_INACTIVE',?,?,'Inactive') returning id
                    """, code(), ownerId, employee);
            jdbc.update("""
                    insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date)
                    values (?,?,?,?)
                    """, source, employee, start, start.plusDays(5));
            jdbc.update("""
                    update workflow_requests set status='APPROVED',submitted_at=CURRENT_TIMESTAMP-interval '1 hour',
                    routing_snapshot='{}',decided_at=CURRENT_TIMESTAMP,effective_date=? where id=?
                    """, start, source);
            jdbc.update("update employee_status_periods set effective_to=? where employee_id=?", start, employee);
            jdbc.update("""
                    insert into employee_status_periods(employee_id,status,effective_from,effective_to,
                        source_request_id,actor_username) values (?,'TEMPORARILY_INACTIVE',?,?,?,?)
                    """, employee, start, start.plusDays(6), source, OWNER);
        });
        var days = employment.resolve(period, employee);
        assertThat(days.get(8).result()).isEqualTo(Result.ACTIVE);
        assertThat(days.get(9).result()).isEqualTo(Result.INACTIVE_POLICY_REVIEW);
        assertThat(days.get(15).result()).isEqualTo(Result.MISSING_EMPLOYMENT_CONTEXT);
        approveExit(employee, start.plusDays(2));
        var exit = employment.resolve(period, employee);
        assertThat(exit.get(11).result()).isEqualTo(Result.INACTIVE_POLICY_REVIEW);
        assertThat(planEligibility.evaluate(period, employee).days().get(11).blockers())
                .contains(Blocker.INACTIVE_POLICY_REVIEW);
        assertThat(exit.get(12).result()).isEqualTo(Result.AFTER_EXIT);
    }

    @Test
    void payrollPlanQueryFiltersAssignmentsAndIsolatesAuditAfterSnapshot() throws Exception {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        long first = planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY, null, asset, "First"), OWNER).id();
        var cut = LocalDate.of(2031, 2, 12);
        planAssignments.end(first, new PayrollPlanDtos.End(employee, DAY, cut, asset, "End"), OWNER);
        long next = planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, cut, null, asset, "Next"), OWNER).id();
        assignInputPlan(other);
        prepareSalarySnapshot(period);
        String path = "/api/payroll/plan-assignments";
        String history = path + "/" + first + "/history";
        String actor = member();
        mvc.perform(get(path).param("employeeId", "" + employee)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollPlanFoundation.MANAGE);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        grant(actor, "SELF", PayrollPlanFoundation.VIEW);
        for (var url : List.of(path, history, path + "/eligibility"))
            mvc.perform(get(url).with(user(actor)).param("employeeId", "" + employee).param("periodId", "" + period))
                    .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollPlanFoundation.VIEW);
        mvc.perform(get(path).with(user(actor)).param("employeeId", "" + employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(next)).andExpect(jsonPath("$[1].id").value(first));
        mvc.perform(get(path).with(user(actor)).param("employeeId", "" + employee)
                        .param("planCode", "A").param("effectiveOn", cut.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(next)).andExpect(jsonPath("$[0].sourcePolicyId").value(policy));
        mvc.perform(get(path).with(user(actor)).param("employeeId", "" + employee).param("planCode", "a"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(path).with(user(actor)).param("employeeId", "" + employee).param("planCode", " "))
                .andExpect(status().isBadRequest());
        mvc.perform(get(history).with(user(actor)).param("employeeId", "" + other)).andExpect(status().isNotFound());
        var response = mvc.perform(get(history).with(user(actor)).param("employeeId", "" + employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignment.id").value(first))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].action").value("PAYROLL_PLAN_ASSIGN"))
                .andExpect(jsonPath("$.events[0].decisionAssetId").value(asset))
                .andExpect(jsonPath("$.events[1].action").value("PAYROLL_PLAN_END"))
                .andExpect(jsonPath("$.events[1].effectiveTo").value(cut.toString())).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("grant", "protectedGrant", "Next");
    }

    @Test
    void payrollPlanQueryChecksHistoricalProtectionAndProjectsOnlyEligibilityFields() throws Exception {
        long period = openSalaryPeriod();
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var mid = LocalDate.of(2031, 2, 15);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        long row = id("""
                insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,effective_from,created_by_id)
                values (?,'A',1,?,?) returning id
                """, employee, DAY, ownerId);
        String path = "/api/payroll/plan-assignments";
        String history = path + "/" + row + "/history";
        String eligibility = path + "/eligibility";
        grant(actor, "ORGANIZATION", PayrollPlanFoundation.VIEW);
        grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        for (var url : List.of(path, history, eligibility))
            mvc.perform(get(url).with(user(actor)).param("employeeId", "" + employee)
                            .param("effectiveOn", DAY.toString()).param("periodId", "" + period))
                    .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        mvc.perform(get(history).with(user(actor)).param("employeeId", "" + employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events.length()").value(0));
        mvc.perform(get(eligibility).with(user(actor)).param("employeeId", "" + employee).param("periodId", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(eligibility).with(user(actor)).param("employeeId", "" + employee).param("periodId", "999999"))
                .andExpect(status().isNotFound());
        mvc.perform(get(eligibility).with(user(actor)).param("employeeId", "" + employee).param("periodId", "" + period))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("BLOCKED"))
                .andExpect(jsonPath("$.blockers[0]").value("MISSING_PRIMARY_CONTRACT"));
        laborContract(employee, DAY, null);
        var response = mvc.perform(get(eligibility).with(user(actor)).param("employeeId", "" + employee)
                        .param("periodId", "" + period))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ELIGIBLE"))
                .andExpect(jsonPath("$.eligibleDays").value(27)).andExpect(jsonPath("$.days.length()").value(28))
                .andExpect(jsonPath("$.days[14].outcome").value("EXCLUDED"))
                .andExpect(jsonPath("$.days[15].assignmentId").value(row)).andReturn();
        assertThat(response.getResponse().getContentAsString())
                .doesNotContain("contractId", "sourcePolicyVersion", "statusPeriodId", "placementId", "decisionAssetId");
    }

    @Test
    void payrollPlanRequiresDedicatedScopeAndProtectsInteriorDates() {
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var target = new CompensationFoundation.Target(employee, DAY, null);
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        grant(actor, "SELF", PayrollPlanFoundation.MANAGE);
        assertThatThrownBy(() -> tx().execute(s -> plans.lock(actor, target)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", PayrollPlanFoundation.MANAGE);
        assertThat(tx().execute(s -> plans.lock(actor, target)).grant().roleId()).isEqualTo(role);
        assertThatThrownBy(() -> tx().execute(s -> plans.lock(actor,
                new CompensationFoundation.Target(self, DAY, null)))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> plans.view(actor, target)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", PayrollPlanFoundation.VIEW);
        var mid = DAY.plusDays(3);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        assertThatThrownBy(() -> tx().execute(s -> plans.view(actor, target)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        assertThat(tx().execute(s -> plans.view(actor, target)).protectedGrant()).isNotNull();
        assertThatThrownBy(() -> tx().execute(s -> plans.lock(actor, target)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        assertThat(tx().execute(s -> plans.lock(actor, target)).protectedGrant()).isNotNull();
    }

    @Test
    void payrollPlanPreservesSourceHistoryAndRollsBackMismatchedAudit() {
        openSalaryPeriod();
        long decision = payrollDecision(ownerId);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var target = new CompensationFoundation.Target(employee, DAY, null);
        String insert = """
                insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,effective_from,created_by_id)
                values (?,'A',1,?,?) returning id
                """;
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            var proof = plans.lock(OWNER, target);
            long row = id(insert, employee, DAY.plusDays(1), ownerId);
            plans.audit(OWNER, proof, row, PayrollPlanFoundation.Change.ASSIGN, "Assign", decision);
        })).isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from payroll_plan_assignments")).isZero();
        long row = tx().execute(s -> {
            var proof = plans.lock(OWNER, target);
            long key = id(insert, employee, DAY, ownerId);
            plans.audit(OWNER, proof, key, PayrollPlanFoundation.Change.ASSIGN, "Assign", decision);
            return key;
        });
        assertThatThrownBy(() -> id(insert, employee, DAY.plusDays(1), ownerId))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        String close = "update payroll_plan_assignments set effective_to=? where id=?";
        tx().executeWithoutResult(s -> {
            var proof = plans.lock(OWNER, target);
            jdbc.update(close, DAY.plusDays(2), row);
            plans.audit(OWNER, proof, row, PayrollPlanFoundation.Change.END, "End", decision);
        });
        assertThat(count("""
                select count(*) from audit_logs where entity_type='PayrollPlanAssignment' and entity_id=?
                and after_data->'values'->>'planCode'='A' and after_data->'values'->>'employeeId'=?
                and action in ('PAYROLL_PLAN_ASSIGN','PAYROLL_PLAN_END')
                """, row, Long.toString(employee))).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update(close, DAY.plusDays(3), row))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("delete from payroll_plan_assignments where id=?", row))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(id(insert, employee, DAY.plusDays(2), ownerId)).isPositive();
    }

    @Test
    void payrollPlanCommandsRequireScopeDecisionAndExactSource() throws Exception {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(id("select id from user_accounts where username=?", actor));
        String path = "/api/payroll/plan-assignments";
        String body = json.writeValueAsString(new PayrollPlanDtos.Assign(employee, policy, DAY, null, asset, "Assign"));
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollPlanFoundation.MANAGE);
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("{", "{\"planCode\":\"B\","))).andExpect(status().isBadRequest());
        for (var invalid : List.of(
                new PayrollPlanDtos.Assign(employee, policy, DAY.minusDays(1), null, asset, "Too early"),
                new PayrollPlanDtos.Assign(employee, policy, DAY, DAY, asset, "Empty"),
                new PayrollPlanDtos.Assign(employee, policy, DAY, null, payrollDecision(ownerId), "Wrong owner"))) {
            mvc.perform(post(path).with(user(actor)).contentType("application/json")
                    .content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
        }
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        long row = id("select id from payroll_plan_assignments where employee_id=?", employee);
        String end = path + "/" + row + "/end";
        var close = new PayrollPlanDtos.End(employee, DAY, DAY.plusDays(2), asset, "End");
        mvc.perform(post(end).with(user(actor)).contentType("application/json").content(json.writeValueAsString(
                new PayrollPlanDtos.End(employee, DAY.plusDays(1), DAY.plusDays(2), asset, "Stale"))))
                .andExpect(status().isConflict());
        mvc.perform(post(end).with(user(actor)).contentType("application/json").content(json.writeValueAsString(close)))
                .andExpect(status().isNoContent());
        mvc.perform(post(end).with(user(actor)).contentType("application/json").content(json.writeValueAsString(close)))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from audit_logs where entity_type='PayrollPlanAssignment' and entity_id=?
                  and after_data->'values'->>'decisionAssetId'=? and after_data->'values'->>'planCode'='A'
                """, row, Long.toString(asset))).isEqualTo(2);
    }

    @Test
    void payrollPlanProtectsOnlyChangedDatesOfTheSelectedPlan() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        var input = new PayrollPlanDtos.Assign(employee, policy, DAY, null, asset, "Assign");
        long row = planAssignments.assign(input, OWNER).id();
        prepareSalarySnapshot(period);
        var feb = LocalDate.of(2031, 2, 1);
        assertThatThrownBy(() -> planAssignments.end(row,
                new PayrollPlanDtos.End(employee, DAY, feb, asset, "Cut"), OWNER)).isInstanceOf(ConflictException.class);
        planAssignments.end(row, new PayrollPlanDtos.End(employee, DAY, feb.plusMonths(1), asset, "End"), OWNER);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assertThatThrownBy(() -> planAssignments.assign(
                new PayrollPlanDtos.Assign(other, policy, DAY, null, asset, "Blocked"), OWNER))
                .isInstanceOf(ConflictException.class);
        planAssignments.assign(new PayrollPlanDtos.Assign(other, policy, DAY, feb, asset, "January"), OWNER);
        long otherPolicy = salaryPolicy("B", 0, DAY, null,
                id("select work_credit_policy_id from payroll_policies where id=?", policy),
                id("select overtime_basis_policy_id from payroll_policies where id=?", policy));
        planAssignments.assign(new PayrollPlanDtos.Assign(other, otherPolicy, feb, null, asset, "B"), OWNER);
        assertThat(count("select count(*) from payroll_plan_assignments")).isEqualTo(3);
    }

    @Test
    void payrollPlanRollsBackAndSerializesCompetingWrites() throws Exception {
        long policy = id("select policy_id from payroll_periods where id=?", openSalaryPeriod());
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var input = new PayrollPlanDtos.Assign(employee, policy, DAY, null, payrollDecision(ownerId), "Assign");
        tx().executeWithoutResult(s -> {
            planAssignments.assign(input, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_plan_assignments")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollPlanAssignment'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                planAssignments.assign(input, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> planAssignments.assign(input, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThat(count("select count(*) from payroll_plan_assignments")).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollPlanAssignment'")).isOne();
    }

    @Test
    void payrollInputRequiresDedicatedGrantsAndWholeBatchScope() {
        long period = openSalaryPeriod();
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var enter = PayrollInputFoundation.Action.ENTER;
        var upload = PayrollInputFoundation.Action.IMPORT;
        var confirm = PayrollInputFoundation.Action.CONFIRM;
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "ORGANIZATION", CompensationFoundation.MANAGE);
        grant(actor, "SELF", enter.permission);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.view(actor, period, List.of(employee))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, enter, period, List.of(employee))))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", enter.permission);
        var authority = tx().execute(s -> inputAccess.lock(actor, enter, period, List.of(employee)));
        assertThat(authority.grant().roleId()).isEqualTo(role);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, enter, period, List.of(self))))
                .isInstanceOf(AccessDeniedException.class);
        for (var action : List.of(upload, confirm, PayrollInputFoundation.Action.VIEW))
            assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, action, period, List.of(employee))))
                    .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", upload.permission);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, upload, period, List.of(employee, self))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(OWNER, upload, period, List.of())))
                .isInstanceOf(BusinessRuleException.class);
        long second = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var batch = tx().execute(s -> inputAccess.lock(actor, upload, period, List.of(second, employee)));
        assertThat(batch.employees()).containsExactly(employee, second);
    }

    @Test
    void payrollInputProtectsInteriorDatesAndRejectsWritesAfterSnapshot() {
        long period = openSalaryPeriod();
        String actor = member();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var targets = List.of(employee);
        var mid = LocalDate.of(2031, 2, 15);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        var confirm = PayrollInputFoundation.Action.CONFIRM;
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.VIEW.permission);
        grant(actor, "ORGANIZATION", confirm.permission);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.view(actor, period, targets)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, confirm, period, targets)))
                .isInstanceOf(AccessDeniedException.class);
        long extra = grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        var authority = tx().execute(s -> inputAccess.lock(actor, confirm, period, targets));
        assertThat(authority.protectedGrant().roleId()).isEqualTo(extra);
        prepareSalarySnapshot(period);
        assertThatThrownBy(() -> tx().execute(s -> inputAccess.lock(actor, confirm, period, targets)))
                .isInstanceOf(ConflictException.class);
        var read = tx().execute(s -> inputAccess.view(actor, period, targets));
        assertThat(read.protectedGrant()).isNotNull();
    }

    @Test
    void payrollInputAuditChecksGrantAndSourceAndOmitsAmountsAndNotes() {
        long period = openSalaryPeriod();
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var enter = PayrollInputFoundation.Action.ENTER;
        long role = grant(actor, "ORGANIZATION", enter.permission);
        long manual = id("""
                insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,
                    entered_by_id,entered_at,idempotency_key)
                values (?,?,'PROJECT_BONUS',87654321,'Sensitive fixture',?,current_timestamp,?) returning id
                """, period, employee, account, code());
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at)
                values (?,?,1,0,0,0,87654321,'Sensitive fixture',?,current_timestamp)
                """, period, employee, account);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            var authority = inputAccess.lock(actor, enter, period, List.of(employee));
            jdbc.update("delete from role_permissions where role_id=?", role);
            inputAccess.auditManual(actor, authority, employee, manual);
        })).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            var authority = inputAccess.lock(actor, enter, period, List.of(employee));
            inputAccess.auditManual(actor, authority, employee, manual);
            inputAccess.auditDeduction(actor, authority, employee, 2, null);
        })).isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_ENTER'")).isZero();
        tx().executeWithoutResult(s -> {
            var authority = inputAccess.lock(actor, enter, period, List.of(employee));
            inputAccess.auditManual(actor, authority, employee, manual);
            inputAccess.auditDeduction(actor, authority, employee, 1, null);
        });
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_INPUT_ENTER' and actor_id=?
                  and after_data->'values'->>'employeeId'=? and after_data->'values'->>'periodId'=?
                  and after_data::text not like '%87654321%' and after_data::text not like '%Sensitive fixture%'
                  and ((entity_type='PayrollManualInput' and entity_id=?) or (entity_type='PayrollDeductionInput'
                      and entity_id=? and after_data->'values'->>'versionNo'='1'))
                """, account, Long.toString(employee), Long.toString(period), manual, period)).isEqualTo(2);
    }

    @Test
    void payrollInputValidationChecksActualJoinAndEveryApplicableDayWithoutRequiringExistingInputs() {
        long period = openSalaryPeriod();
        var join = LocalDate.of(2025, 2, 15);
        long employee = joined(join, departmentId, teamId);
        assignInputPlan(employee);
        var start = LocalDate.of(2031, 2, 1);
        long contract = laborContract(employee, start, null);
        long decision = payrollDecision(ownerId);
        var action = PayrollInputFoundation.Action.ENTER;
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> inputValidation.checkEmployee(
                inputValidation.lockPeriod(OWNER, action, period, List.of(employee)), employee)))
                .isInstanceOf(BusinessRuleException.class);
        long salary = compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN,
                start, null, decision, "Salary"), OWNER).id();
        var code = PayrollInputValidation.ManualComponent.ADVANCE_RECOVERY;
        tx().executeWithoutResult(s -> inputValidation.checkManualEntry(
                inputValidation.lockPeriod(OWNER, action, period, List.of(employee)), employee,
                new PayrollInputValidation.Manual(code, BigDecimal.ONE, "Advance", decision, "key")));
        long wrong = asset(ownerId);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> inputValidation.checkManualEntry(
                inputValidation.lockPeriod(OWNER, action, period, List.of(employee)), employee,
                new PayrollInputValidation.Manual(code, BigDecimal.ONE, "Advance", wrong, "key"))))
                .isInstanceOf(BusinessRuleException.class);
        compensationService.end(salary, new End(employee, start, start.plusDays(27), decision, "One day gap"), OWNER);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> inputValidation.checkEmployee(
                inputValidation.lockPeriod(OWNER, action, period, List.of(employee)), employee)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from payroll_manual_inputs")).isZero();
        assertThat(count("select count(*) from payroll_deduction_inputs")).isZero();
    }

    @Test
    void payrollInputValidationLimitsImportToAuthorizedRowsAndActualEmployment() {
        lockPayroll();
        long policy = id("select id from payroll_policies");
        long legacy = id("select id from payroll_periods");
        var join = LocalDate.of(2025, 2, 15);
        long employee = joined(join, departmentId, teamId);
        long outside = joined(join.plusMonths(1), departmentId, teamId);
        long contract = laborContract(employee, join, null);
        long period = salaryPeriods.create(new Create("HISTORY", "2025-02", policy, join.plusDays(15), "Check"), OWNER).id();
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, join, join.withDayOfMonth(28).plusDays(1),
                payrollDecision(ownerId), "Historical plan"), OWNER);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.ONE, join,
                join.withDayOfMonth(28).plusDays(1), payrollDecision(ownerId), "Salary"), OWNER);
        var action = PayrollInputFoundation.Action.IMPORT;
        assertThatThrownBy(() -> tx().execute(s -> inputValidation.lockPeriod(OWNER, action, legacy, List.of(employee))))
                .isInstanceOf(ConflictException.class);
        tx().executeWithoutResult(s -> {
            var authority = inputValidation.lockPeriod(OWNER, action, period, List.of(employee, outside));
            assertThat(inputValidation.eligible(authority, outside)).isFalse();
            assertThat(inputValidation.eligible(authority, employee)).isTrue();
        });
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> inputValidation.checkEmployee(
                inputValidation.lockPeriod(OWNER, action, period, List.of(employee)), outside)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> inputValidation.checkEmployee(
                inputValidation.lockPeriod(OWNER, action, period, List.of(outside)), outside)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void payrollPlanIntegrationSeparatesPeriodsAndIgnoresSalaryOutsideAssignedDays() {
        long period = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", period);
        var feb = LocalDate.of(2031, 2, 1);
        var cut = feb.plusDays(10);
        long b = salaryPolicy("B", 0, DAY, null,
                id("select work_credit_policy_id from payroll_policies where id=?", policy),
                id("select overtime_basis_policy_id from payroll_policies where id=?", policy));
        long second = salaryPeriods.create(new Create("FEB-B", "2031-02", b, feb.plusMonths(1), "B"), OWNER).id();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long asset = payrollDecision(ownerId);
        long contract = laborContract(employee, DAY, null);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN, DAY, cut,
                asset, "First segment"), OWNER);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY, cut, asset, "A"), OWNER);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, b, cut, null, asset, "B"), OWNER);
        var first = payrollReadiness.read(period, OWNER);
        assertThat(first.requiredDays()).isEqualTo(10);
        assertThat(first.compensationComplete()).isTrue();
        assertThat(first.days().getLast().workDate()).isEqualTo(cut.minusDays(1));
        assertThat(first.holds()).containsExactly("WORK_CREDIT");
        assertThat(first.inputLockReady()).isFalse();
        grantLock(account(employee));
        var consistent = tx();
        consistent.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        var captured = consistent.execute(s -> employeeSnapshot.prepare(period, OWNER));
        assertThat(captured.days()).extracting(PayrollEmployeeSnapshotService.Day::date)
                .containsExactlyElementsOf(feb.datesUntil(cut).toList());
        assertThat(captured.references()).hasSize(3);
        assertThatThrownBy(() -> consistent.execute(s -> employeeSnapshot.prepare(second, OWNER)))
                .isInstanceOf(ConflictException.class);
        var next = payrollReadiness.read(second, OWNER);
        assertThat(next.requiredDays()).isEqualTo(18);
        assertThat(next.days().getFirst().workDate()).isEqualTo(cut);
        assertThat(next.blockers()).contains("MISSING_OR_OVERLAP_SALARY").doesNotContain("MISSING_PLAN_ASSIGNMENT");
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "A"), OWNER);
        assertThatThrownBy(() -> payrollInputs.enterDeductions(second, deductionEntry(employee, 0, "B"), OWNER))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void payrollPlanIntegrationRechecksAssignmentsOnConfirmImportAndManualEntry() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        long assignment = id("select id from payroll_plan_assignments where employee_id=?", employee);
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "Before change"), OWNER);
        planAssignments.end(assignment, new PayrollPlanDtos.End(employee, DAY, LocalDate.of(2031, 2, 1),
                payrollDecision(ownerId), "End"), OWNER);
        var missing = payrollReadiness.read(period, OWNER);
        assertThat(missing.blockers()).contains("MISSING_PLAN_ASSIGNMENT", "INPUT_OUTSIDE_PAYROLL_POPULATION");
        assertThat(missing.compensationComplete()).isFalse();
        assertThat(missing.inputComplete()).isFalse();
        assertThatThrownBy(() -> inputConfirmations.deductions(period, 1,
                new ConfirmInput(employee, true, true), OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> payrollInputs.enterManual(period, new EnterManual(employee, "PROJECT_BONUS",
                BigDecimal.ONE, "Manual", null, code()), OWNER)).isInstanceOf(BusinessRuleException.class);
        long file = archiveWorkbook(ownerId, deductionWorkbook(inputCode(employee)));
        var result = payrollImports.importDeductions(period, new ImportRequest(file, "Excel", code()), OWNER);
        assertThat(result.errors().getFirst().code()).isEqualTo("INELIGIBLE");
        assertThat(result.batchId()).isNull();
        assertThat(count("select count(*) from payroll_deduction_inputs where not confirmed")).isOne();
        assertThat(count("select count(*) from payroll_manual_inputs")).isZero();
    }

    @Test
    void payrollPlanIntegrationRejectsBlockingIssuesOnlyForAffectedEmployees() {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        long other = eligibleInputEmployee();
        jdbc.update("""
                insert into payroll_issues(period_id,employee_id,code,blocking,details,recorded_by_id,recorded_at)
                values (?,?,'SOURCE',true,'Private',?,current_timestamp)
                """, period, employee, ownerId);
        assertThatThrownBy(() -> payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "Blocked"), OWNER))
                .isInstanceOf(BusinessRuleException.class);
        payrollInputs.enterDeductions(period, deductionEntry(other, 0, "Other"), OWNER);
        assertThat(payrollReadiness.read(period, OWNER).blockers()).contains("BLOCKING_PAYROLL_ISSUE");
    }

    private long assignInputPlan(long employee) {
        return planAssignments.assign(new PayrollPlanDtos.Assign(employee,
                id("select id from payroll_policies where plan_code='A' and version_no=1"),
                DAY, null, payrollDecision(ownerId), "Payroll input plan"), OWNER).id();
    }

    private long eligibleInputEmployee() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.TEN,
                DAY, null, payrollDecision(ownerId), "Salary"), OWNER);
        return employee;
    }

    private EnterDeductions deductionEntry(long employee, int previous, String note) {
        return new EnterDeductions(employee, previous, new BigDecimal("12345678"), BigDecimal.TEN,
                BigDecimal.ONE, BigDecimal.ZERO, note);
    }

    @Test
    void payrollInputDeductionApiRequiresDedicatedPermissionAndCompleteExternalAmounts() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        String actor = member();
        String path = "/api/payroll/periods/" + period + "/inputs/deductions";
        String body = json.writeValueAsString(deductionEntry(employee, 0, "  External statement  "));
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.IMPORT.permission);
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.CONFIRM.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.ENTER.permission);
        for (String invalid : List.of(body.replace("12345678", "null"), body.replace("12345678", "-1"),
                body.replace("12345678", "10.5"), body.replace("External statement", ""),
                body.replace("{", "{\"confirmed\":true,"), body.replace("{", "{\"importBatchId\":1,"))) {
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from payroll_deduction_inputs")).isZero();
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.employeeId").value(employee)).andExpect(jsonPath("$.periodId").value(period))
                .andExpect(jsonPath("$.versionNo").value(1)).andExpect(jsonPath("$.confirmed").value(false));
        for (String duplicate : List.of(body, json.writeValueAsString(deductionEntry(employee, 1, "External statement"))))
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(duplicate))
                    .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from payroll_deduction_inputs d join user_accounts u on u.id=d.entered_by_id
                where period_id=? and d.employee_id=? and u.username=? and version_no=1 and not confirmed
                    and import_batch_id is null and source_note='External statement'
                    and bhxh_amount=12345678 and bhyt_amount=10 and bhtn_amount=1 and pit_amount=0
                """, period, employee, actor)).isOne();
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_INPUT_ENTER' and entity_id=?
                    and actor_username=? and after_data->'values'->>'versionNo'='1'
                    and after_data::text not like '%12345678%' and after_data::text not like '%External statement%'
                """, period, actor)).isOne();
    }

    @Test
    void payrollInputDeductionPreservesConfirmedVersionAndBlocksSnapshotWrites() {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "Initial"), OWNER);
        jdbc.update("""
                update payroll_deduction_inputs set confirmed_by_id=?,confirmed_at=entered_at
                where period_id=? and employee_id=? and version_no=1
                """, ownerId, period, employee);
        assertThat(payrollReadiness.read(period, OWNER).blockers()).doesNotContain("UNCONFIRMED_DEDUCTIONS");
        var correction = new EnterDeductions(employee, 1, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.TEN,
                BigDecimal.ONE, "Correction");
        assertThat(payrollInputs.enterDeductions(period, correction, OWNER).versionNo()).isEqualTo(2);
        assertThat(count("select count(*) from payroll_deduction_inputs where confirmed and version_no=1 and pit_amount=0"))
                .isOne();
        assertThat(count("""
                select count(*) from payroll_deduction_inputs where version_no=2 and previous_version_no=1
                    and not confirmed and pit_amount=1 and bhyt_amount=0
                """)).isOne();
        assertThat(payrollReadiness.read(period, OWNER).blockers()).contains("UNCONFIRMED_DEDUCTIONS");
        prepareSalarySnapshot(period);
        assertThatThrownBy(() -> payrollInputs.enterDeductions(period, deductionEntry(employee, 2, "Late"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_deduction_inputs")).isEqualTo(2);
    }

    @Test
    void payrollInputDeductionSerializesCompetingVersionsAndRollsBackAudit() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var input = deductionEntry(employee, 0, "First");
        var other = deductionEntry(employee, 0, "Competing");
        tx().executeWithoutResult(s -> {
            payrollInputs.enterDeductions(period, input, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_deduction_inputs")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_ENTER'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                payrollInputs.enterDeductions(period, input, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> payrollInputs.enterDeductions(period, other, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from payroll_deduction_inputs")).isOne();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_ENTER'")).isOne();
    }

    private byte[] deductionWorkbook(String... codes) throws Exception {
        try (var book = new XSSFWorkbook(); var output = new java.io.ByteArrayOutputStream()) {
            var sheet = book.createSheet("Input");
            var header = sheet.createRow(0);
            for (String field : List.of("employee_code","bhxh_amount","bhyt_amount","bhtn_amount","pit_amount"))
                header.createCell(header.getPhysicalNumberOfCells()).setCellValue(field);
            for (int i = 0; i < codes.length; i++) {
                var row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(codes[i]);
                row.createCell(1).setCellValue(12345678);
                row.createCell(2).setCellValue(12);
                row.createCell(3).setCellValue(34);
                if (i == 1) row.createCell(4).setCellFormula("1+1");
                else row.createCell(4).setCellValue(0);
            }
            book.write(output);
            return output.toByteArray();
        }
    }

    private long archiveWorkbook(long actor, byte[] bytes) throws Exception {
        String name = UUID.randomUUID() + ".xlsx";
        Files.write(archive.resolve(name), bytes);
        return id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,?,'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',?,
                        'PAYROLL_INPUT',?,current_timestamp) returning id
                """, "payroll-input/" + name, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),
                bytes.length, actor);
    }

    private String inputCode(long employee) {
        return jdbc.queryForObject("select employee_code from employees where id=?", String.class, employee);
    }

    @Test
    void payrollInputImportPreservesOriginalAndReportsRowsWithoutPostingInvalidAmounts() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "Earlier"), OWNER);
        String duplicate = inputCode(eligibleInputEmployee());
        var bytes = deductionWorkbook(inputCode(employee), inputCode(eligibleInputEmployee()), duplicate,
                duplicate.toLowerCase(Locale.ROOT), "NO_SUCH_EMPLOYEE",
                inputCode(joined(LocalDate.of(2020, 1, 1), departmentId, teamId)));
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long asset = archiveWorkbook(account, bytes);
        String path = "/api/payroll/periods/" + period + "/inputs/deductions/import";
        var request = new ImportRequest(asset, "Batch statement", code());
        String body = json.writeValueAsString(request);
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.ENTER.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.IMPORT.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.batchId").isNumber())
                .andExpect(jsonPath("$.accepted.length()").value(1)).andExpect(jsonPath("$.accepted[0].row").value(2))
                .andExpect(jsonPath("$.accepted[0].versionNo").value(2))
                .andExpect(jsonPath("$.errors.length()").value(5))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_AMOUNT"))
                .andExpect(jsonPath("$.errors[1].code").value("DUPLICATE_EMPLOYEE"))
                .andExpect(jsonPath("$.errors[2].code").value("DUPLICATE_EMPLOYEE"))
                .andExpect(jsonPath("$.errors[3].code").value("INVALID_EMPLOYEE_CODE"))
                .andExpect(jsonPath("$.errors[4].code").value("INELIGIBLE"));
        String batches = "/api/payroll/periods/" + period + "/inputs/deductions/batches";
        mvc.perform(get(batches).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.VIEW.permission);
        var listed = mvc.perform(get(batches).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].visibleRows").value(1))
                .andExpect(jsonPath("$.items[0].importedById").value(account))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain("Batch statement", "fileAssetId", "storageKey", "sha256", "idempotencyKey");
        assertThat(count("""
                select count(*) from payroll_deduction_inputs d join payroll_deduction_import_batches b
                    on d.import_batch_id=b.id where b.period_id=? and b.file_asset_id=? and b.imported_by_id=?
                    and b.source_note='Batch statement' and d.employee_id=? and d.version_no=2 and not d.confirmed
                    and d.bhxh_amount=12345678 and d.bhyt_amount=12 and d.bhtn_amount=34 and d.pit_amount=0
                """, period, asset, account, employee)).isOne();
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_INPUT_IMPORT' and actor_id=?
                    and after_data->'values'->>'versionNo'='2' and after_data::text not like '%12345678%'
                """, account)).isOne();
        for (var retry : List.of(request, new ImportRequest(archiveWorkbook(account, bytes), "Replay", code())))
            assertThatThrownBy(() -> payrollImports.importDeductions(period, retry, actor)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_deduction_import_batches")).isOne();
    }

    @Test
    void payrollInputImportChecksOwnershipContentAndRollback() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        byte[] bytes = deductionWorkbook(inputCode(employee));
        long asset = archiveWorkbook(ownerId, bytes);
        var request = new ImportRequest(asset, "Statement", code());
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.IMPORT.permission);
        assertThatThrownBy(() -> payrollImports.importDeductions(period, request, actor))
                .isInstanceOf(AccessDeniedException.class);
        tx().executeWithoutResult(s -> {
            assertThat(payrollImports.importDeductions(period, request, OWNER).accepted()).hasSize(1);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_deduction_inputs")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_IMPORT'")).isZero();
        String key = jdbc.queryForObject("select storage_key from document_assets where id=?", String.class, asset);
        bytes[0] ^= 1;
        Files.write(archive.resolve(Path.of(key).getFileName()), bytes);
        assertThatThrownBy(() -> payrollImports.importDeductions(period, request, OWNER)).isInstanceOf(ConflictException.class);
        var invalid = new ImportRequest(archiveWorkbook(ownerId, new byte[]{1, 2, 3}), "Invalid", code());
        assertThatThrownBy(() -> payrollImports.importDeductions(period, invalid, OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var empty = new ImportRequest(archiveWorkbook(ownerId, deductionWorkbook("UNKNOWN")), "Empty", code());
        assertThat(payrollImports.importDeductions(period, empty, OWNER).batchId()).isNull();
        assertThat(count("select count(*) from payroll_deduction_import_batches")).isZero();
    }

    @Test
    void payrollInputImportRejectsSixthColumnAndSerializesRetries() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var bytes = deductionWorkbook(inputCode(employee));
        try (var book = new XSSFWorkbook(new java.io.ByteArrayInputStream(bytes));
                var out = new java.io.ByteArrayOutputStream()) {
            book.getSheetAt(0).getRow(0).createCell(5).setCellValue("total_insurance");
            book.write(out);
            var invalid = new ImportRequest(archiveWorkbook(ownerId, out.toByteArray()), "Extra column", code());
            assertThatThrownBy(() -> payrollImports.importDeductions(period, invalid, OWNER))
                    .isInstanceOf(BusinessRuleException.class);
        }
        var request = new ImportRequest(archiveWorkbook(ownerId, bytes), "Concurrent", code());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                payrollImports.importDeductions(period, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> payrollImports.importDeductions(period, request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from payroll_deduction_import_batches")).isOne();
        assertThat(count("select count(*) from payroll_deduction_inputs")).isOne();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_IMPORT'")).isOne();
    }

    @Test
    void payrollInputManualApiSecuresAllFourComponentsAndKeepsAmountsOutOfAudit() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long evidence = payrollDecision(account);
        String path = "/api/payroll/periods/" + period + "/inputs/manual";
        String example = json.writeValueAsString(new EnterManual(employee, "PROJECT_BONUS", BigDecimal.ONE,
                "Decision", null, code()));
        mvc.perform(post(path).contentType("application/json").content(example)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.CONFIRM.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(example))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.ENTER.permission);
        for (String invalid : List.of(example.replace("PROJECT_BONUS", "KPI_BONUS"),
                example.replace("PROJECT_BONUS", "BASE_SALARY"), example.replace("PROJECT_BONUS", "ADVANCE_RECOVERY"),
                example.replace("PROJECT_BONUS", "OTHER_EARNINGS"), example.replace("Decision", " "),
                example.replace("{", "{\"confirmed\":true,"))) {
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from payroll_manual_inputs")).isZero();
        for (String component : List.of("PROJECT_BONUS", "OTHER_EARNINGS", "ADVANCE_RECOVERY", "OTHER_DEDUCTIONS")) {
            String source = code();
            Long asset = component.equals("OTHER_DEDUCTIONS") ? null : evidence;
            var input = new EnterManual(employee, component, new BigDecimal("87654321"), "  Private source  ", asset, source);
            String body = json.writeValueAsString(input);
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(4))
                    .andExpect(jsonPath("$.id").isNumber()).andExpect(jsonPath("$.confirmed").value(false))
                    .andExpect(jsonPath("$.employeeId").value(employee)).andExpect(jsonPath("$.periodId").value(period));
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                    .andExpect(status().isConflict());
            assertThat(count("""
                    select count(*) from payroll_manual_inputs m join audit_logs a on a.entity_id=m.id
                    where m.period_id=? and m.employee_id=? and m.component_code=? and m.amount=87654321
                    and m.source_note='Private source' and m.idempotency_key=? and m.entered_by_id=? and not m.confirmed
                    and m.evidence_asset_id is not distinct from ?::bigint and a.entity_type='PayrollManualInput'
                    and a.actor_id=? and a.action='PAYROLL_INPUT_ENTER' and a.after_data::text not like '%87654321%'
                    and a.after_data::text not like '%Private source%'
                    """, period, employee, component, source, account, asset, account)).isOne();
        }
        assertThat(count("select count(*) from payroll_manual_inputs")).isEqualTo(4);
        assertThat(payrollReadiness.read(period, OWNER).blockers()).contains("UNCONFIRMED_MANUAL_INPUT");
    }

    @Test
    void payrollInputManualRejectsReusedAdvanceAndSourceAcrossPeriodsAndLockedWrites() {
        long feb = openSalaryPeriod();
        long policy = id("select policy_id from payroll_periods where id=?", feb);
        long march = salaryPeriods.create(new Create("MAR", "2031-03", policy,
                LocalDate.of(2031, 4, 1), "Next month"), OWNER).id();
        long employee = eligibleInputEmployee();
        long evidence = payrollDecision(ownerId);
        var advance = new EnterManual(employee, "ADVANCE_RECOVERY", BigDecimal.TEN, "Advance", evidence, code());
        long row = payrollInputs.enterManual(feb, advance, OWNER).id();
        var copy = new EnterManual(employee, "ADVANCE_RECOVERY", BigDecimal.ONE, "Re-upload", payrollDecision(ownerId), code());
        assertThatThrownBy(() -> payrollInputs.enterManual(march, copy, OWNER)).isInstanceOf(ConflictException.class);
        jdbc.update("update payroll_manual_inputs set confirmed_by_id=?,confirmed_at=entered_at where id=?", ownerId, row);
        assertThatThrownBy(() -> payrollInputs.enterManual(march, copy, OWNER)).isInstanceOf(ConflictException.class);
        var reused = new EnterManual(employee, "OTHER_DEDUCTIONS", BigDecimal.ONE, "Other", null, advance.sourceKey());
        assertThatThrownBy(() -> payrollInputs.enterManual(march, reused, OWNER)).isInstanceOf(ConflictException.class);
        var invalid = new EnterManual(employee, "OTHER_EARNINGS", BigDecimal.ONE, "Wrong", asset(ownerId), code());
        assertThatThrownBy(() -> payrollInputs.enterManual(march, invalid, OWNER)).isInstanceOf(BusinessRuleException.class);
        prepareSalarySnapshot(march);
        var late = new EnterManual(employee, "PROJECT_BONUS", BigDecimal.ONE, "Late", null, code());
        assertThatThrownBy(() -> payrollInputs.enterManual(march, late, OWNER)).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_manual_inputs")).isOne();
    }

    @Test
    void payrollInputManualRollsBackAndSerializesConcurrentRecovery() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var first = new EnterManual(employee, "ADVANCE_RECOVERY", BigDecimal.TEN, "Advance", payrollDecision(ownerId), code());
        var retry = new EnterManual(employee, "ADVANCE_RECOVERY", BigDecimal.TEN, "Retry", first.evidenceAssetId(), code());
        tx().executeWithoutResult(s -> {
            payrollInputs.enterManual(period, first, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_manual_inputs")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollManualInput'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                payrollInputs.enterManual(period, first, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var other = pool.submit(() -> catchThrowable(() -> payrollInputs.enterManual(period, retry, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return other;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from payroll_manual_inputs")).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='PayrollManualInput'")).isOne();
    }

    @Test
    void payrollInputConfirmationRequiresGrantAndExplicitZeroAndPreservesEarlierVersions() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        String actor = member();
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "First"), OWNER);
        payrollInputs.enterDeductions(period, deductionEntry(employee, 1, "Corrected"), OWNER);
        String path = "/api/payroll/periods/" + period + "/inputs/deductions/2/confirm";
        var request = new ConfirmInput(employee, true, true);
        String body = json.writeValueAsString(request);
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.ENTER.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.CONFIRM.permission);
        assertThatThrownBy(() -> inputConfirmations.deductions(period, 1, request, actor))
                .isInstanceOf(ConflictException.class);
        for (String invalid : List.of(json.writeValueAsString(new ConfirmInput(employee, true, false)),
                json.writeValueAsString(new ConfirmInput(employee, false, true)),
                body.replace("{", "{\"pitAmount\":10,"))) {
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from payroll_deduction_inputs where confirmed")).isZero();
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmed").value(true))
                .andExpect(jsonPath("$.versionNo").value(2)).andExpect(jsonPath("$.length()").value(4));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("""
                select count(*) from payroll_deduction_inputs d join user_accounts u on u.id=d.confirmed_by_id
                where d.version_no=2 and d.confirmed and d.pit_amount=0 and d.entered_by_id=? and u.username=?
                """, ownerId, actor)).isOne();
        assertThat(count("select count(*) from payroll_deduction_inputs where version_no=1 and not confirmed")).isOne();
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_INPUT_CONFIRM' and actor_username=?
                and after_data->'values'->>'versionNo'='2' and after_data->'values'->>'acknowledgeZero'='true'
                and after_data::text not like '%12345678%'
                """, actor)).isOne();
        var readiness = payrollReadiness.read(period, OWNER);
        assertThat(readiness.days()).filteredOn(d -> d.employeeId() == employee).hasSize(28)
                .allSatisfy(d -> assertThat(d.blockers()).doesNotContain("UNCONFIRMED_DEDUCTIONS"));
        long reviewer = id("select employee_id from user_accounts where username=?", actor);
        assertThat(readiness.days()).filteredOn(d -> d.employeeId() == reviewer).hasSize(28)
                .allSatisfy(d -> assertThat(d.blockers()).contains("UNCONFIRMED_DEDUCTIONS"));
        assertThat(readiness.blockers()).contains("UNCONFIRMED_DEDUCTIONS");
        assertThatThrownBy(() -> jdbc.update("update payroll_deduction_inputs set pit_amount=1 where version_no=2"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        payrollInputs.enterDeductions(period, deductionEntry(employee, 2, "Next"), OWNER);
        assertThat(payrollReadiness.read(period, OWNER).days()).filteredOn(d -> d.employeeId() == employee).hasSize(28)
                .allSatisfy(d -> assertThat(d.blockers()).contains("UNCONFIRMED_DEDUCTIONS"));
        prepareSalarySnapshot(period);
        assertThatThrownBy(() -> inputConfirmations.deductions(period, 3, request, actor))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void payrollInputConfirmationRechecksArchivedWorkbookAndPinsBatch() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var bytes = deductionWorkbook(inputCode(employee));
        long file = archiveWorkbook(ownerId, bytes);
        var batch = payrollImports.importDeductions(period, new ImportRequest(file, "Source", code()), OWNER);
        String key = jdbc.queryForObject("select storage_key from document_assets where id=?", String.class, file);
        var path = archive.resolve(Path.of(key).getFileName());
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.CONFIRM.permission);
        var request = new ConfirmInput(employee, true, true);
        var changed = bytes.clone();
        changed[0] ^= 1;
        Files.write(path, changed);
        assertThatThrownBy(() -> inputConfirmations.deductions(period, 1, request, actor))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from payroll_deduction_inputs where confirmed")).isZero();
        Files.write(path, bytes);
        assertThat(inputConfirmations.deductions(period, 1, request, actor).confirmed()).isTrue();
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_INPUT_CONFIRM'
                    and after_data->'values'->>'importBatchId'=?
                """, batch.batchId().toString())).isOne();
    }

    @Test
    void payrollInputManualConfirmationChecksTargetAndOriginalEvidence() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        long other = eligibleInputEmployee();
        long id = payrollInputs.enterManual(period, new EnterManual(employee, "ADVANCE_RECOVERY",
                BigDecimal.TEN, "Evidence", payrollDecision(ownerId), code()), OWNER).id();
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.CONFIRM.permission);
        String path = "/api/payroll/periods/" + period + "/inputs/manual/" + id + "/confirm";
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(new ConfirmInput(other, true, false)))).andExpect(status().isConflict());
        var body = json.writeValueAsString(new ConfirmInput(employee, true, false));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.confirmed").value(true)).andExpect(jsonPath("$.length()").value(4));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThat(count("select count(*) from payroll_manual_inputs where id=? and amount=10 and confirmed", id)).isOne();
        assertThatThrownBy(() -> jdbc.update("delete from payroll_manual_inputs where id=?", id))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(payrollReadiness.read(period, OWNER).blockers()).doesNotContain("UNCONFIRMED_MANUAL_INPUT");
    }

    @Test
    void payrollInputConfirmationRollsBackAndSerializesConcurrentRequests() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        long id = payrollInputs.enterManual(period, new EnterManual(employee, "PROJECT_BONUS",
                BigDecimal.ONE, "Bonus", null, code()), OWNER).id();
        var request = new ConfirmInput(employee, true, false);
        tx().executeWithoutResult(s -> {
            inputConfirmations.manual(period, id, request, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_manual_inputs where confirmed")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_CONFIRM'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                inputConfirmations.manual(period, id, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var other = pool.submit(() -> catchThrowable(() -> inputConfirmations.manual(period, id, request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return other;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from payroll_manual_inputs where confirmed")).isOne();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_INPUT_CONFIRM'")).isOne();
    }

    @Test
    void payrollInputCoverageCountsEmployeesAndOnlyLatestConfirmedInputs() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var absent = payrollReadiness.read(period, OWNER);
        assertThat(absent.requiredDays()).isEqualTo(28);
        assertThat(absent.inputRequiredEmployees()).isOne();
        assertThat(absent.inputCoveredEmployees()).isZero();
        assertThat(absent.blockers()).contains("MISSING_DEDUCTIONS", "UNCONFIRMED_DEDUCTIONS");
        payrollInputs.enterDeductions(period, deductionEntry(employee, 0, "Private statement"), OWNER);
        assertThat(payrollReadiness.read(period, OWNER).blockers())
                .contains("UNCONFIRMED_DEDUCTIONS").doesNotContain("MISSING_DEDUCTIONS");
        var confirm = new ConfirmInput(employee, true, true);
        inputConfirmations.deductions(period, 1, confirm, OWNER);
        assertThat(payrollReadiness.read(period, OWNER).inputComplete()).isTrue();
        long manual = payrollInputs.enterManual(period, new EnterManual(employee, "OTHER_DEDUCTIONS",
                BigDecimal.ZERO, "Private deduction", null, code()), OWNER).id();
        var pending = payrollReadiness.read(period, OWNER);
        assertThat(pending.inputCoveredEmployees()).isZero();
        assertThat(pending.blockers()).contains("UNCONFIRMED_MANUAL_INPUT");
        inputConfirmations.manual(period, manual, confirm, OWNER);
        var response = mvc.perform(get("/api/payroll/periods/" + period + "/source-readiness").with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inputComplete").value(true))
                .andExpect(jsonPath("$.inputRequiredEmployees").value(1))
                .andExpect(jsonPath("$.inputCoveredEmployees").value(1))
                .andExpect(jsonPath("$.inputLockReady").value(false))
                .andExpect(jsonPath("$.attendanceComplete").value(false)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("12345678", "Private statement",
                "Private deduction", "OTHER_DEDUCTIONS", "sourceNote", "pitAmount", "acknowledgeZero");
        payrollInputs.enterDeductions(period, deductionEntry(employee, 1, "Correction"), OWNER);
        assertThat(payrollReadiness.read(period, OWNER).inputComplete()).isFalse();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from payroll_issues")).isZero();
    }

    @Test
    void payrollInputCoverageRejectsTamperedArchiveAndIgnoresSupersededBatch() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        var bytes = deductionWorkbook(inputCode(employee));
        long asset = archiveWorkbook(ownerId, bytes);
        payrollImports.importDeductions(period, new ImportRequest(asset, "Workbook", code()), OWNER);
        var confirm = new ConfirmInput(employee, true, true);
        inputConfirmations.deductions(period, 1, confirm, OWNER);
        assertThat(payrollReadiness.read(period, OWNER).inputComplete()).isTrue();
        String key = jdbc.queryForObject("select storage_key from document_assets where id=?", String.class, asset);
        bytes[0] ^= 1;
        Files.write(archive.resolve(Path.of(key).getFileName()), bytes);
        var broken = payrollReadiness.read(period, OWNER);
        assertThat(broken.blockers()).contains("INVALID_DEDUCTION_SOURCE");
        assertThat(broken.inputComplete()).isFalse();
        payrollInputs.enterDeductions(period, deductionEntry(employee, 1, "Replacement"), OWNER);
        inputConfirmations.deductions(period, 2, confirm, OWNER);
        assertThat(payrollReadiness.read(period, OWNER).inputComplete()).isTrue();
    }

    @Test
    void payrollInputCoverageChecksLegacyEvidenceAndProtectedTargetsOutsidePopulation() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at,confirmed_by_id,confirmed_at)
                values (?,?,1,1,1,1,0,'Legacy',?,current_timestamp,?,current_timestamp)
                """, period, employee, ownerId, ownerId);
        jdbc.update("""
                insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,
                    entered_by_id,entered_at,idempotency_key,confirmed_by_id,confirmed_at)
                values (?,?,'ADVANCE_RECOVERY',10,'Legacy',?,current_timestamp,?,?,current_timestamp)
                """, period, employee, ownerId, code(), ownerId);
        var invalid = payrollReadiness.read(period, OWNER);
        assertThat(invalid.blockers()).contains("INVALID_MANUAL_INPUT_SOURCE", "INVALID_DEDUCTION_SOURCE");
        assertThat(invalid.inputCoveredEmployees()).isZero();
        String actor = member();
        grant(actor, "ORGANIZATION", "payroll.view");
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                employee);
        String url = "/api/payroll/periods/" + period + "/source-readiness";
        mvc.perform(get(url).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view_protected");
        mvc.perform(get(url).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers").value(org.hamcrest.Matchers.hasItem("INPUT_OUTSIDE_PAYROLL_POPULATION")))
                .andExpect(jsonPath("$.inputRequiredEmployees").value(1));
    }

    @Test
    void payrollInputQueryFollowsLatestVersionAndIsolatesEmployeeHistoryAfterSnapshot() throws Exception {
        long period = openSalaryPeriod();
        long employee = eligibleInputEmployee();
        long other = eligibleInputEmployee();
        String actor = member();
        String path = "/api/payroll/periods/" + period + "/inputs";
        String emp = Long.toString(employee);
        mvc.perform(get(path).param("employeeId", emp)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", "payroll.view");
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.ENTER.permission);
        grant(actor, "SELF", PayrollInputFoundation.Action.VIEW.permission);
        for (String url : List.of(path, path + "/history"))
            mvc.perform(get(url).param("employeeId", emp).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.VIEW.permission);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("employeeId", "0").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/payroll/periods/999999/inputs").param("employeeId", emp).with(user(actor)))
                .andExpect(status().isNotFound());
        mvc.perform(get(path).param("employeeId", emp).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deduction").doesNotExist()).andExpect(jsonPath("$.manual.length()").value(0));
        long asset = archiveWorkbook(ownerId, deductionWorkbook(inputCode(employee)));
        var batch = payrollImports.importDeductions(period, new ImportRequest(asset, "Shared confidential note", code()), OWNER);
        var confirm = new ConfirmInput(employee, true, true);
        inputConfirmations.deductions(period, 1, confirm, OWNER);
        payrollInputs.enterDeductions(period, new EnterDeductions(employee, 1, BigDecimal.ONE, BigDecimal.ONE,
                BigDecimal.TEN, BigDecimal.TEN, "Corrected"), OWNER);
        payrollInputs.enterDeductions(period, deductionEntry(other, 0, "Other confidential note"), OWNER);
        mvc.perform(get(path + "/deductions").param("limit", "1").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed").value(0)).andExpect(jsonPath("$.pending").value(2))
                .andExpect(jsonPath("$.items[0].employeeId").value(employee))
                .andExpect(jsonPath("$.items[0].deduction.versionNo").value(2))
                .andExpect(jsonPath("$.nextAfterEmployeeId").value(employee));
        mvc.perform(get(path + "/deductions").param("confirmed", "true").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(path + "/deductions").param("afterEmployeeId", emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].employeeId").value(other))
                .andExpect(jsonPath("$.nextAfterEmployeeId").doesNotExist());
        long manual = payrollInputs.enterManual(period, new EnterManual(employee, "PROJECT_BONUS", BigDecimal.TEN,
                "Project", null, "private-source-key"), OWNER).id();
        inputConfirmations.manual(period, manual, confirm, OWNER);
        payrollInputs.enterManual(period, new EnterManual(other, "OTHER_DEDUCTIONS", BigDecimal.ONE,
                "Other confidential note", null, code()), OWNER);
        prepareSalarySnapshot(period);
        long auditCount = count("select count(*) from audit_logs");
        mvc.perform(get(path).param("employeeId", emp).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deduction.versionNo").value(2))
                .andExpect(jsonPath("$.deduction.pitAmount").value(10))
                .andExpect(jsonPath("$.deduction.decision.confirmed").value(false))
                .andExpect(jsonPath("$.manual.length()").value(1))
                .andExpect(jsonPath("$.manual[0].id").value(manual))
                .andExpect(jsonPath("$.manual[0].decision.confirmedById").value(ownerId));
        var result = mvc.perform(get(path + "/history").param("employeeId", emp).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions.length()").value(2))
                .andExpect(jsonPath("$.deductions[0].sourceNote").value("Corrected"))
                .andExpect(jsonPath("$.deductions[1].importBatchId").value(batch.batchId().intValue()))
                .andExpect(jsonPath("$.deductions[1].decision.confirmed").value(true))
                .andExpect(jsonPath("$.events.length()").value(5))
                .andExpect(jsonPath("$.events[0].action").value("PAYROLL_INPUT_IMPORT"))
                .andExpect(jsonPath("$.events[1].acknowledgeZero").value(true))
                .andExpect(jsonPath("$.events[2].versionNo").value(2))
                .andExpect(jsonPath("$.events[3].manualId").value(manual))
                .andExpect(jsonPath("$.events[4].sourceVerified").value(true)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Shared confidential note",
                "Other confidential note", "private-source-key", "storageKey", "fileAssetId", "grant", "sha256");
        assertThat(count("select count(*) from audit_logs")).isEqualTo(auditCount);
    }

    @Test
    void payrollInputQueryProtectsHistoricalTargetsWithoutInventingAudit() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var mid = LocalDate.of(2031, 2, 15);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,
                    bhtn_amount,pit_amount,source_note,entered_by_id,entered_at)
                values (?,?,1,1,2,3,4,'Legacy',?,current_timestamp)
                """, period, employee, ownerId);
        String actor = member();
        grant(actor, "ORGANIZATION", PayrollInputFoundation.Action.VIEW.permission);
        grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        String path = "/api/payroll/periods/" + period + "/inputs";
        for (String url : List.of(path, path + "/history"))
            mvc.perform(get(url).param("employeeId", Long.toString(employee)).with(user(actor)))
                    .andExpect(status().isForbidden());
        mvc.perform(get(path + "/deductions").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(0)).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(path + "/deductions/batches").param("employeeId", Long.toString(employee)).with(user(actor)))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        mvc.perform(get(path + "/deductions").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(1)).andExpect(jsonPath("$.items[0].employeeId").value(employee));
        mvc.perform(get(path + "/history").param("employeeId", Long.toString(employee)).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deductions[0].pitAmount").value(4))
                .andExpect(jsonPath("$.events.length()").value(0));
    }

    private long payrollDecision(long uploader) {
        return id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('a',64),'application/pdf',100,'PAYROLL_DECISION',?,CURRENT_TIMESTAMP) returning id
                """, "fixture/" + code(), uploader);
    }

    private long januaryCreditPeriod() {
        var from = DAY.withDayOfMonth(1);
        long work = workCredit.register(new Register(0, from, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long policy = salaryPolicy("JAN", 0, from, null, work, registerBasis(from, null));
        return salaryPeriods.create(new Create("JAN", "2031-01", policy, from.plusMonths(1), "Open"), OWNER).id();
    }

    @Test
    void workCreditSourcesRequireCurrentFinalizationAndPinApprovedUnpaidLeave() {
        long period = januaryCreditPeriod();
        var f = fixture(true, true, false);
        long request = approveMorningLeave(f);
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "After approval"), OWNER);
        long attendance = reviewOneDay(f.schedule());
        String actor = member();
        assertThatThrownBy(() -> creditSources.read(actor, period, f.employee()))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        assertThat(creditSources.read(actor, period, f.employee()).days().get(5).blockers())
                .contains("MISSING_FINALIZED_ATTENDANCE");
        var sealed = periodService.finalizePeriod(attendance, new FinalizeRequest(1L, "Close"), OWNER);
        var day = creditSources.read(actor, period, f.employee()).days().get(5);
        assertThat(day.blockers()).isEmpty();
        assertThat(day.finalized().periodVersionId()).isEqualTo(sealed.periodVersionId());
        var shift = day.shifts().getFirst();
        assertThat(shift.attendance().presence()).isEqualTo("ABSENT");
        assertThat(shift.leave().requestId()).isEqualTo(request);
        assertThat(shift.leave().type()).isEqualTo("UNPAID_LEAVE");
        assertThat(shift.leave().decisionId()).isNotNull();
        assertThat(shift.leave().scheduledShiftId()).isEqualTo(f.base());
        periodService.reopen(attendance, new ReopenRequest(2L, "Correction"), OWNER);
        var reopened = creditSources.read(actor, period, f.employee()).days().get(5);
        assertThat(reopened.finalized()).isNull();
        assertThat(reopened.shifts()).isEmpty();
        assertThat(reopened.blockers()).contains("MISSING_FINALIZED_ATTENDANCE");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PREVIEW","COMMIT","ROLLBACK","NEGATIVE","ZERO","SECURITY","RACE"})
    void workCreditPreviewUsesFinalSecondsHolidayAndInclusiveLastWorkingDay(String mode) throws Exception {
        verifyWorkCreditCalculation(mode);
    }

    @Test
    void salarySegmentPreviewRoundsOnceAcrossEffectiveRatesAndSharesWholeMonthDenominator() throws Exception {
        verifyWorkCreditCalculation("SEGMENT_ROUNDING");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"EXECUTE","RACE","ROLLBACK","NEGATIVE","ZERO","SOURCE"})
    void payrollRunExecutesM01AtomicallyAndRetriesByRequest(String mode) throws Exception {
        verifyWorkCreditCalculation("M02_"+mode);
    }

    @Test
    void payrollRunRecalculationPreservesSnapshotsRunsAndSignedDifferences() throws Exception {
        verifyWorkCreditCalculation("M02_RECALCULATE");
    }
    @Test
    void payslipDetailPinsAmountsSourcesAndVersionedRunHistory() throws Exception {
        verifyWorkCreditCalculation("M03_DETAIL");
    }
    @Test
    void payrollReportsUseSelectedRunAndSeparateScopedExportAuthority() throws Exception {
        verifyWorkCreditCalculation("M03_REPORT");
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"PUBLISH_RACE","PUBLISH_ROLLBACK","PUBLISH_CORRUPT"})
    void payslipPublicationPreservesArtifactsAndRollsBackAtCommit(String mode) throws Exception {
        verifyWorkCreditCalculation("M03_"+mode);
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"REVIEW","REJECT","REVIEW_SOURCE"})
    void payrollRunReviewAndRejectionPinExactRunAndSource(String mode) throws Exception {
        verifyWorkCreditCalculation("M02_"+mode);
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"APPROVE","APPROVE_NONE","APPROVE_SOURCE","APPROVE_ROLLBACK","APPROVE_RACE","APPROVE_NEGATIVE","APPROVE_ZERO","APPROVE_SCOPE","APPROVE_SOD","APPROVE_OWNER"})
    void payrollApprovalRequiresIndependentAuthorityAndCommitsExactSelection(String mode) throws Exception {
        verifyWorkCreditCalculation("M02_"+mode);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void payrollCalculationUsesRealConfirmedPaidOtThroughCommittedItems(boolean managed) throws Exception {
        verifyRealPaidOt(managed,false);
    }
    @Test
    void payrollCompensatoryLeaveReachesApprovedPayslipAndSignedFinancePacket() throws Exception {
        verifyRealPaidOt(true,false,false,true);
    }
    @Autowired com.peoplebase.api.leave.service.CompensatoryLeaveService calculationCompensatory;
    @Test
    void employeePayslipAccessRequiresOwnActivePublishedVersion() throws Exception {
        verifyRealPaidOt(true,true);
    }
    @Test
    void payslipAndReportsCoverAllEmployeesWithoutPageOrSelfLeakage() throws Exception {
        verifyRealPaidOt(true,false,true);
    }
    private void verifyRealPaidOt(boolean managed,boolean payslipAccess) throws Exception {
        verifyRealPaidOt(managed,payslipAccess,false);
    }
    private void verifyRealPaidOt(boolean managed,boolean payslipAccess,boolean multiple) throws Exception {
        verifyRealPaidOt(managed,payslipAccess,multiple,false);
    }
    private void verifyRealPaidOt(boolean managed,boolean payslipAccess,boolean multiple,boolean compLeave) throws Exception {
        var start=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).withDayOfMonth(1).minusMonths(1);
        var end=start.plusMonths(1);
        var effective=start.minusMonths(1);
        var workDate=start.datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY).findFirst().orElseThrow();
        clock.time.set(at(effective.minusDays(1),0,0,0));
        long employee=joined(LocalDate.of(2020,1,1),departmentId,teamId);
        long shift=catalogs.createShift(new ShiftCreateRequest(code(),"Historical normal shift",MORNING_SHIFT,
                LocalDate.of(2020,1,1),null,LocalTime.of(8,0),LocalTime.NOON,LocalTime.of(7,30),LocalTime.of(8,30),
                LocalTime.of(11,30),LocalTime.of(12,30),(short)0,(short)0,"Fixture"),OWNER).id();
        long schedule=schedule(shift);
        long cycle=cycles.create(new CycleCreateRequest(code(),(short)1,null,(short)0,effective,null,
                List.of(new InclusionCreateRequest(schedule,effective,null)),"Historical cycle"),OWNER).id();
        assignments.create(employee,new AssignmentCreateRequest(schedule,effective,"Historical schedule"),OWNER);
        policy();
        long proof=id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('a',64),'application/pdf',100,'PAYROLL_DECISION',?,?) returning id
                """,code(),ownerId,Timestamp.from(clock.instant()));
        long creditPolicy=workCredit.register(new Register(0,effective,null,proof,"Fixture credit approval"),OWNER).id();
        long basis=overtimeBasis.register(new OvertimeBasisPolicyDtos.Register(0,effective,null,List.of("BASE_SALARY"),
                proof,"Fixture basis approval"),OWNER).id();
        long a=payrollPolicies.register(new PayrollPolicyDtos.Register("A",0,effective,null,creditPolicy,basis,proof,"Plan A"),OWNER).id();
        long b=payrollPolicies.register(new PayrollPolicyDtos.Register("B",0,effective,null,creditPolicy,basis,proof,"Plan B"),OWNER).id();
        long salary=salaryPeriods.create(new Create("HISTORICAL-OT",YearMonth.from(start).toString(),a,end,"Historical month"),OWNER).id();
        planAssignments.assign(new PayrollPlanDtos.Assign(employee,a,effective,null,proof,"Employee plan"),OWNER);
        long contract=id("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id)
                values (?,?,'INDEFINITE_TERM',?,?,?) returning id
                """,code(),employee,effective,effective,ownerId);
        jdbc.update("update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=?,version=version+1 where id=?",
                ownerId,Timestamp.from(clock.instant()),contract);
        compensationService.assignBaseSalary(new Assign(employee,contract,BigDecimal.valueOf(5760000),effective,null,
                proof,"Historical approved rate"),OWNER);
        long secondEmployee=multiple?joined(LocalDate.of(2020,1,1),departmentId,teamId):0;
        if(multiple) {
            assignments.create(secondEmployee,new AssignmentCreateRequest(schedule,effective,"Second employee schedule"),OWNER);
            planAssignments.assign(new PayrollPlanDtos.Assign(secondEmployee,a,effective,null,proof,"Second employee plan"),OWNER);
            long secondContract=id("""
                    insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id)
                    values (?,?,'INDEFINITE_TERM',?,?,?) returning id
                    """,code(),secondEmployee,effective,effective,ownerId);
            jdbc.update("update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=?,version=version+1 where id=?",ownerId,Timestamp.from(clock.instant()),secondContract);
            compensationService.assignBaseSalary(new Assign(secondEmployee,secondContract,BigDecimal.valueOf(5760000),effective,null,proof,"Second approved rate"),OWNER);
        }
        String reviewer=member();
        long reviewerId=id("select employee_id from user_accounts where username=?",reviewer);
        planAssignments.assign(new PayrollPlanDtos.Assign(reviewerId,b,effective,null,proof,"Separate plan"),OWNER);
        String kpiApprover=managed?member():null, payrollApprover=managed?member():null;
        if(managed) for(String actor:List.of(kpiApprover,payrollApprover))
            planAssignments.assign(new PayrollPlanDtos.Assign(id("select employee_id from user_accounts where username=?",actor),
                    b,effective,null,proof,"Independent actor on another plan"),OWNER);
        generation.generate(employee,new GenerateRequest(start,end,"Month schedule"),OWNER);
        if(multiple) generation.generate(secondEmployee,new GenerateRequest(start,end,"Second month schedule"),OWNER);
        long attendance=periodService.create(new CreateRequest(cycle,start,"Month"),OWNER).id();
        long request=calculationPaidOtRequest(employee,schedule,workDate,reviewer,compLeave,proof);
        var alreadyCalculated=new HashSet<LocalDate>();
        Long leave=null;
        if(managed) {
            var leaveDate=workDate.plusDays(1).datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY).findFirst().orElseThrow();
            if(compLeave) {
                var compDate=leaveDate;
                leaveDate=compDate.plusDays(1).datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY).findFirst().orElseThrow();
                var compDraft=calculationOtRequests.save(employee,null,new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Draft(UUID.randomUUID(),null,
                        com.peoplebase.api.overtime.enums.OvertimeCompensationType.COMPENSATORY_LEAVE,"Compensatory source",
                        List.of(new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Detail(compDate,LocalTime.of(18,0),LocalTime.of(19,0)))),OWNER);
                var sent=calculationOtRequests.submit(employee,compDraft.id(),new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Submit(UUID.randomUUID(),compDraft.version()),OWNER);
                calculationOtWorkflow.act(employee,sent.id(),new com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Command(UUID.randomUUID(),sent.version(),
                        com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation.APPROVE,"Independent comp approval"),reviewer);
                clock.time.set(at(compDate.plusDays(1),0,0,0));
                manual.create(employee,new CreateManualLogRequest(compDate,CHECK_IN,at(compDate,18,0,0),"Comp OT in",code(),null),OWNER);
                manual.create(employee,new CreateManualLogRequest(compDate,CHECK_OUT,at(compDate,19,0,0),"Comp OT out",code(),null),OWNER);
                long detail=id("select id from overtime_request_details where request_id=?",sent.id());
                long calculated=calculationOt.calculate(employee,sent.id(),detail,OWNER).calculationId();
                calculationOtConfirm.act(employee,sent.id(),detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),
                        com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM,0,calculated,null,null,null,"Confirm exact comp OT"),reviewer);
                long confirmation=id("select id from overtime_confirmation_versions where detail_id=?",detail);
                var credited=calculationCompensatory.credit(employee,new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Credit(UUID.randomUUID(),confirmation,proof,"Credit confirmed OT"),OWNER);
                assertThat(credited.creditedSeconds()).isEqualByComparingTo("14400");
                alreadyCalculated.add(compDate);
            }
            clock.time.set(at(leaveDate.minusDays(1),9,0,0));
            var draft=leaveRequests.save(employee,null,new LeaveRequestDtos.Draft(UUID.randomUUID(),null,
                    compLeave?LeaveRequestDtos.Type.COMPENSATORY_LEAVE:LeaveRequestDtos.Type.UNPAID_LEAVE,"Integrated leave",
                    List.of(new LeaveRequestDtos.Detail(leaveDate,LeaveRequestDtos.Unit.MORNING_SHIFT))),OWNER);
            var submitted=leaveRequests.submit(employee,draft.id(),new LeaveRequestDtos.Submit(UUID.randomUUID(),draft.version()),OWNER);
            grant(reviewer,"ORGANIZATION","leave.reroute"); grant(kpiApprover,"ORGANIZATION","leave.approve_hr");
            clock.time.set(jdbc.queryForObject("select clock_timestamp()",Timestamp.class).toInstant());
            var routed=leaveWorkflow.act(employee,draft.id(),new LeaveWorkflowDtos.Command(UUID.randomUUID(),submitted.version(),
                    LeaveWorkflowDtos.Operation.REROUTE,id("select id from user_accounts where username=?",kpiApprover),"Independent dispatch"),reviewer);
            var approved=leaveWorkflow.act(employee,draft.id(),new LeaveWorkflowDtos.Command(UUID.randomUUID(),routed.version(),
                    LeaveWorkflowDtos.Operation.APPROVE,null,"Approve unpaid leave"),kpiApprover);
            assertThat(approved.status()).isEqualTo("APPROVED"); leave=draft.id();
        }
        clock.time.set(at(end,1,0,0));
        for(var event:List.of(new CreateManualLogRequest(workDate,CHECK_IN,at(workDate,8,0,0),"Normal in",code(),null),
                new CreateManualLogRequest(workDate,CHECK_OUT,at(workDate,12,0,0),"Normal out",code(),null),
                new CreateManualLogRequest(workDate,CHECK_IN,at(workDate,18,0,0),"OT in",code(),null),
                new CreateManualLogRequest(workDate,CHECK_OUT,at(workDate,19,0,0),"OT out",code(),null)))
            manual.create(employee,event,OWNER);
        calculationConfirmPaidOt(employee,request,reviewer);
        if(multiple) {
            manual.create(secondEmployee,new CreateManualLogRequest(workDate,CHECK_IN,at(workDate,8,0,0),"Normal in",code(),null),OWNER);
            manual.create(secondEmployee,new CreateManualLogRequest(workDate,CHECK_OUT,at(workDate,12,0,0),"Normal out",code(),null),OWNER);
        }
        if(managed) clock.time.set(jdbc.queryForObject("select clock_timestamp()",Timestamp.class).toInstant());
        for(long issue:jdbc.queryForList("select id from attendance_issues where employee_id=? and code='UNMATCHED' and state='OPEN' and blocking",
                Long.class,employee))
            reviews.review(employee,issue,new ReviewRequest(ReviewAction.MATCHED_TO_OVERTIME,
                    "Logs belong to the independently approved and confirmed paid OT window"),OWNER);
        start.datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY && !d.equals(workDate) && !alreadyCalculated.contains(d))
                .forEach(d->calculations.calculate(employee,new CalculateRequest(d,"Month final source"),OWNER));
        if(multiple) start.datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY && !d.equals(workDate))
                .forEach(d->calculations.calculate(secondEmployee,new CalculateRequest(d,"Second month final source"),OWNER));
        periodService.review(attendance,new StartReview(0L,"Review"),OWNER);
        String overtimePreview = overtimePayPreviewPath(salary, employee);
        if (!managed) mvc.perform(get(overtimePreview).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").doesNotExist()).andExpect(jsonPath("$.rows[0].amount").doesNotExist())
                .andExpect(jsonPath("$.blockers").value(org.hamcrest.Matchers.hasItem("MISSING_FINALIZED_ATTENDANCE")));
        periodService.finalizePeriod(attendance,new FinalizeRequest(1L,"Finalize"),OWNER);
        if(managed) {
            var bonus=bonusFixture(employee,reviewer,kpiApprover);
            long award=bonus.setup(start.minusMonths(1));
            long locked=tx().execute(s->bonus.lockReview(1));
            long proposal=bonus.propose(award,locked,1,"HISTORICAL-OT");
            tx().executeWithoutResult(s->{ bonus.submit(proposal); bonus.approve(proposal); });
            clock.time.set(jdbc.queryForObject("select clock_timestamp()",Timestamp.class).toInstant());
        }
        payrollInputs.enterDeductions(salary,new EnterDeductions(employee,0,BigDecimal.ZERO,BigDecimal.ZERO,
                BigDecimal.ZERO,BigDecimal.ZERO,"Confirmed historical statement"),OWNER);
        inputConfirmations.deductions(salary,1,new ConfirmInput(employee,true,true),OWNER);
        if(multiple) {
            payrollInputs.enterDeductions(salary,new EnterDeductions(secondEmployee,0,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,"Second confirmed statement"),OWNER);
            inputConfirmations.deductions(salary,1,new ConfirmInput(secondEmployee,true,true),OWNER);
        }
        int standard=Math.toIntExact(start.datesUntil(end).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY).count()*240);
        var expectedSalary=BigDecimal.valueOf(5760000L*(compLeave?480:240)).divide(BigDecimal.valueOf(standard),0,java.math.RoundingMode.HALF_UP);
        var expectedHourly=expectedSalary.divide(BigDecimal.valueOf(4),0,java.math.RoundingMode.HALF_UP);
        var expectedOt=expectedHourly.multiply(BigDecimal.valueOf(2));
        assertOvertimePayPreview(overtimePreview, expectedSalary, expectedHourly, expectedOt, request, compLeave, reviewer);
        var seal=inputLocks.change(salary,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,
                new PayrollInputLockDtos.Change(0,"Lock historical source"),OWNER);
        var preview=calculationEngine.preview(salary,1,OWNER);
        assertThat(preview.result().gross()).isEqualByComparingTo(expectedSalary.multiply(BigDecimal.valueOf(multiple?2:1)).add(expectedOt).add(managed?BigDecimal.valueOf(100000):BigDecimal.ZERO));
        if(managed) {
            var execute=runCommands.execute(salary,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),0L,1,"Integrated execution"),OWNER);
            assertThat(execute.accepted()).isTrue();
            String ownAccount=account(employee); grantPayrollApprover(ownAccount);
            grantPayrollApprover(payrollApprover);
            runCommands.review(salary,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Review actual sources",null),OWNER);
            long account=id("select id from user_accounts where username=?",payrollApprover);
            var approval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Approve actual sources",payrollDecision(account));
            clock.time.set(jdbc.queryForObject("select clock_timestamp()",Timestamp.class).toInstant());
            var selfApproval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Cannot approve own payslip",
                    payrollDecision(id("select id from user_accounts where username=?",ownAccount)));
            assertThatThrownBy(()->runCommands.approve(salary,selfApproval,ownAccount)).isInstanceOf(BusinessRuleException.class);
            jdbc.execute("create function fail_source_claim_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_RUN_APPROVE' then raise exception 'claim rollback witness'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_source_claim_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_source_claim_commit()");
            assertThatThrownBy(()->runCommands.approve(salary,approval,payrollApprover)).hasStackTraceContaining("claim rollback witness");
            assertThat(count("select count(*) from payroll_earning_claims")).isZero();
            assertThat(payrollRuns.history(salary,null,20,OWNER).period().selectedRunId()).isNull();
            jdbc.execute("drop trigger fail_source_claim_commit on audit_logs"); jdbc.execute("drop function fail_source_claim_commit()");
            try(var pool=Executors.newFixedThreadPool(2)) {
                var gate=new CyclicBarrier(2);
                Callable<com.peoplebase.api.payroll.dto.PayrollRunDtos.Receipt> submit=()->{
                    gate.await(10,TimeUnit.SECONDS);
                    try { return runCommands.approve(salary,approval,payrollApprover); }
                    catch(org.springframework.dao.DataAccessException | ConflictException ex) { return null; }
                };
                var first=pool.submit(submit); var second=pool.submit(submit);
                var one=first.get(30,TimeUnit.SECONDS); var two=second.get(30,TimeUnit.SECONDS);
                assertThat(one!=null || two!=null).isTrue();
                if(one!=null && two!=null) assertThat(one).isEqualTo(two);
            }
            var accepted=runCommands.approve(salary,approval,payrollApprover);
            assertThat(accepted.status()).isEqualTo("APPROVED");
            assertThat(count("select count(*) from payroll_earning_claims")).isEqualTo(2);
            assertThat(count("select count(*) from payroll_earning_claims where ot_detail_id is not null")).isOne();
            assertThat(count("select count(*) from payroll_earning_claims where bonus_award_id is not null")).isOne();
            assertThat(count("select count(*) from payroll_run_commands where operation='APPROVE'")).isOne();
            assertThat(count("select count(*) from payroll_source_references where leave_request_id=?",leave)).isOne();
            assertThat(count("select payable_normal_minutes from payroll_run_work_credits where run_id=? and leave_reference_id is not null",execute.runId())).isEqualTo(compLeave?240:0);
            if(compLeave) {
                assertThat(calculationCompensatory.balance(employee,OWNER).usedSeconds()).isEqualByComparingTo("14400");
                assertThat(count("select count(*) from payroll_earning_claims where ot_detail_id in (select id from overtime_request_details where compensation_type='COMPENSATORY_LEAVE')")).isZero();
            }
            mvc.perform(post("/api/payroll/periods/"+salary+"/runs/approve").with(user(payrollApprover))
                    .contentType("application/json").content(json.writeValueAsString(approval))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("APPROVED"));
            if(payslipAccess) exerciseEmployeePayslip(salary,employee,ownAccount,payrollApprover);
            if(multiple) exerciseMultiEmployeePayslip(salary,employee,secondEmployee,ownAccount,payrollApprover);
            if(!payslipAccess && !multiple) {
                long target=salaryPeriods.create(new Create("CORRECTION-TARGET",YearMonth.from(end).toString(),a,end.plusMonths(1),"Source correction target"),OWNER).id();
                long rate=id("select id from compensation_assignments where employee_id=? and component_code='BASE_SALARY'",employee);
                var patch=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.RateChange(rate,start,end,new BigDecimal("11520000"));
                var proposed=approvedReconciliation.reconcile(salary,new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconcile(UUID.randomUUID(),employee,1,target,0,List.of(patch),proof,"Reconcile salary with real OT and approved KPI"),OWNER);
                assertThat(proposed.signedNetDelta()).isEqualByComparingTo(expectedSalary.add(expectedOt));
                assertThat(proposed.items()).filteredOn(i->i.component().equals("OVERTIME_PAY")).singleElement().satisfies(i->assertThat(i.signedDelta()).isEqualByComparingTo(expectedOt));
                assertThat(proposed.items()).filteredOn(i->i.component().equals("KPI_BONUS")).singleElement().satisfies(i->assertThat(i.signedDelta()).isZero());
                var handover=financeHandover.prepare(salary,new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Handover(UUID.randomUUID(),proposed.id(),"Handover integrated sources"),OWNER);
                assertThat(handover.packet().remainingNetDelta()).isEqualByComparingTo(proposed.signedNetDelta());
                assertThat(handover.packet().basis()).isEqualTo(proposed.basis());
                assertThat(handover.packet().basis().sources()).extracting(com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.SourceVersion::kind)
                        .containsExactly("PAID_OT","KPI_BONUS");
                assertThat(count("select count(*) from payroll_earning_claims")).isEqualTo(2);
                assertThat(count("select count(*) from payroll_adjustments")).isZero();
                assertThat(count("select count(*) from payroll_payment_records")).isZero();
            }
            return;
        }
        var serial=tx();
        serial.setIsolationLevel(TransactionTemplate.ISOLATION_SERIALIZABLE);
        long run=serial.execute(s->{
            long r=calculationFixtureRun(salary,seal.snapshotId());
            calculationEngine.write(r,1,"Real paid OT calculation fixture",OWNER); return r;
        });
        assertThat(jdbc.queryForObject("select amount from payroll_items where run_id=? and component_code='OVERTIME_PAY'",BigDecimal.class,run))
                .isEqualByComparingTo(expectedOt);
        assertThat(count("select basis_quantity from payroll_items where run_id=? and component_code='OVERTIME_PAY'",run)).isEqualTo(3600);
        assertThat(count("select count(*) from payroll_calculation_receipts")).isOne();
        assertThat(count("select count(*) from payroll_earning_claims")).isZero();
        assertThat(count("select count(*) from payroll_payment_records")).isZero();
    }

    private void exerciseMultiEmployeePayslip(long period,long first,long second,String firstAccount,String reporter) throws Exception {
        grant(reporter,"ORGANIZATION","payroll.view_payslip"); grant(reporter,"ORGANIZATION","payroll.view_report"); grant(reporter,"ORGANIZATION","payroll.export");
        var one=payrollReports.report(period,null,null,1,"Full period page 1",reporter);
        assertThat(one.employees()).singleElement().satisfies(e->assertThat(e.employeeId()).isEqualTo(first));
        assertThat(one.totals().employees()).isEqualTo(2); assertThat(one.nextAfterEmployeeId()).isEqualTo(first);
        var two=payrollReports.report(period,null,one.nextAfterEmployeeId(),1,"Full period page 2",reporter);
        assertThat(two.employees()).singleElement().satisfies(e->assertThat(e.employeeId()).isEqualTo(second));
        assertThat(two.totals()).isEqualTo(one.totals()); assertThat(two.nextAfterEmployeeId()).isNull();
        assertThat(two.confirmedDeductionTotals()).isEqualTo(one.confirmedDeductionTotals()).isNotNull();
        assertThat(one.paidReconciled()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(one.observedAt()).isNotNull();
        assertThat(one.employees().getFirst().net().add(two.employees().getFirst().net())).isEqualByComparingTo(one.totals().net());
        assertThat(payrollReports.report(period,second,null,20,"Employee filter",reporter).totals().net()).isEqualByComparingTo(two.employees().getFirst().net());
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(payrollReports.export(period,null,1,"Full Finance handover",reporter)))) {
            assertThat(book.getSheet("Payslips").getLastRowNum()).isEqualTo(2);
            assertThat(new BigDecimal(book.getSheet("Summary").getRow(1).getCell(10).getStringCellValue())).isEqualByComparingTo(one.totals().net());
        }
        String exportPath="/api/payroll/periods/"+period+"/report/export";
        var header=one.header();
        var preview=payrollReports.previewExport(period,null,header.runVersion(),header.runId(),header.snapshotVersion(),
                com.peoplebase.api.payroll.dto.PayrollReportDtos.ExportGroup.SUMMARY,"QA export preview",reporter);
        assertThat(preview.employeeCount()).isEqualTo(2);
        assertThat(preview.sheets()).extracting(com.peoplebase.api.payroll.dto.PayrollReportDtos.ExportSheet::name)
                .containsExactly("Summary");
        var group=com.peoplebase.api.payroll.dto.PayrollReportDtos.ExportGroup.BREAKDOWN;
        assertThatThrownBy(()->payrollReports.export(period,second,header.runVersion(),header.runId(),header.snapshotVersion()+1,
                group,"Stale snapshot",reporter)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->payrollReports.export(period,second,header.runVersion(),header.runId(),header.snapshotVersion(),
                group,"Unauthorized export",firstAccount)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        var response=mvc.perform(get(exportPath).with(user(reporter)).param("employeeId",Long.toString(second))
                .param("expectedRunVersion",Integer.toString(header.runVersion())).param("expectedRunId",Long.toString(header.runId()))
                .param("expectedSnapshotVersion",Integer.toString(header.snapshotVersion())).param("group","BREAKDOWN")
                .param("purpose","QA export one employee")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertThat(book.getSheet("Payslips").getLastRowNum()).isOne();
            assertThat(book.getSheet("Payslips").getRow(1).getCell(1).getStringCellValue()).isEqualTo(Long.toString(second));
            assertThat(new BigDecimal(book.getSheet("Summary").getRow(1).getCell(10).getStringCellValue()))
                    .isEqualByComparingTo(two.employees().getFirst().net());
        }
        var publish=new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),0,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"Publish per employee");
        payslipPublications.change(period,first,1,publish,OWNER);
        assertThatThrownBy(()->payslipPublications.change(period,second,1,publish,OWNER)).isInstanceOf(ConflictException.class);
        payslipPublications.change(period,second,1,new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),0,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"Publish second employee"),OWNER);
        grant(firstAccount,"SELF","payslip.view_self"); String secondAccount=account(second); grant(secondAccount,"SELF","payslip.view_self");
        assertThat(ownPayslips.history(null,1,firstAccount).items()).singleElement().satisfies(p->assertThat(p.version().employeeId()).isEqualTo(first));
        assertThat(ownPayslips.history(null,1,secondAccount).items()).singleElement().satisfies(p->assertThat(p.version().employeeId()).isEqualTo(second));
        long secondSlip=id("select id from payroll_payslips where employee_id=? and period_id=?",second,period);
        mvc.perform(get("/api/me/payslips/"+secondSlip).with(user(firstAccount))).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/payslips/overview").with(user(firstAccount)).param("q","#"+secondSlip)
                        .param("employeeId",Long.toString(second)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employeeId").value(first))
                .andExpect(jsonPath("$.publishedCount").value(1)).andExpect(jsonPath("$.matchedCount").value(0));
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",first);
        assertThatThrownBy(()->payrollReports.export(period,null,header.runVersion(),header.runId(),header.snapshotVersion(),
                group,"Protected target export",reporter)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        String management="/api/payroll/periods/"+period+"/payslips";
        mvc.perform(get(management).with(user(reporter)).param("purpose","Review scoped list").param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].version.employeeId").value(second))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(management).with(user(reporter)).param("purpose","Review protected target").param("employeeId",Long.toString(first)))
                .andExpect(status().isForbidden());
        grant(reporter,"ORGANIZATION","payroll.view_protected"); grant(reporter,"ORGANIZATION","overtime.view");
        long reference=id("select source_reference_id from payroll_items where employee_id=? and component_code='OVERTIME_PAY'",first);
        String source="/api/payroll/periods/"+period+"/employees/"+first+"/payslips/1/sources/"+reference;
        mvc.perform(get(source).param("purpose","Protected OT source").with(user(reporter))).andExpect(status().isForbidden());
        grant(reporter,"ORGANIZATION","overtime.view_protected");
        mvc.perform(get(source).param("purpose","Authorized protected OT source").with(user(reporter)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("PAID_OT"));
    }

    private void exerciseEmployeePayslip(long period,long employee,String ownAccount,String other) throws Exception {
        long slip=id("select id from payroll_payslips where employee_id=? and period_id=?",employee,period);
        String history = publishedHistoryPath(period, employee);
        String managed="/api/payroll/periods/"+period+"/payslips/"+employee+"/versions/1";
        mvc.perform(get(managed).with(user(OWNER)).param("purpose","Verify approved selection"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicationReadiness").value("READY"))
                .andExpect(jsonPath("$.payslip.version.payslipId").value(slip));
        mvc.perform(get(history).param("purpose", "Check unpublished")).andExpect(status().isUnauthorized());
        mvc.perform(get(history).with(user(OWNER)).param("purpose", "Check unpublished")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(history + "/1").with(user(OWNER)).param("purpose", "Check unpublished"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/me/payslips")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/payslips").with(user(ownAccount))).andExpect(status().isForbidden());
        String overview="/api/me/payslips/overview";
        mvc.perform(get(overview)).andExpect(status().isUnauthorized());
        mvc.perform(get(overview).with(user(ownAccount))).andExpect(status().isForbidden());
        jdbc.update("""
                insert into management_level_permissions(management_level,permission_id,scope)
                select 'EMPLOYEE',id,'SELF' from permissions where code='payslip.view_self'
                """);
        mvc.perform(get("/api/me/payslips").with(user(ownAccount))).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(overview).with(user(ownAccount))).andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedCount").value(0)).andExpect(jsonPath("$.latest").doesNotExist())
                .andExpect(jsonPath("$.years").isEmpty());
        mvc.perform(get(history).with(user(ownAccount)).param("purpose", "SELF cannot access staff history"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/me/payslips/"+slip).with(user(ownAccount))).andExpect(status().isNotFound());
        var published=payslipPublications.change(period,employee,1,new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),0,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"Employee publication"),OWNER);
        var periodStart=jdbc.queryForObject("select start_date from payroll_periods where id=?",LocalDate.class,period);
        var settlement=jdbc.queryForObject("select settlement_status from payroll_outstanding_salaries where payslip_id=?",String.class,slip);
        mvc.perform(get(overview).with(user(ownAccount)).param("q",YearMonth.from(periodStart).toString())
                        .param("year",Integer.toString(periodStart.getYear())).param("settlement",settlement)
                        .param("page","5").param("limit","1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.employeeId").value(employee))
                .andExpect(jsonPath("$.items[0].payslipId").value(slip)).andExpect(jsonPath("$.latest.payslipId").value(slip))
                .andExpect(jsonPath("$.publishedCount").value(1)).andExpect(jsonPath("$.matchedCount").value(1))
                .andExpect(jsonPath("$.years[0]").value(periodStart.getYear())).andExpect(jsonPath("$.earnings[0].amount").isNumber())
                .andExpect(jsonPath("$.items[0].settlementStatus").value(settlement))
                .andExpect(jsonPath("$.items[0].outstanding").isNumber());
        mvc.perform(get(overview).with(user(ownAccount)).param("settlement","UNKNOWN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publishedCount").value(1))
                .andExpect(jsonPath("$.matchedCount").value(0)).andExpect(jsonPath("$.latest.payslipId").value(slip));
        mvc.perform(get(overview).with(user(ownAccount)).param("limit","0")).andExpect(status().isBadRequest());
        grant(other, "ORGANIZATION", "payroll.view");
        mvc.perform(get(history).with(user(other)).param("purpose", "Check staff grants"))
                .andExpect(status().isForbidden());
        grant(other, "SELF", "payroll.view_payslip");
        mvc.perform(get(history + "/1").with(user(other)).param("purpose", "Check staff scope"))
                .andExpect(status().isForbidden());
        grant(other, "ORGANIZATION", "payroll.view_payslip");
        mvc.perform(get(managed).with(user(other)).param("purpose","Inspect with view grant"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicationReadiness").value("MISSING_PERMISSION"))
                .andExpect(jsonPath("$.latestDocument.operation").value("PUBLISH"));
        mvc.perform(get(history).with(user(other)).param("purpose", "Historical publication review"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].payslipId").value(slip))
                .andExpect(jsonPath("$.items[0].latestDocument.operation").value("PUBLISH"))
                .andExpect(jsonPath("$.items[0].net").doesNotExist());
        mvc.perform(get(history).with(user(other)).param("purpose", "Earlier history").param("beforeRunVersion", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        var historicalNet = jdbc.queryForObject("select net_amount from payroll_payslips where id=?", BigDecimal.class, slip);
        mvc.perform(get(history + "/1").with(user(other)).param("purpose", "Historical snapshot review"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version.snapshotVersion").value(1))
                .andExpect(jsonPath("$.net").value(historicalNet.stripTrailingZeros().toPlainString()))
                .andExpect(jsonPath("$.items[0].sourceReferenceId").isNumber())
                .andExpect(jsonPath("$.settlement").doesNotExist());
        var response=mvc.perform(get("/api/me/payslips/"+slip).with(user(ownAccount))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.payslip.version.employeeId").value(employee)).andExpect(jsonPath("$.document.revision").value(1))
                .andExpect(jsonPath("$.salarySegments[0].monthlySalary").isNumber())
                .andExpect(jsonPath("$.totalPaid").value(0)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("storageKey","actorId","reviewerComment",
                "Statement","sha256","paymentHistory","bankAccount","transferReference");
        verifySelfPaymentProjection(slip,ownAccount,historicalNet);
        String documentPath="/api/me/payslips/"+slip+"/document";
        mvc.perform(get("/api/me/payslips/"+slip).with(user(other))).andExpect(status().isNotFound());
        mvc.perform(get(documentPath).with(user(other)).param("expectedRevision","1")).andExpect(status().isNotFound());
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","1")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(header().string("Content-Disposition","attachment; filename=\"payslip.html\""))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Bản hiển thị: 1")));
        mvc.perform(get("/api/payroll/periods/"+period+"/employees/"+employee+"/payslips/1/sources/1")
                .with(user(ownAccount)).param("purpose","Forbidden raw source")).andExpect(status().isForbidden());
        payslipPublications.change(period,employee,1,new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),1,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.REPLACE,"New display"),OWNER);
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","1")).andExpect(status().isConflict());
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","0")).andExpect(status().isBadRequest());
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","2"))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Bản hiển thị: 2")));
        payslipPublications.change(period,employee,1,new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),2,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.WITHDRAW,"Withdraw display"),OWNER);
        mvc.perform(get(managed).with(user(OWNER)).param("purpose","Verify recorded withdrawal"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latestDocument.operation").value("WITHDRAW"))
                .andExpect(jsonPath("$.publicationReadiness").value("READY"));
        mvc.perform(get(history + "/1").with(user(other)).param("purpose", "Historical withdrawal review")
                        .param("beforeDocumentRevision", "3"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version.latestDocument.operation").value("WITHDRAW"))
                .andExpect(jsonPath("$.documents[0].revision").value(2))
                .andExpect(jsonPath("$.net").value(historicalNet.stripTrailingZeros().toPlainString()));
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","2")).andExpect(status().isNotFound());
        assertThat(ownPayslips.history(null,20,ownAccount).items()).isEmpty();
        mvc.perform(get(overview).with(user(ownAccount))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.publishedCount").value(0));
        payslipPublications.change(period,employee,1,new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),3,
                com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"Reissue"),OWNER);
        assertThat(ownPayslips.detail(slip,ownAccount).document().revision()).isEqualTo(4);
        jdbc.update("update user_accounts set status='DISABLED' where username=?",ownAccount);
        mvc.perform(get("/api/me/payslips/"+slip).with(user(ownAccount))).andExpect(status().isForbidden());
        mvc.perform(get(documentPath).with(user(ownAccount)).param("expectedRevision","4")).andExpect(status().isForbidden());
        mvc.perform(get(overview).with(user(ownAccount))).andExpect(status().isForbidden());
        assertThat(payslipPublications.download(period,employee,1,4,"Authorized delivery preparation",OWNER)).isNotEmpty();
        assertThat(jdbc.queryForObject("select status from user_accounts where username=?",String.class,ownAccount)).isEqualTo("DISABLED");
        assertThat(count("select count(*) from audit_logs where action='PAYSLIP_SELF_DOWNLOAD'")).isEqualTo(2);
        assertThat(count("""
                select count(*) from audit_logs where action='PAYSLIP_VIEW'
                    and after_data->'values'->>'publishedHistory'='true'
                """)).isEqualTo(2);
    }

    private void verifySelfPaymentProjection(long slip,String ownAccount,BigDecimal net) {
        long evidence=asset(ownerId);
        long instruction=id("""
                insert into payroll_payment_instructions(payslip_id,run_id,period_id,employee_id,version_no,method,recorded_by_id,recorded_at)
                select id,run_id,period_id,employee_id,1,'CASH',?,now() from payroll_payslips where id=? returning id
                """,ownerId,slip);
        var amount=new BigDecimal("100000");
        var remaining=net.subtract(amount);
        long success=fixtureSelfPayment(instruction,"SUCCESS",amount,evidence,null);
        long pending=fixtureSelfPayment(instruction,"PENDING",new BigDecimal("50000"),evidence,null);
        jdbc.update("""
                insert into payroll_payment_reconciliations(payment_id,payslip_id,status,net_amount,amount,entry_no,
                    balance_before,balance_after,reconciled_by_id,reconciled_at,evidence_asset_id)
                values(?,?,'SUCCESS',?,?,1,?,?,?,now(),?)
                """,success,slip,net,amount,net,remaining,ownerId,evidence);
        assertThat(pending).isPositive();
        var partial=ownPayslips.detail(slip,ownAccount);
        assertThat(partial.totalPaid()).isEqualByComparingTo(amount);
        assertThat(partial.payslip().settlement().outstanding()).isEqualByComparingTo(remaining);
        long reversed=fixtureSelfPayment(instruction,"REVERSED",amount,evidence,success);
        jdbc.update("""
                insert into payroll_payment_reconciliations(payment_id,payslip_id,status,net_amount,amount,entry_no,
                    balance_before,balance_after,original_success_id,original_entry_no,reconciled_by_id,reconciled_at,evidence_asset_id)
                values(?,?,'REVERSED',?,?,2,?,?,?,1,?,now(),?)
                """,reversed,slip,net,amount,remaining,net,success,ownerId,evidence);
        var restored=ownPayslips.detail(slip,ownAccount);
        assertThat(restored.totalPaid()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(restored.payslip().settlement().outstanding()).isEqualByComparingTo(net);
    }

    private long fixtureSelfPayment(long instruction,String status,BigDecimal amount,long evidence,Long original) {
        return id("""
                insert into payroll_payment_records(instruction_id,payslip_id,period_id,run_id,employee_id,net_amount,
                    amount,method,status,payment_date,reference,partial_reason,recorded_by_id,recorded_at,evidence_asset_id,
                    original_success_id,original_payment_date,idempotency_key)
                select i.id,s.id,s.period_id,s.run_id,s.employee_id,s.net_amount,?,i.method,?,current_date,
                       ?,'Synthetic partial payment',?,now(),?,p.id,p.payment_date,?
                from payroll_payment_instructions i join payroll_payslips s on s.id=i.payslip_id
                left join payroll_payment_records p on p.id=? where i.id=? returning id
                """,amount,status,code(),ownerId,evidence,code(),original,instruction);
    }

    private static String publishedHistoryPath(long period, long employee) {
        return "/api/payroll/periods/" + period + "/employees/" + employee + "/payslips/published-history";
    }

    private static String overtimePayPreviewPath(long period, long employee) {
        return "/api/payroll/periods/" + period + "/employees/" + employee + "/overtime-sources/pay-preview";
    }

    private void assertOvertimePayPreview(String path, BigDecimal wage, BigDecimal hourly, BigDecimal overtime,
                                          long request, boolean compLeave, String actor) throws Exception {
        long audit = count("select count(*) from audit_logs");
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", PayrollOvertimeFoundation.VIEW);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "SELF", CompensationFoundation.VIEW);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        var result = mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.actualSeconds").value("14400"))
                .andExpect(jsonPath("$.earnedAmount").value(wage.toPlainString()))
                .andExpect(jsonPath("$.hourlyRate").value(hourly.toPlainString()))
                .andExpect(jsonPath("$.amount").value(overtime.toPlainString()))
                .andExpect(jsonPath("$.rows[0].requestId").value(request))
                .andExpect(jsonPath("$.rows[0].approvedSeconds").value("3600"))
                .andExpect(jsonPath("$.rows[0].confirmedSeconds").value("3600"))
                .andExpect(jsonPath("$.rows[0].confirmationVersion").value(1))
                .andExpect(jsonPath("$.rows[0].multiplier").value("2"))
                .andExpect(jsonPath("$.rows[0].amount").value(overtime.toPlainString()))
                .andExpect(jsonPath("$.blockers").isEmpty());
        if (compLeave) result.andExpect(jsonPath("$.rows[1].status").value("EXCLUDED"))
                .andExpect(jsonPath("$.rows[1].amount").doesNotExist());
        assertThat(count("select count(*) from payroll_runs")).isZero();
        assertThat(count("select count(*) from payroll_earning_claims")).isZero();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from audit_logs")).isEqualTo(audit);
    }

    private static String salaryPreviewPath(long period, long employee) {
        return "/api/payroll/compensation/salary-preview?periodId=" + period + "&employeeId=" + employee;
    }

    private static String allowancePreviewPath(long period, long employee, AllowanceCode code) {
        return "/api/payroll/compensation/allowance-preview?periodId=" + period + "&employeeId=" + employee
                + "&componentCode=" + code.name();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {240, 241})
    void allowancePreviewUsesEffectiveRatesAndRequiresFinalizedWorkOnlyWhereApplicable(int minutes) throws Exception {
        long salary = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 1);
        var last = start.plusDays(2);
        var fixture = fixture(false, true, false, DAY, LocalTime.of(8, 0).plusMinutes(minutes));
        var employee = fixture.employee();
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        for (var code : AllowanceCode.values()) {
            int rate = switch (code) {
                case MEAL_ALLOWANCE -> 35000;
                case TRANSPORT_ALLOWANCE -> 30000;
                case PHONE_ALLOWANCE -> 2800;
                case POSITION_ALLOWANCE -> 24 * minutes;
            };
            compensationService.assignAllowance(code, new Assign(employee, contract, BigDecimal.valueOf(rate),
                    DAY, code == AllowanceCode.PHONE_ALLOWANCE ? start.plusDays(1) : null,
                    payrollDecision(ownerId), "Initial allowance"), OWNER);
        }
        compensationService.assignAllowance(AllowanceCode.PHONE_ALLOWANCE, new Assign(employee, contract,
                BigDecimal.valueOf(5600), start.plusDays(1), null, payrollDecision(ownerId), "Next phone rate"), OWNER);
        workCalendar.create(new CreateCalendarDayRequest(last, CalendarDayType.PUBLIC_HOLIDAY,
                "Holiday", "Approved"), OWNER);
        generation.generate(employee, new GenerateRequest(start, last.plusDays(1), "February"), OWNER);
        approveExit(employee, last);
        long attendance = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, start, last, ownerId, fixture.schedule());
        clock.time.set(at(last.plusDays(1), 1, 0, 0));
        manual.create(employee, new CreateManualLogRequest(start, CHECK_IN, at(start, 8, 0, 0),
                "Start", code(), null), OWNER);
        manual.create(employee, new CreateManualLogRequest(start, CHECK_OUT, at(start, 12, minutes - 240, 0),
                "Done", code(), null), OWNER);
        calculations.calculate(employee, new CalculateRequest(last, "Holiday"), OWNER);
        periodService.review(attendance, new StartReview(0L, "Review"), OWNER);

        String phone = allowancePreviewPath(salary, employee, AllowanceCode.PHONE_ALLOWANCE);
        String meal = allowancePreviewPath(salary, employee, AllowanceCode.MEAL_ALLOWANCE);
        String transport = allowancePreviewPath(salary, employee, AllowanceCode.TRANSPORT_ALLOWANCE);
        String position = allowancePreviewPath(salary, employee, AllowanceCode.POSITION_ALLOWANCE);
        mvc.perform(get(phone)).andExpect(status().isUnauthorized());
        String actor = member();
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        mvc.perform(get(phone).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "SELF", CompensationFoundation.VIEW);
        mvc.perform(get(phone).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(phone).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.divisor").value(28)).andExpect(jsonPath("$.units").value(3))
                .andExpect(jsonPath("$.amount").value("500")).andExpect(jsonPath("$.assignments.length()").value(2))
                .andExpect(jsonPath("$.assignments[0].amount").value("100"))
                .andExpect(jsonPath("$.assignments[1].amount").value("400"));
        mvc.perform(get(transport).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").doesNotExist())
                .andExpect(jsonPath("$.assignments").isEmpty())
                .andExpect(jsonPath("$.blockers").value(org.hamcrest.Matchers.hasItem("MISSING_FINALIZED_ATTENDANCE")));
        mvc.perform(get(phone.replace("PHONE_ALLOWANCE", "BASE_SALARY")).with(user(actor)))
                .andExpect(status().isBadRequest());
        periodService.finalizePeriod(attendance, new FinalizeRequest(1L, "Close"), OWNER);

        if (minutes == 241) {
            mvc.perform(get(meal).with(user(actor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.blockers[0]").value("MEAL_FULL_TIME_CONFIGURATION_REQUIRED"))
                    .andExpect(jsonPath("$.assignments").isEmpty());
            long work = id("""
                    select v.work_credit_policy_id from payroll_periods p join payroll_policies v on v.id=p.policy_id where p.id=?
                    """, salary);
            var decision = new com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.Register(
                    fixture.schedule(), true, payrollDecision(ownerId), "Approved full-time schedule");
            mvc.perform(post("/api/payroll/work-credit-policies/" + work + "/meal-schedules").with(user(OWNER))
                    .contentType("application/json").content(json.writeValueAsString(decision))).andExpect(status().isCreated());
        }
        long auditBefore = count("select count(*) from audit_logs");
        mvc.perform(get(meal).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.units").value(minutes == 241 ? 1 : 0))
                .andExpect(jsonPath("$.amount").value(minutes == 241 ? "35000" : "0"));
        mvc.perform(get(transport).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.units").value(1)).andExpect(jsonPath("$.amount").value("30000"));
        mvc.perform(get(position).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.divisor").value(24 * minutes))
                .andExpect(jsonPath("$.units").value(2 * minutes))
                .andExpect(jsonPath("$.amount").value(Integer.toString(2 * minutes)));
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
        assertThat(count("select count(*) from payroll_runs")).isZero();
        assertThat(count("select count(*) from audit_logs")).isEqualTo(auditBefore);
    }

    private void verifySalarySegmentPreview(long period, long employee) throws Exception {
        String path = salaryPreviewPath(period, employee);
        long untouched = count("select count(*) from audit_logs");
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        String viewer = member();
        grant(viewer, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(path).with(user(viewer))).andExpect(status().isForbidden());
        grant(viewer, "SELF", WorkCreditFoundation.VIEW);
        mvc.perform(get(path).with(user(viewer))).andExpect(status().isForbidden());
        grant(viewer, "ORGANIZATION", WorkCreditFoundation.VIEW);
        mvc.perform(get(path).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.standardMinutes").value(5760))
                .andExpect(jsonPath("$.payableMinutes").value(479))
                .andExpect(jsonPath("$.amount").value("719001"))
                .andExpect(jsonPath("$.blockers").isEmpty())
                .andExpect(jsonPath("$.segments.length()").value(2))
                .andExpect(jsonPath("$.segments[0].effectiveFrom").value("2031-02-01"))
                .andExpect(jsonPath("$.segments[0].effectiveTo").value("2031-02-02"))
                .andExpect(jsonPath("$.segments[0].monthlyRate").value("5760012"))
                .andExpect(jsonPath("$.segments[0].amount").value("239000"))
                .andExpect(jsonPath("$.segments[0].payableMinutes").value(239))
                .andExpect(jsonPath("$.segments[1].effectiveTo").value("2031-02-04"))
                .andExpect(jsonPath("$.segments[1].monthlyRate").value("11520011"))
                .andExpect(jsonPath("$.segments[1].amount").value("480001"))
                .andExpect(jsonPath("$.segments[1].payableMinutes").value(240));
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
        assertThat(count("select count(*) from payroll_runs")).isZero();
        assertThat(count("select count(*) from audit_logs")).isEqualTo(untouched);
    }

    private void verifyWorkCreditCalculation(String mode) throws Exception {
        boolean rounding = "SEGMENT_ROUNDING".equals(mode);
        long salary = openSalaryPeriod();
        var start = LocalDate.of(2031, 2, 1);
        var last = start.plusDays(2);
        workCalendar.create(new CreateCalendarDayRequest(last, CalendarDayType.PUBLIC_HOLIDAY,
                "Holiday", "Approved"), OWNER);
        var f = fixture(false, true, false);
        long employee = f.employee();
        assignInputPlan(employee);
        long contract = laborContract(employee, DAY, null);
        long firstDecision = payrollDecision(ownerId);
        if (rounding) {
            // Represent a legacy rate without an explicit contract. The daily source resolves the contract.
            jdbc.update("""
                    insert into compensation_assignments(employee_id,component_code,rate,effective_from,effective_to,
                        decision_asset_id,decided_by_id,decided_at)
                    select ?,'BASE_SALARY',5760012,?,?,id,?,uploaded_at from document_assets where id=?
                    """, employee, DAY, start.plusDays(1), ownerId, firstDecision);
        } else {
            compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.valueOf(5760000),
                    DAY, start.plusDays(1), firstDecision, "First"), OWNER);
        }
        compensationService.assignBaseSalary(new Assign(employee, contract, BigDecimal.valueOf(rounding ? 11520011 : 11520000),
                start.plusDays(1), null, payrollDecision(ownerId), "Next"), OWNER);
        String calculationActor="SECURITY".equals(mode) || mode.startsWith("M02_APPROVE") || mode.startsWith("M03_") ? calculationReviewer(salary) : null;
        generation.generate(employee, new GenerateRequest(start, last.plusDays(1), "February"), OWNER);
        approveExit(employee, last);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, start, last, ownerId, f.schedule());
        clock.time.set(at(last.plusDays(1), 1, 0, 0));
        manual.create(employee, new CreateManualLogRequest(start, CHECK_IN, at(start, 8, 0, 1),
                "Late", code(), null), OWNER);
        manual.create(employee, new CreateManualLogRequest(start, CHECK_OUT, at(start, 12, 0, 0),
                "Done", code(), null), OWNER);
        calculations.calculate(employee, new CalculateRequest(last, "Holiday"), OWNER);
        periodService.review(period, new StartReview(0L, "Review"), OWNER);
        if ("PREVIEW".equals(mode)) {
            mvc.perform(get(salaryPreviewPath(salary, employee)).with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.segments").isEmpty())
                    .andExpect(jsonPath("$.amount").doesNotExist())
                    .andExpect(jsonPath("$.blockers").value(org.hamcrest.Matchers.hasItem("MISSING_FINALIZED_ATTENDANCE")));
        }
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Close"), OWNER);
        if (rounding) {
            verifySalarySegmentPreview(salary, employee);
            return;
        }
        var preview = payableWork.preview(OWNER, salary, employee);
        assertThat(preview.blockers()).isEmpty();
        assertThat(preview.source().standardMinutes()).isEqualTo(24 * 240);
        assertThat(preview.days().getFirst().minutes()).isEqualTo(239);
        assertThat(preview.days().get(1).minutes()).isZero();
        assertThat(preview.days().get(2).minutes()).isEqualTo(240);
        assertThat(preview.days().subList(3, 28)).allSatisfy(day -> assertThat(day.minutes()).isZero());
        assertThat(preview.payableMinutes()).isEqualTo(479);
        var consistent = tx();
        consistent.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        var captured = consistent.execute(s -> workSnapshot.prepare(salary, OWNER));
        assertThatThrownBy(captured.employees().check()::requireReady).isInstanceOf(ConflictException.class);
        assertThat(captured.employees().days()).hasSize(3);
        assertThat(captured.work()).hasSize(1);
        var work = captured.work().getFirst();
        assertThat(work.standardMinutes()).isEqualTo(5760);
        assertThat(work.payableMinutes()).isEqualTo(479);
        assertThat(work.days()).hasSize(28);
        var firstDay = work.days().getFirst();
        assertThat(firstDay.origin()).isEqualTo(PayrollWorkCreditSnapshotService.Origin.BASE);
        assertThat(firstDay.finalized().periodId()).isEqualTo(period);
        assertThat(firstDay.allocations()).singleElement().satisfies(a -> {
            assertThat(a.payableMinutes()).isEqualTo(239);
            assertThat(a.evidence().attendance().normalSeconds()).isEqualByComparingTo("14399");
        });
        assertThat(work.days().get(1).allocations()).isEmpty();
        assertThat(work.days().get(1).origin()).isEqualTo(PayrollWorkCreditSnapshotService.Origin.BASE);
        assertThat(work.days().get(1).finalized().baseRunId()).isNull();
        assertThat(work.days().get(2).allocations()).singleElement().satisfies(a -> {
            assertThat(a.reason()).isEqualTo("HOLIDAY");
            assertThat(a.payableMinutes()).isEqualTo(240);
        });
        assertThat(work.days().subList(3, 28)).allSatisfy(d -> {
            assertThat(d.finalized()).isNull();
            assertThat(d.allocations()).allSatisfy(a -> {
                assertThat(a.evidence()).isNull();
                assertThat(a.payableMinutes()).isZero();
            });
        });
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
        var basis = hourlyBasis.preview(OWNER, salary, employee);
        assertThat(basis.blockers()).isEmpty();
        assertThat(basis.actualSeconds()).isEqualByComparingTo("14399");
        assertThat(basis.earnedAmount()).isEqualByComparingTo("719000");
        assertThat(basis.hourlyRate()).isEqualByComparingTo("179762");
        mvc.perform(get("/api/payroll/periods/" + salary + "/employees/" + employee + "/overtime-sources/basis")
                        .with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.hourlyRate").value(179762))
                .andExpect(jsonPath("$.earnedAmount").value(719000))
                .andExpect(jsonPath("$.actualSeconds").value(14399));
        if (!"PREVIEW".equals(mode)) {
            long gross=719000;
            long pit=mode.endsWith("NEGATIVE") ? 719001 : mode.endsWith("ZERO") ? 719000 : 0;
            boolean ownerApproval=mode.equals("M02_APPROVE_OWNER");
            String maker=ownerApproval?calculationActor:OWNER;
            if(ownerApproval || mode.endsWith("APPROVE_SOD")) {
                grantPayrollApprover(calculationActor);
                for(String permission:List.of("payroll.run","payroll.review","payroll.manage_input","payroll.confirm_input","payroll.lock_input"))
                    grant(calculationActor,"ORGANIZATION",permission);
            }
            payrollInputs.enterDeductions(salary,new EnterDeductions(employee,0,BigDecimal.ZERO,BigDecimal.ZERO,
                    BigDecimal.ZERO,BigDecimal.valueOf(pit),"Statement"),maker);
            inputConfirmations.deductions(salary,1,new ConfirmInput(employee,true,true),mode.endsWith("APPROVE_SOD")?calculationActor:maker);
            String actor=calculationActor;
            var seal=inputLocks.change(salary,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,
                    new PayrollInputLockDtos.Change(0,"Calculation evidence"),maker);
            if(ownerApproval) {
                long grantsBefore=count("select count(*) from account_roles");
                runCommands.execute(salary,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),0L,1,"Independent maker"),maker);
                var reviewed=runCommands.review(salary,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Independent review",null),maker);
                assertThat(reviewed.blocker()).isNull();
                var approval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Owner with existing authority",payrollDecision(ownerId));
                assertThat(runCommands.approve(salary,approval,OWNER).status()).isEqualTo("APPROVED");
                assertThat(count("select count(*) from payroll_runs where approval_authority_source='SYSTEM_OWNER' and approval_role_grant_id is null and approval_role_id is null")).isOne();
                assertThat(count("select count(*) from account_roles")).isEqualTo(grantsBefore);
                return;
            }
            if(mode.startsWith("M02_") || mode.startsWith("M03_")) {
                exerciseManagedRun(mode,salary,seal.snapshotId(),employee,pit,actor);
                return;
            }
            String path="/api/payroll/periods/"+salary+"/calculation-preview?expectedSnapshotVersion=1";
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            if(actor!=null) {
                mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
                grant(actor,"ORGANIZATION","payroll.run");
                grant(actor,"ORGANIZATION","payroll.view");
                mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
                for(String permission:List.of("payroll.view_plan_assignment","payroll.view_compensation","payroll.view_input"))
                    grant(actor,"ORGANIZATION",permission);
                mvc.perform(get(path).with(user(actor))).andExpect(status().isOk());
            }
            mvc.perform(get(path).with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("VND"))
                    .andExpect(jsonPath("$.result.gross").value(gross))
                    .andExpect(jsonPath("$.result.deductions").value(pit))
                    .andExpect(jsonPath("$.result.net").value(gross-pit));
            assertThatThrownBy(()->calculationEngine.preview(salary,2,OWNER)).isInstanceOf(ConflictException.class);
            var serial=tx();
            serial.setIsolationLevel(TransactionTemplate.ISOLATION_SERIALIZABLE);
            if("SECURITY".equals(mode)) {
                assertThatThrownBy(()->serial.executeWithoutResult(s->{
                    jdbc.update("""
                            insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,
                                entered_by_id,entered_at,idempotency_key) values (?,?,'OTHER_DEDUCTIONS',1,'Concurrent input',?,clock_timestamp(),?)
                            """,salary,employee,ownerId,code());
                    long stale=calculationFixtureRun(salary,seal.snapshotId());
                    calculationEngine.write(stale,1,"Must reject unrepresented source",OWNER);
                })).isInstanceOf(ConflictException.class).hasMessageContaining("Nguồn đã khóa thay đổi");
            }
            assertThatThrownBy(()->serial.execute(s->calculationFixtureRun(salary,seal.snapshotId())))
                    .hasStackTraceContaining("M01 Run requires complete calculation receipt");
            if("ROLLBACK".equals(mode)) {
                assertThatThrownBy(()->serial.executeWithoutResult(s->{
                    long incomplete=calculationFixtureRun(salary,seal.snapshotId());
                    jdbc.update("""
                            insert into payroll_calculation_receipts(run_id,period_id,snapshot_id,engine_version,fingerprint,
                                employee_count,credit_count,item_count)
                            select ?,?,snapshot_id,'M01/1',fingerprint,1,0,1 from payroll_snapshot_manifests where snapshot_id=?
                            """,incomplete,salary,seal.snapshotId());
                })).hasStackTraceContaining("Incomplete or inconsistent Payroll calculation at COMMIT");
                jdbc.execute("""
                        create function fail_m01_commit() returns trigger language plpgsql as $$
                        begin if NEW.action='PAYROLL_CALCULATION_WRITE' and NEW.reason='FAIL_M01' then
                            raise exception using errcode='23514',message='M01_ROLLBACK'; end if; return new; end $$
                        """);
                jdbc.execute("create constraint trigger fail_m01_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_m01_commit()");
                assertThatThrownBy(()->serial.executeWithoutResult(s->{
                    long run=calculationFixtureRun(salary,seal.snapshotId());
                    calculationEngine.write(run,1,"FAIL_M01",OWNER);
                })).hasStackTraceContaining("M01_ROLLBACK");
                for(String table:List.of("payroll_runs","payroll_payslips","payroll_items","payroll_salary_segments","payroll_run_work_credits","payroll_calculation_receipts"))
                    assertThat(count("select count(*) from "+table)).isZero();
                assertThat(count("select count(*) from audit_logs where action='PAYROLL_CALCULATION_WRITE'")).isZero();
                jdbc.execute("drop trigger fail_m01_commit on audit_logs");
                jdbc.execute("drop function fail_m01_commit()");
            }
            long run;
            if("RACE".equals(mode)) {
                try(var pool=Executors.newFixedThreadPool(2)) {
                    var gate=new CyclicBarrier(2);
                    Callable<Long> submit=()->{
                        gate.await(10,TimeUnit.SECONDS);
                        try { return serial.execute(s->{
                            jdbc.queryForObject("select id from user_accounts where account_type='SYSTEM_OWNER' for update",Long.class);
                            long r=calculationFixtureRun(salary,seal.snapshotId());
                            calculationEngine.write(r,1,"Concurrent calculation",OWNER); return r;
                        }); } catch(org.springframework.dao.DataAccessException ex) { return 0L; }
                    };
                    var a=pool.submit(submit); var b=pool.submit(submit);
                    var ids=List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
                    assertThat(ids.stream().filter(x->x>0)).hasSize(1);
                    run=ids.stream().filter(x->x>0).findFirst().orElseThrow();
                }
            } else run=serial.execute(s->{
                long r=calculationFixtureRun(salary,seal.snapshotId());
                calculationEngine.write(r,1,"Calculation fixture",OWNER); return r;
            });
            var retry=serial.execute(s->calculationEngine.write(run,1,"Idempotent retry",OWNER));
            assertThat(retry.result().net()).isEqualByComparingTo(BigDecimal.valueOf(gross-pit));
            assertThat(count("select count(*) from audit_logs where action='PAYROLL_CALCULATION_WRITE'")).isOne();
            assertThat(count("select count(*) from payroll_calculation_receipts")).isOne();
            assertThat(count("select sum(standard_minutes) from payroll_run_work_credits where run_id=?",run)).isEqualTo(5760);
            assertThat(count("select sum(payable_normal_minutes) from payroll_run_work_credits where run_id=?",run)).isEqualTo(479);
            assertThat(count("select payable_normal_minutes from payroll_run_work_credits where run_id=? and reason_code='HOLIDAY'",run)).isEqualTo(240);
            assertThat(count("select sum(amount) from payroll_salary_segments where run_id=?",run)).isEqualTo(719000);
            assertThat(count("select count(distinct standard_period_minutes) from payroll_salary_segments where run_id=?",run)).isOne();
            assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
            assertThat(count("select count(*) from payroll_payment_records")).isZero();
            assertThatThrownBy(()->jdbc.update("update payroll_items set amount=0 where run_id=?",run)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(()->jdbc.update("update payroll_runs set gross_amount=0,net_amount=-deduction_amount where id=?",run)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(()->jdbc.update("delete from payroll_run_work_credits where run_id=?",run)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            if("NEGATIVE".equals(mode)) {
                assertThat(retry.result().employees().getFirst().reviewIssues()).containsExactly("NEGATIVE_NET");
                assertThatThrownBy(()->jdbc.update("update payroll_runs set status='APPROVED' where id=?",run))
                        .hasStackTraceContaining("Negative Net blocks Payroll approval");
            }
            if("ZERO".equals(mode)) assertThat(retry.result().employees().getFirst().reviewIssues()).containsExactly("ZERO_NET_REVIEW_REQUIRED");
            if("SECURITY".equals(mode)) {
                jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",employee);
                mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
                grant(actor,"ORGANIZATION","payroll.view_protected");
                mvc.perform(get(path).with(user(actor))).andExpect(status().isConflict());
            }
            return;
        }
        var response = mvc.perform(get("/api/payroll/periods/" + salary + "/source-readiness").with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.workCreditComplete").value(true))
                .andExpect(jsonPath("$.overtimeComplete").value(true))
                .andExpect(jsonPath("$.kpiBonusComplete").value(true))
                .andExpect(jsonPath("$.kpiBonusSummaries").isEmpty())
                .andExpect(jsonPath("$.overtimeSummaries").isEmpty())
                .andExpect(jsonPath("$.workCreditPreviews[0].employeeId").value(employee))
                .andExpect(jsonPath("$.workCreditPreviews[0].workCreditPolicyId").value(preview.source().policy().workCreditPolicyId()))
                .andExpect(jsonPath("$.workCreditPreviews[0].policyVersion").value(1))
                .andExpect(jsonPath("$.workCreditPreviews[0].standardMinutes").value(5760))
                .andExpect(jsonPath("$.workCreditPreviews[0].payableMinutes").value(479))
                .andExpect(jsonPath("$.workCreditPreviews[0].blockers").isEmpty())
                .andExpect(jsonPath("$.inputLockReady").value(false)).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("checkIn", "checkOut", "evidenceAssetId");
        periodService.reopen(period, new ReopenRequest(2L, "Check"), OWNER);
        assertThat(hourlyBasis.preview(OWNER, salary, employee).hourlyRate()).isNull();
        assertThatThrownBy(() -> consistent.execute(s -> workSnapshot.prepare(salary, OWNER)))
                .isInstanceOf(ConflictException.class);
        assertThat(firstDay.finalized().periodId()).isEqualTo(period);
        var reopened = payrollReadiness.read(salary, OWNER);
        assertThat(reopened.workCreditComplete()).isFalse();
        assertThat(reopened.workCreditPreviews().getFirst().payableMinutes()).isNull();
        assertThat(reopened.blockers()).contains("MISSING_FINALIZED_ATTENDANCE");
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
    }

    @Test
    void payrollSourceObservationDetectsChangesAndKeepsPinnedRun() throws Exception {
        verifyWorkCreditCalculation("M02_DETECT");
    }
    @Test
    void payrollSourceCorrectionDetachesSnapshotAndRecalculatesWithoutLosingHistory() throws Exception {
        verifyWorkCreditCalculation("M02_CORRECTION");
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"UP","DOWN","SAME","FAILURE","CONCURRENT"})
    void approvedPayrollReconciliationPreservesOriginalAndCalculatesSignedDifference(String mode) throws Exception {
        verifyWorkCreditCalculation("M02_APPROVE_RECONCILE_"+mode);
    }

    @Test
    void payrollCorrectionUpgradePreservesV50ApprovedRunsItemsAndGrants() throws Exception {
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(jdbc.getDataSource()).target("50").load().migrate();
        seedOrganization();
        verifyWorkCreditCalculation("M03_DETAIL");
        var tables=List.of("payroll_periods","payroll_source_snapshots","payroll_snapshot_manifests","payroll_source_references",
                "payroll_runs","payroll_payslips","payroll_items","payroll_calculation_receipts","payroll_earning_claims","audit_logs","role_permissions","management_level_permissions");
        var before=new LinkedHashMap<String,List<String>>();
        for(String table:tables)before.put(table,jdbc.queryForList("select row_to_json(t)::text from (select * from "+table+" order by 1) t",String.class));
        assertThat(flyway.migrate().migrationsExecuted).isOne();flyway.validate();assertThat(flyway.migrate().migrationsExecuted).isZero();
        for(String table:tables)assertThat(jdbc.queryForList("select row_to_json(t)::text from (select * from "+table+" order by 1) t",String.class)).as(table).isEqualTo(before.get(table));
        for(String table:List.of("payroll_source_observations","payroll_correction_openings","payroll_source_reconciliations","payroll_finance_handovers","payroll_finance_receipts"))
            assertThat(count("select count(*) from "+table)).isZero();
        assertThat(count("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code in ('payroll.reconcile_sources','payroll.handover_finance')")).isZero();
        assertThat(count("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code in ('payroll.reconcile_sources','payroll.handover_finance')")).isZero();
    }

    private void exerciseManagedRun(String mode,long period,long snapshot,long employee,long pit,String approver) throws Exception {
        var command=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),0L,1,"M02 calculation");
        String path="/api/payroll/periods/"+period+"/runs";
        mvc.perform(post(path).contentType("application/json").content(json.writeValueAsString(command))).andExpect(status().isUnauthorized());
        if(mode.equals("M02_ROLLBACK")) {
            jdbc.execute("""
                    create function fail_run_commit() returns trigger language plpgsql as $$
                    begin if NEW.action='PAYROLL_RUN_EXECUTE' then raise exception using errcode='23514',message='M02_RUN_ROLLBACK'; end if;
                    return new; end $$
                    """);
            jdbc.execute("create constraint trigger fail_run_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_run_commit()");
            mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(command))).andExpect(status().isConflict());
            for(String table:List.of("payroll_runs","payroll_payslips","payroll_items","payroll_run_work_credits","payroll_run_commands","payroll_run_events","payroll_calculation_receipts"))
                assertThat(count("select count(*) from "+table)).isZero();
            assertThat(count("select count(*) from payroll_periods where id=? and status='INPUT_LOCKED' and current_run_id is null and workflow_revision=0",period)).isOne();
            jdbc.execute("drop trigger fail_run_commit on audit_logs"); jdbc.execute("drop function fail_run_commit()");
        }
        if(mode.equals("M02_SOURCE")) {
            long manual=id("""
                    insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,entered_by_id,entered_at,idempotency_key)
                    values (?,?,'OTHER_DEDUCTIONS',1,'Changed source',?,clock_timestamp(),?) returning id
                    """,period,employee,ownerId,code());
            var blocked=runCommands.execute(period,command,OWNER);
            assertThat(blocked.accepted()).isFalse();
            assertThat(runCommands.execute(period,command,OWNER)).isEqualTo(blocked);
            assertThat(count("select count(*) from payroll_runs")).isZero();
            assertThat(count("select count(*) from payroll_issues where code='CALCULATION_BLOCKED' and state='OPEN'")).isOne();
            inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.UNLOCK,
                    new PayrollInputLockDtos.Change(1,"Correct missing source"),OWNER);
            mvc.perform(get("/api/payroll/periods/" + period).with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.period.status").value("OPEN"))
                    .andExpect(jsonPath("$.metadataEditable").value(false));
            inputConfirmations.manual(period,manual,new ConfirmInput(employee,true,true),OWNER);
            var seal=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,
                    new PayrollInputLockDtos.Change(1,"Relock corrected source"),OWNER);
            assertThat(seal.version()).isEqualTo(2);
            var success=runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),0L,2,"Corrected source"),OWNER);
            assertThat(success.accepted()).isTrue();
            assertThat(count("select count(*) from payroll_issues where code='CALCULATION_BLOCKED' and state='RESOLVED'")).isOne();
            assertThat(count("select net_amount from payroll_runs where id=?",success.runId())).isEqualTo(718999);
            return;
        }
        com.peoplebase.api.payroll.dto.PayrollRunDtos.Receipt result;
        if(mode.endsWith("RACE")) {
            try(var pool=Executors.newFixedThreadPool(2)) {
                var gate=new CyclicBarrier(2);
                Callable<com.peoplebase.api.payroll.dto.PayrollRunDtos.Receipt> submit=()->{
                    gate.await(10,TimeUnit.SECONDS);
                    try { return runCommands.execute(period,command,OWNER); }
                    catch(org.springframework.dao.DataAccessException | ConflictException ex) { return null; }
                };
                var a=pool.submit(submit); var b=pool.submit(submit);
                var first=a.get(30,TimeUnit.SECONDS); var second=b.get(30,TimeUnit.SECONDS);
                assertThat(first!=null || second!=null).isTrue();
                result=first!=null?first:second;
                if(first!=null && second!=null) assertThat(first).isEqualTo(second);
            }
        } else result=runCommands.execute(period,command,OWNER);
        assertThat(result.status()).isEqualTo("CALCULATED"); assertThat(result.revision()).isOne();
        assertThat(runCommands.execute(period,command,OWNER)).isEqualTo(result);
        var detail=payrollRuns.detail(period,1,OWNER);
        assertThat(detail.period().currentRunId()).isEqualTo(result.runId());
        assertThat(detail.run().complete()).isTrue(); assertThat(detail.run().workflowVersion()).isEqualTo(1);
        assertThat(detail.previousRun()).isNull();
        assertThat(detail.blockingIssueCount()).isEqualTo(pit >= 719000 ? 1L : 0L);
        assertThat(detail.run().net()).isEqualByComparingTo(BigDecimal.valueOf(719000-pit));
        assertThat(count("select count(*) from payroll_run_commands")).isOne();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_RUN_EXECUTE'")).isOne();
        if(mode.equals("M02_CORRECTION")) {
            var observed=sourceChanges.read(period,OWNER);
            var open=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Open(UUID.randomUUID(),1L,1,1,observed.fingerprint(),"Correct inputs before approval");
            var firstLock=jdbc.queryForObject("select first_input_locked_at from payroll_periods where id=?",Timestamp.class,period);
            long attendancePeriod=id("select distinct v.period_id from payroll_snapshot_attendance_days d join attendance_period_versions v on v.id=d.period_version_id where d.snapshot_id=?",snapshot);
            long attendanceVersion=count("select version from attendance_periods where id=?",attendancePeriod);
            assertThatThrownBy(()->periodService.reopen(attendancePeriod,new ReopenRequest(attendanceVersion,"Must unlock Payroll first"),OWNER)).isInstanceOf(ConflictException.class);
            var opened=correctionWorkflow.open(period,open,OWNER);
            assertThat(correctionWorkflow.open(period,open,OWNER)).isEqualTo(opened);
            assertThat(count("select count(*) from payroll_runs where id=? and status='SUPERSEDED'",result.runId())).isOne();
            assertThat(jdbc.queryForObject("select payroll_snapshot_is_binding(?)",Boolean.class,snapshot)).isFalse();
            var reopened=periodService.reopen(attendancePeriod,new ReopenRequest(attendanceVersion,"Correct sources after Payroll unlock"),OWNER);
            periodService.review(attendancePeriod,new StartReview(reopened.version(),"Review replacement version"),OWNER);
            periodService.finalizePeriod(attendancePeriod,new FinalizeRequest(count("select version from attendance_periods where id=?",attendancePeriod),"Publish replacement version"),OWNER);
            var entered=payrollInputs.enterManual(period,new EnterManual(employee,"OTHER_EARNINGS",BigDecimal.ONE,"Verified correction",payrollDecision(ownerId),code()),OWNER);
            inputConfirmations.manual(period,entered.id(),new ConfirmInput(employee,true,true),OWNER);
            var sealed=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new PayrollInputLockDtos.Change(1,"Capture corrected sources"),OWNER);
            assertThat(sealed.version()).isEqualTo(2);
            var updated=runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),opened.revision(),2,"Run corrected inputs"),OWNER);
            assertThat(updated.accepted()).isTrue();
            assertThat(payrollRuns.detail(period,2,OWNER).run().net()).isEqualByComparingTo(detail.run().net().add(BigDecimal.ONE));
            assertThat(jdbc.queryForObject("select first_input_locked_at from payroll_periods where id=?",Timestamp.class,period)).isEqualTo(firstLock);
            assertThat(count("select count(*) from payroll_calculation_receipts")).isEqualTo(2);
            assertThat(count("select count(*) from payroll_source_snapshots")).isEqualTo(2);
            return;
        }
        if(mode.equals("M02_DETECT")) {
            var input=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Detect(UUID.randomUUID(),1L,"Inspect sources");
            assertThatThrownBy(()->sourceChanges.detect(period,input,member())).isInstanceOf(AccessDeniedException.class);
            var clean=sourceChanges.detect(period,input,OWNER);
            assertThat(clean.stage()).isEqualTo("AFTER_RUN");assertThat(clean.changes()).isEmpty();
            var shifted=tx().execute(s->{
                jdbc.execute("set local timezone='Pacific/Honolulu'");
                return jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period);
            });
            assertThat(shifted).isEqualTo(clean.fingerprint());
            assertThat(sourceChanges.detect(period,input,OWNER)).isEqualTo(clean);
            String observations="/api/payroll/periods/"+period+"/source-reconciliation/observations";
            mvc.perform(post(observations).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isUnauthorized());
            mvc.perform(post(observations).with(user(OWNER)).contentType("application/json").content(json.writeValueAsString(input).replace("}",",\"actorId\":1}"))).andExpect(status().isBadRequest());
            jdbc.update("""
                    insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,entered_by_id,entered_at,idempotency_key)
                    values (?,?,'OTHER_EARNINGS',1,'New source',?,clock_timestamp(),?)
                    """,period,employee,ownerId,code());
            var changed=sourceChanges.detect(period,new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Detect(UUID.randomUUID(),1L,"Inspect changed sources"),OWNER);
            assertThat(changed.changes()).extracting(com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.SourceChange::code).contains("NEW_MANUAL_INPUT");
            assertThat(changed.fingerprint()).isNotEqualTo(clean.fingerprint());
            assertThat(count("select count(*) from payroll_issues where code='SOURCE_STALE' and state='OPEN'")).isOne();
            mvc.perform(get("/api/payroll/periods/{id}/source-reconciliation",period).with(user(OWNER))).andExpect(status().isOk());
            assertThat(count("select count(*) from payroll_source_observations")).isEqualTo(2);
            return;
        }
        if(mode.startsWith("M03_PUBLISH")) {
            var publish=new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),0,
                    com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"First publication");
            mvc.perform(post("/api/payroll/periods/"+period+"/employees/"+employee+"/payslips/1/publication").with(user(OWNER))
                    .contentType("application/json").content(json.writeValueAsString(publish).replace("}",",\"artifactAssetId\":1}")))
                    .andExpect(status().isBadRequest());
            assertThatThrownBy(()->payslipPublications.change(period,employee,1,publish,OWNER)).isInstanceOf(ConflictException.class);
            grantPayrollApprover(approver);
            runCommands.review(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Review",null),OWNER);
            runCommands.approve(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Approve",
                    payrollDecision(id("select id from user_accounts where username=?",approver))),approver);
            long filesBefore; try(var files=Files.list(payslipArchive)){ filesBefore=files.count(); }
            if(mode.endsWith("ROLLBACK")) {
                jdbc.execute("create function fail_payslip_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYSLIP_PUBLISH' then raise exception 'publication commit rollback'; end if; return null; end $$");
                jdbc.execute("create constraint trigger fail_payslip_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_payslip_commit()");
                assertThatThrownBy(()->payslipPublications.change(period,employee,1,publish,OWNER)).hasStackTraceContaining("publication commit rollback");
                assertThat(count("select count(*) from payroll_payslip_publications")).isZero();
                assertThat(count("select count(*) from document_assets where classification='PAYSLIP'")).isZero();
                try(var files=Files.list(payslipArchive)){ assertThat(files.count()).isEqualTo(filesBefore); }
                jdbc.execute("drop trigger fail_payslip_commit on audit_logs"); jdbc.execute("drop function fail_payslip_commit()");
            }
            if(mode.endsWith("RACE")) try(var pool=Executors.newFixedThreadPool(2)) {
                var gate=new CyclicBarrier(2);
                Callable<com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publication> submit=()->{
                    gate.await(10,TimeUnit.SECONDS);
                    try{return payslipPublications.change(period,employee,1,publish,OWNER);}
                    catch(org.springframework.dao.DataAccessException | ConflictException ex){return null;}
                };
                var a=pool.submit(submit); var b=pool.submit(submit);
                var first=a.get(30,TimeUnit.SECONDS); var second=b.get(30,TimeUnit.SECONDS);
                assertThat(first!=null || second!=null).isTrue();
            }
            var published=payslipPublications.change(period,employee,1,publish,OWNER);
            assertThat(published.document().revision()).isOne();
            assertThat(payslipPublications.change(period,employee,1,publish,OWNER)).isEqualTo(published);
            var content=payslipPublications.download(period,employee,1,1,"Check artifact",OWNER);
            assertThat(new String(content,java.nio.charset.StandardCharsets.UTF_8)).contains("719000","M03/1","Phiếu lương").doesNotContain("Statement","storage_key");
            String key=jdbc.queryForObject("select storage_key from document_assets where classification='PAYSLIP'",String.class);
            if(mode.endsWith("CORRUPT")) {
                Files.write(payslipArchive.resolve(key),new byte[]{1,2,3});
                assertThatThrownBy(()->payslipPublications.download(period,employee,1,1,"Detect corrupt",OWNER)).isInstanceOf(ConflictException.class);
                return;
            }
            var replace=new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),1,
                    com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.REPLACE,"New display version");
            var replaced=payslipPublications.change(period,employee,1,replace,OWNER);
            assertThat(replaced.document().revision()).isEqualTo(2);
            assertThat(payslipPublications.download(period,employee,1,1,"Preserve old",OWNER)).isEqualTo(content);
            var withdraw=new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),2,
                    com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.WITHDRAW,"Withdraw display");
            assertThat(payslipPublications.change(period,employee,1,withdraw,OWNER).document().operation()).isEqualTo("WITHDRAW");
            var reissue=new com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Publish(UUID.randomUUID(),3,
                    com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Operation.PUBLISH,"Reissue display");
            assertThat(payslipPublications.change(period,employee,1,reissue,OWNER).document().revision()).isEqualTo(4);
            assertThat(payslipPublications.history(period,employee,1,4,2,"History",OWNER)).extracting(x->x.revision()).containsExactly(3,2);
            assertThatThrownBy(()->payslipPublications.change(period,employee,1,replace,approver)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            assertThatThrownBy(()->jdbc.update("delete from payroll_payslip_document_events")).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(payslipQueries.detail(period,employee,1,"Unchanged official money",OWNER).version().net()).isEqualByComparingTo("719000");
            mvc.perform(get(path.replace("/runs","/employees/"+employee+"/payslips/1/documents/4")).with(user(OWNER)).param("purpose","Download"))
                    .andExpect(status().isOk()).andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("sandbox")));
            return;
        }
        if(mode.equals("M03_DETAIL") || mode.equals("M03_REPORT")) {
            String detailPath="/api/payroll/periods/"+period+"/employees/"+employee+"/payslips/1";
            String management="/api/payroll/periods/"+period+"/payslips";
            mvc.perform(get(detailPath).param("purpose","Review")).andExpect(status().isUnauthorized());
            grant(approver,"ORGANIZATION","payroll.view");
            mvc.perform(get(detailPath).param("purpose","Review").with(user(approver))).andExpect(status().isForbidden());
            grant(approver,"SELF","payroll.view_payslip");
            mvc.perform(get(detailPath).param("purpose","Review").with(user(approver))).andExpect(status().isForbidden());
            mvc.perform(get(management).param("purpose","Review").with(user(approver))).andExpect(status().isForbidden());
            grant(approver,"ORGANIZATION","payroll.view_payslip");
            mvc.perform(get(management+"/"+employee+"/versions/1").param("purpose","Review draft").with(user(approver)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.publicationReadiness").value("UNAPPROVED"))
                    .andExpect(jsonPath("$.salarySegments[0].monthlySalary").value(5760000));
            var slip=payslipQueries.detail(period,employee,1,"Inspect computed version",approver);
            assertThat(slip.version().selected()).isFalse(); assertThat(slip.settlement()).isNull();
            assertThat(slip.standardMinutes()).isEqualTo(5760); assertThat(slip.payableMinutes()).isEqualTo(479);
            assertThat(slip.salarySegments()).hasSize(2); assertThat(slip.items()).hasSize(4);
            assertThat(slip.confirmedDeductions().pit()).isEqualByComparingTo("0");
            long reference=slip.items().stream().filter(x->x.component().equals("BASE_SALARY")).findFirst().orElseThrow().sourceReferenceId();
            mvc.perform(get(detailPath+"/sources/"+reference).param("purpose","Inspect source").with(user(approver))).andExpect(status().isForbidden());
            grant(approver,"ORGANIZATION","payroll.view_compensation");
            mvc.perform(get(detailPath+"/sources/"+reference).param("purpose","Inspect source").with(user(approver)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("COMPENSATION"));
            runCommands.recalculate(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"New version",null),OWNER);
            inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new PayrollInputLockDtos.Change(1,"Replacement"),OWNER);
            runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),2L,2,"New version"),OWNER);
            var history=payslipQueries.history(period,employee,null,1,"Review history",approver);
            assertThat(history.items()).singleElement().satisfies(v->assertThat(v.runVersion()).isEqualTo(2));
            assertThat(history.nextBeforeRunVersion()).isEqualTo(2);
            long cursor=history.items().getFirst().payslipId();
            mvc.perform(get(management).with(user(approver)).param("purpose","Review roster").param("limit","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].version.runVersion").value(2))
                    .andExpect(jsonPath("$.nextBeforeId").value(cursor));
            mvc.perform(get(management).with(user(approver)).param("purpose","Review older results").param("beforeId",Long.toString(cursor)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].version.runStatus").value("SUPERSEDED"));
            assertThat(payslipQueries.history(period,employee,2,1,"Previous",approver).items()).singleElement()
                    .satisfies(v->assertThat(v.runStatus()).isEqualTo("SUPERSEDED"));
            assertThat(payslipQueries.detail(period,employee,1,"Retained",approver).items()).isEqualTo(slip.items());
            grantPayrollApprover(approver);
            runCommands.review(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),3L,2,2,"Review",null),OWNER);
            runCommands.approve(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),4L,2,2,"Approve",
                    payrollDecision(id("select id from user_accounts where username=?",approver))),approver);
            var approved=payslipQueries.detail(period,employee,2,"Official",approver);
            assertThat(approved.version().selected()).isTrue(); assertThat(approved.settlement().outstanding()).isEqualByComparingTo("719000");
            assertThat(count("select count(*) from audit_logs where action='PAYSLIP_VIEW'")).isEqualTo(4);
            assertThat(count("select count(*) from audit_logs where action='PAYSLIP_VIEW' and after_data->'values'->>'view'='management'")).isOne();
            mvc.perform(get(detailPath).with(user(approver))).andExpect(status().isBadRequest());
            if(mode.equals("M03_REPORT")) exercisePayrollReport(period,employee,approver);
            return;
        }
        if(mode.startsWith("M02_APPROVE")) {
            if(mode.endsWith("SCOPE")) {
                for(String permission:List.of("payroll.view","payroll.view_plan_assignment","payroll.view_compensation","payroll.view_input"))
                    grant(approver,"ORGANIZATION",permission);
                grant(approver,"SELF","payroll.approve"); grant(approver,"ORGANIZATION","payroll.review");
            } else if(mode.endsWith("NONE")) grant(approver,"ORGANIZATION","payroll.approve");
            else if(!mode.endsWith("SOD")) grantPayrollApprover(approver);
            var review=runCommands.review(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Ready for approval",null),OWNER);
            assertThat(review.status()).isEqualTo("IN_REVIEW");
            if(mode.endsWith("NONE") || mode.endsWith("SCOPE") || mode.endsWith("SOD")) {
                assertThat(review.blocker()).isEqualTo("NO_ELIGIBLE_APPROVER");
                assertThat(count("select count(*) from payroll_issues where code='NO_ELIGIBLE_APPROVER' and state='OPEN'")).isOne();
                if(mode.endsWith("SCOPE")) {
                    var scoped=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Insufficient scope",
                            payrollDecision(id("select id from user_accounts where username=?",approver)));
                    mvc.perform(post(path+"/approve").with(user(approver)).contentType("application/json").content(json.writeValueAsString(scoped)))
                            .andExpect(status().isForbidden());
                }
                if(!mode.endsWith("SOD")) grantPayrollApprover(approver);
            } else assertThat(review.blocker()).isNull();
            var own=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Invalid same actor",payrollDecision(ownerId));
            mvc.perform(get(path+"/1/decision-check?action=APPROVE").with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.independent").value(false));
            assertThatThrownBy(()->runCommands.approve(period,own,OWNER)).isInstanceOf(BusinessRuleException.class);
            long approverId=id("select id from user_accounts where username=?",approver);
            var approval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Independent approval",payrollDecision(approverId));
            if(mode.endsWith("SOD")) {
                assertThatThrownBy(()->runCommands.approve(period,own,approver)).isInstanceOf(BusinessRuleException.class);
                assertThat(payrollRuns.detail(period,1,OWNER).run().status()).isEqualTo("IN_REVIEW");
                return;
            }
            mvc.perform(get(path+"/1/decision-check?action=APPROVE").with(user(approver))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.independent").value(true))
                    .andExpect(jsonPath("$.run.snapshotId").value(snapshot))
                    .andExpect(jsonPath("$.fingerprint").value(fingerprint(snapshot)))
                    .andExpect(jsonPath("$.blockingIssueCount").value(mode.endsWith("NEGATIVE") || mode.endsWith("ZERO") ? 1 : 0));
            if(mode.endsWith("SOURCE")) {
                jdbc.update("""
                        insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,entered_by_id,entered_at,idempotency_key)
                        values (?,?,'OTHER_DEDUCTIONS',1,'Stale after review',?,clock_timestamp(),?)
                        """,period,employee,ownerId,code());
                mvc.perform(get(path+"/1/decision-check?action=APPROVE").with(user(approver))).andExpect(status().isConflict());
                var blocked=runCommands.approve(period,approval,approver);
                assertThat(blocked.accepted()).isFalse(); assertThat(blocked.blocker()).isEqualTo("SOURCE_STALE");
                assertThat(runCommands.approve(period,approval,approver)).isEqualTo(blocked);
                assertThat(count("select count(*) from payroll_runs where status='IN_REVIEW'")).isOne(); return;
            }
            if(mode.endsWith("NEGATIVE") || mode.endsWith("ZERO")) {
                assertThat(runCommands.approve(period,approval,approver).accepted()).isFalse();
                assertThat(payrollRuns.detail(period,1,OWNER).run().status()).isEqualTo("IN_REVIEW");
                if(mode.endsWith("NEGATIVE")) return;
                long issue=id("select id from payroll_issues where code='ZERO_NET_REVIEW_REQUIRED'");
                payrollIssues.resolve(period,issue,new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Resolve(UUID.randomUUID(),"Reviewed valid zero pay",null),false,OWNER);
                approval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Zero reviewed",approval.evidenceAssetId());
            }
            if(mode.endsWith("ROLLBACK")) {
                jdbc.execute("create function fail_approval_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_RUN_APPROVE' then raise exception 'deferred approval rollback'; end if; return null; end $$");
                jdbc.execute("create constraint trigger fail_approval_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_approval_commit()");
                var retryInput=approval;
                assertThatThrownBy(()->runCommands.approve(period,retryInput,approver)).hasStackTraceContaining("deferred approval rollback");
                assertThat(payrollRuns.history(period,null,20,OWNER).period().selectedRunId()).isNull();
                assertThat(count("select count(*) from payroll_earning_claims")).isZero();
                assertThat(count("select count(*) from payroll_run_commands where operation='APPROVE'")).isZero();
                jdbc.execute("drop trigger fail_approval_commit on audit_logs"); jdbc.execute("drop function fail_approval_commit()");
            }
            var accepted=runCommands.approve(period,approval,approver);
            assertThat(accepted.accepted()).isTrue(); assertThat(accepted.status()).isEqualTo("APPROVED");
            assertThat(accepted.revision()).isEqualTo(3);
            assertThat(runCommands.approve(period,approval,approver)).isEqualTo(accepted);
            var changed=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(approval.requestKey(),3L,1,1,"Changed retry",approval.evidenceAssetId());
            assertThatThrownBy(()->runCommands.approve(period,changed,approver)).isInstanceOf(ConflictException.class);
            var finalDetail=payrollRuns.detail(period,1,OWNER);
            assertThat(finalDetail.run().approvedById()).isEqualTo(approverId);
            assertThat(finalDetail.run().selected()).isTrue(); assertThat(finalDetail.run().current()).isTrue();
            assertThat(count("select count(*) from payroll_runs where duty_override_permission_id is not null")).isZero();
            assertThat(count("select count(*) from payroll_issues where code='NO_ELIGIBLE_APPROVER' and state='OPEN'")).isZero();
            assertThatThrownBy(()->runCommands.recalculate(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),3L,1,1,"Cannot reopen approved",null),OWNER)).isInstanceOf(ConflictException.class);
            assertThatThrownBy(()->jdbc.update("update payroll_items set amount=amount+1 where run_id=?",result.runId())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            if(mode.startsWith("M02_APPROVE_RECONCILE")) {
                long target=salaryPeriods.create(new Create("MAR","2031-03",id("select policy_id from payroll_periods where id=?",period),LocalDate.of(2031,4,1),"Correction settlement target"),OWNER).id();
                long rate=id("select id from compensation_assignments where employee_id=? and component_code='BASE_SALARY' order by effective_from limit 1",employee);
                boolean increase=mode.endsWith("UP") || mode.endsWith("FAILURE") || mode.endsWith("CONCURRENT");
                var value=increase?new BigDecimal("11520000"):mode.endsWith("DOWN")?BigDecimal.ZERO:new BigDecimal("5760000");
                var patch=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.RateChange(rate,LocalDate.of(2031,2,1),LocalDate.of(2031,2,2),value);
                var input=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconcile(UUID.randomUUID(),employee,1,target,0,List.of(patch),payrollDecision(ownerId),"Reconcile approved salary decision");
                assertThatThrownBy(()->approvedReconciliation.reconcile(period,input,member())).isInstanceOf(AccessDeniedException.class);
                var originals=jdbc.queryForList("select * from payroll_items where run_id=? order by id",result.runId());
                if(mode.endsWith("FAILURE")) {
                    jdbc.execute("create function fail_reconciliation_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_APPROVED_SOURCE_RECONCILED' then raise exception 'M07_RECONCILIATION_ROLLBACK'; end if; return null; end $$");
                    jdbc.execute("create constraint trigger fail_reconciliation_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_reconciliation_commit()");
                    try {
                        assertThatThrownBy(()->approvedReconciliation.reconcile(period,input,OWNER)).hasStackTraceContaining("M07_RECONCILIATION_ROLLBACK");
                        assertThat(count("select count(*) from payroll_source_reconciliations")).isZero();
                        assertThat(count("select count(*) from payroll_source_reconciliation_items")).isZero();
                    } finally {
                        jdbc.execute("drop trigger fail_reconciliation_commit on audit_logs");jdbc.execute("drop function fail_reconciliation_commit()");
                    }
                }
                if(mode.endsWith("CONCURRENT")) try(var pool=Executors.newFixedThreadPool(2)) {
                    var gate=new CyclicBarrier(2);Callable<com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconciliation> act=()->{
                        gate.await(10,TimeUnit.SECONDS);
                        try{return approvedReconciliation.reconcile(period,input,OWNER);}catch(ConflictException | org.springframework.dao.DataAccessException ex){return null;}
                    };
                    var one=pool.submit(act);var two=pool.submit(act);var a=one.get(30,TimeUnit.SECONDS);var b=two.get(30,TimeUnit.SECONDS);
                    assertThat(a!=null || b!=null).isTrue();if(a!=null && b!=null)assertThat(a).isEqualTo(b);
                }
                var candidate=approvedReconciliation.reconcile(period,input,OWNER);
                assertThat(sourceChanges.read(period,OWNER).stage()).isEqualTo("AFTER_APPROVAL");
                assertThat(approvedReconciliation.reconcile(period,input,OWNER)).isEqualTo(candidate);
                assertThat(candidate.signedNetDelta()).isEqualByComparingTo(increase?"239000":mode.endsWith("DOWN")?"-239000":"0");
                assertThat(candidate.items()).allSatisfy(d->assertThat(d.correctedAmount().subtract(d.originalAmount())).isEqualByComparingTo(d.signedDelta()));
                assertThat(jdbc.queryForList("select * from payroll_items where run_id=? order by id",result.runId())).isEqualTo(originals);
                assertThat(count("select count(*) from payroll_adjustments")).isZero();
                assertThat(count("select count(*) from payroll_payment_records")).isZero();
                assertThat(count("select count(*) from payroll_source_reconciliations")).isOne();
                var handover=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Handover(UUID.randomUUID(),candidate.id(),"Finance handover exact version");
                String previewPath="/api/payroll/periods/"+period+"/finance-handover/candidates/"+candidate.id();
                mvc.perform(get(previewPath).with(user(member()))).andExpect(status().isForbidden());
                mvc.perform(get(previewPath).with(user(OWNER))).andExpect(status().isOk())
                        .andExpect(jsonPath("$.originSnapshotId").value(snapshot))
                        .andExpect(jsonPath("$.sourceFingerprint").value(candidate.sourceFingerprint()))
                        .andExpect(jsonPath("$.existingPacketId").doesNotExist());
                assertThatThrownBy(()->financeHandover.prepare(period,handover,member())).isInstanceOf(AccessDeniedException.class);
                if(mode.endsWith("FAILURE")) {
                    jdbc.execute("create function fail_handover_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_FINANCE_HANDOVER_PREPARED' then raise exception 'M07_HANDOVER_ROLLBACK'; end if; return null; end $$");
                    jdbc.execute("create constraint trigger fail_handover_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_handover_commit()");
                    try {
                        assertThatThrownBy(()->financeHandover.prepare(period,handover,OWNER)).hasStackTraceContaining("M07_HANDOVER_ROLLBACK");
                        assertThat(count("select count(*) from payroll_finance_handovers")).isZero();
                    } finally {
                        jdbc.execute("drop trigger fail_handover_commit on audit_logs");jdbc.execute("drop function fail_handover_commit()");
                    }
                }
                var delivery=financeHandover.prepare(period,handover,OWNER);
                mvc.perform(get(previewPath).with(user(OWNER))).andExpect(status().isOk())
                        .andExpect(jsonPath("$.existingPacketId").value(delivery.packet().id()));
                assertThat(financeHandover.prepare(period,handover,OWNER).packet()).isEqualTo(delivery.packet());
                assertThat(delivery.packet().remainingNetDelta()).isEqualByComparingTo(candidate.signedNetDelta());
                assertThat(delivery.packet().originRunId()).isEqualTo(result.runId());
                assertThat(delivery.finance().status()).isEqualTo("PENDING_FINANCE");
                assertThat(delivery.finance().outstanding()).isEqualByComparingTo(finalDetail.run().net());
                mvc.perform(get("/api/payroll/periods/{period}/finance-handover/{id}",period,delivery.packet().id()).with(user(OWNER)))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.packet.currency").value("VND"));
                var receipt=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.FinanceReceipt(UUID.randomUUID(),candidate.sourceFingerprint(),List.of(),"Finance receipt");
                if(mode.endsWith("SAME")) {
                    assertThat(financeHandover.receive(period,delivery.packet().id(),receipt,OWNER).finance().status()).isEqualTo("RECEIVED_ZERO_DELTA");
                    assertThat(financeHandover.receive(period,delivery.packet().id(),receipt,OWNER).finance().received()).isTrue();
                } else assertThatThrownBy(()->financeHandover.receive(period,delivery.packet().id(),receipt,OWNER)).isInstanceOf(ConflictException.class);
                var repeated=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconcile(UUID.randomUUID(),employee,1,target,1,input.rates(),input.evidenceAssetId(),"Same source cannot repeat");
                assertThatThrownBy(()->approvedReconciliation.reconcile(period,repeated,OWNER)).isInstanceOf(ConflictException.class);
                if(mode.endsWith("UP") || mode.endsWith("SAME")) {
                    var newerRate=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.RateChange(rate,patch.from(),patch.toExclusive(),new BigDecimal("17280000"));
                    var newer=approvedReconciliation.reconcile(period,new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Reconcile(UUID.randomUUID(),employee,1,target,1,
                            List.of(newerRate),input.evidenceAssetId(),"Revised correction basis"),OWNER);
                    assertThat(newer.revision()).isEqualTo(2);
                    assertThatThrownBy(()->financeHandover.prepare(period,new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Handover(UUID.randomUUID(),candidate.id(),"Old revision"),OWNER))
                            .isInstanceOf(ConflictException.class);
                    var nextPacket=new com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.Handover(UUID.randomUUID(),newer.id(),"Next residual");
                    if(mode.endsWith("UP"))assertThatThrownBy(()->financeHandover.prepare(period,nextPacket,OWNER)).isInstanceOf(ConflictException.class);
                    else assertThat(financeHandover.prepare(period,nextPacket,OWNER).packet().remainingNetDelta()).isEqualByComparingTo(newer.signedNetDelta());
                    assertThat(jdbc.queryForList("select * from payroll_items where run_id=? order by id",result.runId())).isEqualTo(originals);
                }
                assertThat(count("select count(*) from payroll_adjustments")).isZero();
                assertThat(count("select count(*) from payroll_payment_records")).isZero();
            }
            return;
        }
        if(Set.of("M02_REVIEW","M02_REJECT","M02_REVIEW_SOURCE").contains(mode)) {
            var review=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Review exact complete Run",null);
            mvc.perform(get(path+"/1/decision-check?action=REVIEW").with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.period.revision").value(1))
                    .andExpect(jsonPath("$.action").value("REVIEW"));
            if(mode.endsWith("REVIEW_SOURCE")) jdbc.update("""
                    insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,entered_by_id,entered_at,idempotency_key)
                    values (?,?,'OTHER_DEDUCTIONS',1,'Changed after Run',?,clock_timestamp(),?)
                    """,period,employee,ownerId,code());
            var reviewed=runCommands.review(period,review,OWNER);
            assertThat(runCommands.review(period,review,OWNER)).isEqualTo(reviewed);
            if(mode.endsWith("REVIEW_SOURCE")) {
                assertThat(reviewed.accepted()).isFalse(); assertThat(reviewed.status()).isEqualTo("CALCULATED");
                assertThat(count("select count(*) from payroll_issues where run_id=? and code='SOURCE_STALE' and state='OPEN'",result.runId())).isOne();
                return;
            }
            assertThat(reviewed.status()).isEqualTo("IN_REVIEW"); assertThat(reviewed.revision()).isEqualTo(2);
            var reviewedDetail=payrollRuns.detail(period,1,OWNER);
            assertThat(reviewedDetail.run().reviewedById()).isEqualTo(ownerId);
            assertThat(reviewedDetail.items()).hasSize(4);
            if(mode.endsWith("REJECT")) {
                mvc.perform(get(path+"/1/decision-check?action=REJECT").with(user(OWNER))).andExpect(status().isOk());
                var rejected=runCommands.reject(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,1,1,"Return for correction",null),OWNER);
                assertThat(rejected.status()).isEqualTo("INPUT_LOCKED"); assertThat(rejected.revision()).isEqualTo(3);
                assertThat(payrollRuns.detail(period,1,OWNER).run().status()).isEqualTo("SUPERSEDED");
                assertThat(payrollRuns.history(period,null,20,OWNER).period().currentRunId()).isNull();
                mvc.perform(get(path+"/1/decision-check?action=APPROVE").with(user(OWNER))).andExpect(status().isConflict());
                assertThatThrownBy(()->runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),3L,1,"Cannot reuse snapshot"),OWNER))
                        .isInstanceOf(ConflictException.class);
            }
            return;
        }
        if(mode.endsWith("RECALCULATE")) {
            String oldHash=fingerprint(snapshot);
            var change=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,1,1,"Correct confirmed statement",null);
            var opened=runCommands.recalculate(period,change,OWNER);
            assertThat(opened.status()).isEqualTo("OPEN"); assertThat(opened.revision()).isEqualTo(2);
            assertThat(payrollRuns.detail(period,1,OWNER).run().status()).isEqualTo("SUPERSEDED");
            assertThat(payrollRuns.detail(period,1,OWNER).run().net()).isEqualByComparingTo("719000");
            assertThat(runCommands.recalculate(period,change,OWNER)).isEqualTo(opened);
            payrollInputs.enterDeductions(period,new EnterDeductions(employee,1,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.TEN,"Correct PIT"),OWNER);
            inputConfirmations.deductions(period,2,new ConfirmInput(employee,true,true),OWNER);
            var locked=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,
                    new PayrollInputLockDtos.Change(1,"Relock new source version"),OWNER);
            assertThat(locked.version()).isEqualTo(2);
            var next=runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),2L,2,"Run corrected statement"),OWNER);
            assertThat(next.runVersion()).isEqualTo(2); assertThat(next.revision()).isEqualTo(3);
            var detail2=payrollRuns.detail(period,2,OWNER);
            assertThat(detail2.run().net()).isEqualByComparingTo("718990");
            assertThat(detail2.previousRun().id()).isEqualTo(result.runId());
            assertThat(detail2.previousRun().version()).isOne();
            assertThat(detail2.previousRun().status()).isEqualTo("SUPERSEDED");
            assertThat(detail2.previousRun().snapshotId()).isEqualTo(snapshot);
            assertThat(detail2.previousRun().snapshotVersion()).isEqualTo(1);
            assertThat(detail2.previousRun().complete()).isTrue();
            assertThat(detail2.blockingIssueCount()).isZero();
            assertThat(payrollRuns.detail(period,1,OWNER).blockingIssueCount()).isNull();
            String employeePath = path + "/2/employees/" + employee;
            mvc.perform(get(employeePath)).andExpect(status().isUnauthorized());
            mvc.perform(get(employeePath).with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.run.snapshotId").value(locked.snapshotId()))
                    .andExpect(jsonPath("$.employee.net").value(718990))
                    .andExpect(jsonPath("$.work.standardMinutes").isNumber())
                    .andExpect(jsonPath("$.work.payableMinutes").isNumber())
                    .andExpect(jsonPath("$.salarySegments[0].monthlySalary").isNumber())
                    .andExpect(jsonPath("$.confirmedDeductions.bhxh").value(0))
                    .andExpect(jsonPath("$.confirmedDeductions.pit").value(10))
                    .andExpect(jsonPath("$.items[?(@.component=='PERSONAL_INCOME_TAX')].amount")
                            .value(org.hamcrest.Matchers.contains(10)));
            mvc.perform(get(path + "/1/employees/" + employee).with(user(OWNER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.run.snapshotId").value(snapshot))
                    .andExpect(jsonPath("$.confirmedDeductions.pit").value(0))
                    .andExpect(jsonPath("$.employee.net").value(719000));
            mvc.perform(get(path + "/2/employees/999999").with(user(OWNER))).andExpect(status().isNotFound());
            assertThat(detail2.differences()).singleElement().satisfies(d->{
                assertThat(d.netDelta()).isEqualByComparingTo("-10"); assertThat(d.deductionDelta()).isEqualByComparingTo("10");
            });
            assertThat(fingerprint(snapshot)).isEqualTo(oldHash);
            assertThat(fingerprint(locked.snapshotId())).isNotEqualTo(oldHash);
            assertThat(runCommands.recalculate(period,change,OWNER)).isEqualTo(opened);
            return;
        }
        if(pit>0) assertThat(count("select count(*) from payroll_issues where run_id=? and stage='APPROVAL' and state='OPEN'",result.runId())).isOne();
        assertThatThrownBy(()->runCommands.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(command.requestKey(),0L,1,"Different request"),OWNER))
                .isInstanceOf(ConflictException.class);
    }

    private void exercisePayrollReport(long period,long employee,String actor) throws Exception {
        String path="/api/payroll/periods/"+period+"/report";
        mvc.perform(get(path).param("purpose","Review")).andExpect(status().isUnauthorized());
        mvc.perform(get(path).param("purpose","Review").with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.view_report");
        var result=payrollReports.report(period,null,null,1,"Review selected only",actor);
        assertThat(result.header().runVersion()).isEqualTo(2);
        assertThat(result.totals().employees()).isOne(); assertThat(result.totals().gross()).isEqualByComparingTo("719000");
        assertThat(result.totals().net()).isEqualByComparingTo("719000"); assertThat(result.employees()).hasSize(1);
        assertThat(result.componentTotals().stream().filter(x->x.direction().equals("EARNING")).map(x->x.amount()).reduce(BigDecimal.ZERO,BigDecimal::add))
                .isEqualByComparingTo(result.totals().gross());
        var after=payrollReports.report(period,employee,employee,1,"Page after employee",actor);
        assertThat(after.employees()).isEmpty(); assertThat(after.totals()).isEqualTo(result.totals());
        mvc.perform(get(path+"/export").param("purpose","Export").param("expectedRunVersion","2").with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"SELF","payroll.export");
        mvc.perform(get(path+"/export").param("purpose","Export").param("expectedRunVersion","2").with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.export");
        mvc.perform(get(path+"/export").param("purpose","Export").param("expectedRunVersion","1").with(user(actor))).andExpect(status().isConflict());
        var exported=mvc.perform(get(path+"/export").param("purpose","Finance handover").param("expectedRunVersion","2").with(user(actor)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray();
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(exported))) {
            assertThat(book.getNumberOfSheets()).isEqualTo(3);
            assertThat(book.getSheet("Summary").getRow(1).getCell(4).getStringCellValue()).isEqualTo("2");
            assertThat(new BigDecimal(book.getSheet("Summary").getRow(1).getCell(10).getStringCellValue())).isEqualByComparingTo("719000");
            assertThat(book.getSheet("Payslips").getLastRowNum()).isOne();
            assertThat(book.getSheet("Components").getLastRowNum()).isEqualTo(3);
        }
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_REPORT_EXPORT'")).isOne();
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",employee);
        mvc.perform(get(path).param("purpose","Hidden page").param("afterEmployeeId",Long.toString(employee)).with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.view_protected");
        mvc.perform(get(path).param("purpose","Authorized historical target").with(user(actor))).andExpect(status().isOk());
        jdbc.execute("create function fail_export_commit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_REPORT_EXPORT' then raise exception 'export audit commit failure'; end if; return null; end $$");
        jdbc.execute("create constraint trigger fail_export_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_export_commit()");
        assertThatThrownBy(()->payrollReports.export(period,null,2,"Must commit audit",actor)).hasStackTraceContaining("export audit commit failure");
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_REPORT_EXPORT'")).isOne();
        jdbc.execute("drop trigger fail_export_commit on audit_logs"); jdbc.execute("drop function fail_export_commit()");
    }

    // Fixture boundary only: production Run creation/transitions remain M02.
    private long calculationFixtureRun(long period,long snapshot) {
        return id("""
                insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,
                    calculation_version,gross_amount,deduction_amount,net_amount)
                values (?,?,1,?,CURRENT_TIMESTAMP,'M01/1',0,0,0) returning id
                """,period,snapshot,ownerId);
    }

    @Test
    void payrollRunHistorySecuresWholePeriodAndPreservesLegacyIdentity() throws Exception {
        long period=openSalaryPeriod();
        long employee=eligibleInputEmployee();
        long snapshot=sealedBonusSnapshot(period,1);
        jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot,period);
        long run=id("""
                insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,
                    calculation_version,gross_amount,deduction_amount,net_amount)
                values (?,?,1,?,current_timestamp,'LEGACY-FIXTURE',17,12,5) returning id
                """,period,snapshot,ownerId);
        jdbc.update("""
                insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date)
                select ?,p.id,?,?,17,12,5,p.payout_target_date from payroll_periods p where p.id=?
                """,run,snapshot,employee,period);
        String path="/api/payroll/periods/"+period+"/runs";
        String actor=member();
        String employeePath = path + "/1/employees/" + employee;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(employeePath).with(user(actor))).andExpect(status().isForbidden());
        for(String permission:List.of("payroll.view_compensation","payroll.view_plan_assignment","payroll.view_input"))
            grant(actor,"ORGANIZATION",permission);
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].workflowVersion").value(0))
                .andExpect(jsonPath("$.items[0].complete").value(false)).andExpect(jsonPath("$.period.currentRunId").doesNotExist());
        mvc.perform(get(path+"/1").with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.employees[0].net").value(5));
        mvc.perform(get(path+"/1").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.blockingIssueCount").doesNotExist());
        mvc.perform(get(employeePath).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employee.net").value(5))
                .andExpect(jsonPath("$.work").doesNotExist())
                .andExpect(jsonPath("$.confirmedDeductions").doesNotExist())
                .andExpect(jsonPath("$.salarySegments").isEmpty());
        mvc.perform(get(path+"?limit=101").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/2").with(user(actor))).andExpect(status().isNotFound());
        assertThatThrownBy(()->jdbc.update("update payroll_runs set workflow_version=1 where id=?",run))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",employee);
        mvc.perform(get(path+"?beforeVersion=1").with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(employeePath).with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.view_protected");
        mvc.perform(get(path+"/1").with(user(actor))).andExpect(status().isOk());
        mvc.perform(get(employeePath).with(user(actor))).andExpect(status().isOk());
    }

    @Test
    void payrollIssueClassificationRetryAndApprovedWarningWaiverCommitAtomically() throws Exception {
        long period=openSalaryPeriod();
        var create=new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Create(UUID.randomUUID(),null,null,
                com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code.REVIEW_NOTE,"Check supporting note",null,"Review note");
        var note=payrollIssues.create(period,create,OWNER);
        assertThat(payrollIssues.create(period,create,OWNER)).isEqualTo(note);
        assertThat(note.stage()).isEqualTo("WARNING");
        assertThat(note.calculationBlocking()).isFalse();
        var payment=payrollIssues.create(period,new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Create(UUID.randomUUID(),null,null,
                com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code.PAYMENT_REVIEW_REQUIRED,"Finance must reconcile",null,"Payment review"),OWNER);
        assertThat(payment.paymentBlocking()).isTrue();
        assertThat(payment.approvalBlocking()).isFalse();
        var noPolicy=new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Resolve(UUID.randomUUID(),"Waive non-material note",payrollDecision(ownerId));
        assertThatThrownBy(()->payrollIssues.resolve(period,note.id(),noPolicy,true,OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->payrollIssues.resolve(period,payment.id(),noPolicy,true,OWNER)).isInstanceOf(ConflictException.class);
        payrollIssues.register(new com.peoplebase.api.payroll.dto.PayrollIssueDtos.PolicyRegister(0,
                LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Ho_Chi_Minh")),null,payrollDecision(ownerId),"Approve non-material warning policy"),OWNER);
        var waived=payrollIssues.resolve(period,note.id(),noPolicy,true,OWNER);
        assertThat(waived.state()).isEqualTo("WAIVED");
        assertThat(payrollIssues.resolve(period,note.id(),noPolicy,true,OWNER)).isEqualTo(waived);
        assertThat(count("select count(*) from payroll_issue_events where issue_id=?",note.id())).isEqualTo(2);
        String issuesPath="/api/payroll/periods/"+period+"/issues";
        mvc.perform(get(issuesPath+"?state=WAIVED&limit=1").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.periodStatus").value("OPEN"))
                .andExpect(jsonPath("$.items[0].id").value(note.id()))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(issuesPath+"?gate=PAYMENT&state=OPEN").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(payment.id()));
        mvc.perform(get(issuesPath+"?gate=APPROVAL").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(issuesPath+"/"+note.id()).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[1].action").value("WAIVE"))
                .andExpect(jsonPath("$.events[1].evidenceAssetId").value(noPolicy.evidenceAssetId()));
        var unrelated=new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Create(UUID.randomUUID(),null,null,
                com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code.REVIEW_NOTE,"Wrong source",99999999L,"Review note");
        assertThatThrownBy(()->payrollIssues.create(period,unrelated,OWNER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(()->jdbc.update("update payroll_issues set details='rewrite' where id=?",note.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var forged=new com.peoplebase.api.payroll.dto.PayrollIssueDtos.Create(UUID.randomUUID(),null,null,
                com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code.NEGATIVE_NET,"Fake negative",null,"Not allowed");
        assertThatThrownBy(()->payrollIssues.create(period,forged,OWNER)).isInstanceOf(BusinessRuleException.class);
        String actor=member();
        String path="/api/payroll/periods/"+period+"/issues";
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","payroll.view");
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].paymentBlocking").value(true));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(json.writeValueAsString(create)))
                .andExpect(status().isForbidden());
    }

    private String calculationReviewer(long period) {
        String actor=member();
        var effectiveFrom=LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Ho_Chi_Minh"));
        long other=salaryPolicy("B",0,effectiveFrom,null,
                id("select work_credit_policy_id from payroll_policies where id=(select policy_id from payroll_periods where id=?)",period),
                id("select overtime_basis_policy_id from payroll_policies where id=(select policy_id from payroll_periods where id=?)",period));
        planAssignments.assign(new PayrollPlanDtos.Assign(id("select employee_id from user_accounts where username=?",actor),
                other,effectiveFrom,null,payrollDecision(ownerId),"Other plan"),OWNER);
        return actor;
    }

    private void grantPayrollApprover(String actor) {
        for(String permission:List.of("payroll.view","payroll.approve","payroll.view_plan_assignment","payroll.view_compensation","payroll.view_input"))
            grant(actor,"ORGANIZATION",permission);
    }

    private long calculationPaidOtRequest(long employee,long schedule,LocalDate date,String reviewer) {
        return calculationPaidOtRequest(employee,schedule,date,reviewer,false,0);
    }
    private long calculationPaidOtRequest(long employee,long schedule,LocalDate date,String reviewer,boolean includeComp,long evidence) {
        var window=new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Window(schedule,
                com.peoplebase.api.overtime.enums.OvertimeDayContext.NORMAL_WORKING_DAY,
                com.peoplebase.api.overtime.enums.OvertimeCompensationType.PAID,LocalTime.of(18,0),LocalTime.of(19,0),
                BigDecimal.valueOf(2));
        var windows=new ArrayList<com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Window>();windows.add(window);
        if(includeComp)windows.add(new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Window(schedule,com.peoplebase.api.overtime.enums.OvertimeDayContext.NORMAL_WORKING_DAY,
                com.peoplebase.api.overtime.enums.OvertimeCompensationType.COMPENSATORY_LEAVE,LocalTime.of(18,0),LocalTime.of(19,0),null));
        calculationOtPolicies.publish(new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Publish(UUID.randomUUID(),null,
                code(),"Calculation OT",LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Ho_Chi_Minh")),null,2,90,3,15,
                new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Limits(240,480,480,600,1200,null,null,null),
                windows,includeComp?List.of(new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Conversion(
                        com.peoplebase.api.overtime.enums.OvertimeDayContext.NORMAL_WORKING_DAY,new BigDecimal("4"),evidence)):List.of(),"Approved OT calculation fixture"),OWNER);
        var draft=calculationOtRequests.save(employee,null,new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Draft(
                UUID.randomUUID(),null,com.peoplebase.api.overtime.enums.OvertimeCompensationType.PAID,"Paid OT fixture",
                List.of(new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Detail(date,LocalTime.of(18,0),LocalTime.of(19,0)))),OWNER);
        var submitted=calculationOtRequests.submit(employee,draft.id(),new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Submit(
                UUID.randomUUID(),draft.version()),OWNER);
        for(String permission:List.of("overtime.approve","overtime.confirm","overtime.post_paid")) grant(reviewer,"ORGANIZATION",permission);
        calculationOtWorkflow.act(employee,draft.id(),new com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Command(
                UUID.randomUUID(),submitted.version(),com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation.APPROVE,"Independent approval"),reviewer);
        return draft.id();
    }

    private void calculationConfirmPaidOt(long employee,long request,String reviewer) {
        long detail=id("select id from overtime_request_details where request_id=?",request);
        long calculated=calculationOt.calculate(employee,request,detail,OWNER).calculationId();
        calculationOtConfirm.act(employee,request,detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(
                UUID.randomUUID(),com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM,0,calculated,
                null,null,null,"Confirm actual OT after evidence review"),reviewer);
        long confirmation=id("select id from overtime_confirmation_versions where detail_id=?",detail);
        calculationOtPosting.act(employee,request,new com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Command(
                UUID.randomUUID(),com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Operation.POST_PAID,List.of(confirmation),
                null,null,"Record paid OT source"),reviewer);
    }

    private String deviceKey() {
        byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","ROLLBACK","RACE"})
    void registeredDevicesAndNetworksRequireAuthorityAndKeepHistory(String mode) throws Exception {
        String person=member();long employee=id("select employee_id from user_accounts where username=?",person);
        String key=deviceKey();var registration=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Browser",key);
        mvc.perform(post("/api/me/attendance/devices").with(user(person)).contentType("application/json").content(json.writeValueAsString(registration))).andExpect(status().isForbidden());
        for(String permission:List.of("attendance.register_device","attendance.view_device","attendance.self_checkin"))grant(person,"SELF",permission);
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_device_commit() returns trigger language plpgsql as $$ begin if NEW.action='ATTENDANCE_DEVICE_REGISTER' then raise exception 'device commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_device_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_device_commit()");
            assertThatThrownBy(()->deviceManagement.register(registration,person)).hasStackTraceContaining("device commit rollback");
            assertThat(count("select count(*) from registered_devices")).isZero();assertThat(count("select count(*) from attendance_device_credentials")).isZero();
            jdbc.execute("drop trigger fail_device_commit on audit_logs");jdbc.execute("drop function fail_device_commit()");
        }
        if(mode.equals("RACE")) try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);
            Callable<com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Device> submit=()->{gate.await(10,TimeUnit.SECONDS);return deviceManagement.register(registration,person);};
            var one=pool.submit(submit);var two=pool.submit(submit);assertThat(one.get(30,TimeUnit.SECONDS)).isEqualTo(two.get(30,TimeUnit.SECONDS));
        }
        var registered=deviceManagement.register(registration,person);assertThat(registered.status()).isEqualTo("PENDING");
        assertThat(deviceManagement.register(registration,person)).isEqualTo(registered);assertThat(registered.proofReady()).isTrue();
        assertThat(jdbc.queryForObject("select payload::text from attendance_device_commands where request_key=?",String.class,registration.requestKey())).doesNotContain(key);
        var activate=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Independent activation");
        assertThatThrownBy(()->deviceManagement.manage(employee,registered.id(),activate,person)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        var active=deviceManagement.manage(employee,registered.id(),activate,OWNER);assertThat(active.status()).isEqualTo("ACTIVE");
        var second=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Replacement",deviceKey()),person);
        var activateSecond=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Cannot bypass replacement");
        assertThatThrownBy(()->deviceManagement.manage(employee,second.id(),activateSecond,OWNER)).isInstanceOf(ConflictException.class);
        var revoke=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.REVOKE,"Compromised device");
        var revoked=deviceManagement.manage(employee,registered.id(),revoke,OWNER);assertThat(revoked.activatedAt()).isEqualTo(active.activatedAt());
        assertThat(deviceManagement.manage(employee,second.id(),activateSecond,OWNER).status()).isEqualTo("ACTIVE");
        var network=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"OFFICE",0,"192.0.2.0/24",clock.instant(),null,asset(ownerId),"Approved test network");
        var configured=deviceManagement.network(network,OWNER);assertThat(deviceManagement.network(network,OWNER)).isEqualTo(configured);
        var next=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"OFFICE",1,"198.51.100.0/24",clock.instant().plusSeconds(60),null,asset(ownerId),"Network revision");
        assertThat(deviceManagement.network(next,OWNER).revision()).isEqualTo(2);
        assertThat(deviceManagement.networks(OWNER).get(1).effectiveTo()).isEqualTo(next.effectiveFrom());
        var closing=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.CloseNetwork(UUID.randomUUID(),2,clock.instant().plusSeconds(120),"Disable network");
        long latestNetwork=deviceManagement.networks(OWNER).getFirst().id();
        assertThat(deviceManagement.closeNetwork(latestNetwork,closing,OWNER).effectiveTo()).isEqualTo(closing.effectiveTo());
        assertThat(deviceManagement.closeNetwork(latestNetwork,closing,OWNER).effectiveTo()).isEqualTo(closing.effectiveTo());
        mvc.perform(get("/api/me/attendance/devices").with(user(person))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("token_hash"))));
        assertThatThrownBy(()->jdbc.update("update attendance_device_credentials set token_hash=repeat('a',64)")).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count("select count(*) from registered_devices where status='ACTIVE'")).isOne();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","NETWORK","REVOKED","ROLLBACK","RACE"})
    void selfCheckinPinsAuthenticatedDeviceNetworkAndServerTime(String mode) throws Exception {
        var f=fixture(true,true,false);String person=account(f.employee());String token=deviceKey();
        grant(person,"SELF","attendance.register_device");grant(person,"SELF","attendance.self_checkin");
        clock.time.set(at(DAY.plusDays(1),8,0,0));
        var device=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Self browser",token),person);
        deviceManagement.manage(f.employee(),device.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Independent first activation"),OWNER);
        deviceManagement.network(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"SELFTEST",0,"192.0.2.0/24",clock.instant(),null,asset(ownerId),"Approved fixture network"),OWNER);
        var input=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id());
        String path="/api/me/attendance/self-logs";
        mvc.perform(post(path).header("X-Attendance-Device-Key",token).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isUnauthorized());
        if(mode.equals("NETWORK")) {
            mvc.perform(post(path).with(user(person)).with(r->{r.setRemoteAddr("203.0.113.5");return r;}).header("X-Forwarded-For","192.0.2.1")
                    .header("X-Attendance-Device-Key",token).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isForbidden());
            assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isZero();return;
        }
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_self_commit() returns trigger language plpgsql as $$ begin if NEW.action='ATTENDANCE_SELF_LOG_RECORDED' then raise exception 'self log commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_self_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_self_commit()");
            var peer=new org.springframework.mock.web.MockHttpServletRequest();peer.setRemoteAddr("192.0.2.1");
            assertThatThrownBy(()->selfCheckin.record(input,token,peer,person)).hasStackTraceContaining("self log commit rollback");
            assertThat(count("select count(*) from attendance_self_log_receipts")).isZero();
            assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isZero();
            jdbc.execute("drop trigger fail_self_commit on audit_logs");jdbc.execute("drop function fail_self_commit()");
        }
        if(mode.equals("RACE"))try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);Callable<com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.SelfLog> submit=()->{
                var peer=new org.springframework.mock.web.MockHttpServletRequest();peer.setRemoteAddr("192.0.2.1");gate.await(10,TimeUnit.SECONDS);return selfCheckin.record(input,token,peer,person);};
            var one=pool.submit(submit);var two=pool.submit(submit);assertThat(one.get(30,TimeUnit.SECONDS)).isEqualTo(two.get(30,TimeUnit.SECONDS));
        }
        var result=mvc.perform(post(path).with(user(person)).with(r->{r.setRemoteAddr("192.0.2.1");return r;}).header("X-Attendance-Device-Key",token)
                .contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("SELF_CHECKIN")).andExpect(jsonPath("$.eventAt").value(clock.instant().toString())).andReturn();
        long log=json.readTree(result.getResponse().getContentAsString()).get("logId").asLong();
        assertThat(jdbc.queryForObject("select peer_fingerprint from attendance_self_log_receipts where log_id=?",String.class,log)).hasSize(64).doesNotContain("192.0.2.1");
        assertThat(jdbc.queryForObject("select payload::text from attendance_device_commands where request_key=?",String.class,input.requestKey())).doesNotContain(token,"192.0.2.1");
        assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isOne();
        if(mode.equals("REVOKED")) {
            clock.time.set(clock.instant().plusSeconds(1));
            deviceManagement.manage(f.employee(),device.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.REVOKE,"Compromised"),OWNER);
            mvc.perform(post(path).with(user(person)).with(r->{r.setRemoteAddr("192.0.2.1");return r;}).header("X-Attendance-Device-Key",token)
                    .contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isForbidden());return;
        }
        mvc.perform(post(path).with(user(person)).with(r->{r.setRemoteAddr("192.0.2.1");return r;}).header("X-Attendance-Device-Key",token)
                .contentType("application/json").content(json.writeValueAsString(input).replace("}",",\"eventAt\":\"2000-01-01T00:00:00Z\"}"))).andExpect(status().isBadRequest());
        assertThatThrownBy(()->jdbc.update("update attendance_logs set event_at=event_at+interval '1 minute' where id=?",log)).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"SELF","MANUAL","MISSING","UNMATCHED","LEAVE","OT","CORRECTED"})
    void selfCheckinIntegratesCalculationPendingAndCorrection(String mode) throws Exception {
        var fixtureDay=mode.equals("OT")?LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1):DAY;
        if(mode.equals("OT"))clock.time.set(at(fixtureDay.minusDays(1),9,0,0));
        var f=fixture(true,!mode.equals("MISSING"),false,fixtureDay);var date=mode.equals("LEAVE")||mode.equals("OT")?fixtureDay:fixtureDay.plusDays(1);String person=account(f.employee()),token=deviceKey();
        Long leave=mode.equals("LEAVE")?approveMorningLeave(f):null;
        grant(person,"SELF","attendance.register_device");grant(person,"SELF","attendance.self_checkin");
        clock.time.set(at(date,8,0,0));
        if(mode.equals("CORRECTED")) {
            clock.time.set(NOW);long replacement=schedule(f.shift());cycle(replacement);clock.time.set(at(date,8,0,0));
            long oldShift=id("select id from scheduled_shifts where employee_id=? and work_date=?",f.employee(),date);
            corrections.correct(f.employee(),new CorrectSourceRequest(date,0,List.of(oldShift),replacement,"Corrected source before SELF intake"),OWNER);
        }
        var device=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Calculation browser",token),person);
        deviceManagement.manage(f.employee(),device.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Independent activation"),OWNER);
        long networkProof=mode.equals("OT")?id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values (?,repeat('a',64),'application/pdf',1,'ATTENDANCE_EVIDENCE',?,?) returning id",code(),ownerId,Timestamp.from(clock.instant())):asset(ownerId);
        deviceManagement.network(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"MATCH",0,"192.0.2.0/24",clock.instant(),null,networkProof,"Fixture decision"),OWNER);
        var peer=new org.springframework.mock.web.MockHttpServletRequest();peer.setRemoteAddr("192.0.2.1");
        if(mode.equals("OT")) {
            long contract=id("insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id) values (?,?,'INDEFINITE_TERM',?,?,?) returning id",code(),f.employee(),fixtureDay,fixtureDay,ownerId);
            jdbc.update("update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=?,version=version+1 where id=?",ownerId,Timestamp.from(clock.instant()),contract);
        }
        Long ot=mode.equals("OT")?calculationPaidOtRequest(f.employee(),f.schedule(),date,member()):null;
        if(mode.equals("UNMATCHED"))clock.time.set(at(date,10,0,0));
        var first=selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id()),token,peer,person);
        assertThat(first.status()).isEqualTo(mode.equals("MISSING")?"PENDING_SOURCE":"PENDING_SHIFT_END");
        assertThat(reader.current(f.employee(),date,date.plusDays(1),OWNER).days().getFirst().lastAttempt().status()).isEqualTo(first.status());
        assertThat(reader.log(f.employee(),first.logId(),0,50,OWNER).raw().workDate()).isEqualTo(date);
        assertThat(reader.log(f.employee(),first.logId(),0,50,OWNER).raw().dateSource()).isEqualTo("PINNED");
        if(mode.equals("MISSING"))policy();
        clock.time.set(at(date,12,0,0));
        if(mode.equals("MANUAL"))manual.create(f.employee(),new CreateManualLogRequest(date,CHECK_OUT,clock.instant(),"Authorized manual counterpart",code(),null),OWNER);
        else assertThat(selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_OUT,device.id()),token,peer,person).status()).isEqualTo("CALCULATED");
        var current=calculations.calculate(f.employee(),new CalculateRequest(date,"Verify integrated sources"),OWNER);
        assertThat(current.sourceType()).isEqualTo(mode.equals("CORRECTED")?"CORRECTED":"BASE");
        assertThat(current.matches()).anyMatch(m->m.logId().equals(first.logId()));
        if(mode.equals("UNMATCHED") || mode.equals("LEAVE")) {
            missingPeriod(f);
            long issue=id("select issue_id from reviewable_attendance_issues where log_id=? and code=?",first.logId(),mode.equals("LEAVE")?"LEAVE_ATTENDANCE_CONFLICT":"UNMATCHED");
            if(leave!=null)assertThat(count("select count(*) from leave_effective_slots where request_id=?",leave)).isOne();
            review(f,issue,OWNER,"ATTENDANCE_CORRECTION","Invalid self punch confirmed").andExpect(status().isOk());
            assertThat(reader.log(f.employee(),first.logId(),0,50,OWNER).excluded()).isTrue();
            assertThat(count("select count(*) from attendance_log_revisions where log_id=?",first.logId())).isZero();
            assertThat(calculations.calculate(f.employee(),new CalculateRequest(date,"Verify exclusion"),OWNER).matches()).anyMatch(m->m.logId().equals(first.logId())&&"EXCLUDED".equals(m.status()));
        } else {
            assertThat(current.results().getFirst().normalWorkingSeconds()).isEqualByComparingTo("14400");
            assertThat(count("select count(*) from attendance_issues where employee_id=? and code='ATTENDANCE_CALCULATION_PENDING' and state='OPEN'",f.employee())).isZero();
            if(mode.equals("MISSING"))assertThat(count("select count(*) from attendance_issues where log_id=? and resolution='SOURCE_RESOLVED'",first.logId())).isOne();
        }
        assertThat(count("select count(*) from attendance_self_calculation_receipts where log_id=?",first.logId())).isOne();
        assertThat(count("select count(*) from attendance_logs where id=? and source='SELF_CHECKIN'",first.logId())).isOne();
        if(ot!=null) {
            clock.time.set(at(date,18,0,0));
            var otIn=selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id()),token,peer,person);
            clock.time.set(at(date,19,0,0));
            selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_OUT,device.id()),token,peer,person);
            long detail=id("select id from overtime_request_details where request_id=?",ot);
            var actual=calculationOt.calculate(f.employee(),ot,detail,OWNER);
            assertThat(actual.exceptionCode()).isNull();assertThat(actual.start()).isEqualTo(at(date,18,0,0));assertThat(actual.end()).isEqualTo(at(date,19,0,0));
            assertThat(count("select count(*) from attendance_logs where id=? and source='SELF_CHECKIN'",otIn.logId())).isOne();
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","WRONG_KEY","CROSS_OWNER","DISABLED","REVOKED_SESSION","KEY_CONFLICT","DUPLICATE","NETWORK_CLOSED","PROTECTED","NO_GRANT","AMBIGUOUS"})
    void selfCheckinEnforcesJwtAndSecurityBoundaries(String mode) throws Exception {
        var f=fixture(true,true,false);String person=account(f.employee()),token=deviceKey();
        grant(person,"SELF","attendance.register_device");if(!mode.equals("NO_GRANT"))grant(person,"SELF","attendance.self_checkin");
        clock.time.set(at(DAY.plusDays(1),8,0,0));
        var device=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"JWT browser",token),person);
        deviceManagement.manage(f.employee(),device.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Independent activation"),OWNER);
        var network=deviceManagement.network(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"JWT",0,"192.0.2.0/24",clock.instant(),null,asset(ownerId),"Approved fixture network"),OWNER);
        if(mode.equals("AMBIGUOUS"))deviceManagement.network(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"OVERLAP",0,"192.0.2.0/24",clock.instant(),null,asset(ownerId),"Conflicting fixture configuration"),OWNER);
        if(mode.equals("CROSS_OWNER")){person=member();grant(person,"SELF","attendance.self_checkin");}
        var actor=deviceAccounts.findByUsernameIgnoreCase(person).orElseThrow();String jwt=deviceJwt.issue(actor).value();
        if(mode.equals("DISABLED"))jdbc.update("update user_accounts set status='DISABLED',token_version=token_version+1 where id=?",actor.getId());
        if(mode.equals("REVOKED_SESSION"))jdbc.update("update user_accounts set token_version=token_version+1 where id=?",actor.getId());
        if(mode.equals("PROTECTED"))jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",f.employee());
        var input=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id());String body=json.writeValueAsString(input),path="/api/me/attendance/self-logs";
        String proof=mode.equals("WRONG_KEY")?deviceKey():token;
        java.util.function.Function<String,org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> command=payload->post(path)
                .header("Authorization","Bearer "+jwt).header("X-Attendance-Device-Key",proof).with(r->{r.setRemoteAddr("192.0.2.1");return r;})
                .contentType("application/json").content(payload);
        int expected=Set.of("DISABLED","REVOKED_SESSION").contains(mode)?401:Set.of("WRONG_KEY","CROSS_OWNER","PROTECTED","NO_GRANT").contains(mode)?403:mode.equals("AMBIGUOUS")?409:200;
        mvc.perform(command.apply(body)).andExpect(status().is(expected));
        if(mode.equals("PROTECTED")) {
            assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isZero();
            grant(person,"SELF","attendance.self_checkin_protected");mvc.perform(command.apply(body)).andExpect(status().isOk());
        }else if(expected!=200){assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isZero();return;}
        if(mode.equals("KEY_CONFLICT"))mvc.perform(command.apply(json.writeValueAsString(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(input.requestKey(),CHECK_OUT,device.id())))).andExpect(status().isConflict());
        if(mode.equals("DUPLICATE"))mvc.perform(command.apply(json.writeValueAsString(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id())))).andExpect(status().isConflict());
        if(mode.equals("NETWORK_CLOSED")) {
            clock.time.set(clock.instant().plusSeconds(1));
            deviceManagement.closeNetwork(network.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.CloseNetwork(UUID.randomUUID(),1,clock.instant(),"Withdraw approved network"),OWNER);
            mvc.perform(command.apply(body)).andExpect(status().isForbidden());
        }
        if(mode.equals("NORMAL")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options(path).header("Origin","http://localhost:5173")
                    .header("Access-Control-Request-Method","POST").header("Access-Control-Request-Headers","authorization,content-type,x-attendance-device-key"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Headers",org.hamcrest.Matchers.containsString("x-attendance-device-key")));
            mvc.perform(post(path).header("Authorization","Bearer "+jwt).header("X-Attendance-Device-Key","invalid")
                    .with(r->{r.setRemoteAddr("192.0.2.1");return r;}).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from attendance_logs where source='SELF_CHECKIN'")).isOne();
        assertThat(jdbc.queryForList("select after_data::text from audit_logs where action='ATTENDANCE_SELF_LOG_RECORDED'",String.class)).allSatisfy(data->assertThat(data).doesNotContain(token,"192.0.2.1"));
    }

    @Test
    void deviceChangeChecksScopedProtectedAuthorityBeforePaging() throws Exception {
        String person=member(),approver=member();long employee=id("select employee_id from user_accounts where username=?",person);
        grant(person,"SELF","attendance.register_device");grant(person,"SELF","attendance.create_device_change");
        var next=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Protected request",deviceKey()),person);
        var draft=deviceChanges.draft(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeDraft(UUID.randomUUID(),next.id(),"New device"),person);
        var sent=deviceChanges.act(draft.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeCommand(UUID.randomUUID(),draft.version(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.SUBMIT,"Submit"),person);
        grant(approver,"SELF","attendance.approve_device_change");
        assertThat(deviceChanges.list(false,null,1,approver)).isEmpty();
        String queue = "/api/attendance/device-change-requests/queue";
        String review = "/api/attendance/device-change-requests/" + sent.id() + "/review";
        mvc.perform(get(queue).with(user(approver))).andExpect(status().isForbidden());
        assertThat(deviceChanges.list(true,null,1,person)).extracting(com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Change::id).containsExactly(sent.id());
        grant(approver,"ORGANIZATION","attendance.approve_device_change");
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",employee);
        assertThat(deviceChanges.list(false,null,1,approver)).isEmpty();
        mvc.perform(get(queue).with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.total").value(0));
        mvc.perform(get(review).with(user(approver))).andExpect(status().isForbidden());
        var approval=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeCommand(UUID.randomUUID(),sent.version(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.APPROVE,"Independent protected approval");
        assertThatThrownBy(()->deviceChanges.act(sent.id(),approval,approver)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        grant(approver,"ORGANIZATION","attendance.approve_device_change_protected");
        assertThat(deviceChanges.list(false,null,1,approver)).hasSize(1);
        mvc.perform(get(queue).param("search","#"+sent.id()).param("status","PENDING").with(user(approver)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requests.total").value(1))
                .andExpect(jsonPath("$.requests.items[0].newDeviceId").value(next.id()));
        mvc.perform(get(review).with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.actions[1]").value("APPROVE"));
        assertThat(deviceChanges.act(sent.id(),approval,approver).status()).isEqualTo("APPROVED");
        mvc.perform(get(review).with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true)).andExpect(jsonPath("$.actions").isEmpty());
        assertThat(count("select count(*) from approval_decisions where request_id=? and protected_permission_id is not null and authority_source='ROLE'",sent.id())).isOne();
        mvc.perform(get("/api/attendance/device-change-requests").param("limit","0").with(user(approver))).andExpect(status().isBadRequest());
    }

    @Test
    void protectedSelfDeviceActionsRequireTheirOwnProtectedPermissions() throws Exception {
        String person=member();long employee=id("select employee_id from user_accounts where username=?",person);
        for(String permission:List.of("attendance.register_device","attendance.view_device","attendance.create_device_change"))grant(person,"SELF",permission);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",employee);
        var input=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Protected self",deviceKey());
        assertThatThrownBy(()->deviceManagement.register(input,person)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        grant(person,"SELF","attendance.register_device_protected");var device=deviceManagement.register(input,person);
        mvc.perform(get("/api/me/attendance/devices").with(user(person))).andExpect(status().isForbidden());
        grant(person,"SELF","attendance.view_device_protected");
        mvc.perform(get("/api/me/attendance/devices").with(user(person))).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(device.id()));
        var draft=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeDraft(UUID.randomUUID(),device.id(),"Own pending change");
        assertThatThrownBy(()->deviceChanges.draft(draft,person)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        grant(person,"SELF","attendance.create_device_change_protected");var created=deviceChanges.draft(draft,person);
        assertThat(deviceChanges.list(true,null,1,person)).hasSize(1);
        assertThat(deviceChanges.detail(created.id(),person).id()).isEqualTo(created.id());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","REJECT","CANCEL","STALE","ROLLBACK","RACE"})
    void deviceChangeUsesOneIndependentApprovalAndAtomicSwap(String mode) throws Exception {
        String person=member();long employee=id("select employee_id from user_accounts where username=?",person);
        grant(person,"SELF","attendance.register_device");grant(person,"SELF","attendance.create_device_change");
        var old=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Old",deviceKey()),person);
        deviceManagement.manage(employee,old.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"First activation"),OWNER);
        var next=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"New",deviceKey()),person);
        clock.time.set(clock.instant().plusSeconds(1));
        var draftInput=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeDraft(UUID.randomUUID(),next.id(),"Replace device");
        var draft=deviceChanges.draft(draftInput,person);assertThat(draft.status()).isEqualTo("DRAFT");assertThat(draft.oldDeviceId()).isEqualTo(old.id());
        assertThat(deviceChanges.draft(draftInput,person)).isEqualTo(draft);
        var submitted=deviceChanges.act(draft.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeCommand(UUID.randomUUID(),draft.version(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.SUBMIT,"Send to authorized approver"),person);
        assertThat(submitted.status()).isEqualTo("PENDING");
        var approve=new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeCommand(UUID.randomUUID(),submitted.version(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.APPROVE,"Approved replacement");
        assertThatThrownBy(()->deviceChanges.act(draft.id(),approve,person)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(count("select count(*) from registered_devices where id=? and status='ACTIVE'",old.id())).isOne();
        if(mode.equals("CANCEL") || mode.equals("REJECT")) {
            boolean cancel=mode.equals("CANCEL");
            var decision=deviceChanges.act(draft.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeCommand(UUID.randomUUID(),submitted.version(),
                    cancel?com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.CANCEL:com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.ChangeAction.REJECT,"Reason for outcome"),cancel?person:OWNER);
            assertThat(decision.status()).isEqualTo(cancel?"CANCELLED":"REJECTED");
            assertThat(count("select count(*) from attendance_device_change_applications")).isZero();return;
        }
        if(mode.equals("STALE")) {
            deviceManagement.manage(employee,old.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.REVOKE,"Compromised while pending"),OWNER);
            assertThatThrownBy(()->deviceChanges.act(draft.id(),approve,OWNER)).isInstanceOf(ConflictException.class);
            assertThat(deviceChanges.detail(draft.id(),person).status()).isEqualTo("PENDING");return;
        }
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_device_swap_commit() returns trigger language plpgsql as $$ begin if NEW.action='DEVICE_CHANGE_APPROVE' then raise exception 'device swap rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_device_swap_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_device_swap_commit()");
            assertThatThrownBy(()->deviceChanges.act(draft.id(),approve,OWNER)).hasStackTraceContaining("device swap rollback");
            assertThat(count("select count(*) from registered_devices where id=? and status='ACTIVE'",old.id())).isOne();
            assertThat(count("select count(*) from registered_devices where id=? and status='PENDING'",next.id())).isOne();
            assertThat(count("select count(*) from approval_decisions where request_id=?",draft.id())).isZero();
            jdbc.execute("drop trigger fail_device_swap_commit on audit_logs");jdbc.execute("drop function fail_device_swap_commit()");
        }
        if(mode.equals("RACE"))try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);Callable<com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Change> act=()->{gate.await(10,TimeUnit.SECONDS);return deviceChanges.act(draft.id(),approve,OWNER);};
            var one=pool.submit(act);var two=pool.submit(act);assertThat(one.get(30,TimeUnit.SECONDS)).isEqualTo(two.get(30,TimeUnit.SECONDS));
        }
        var result=deviceChanges.act(draft.id(),approve,OWNER);assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(deviceChanges.act(draft.id(),approve,OWNER)).isEqualTo(result);
        assertThat(count("select count(*) from registered_devices where employee_id=? and status='ACTIVE' and id=?",employee,next.id())).isOne();
        assertThat(count("select count(*) from registered_devices where id=? and status='REVOKED'",old.id())).isOne();
        assertThat(count("select count(*) from attendance_device_change_applications")).isOne();
        assertThat(count("select count(*) from approval_decisions where request_id=?",draft.id())).isOne();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","ROLLBACK","RACE"})
    void automationQueueIsScopedDurableAndFenced(String mode) throws Exception {
        var f=fixture(true,true,false);String actor=member();UUID key=UUID.randomUUID();
        assertThatThrownBy(()->automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Reconcile",actor)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        grant(actor,"SELF","attendance.calculate");assertThat(automationQueue.claim(1,actor)).isEmpty();
        grant(actor,"ORGANIZATION","attendance.calculate");
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_automation_commit() returns trigger language plpgsql as $$ begin if NEW.action='ATTENDANCE_AUTOMATION_ENQUEUED' then raise exception 'queue commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_automation_commit after insert on audit_logs deferrable initially deferred for each row execute function fail_automation_commit()");
            assertThatThrownBy(()->automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Reconcile",actor)).hasStackTraceContaining("queue commit rollback");
            assertThat(count("select count(*) from attendance_automation_tasks")).isZero();assertThat(count("select count(*) from attendance_automation_commands")).isZero();
            jdbc.execute("drop trigger fail_automation_commit on audit_logs");jdbc.execute("drop function fail_automation_commit()");
        }
        if(mode.equals("RACE"))try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);Callable<List<Long>> enqueue=()->{gate.await(10,TimeUnit.SECONDS);return automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Reconcile",actor);};
            var first=pool.submit(enqueue);var second=pool.submit(enqueue);assertThat(first.get(30,TimeUnit.SECONDS)).isEqualTo(second.get(30,TimeUnit.SECONDS));
        }
        var tasks=automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Reconcile",actor);
        assertThat(automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Reconcile",actor)).isEqualTo(tasks);
        assertThat(count("select count(*) from attendance_automation_tasks")).isOne();
        assertThatThrownBy(()->automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),key,"Other reason",actor)).isInstanceOf(ConflictException.class);
        long otherEmployee=id("select employee_id from user_accounts where username=?",member());
        assertThatThrownBy(()->jdbc.update("update attendance_automation_tasks set employee_id=? where id=?",otherEmployee,tasks.getFirst())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("delete from attendance_automation_tasks where id=?",tasks.getFirst())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        var first=automationQueue.claim(1,actor).getFirst();assertThat(automationQueue.claim(1,actor)).isEmpty();
        clock.time.set(clock.instant().plusSeconds(121));var recovered=automationQueue.claim(1,actor).getFirst();assertThat(recovered.token()).isNotEqualTo(first.token());
        automationQueue.failed(first,"STALE_WORKER",actor);assertThat(count("select count(*) from attendance_automation_attempts")).isZero();
        automationQueue.failed(recovered,"SOURCE_NOT_READY",actor);assertThat(count("select count(*) from attendance_automation_attempts where outcome='FAILED'")).isOne();
        assertThat(automationQueue.claim(1,actor)).isEmpty();clock.time.set(clock.instant().plusSeconds(31));assertThat(automationQueue.claim(1,actor)).hasSize(1);
        assertThatThrownBy(()->jdbc.update("update attendance_automation_attempts set code='rewrite'")).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"ABSENT","MISSING_POLICY","ROLLBACK","PENDING","REPLAY"})
    void automationRunsRealEngineAndRecoversPerDay(String mode) throws Exception {
        var f=fixture(true,!mode.equals("MISSING_POLICY"),false);
        if(mode.equals("PENDING"))clock.time.set(at(DAY,11,0,0));
        automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),UUID.randomUUID(),"Automatic calculation",OWNER);
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_automation_process() returns trigger language plpgsql as $$ begin if NEW.action='ATTENDANCE_AUTOMATION_PROCESSED' then raise exception 'processing commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_automation_process after insert on audit_logs deferrable initially deferred for each row execute function fail_automation_process()");
            assertThat(automation.drain(10,OWNER).failed()).isOne();assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
            assertThat(count("select count(*) from attendance_automation_attempts where outcome='FAILED'")).isOne();
            jdbc.execute("drop trigger fail_automation_process on audit_logs");jdbc.execute("drop function fail_automation_process()");clock.time.set(clock.instant().plusSeconds(31));
        }
        var batch=automation.drain(10,OWNER);
        if(mode.equals("MISSING_POLICY")) {
            assertThat(batch.failed()).isOne();assertThat(count("select count(*) from attendance_calculation_runs")).isZero();policy();clock.time.set(clock.instant().plusSeconds(31));
            assertThat(automation.drain(10,OWNER).calculated()).isOne();
        }else if(mode.equals("PENDING")) {
            assertThat(batch.waiting()).isOne();assertThat(count("select count(*) from attendance_calculation_results")).isZero();endDay();
            assertThat(automation.drain(10,OWNER).calculated()).isOne();
        }else assertThat(batch.calculated()).isOne();
        assertThat(count("select count(*) from current_attendance_calculations where employee_id=?",f.employee())).isOne();
        assertThat(jdbc.queryForObject("select presence from attendance_calculation_results where employee_id=?",String.class,f.employee())).isEqualTo("ABSENT");
        assertThat(automationQueue.status(f.employee(),DAY,DAY.plusDays(1),OWNER).getFirst().state()).isEqualTo("DONE");
        assertThat(automation.scan(DAY,DAY.plusDays(1),OWNER)).isZero();assertThat(automation.drain(10,OWNER).claimed()).isZero();
        if(mode.equals("REPLAY")) {
            long before=count("select count(*) from attendance_calculation_runs");automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),UUID.randomUUID(),"Explicit replay",OWNER);
            assertThat(automation.drain(10,OWNER).calculated()).isOne();assertThat(count("select count(*) from attendance_calculation_runs")).isEqualTo(before);
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"CALCULATE","MISSING","OVERDUE","ROLLBACK","INTERRUPTED"})
    void automationCalculatesOvertimeAndKeepsSoftDeadline(String mode) {
        var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        clock.time.set(at(date.minusDays(1),9,0,0));var f=fixture(true,true,false,date);clock.time.set(at(date,8,0,0));
        long contract=id("insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id) values (?,?,'INDEFINITE_TERM',?,?,?) returning id",code(),f.employee(),date,date,ownerId);
        jdbc.update("update contracts set status='ACTIVE',finalized_by_id=?,finalized_at=?,version=version+1 where id=?",ownerId,Timestamp.from(clock.instant()),contract);
        String reviewer=member();long request=calculationPaidOtRequest(f.employee(),f.schedule(),date,reviewer);
        long detail=id("select id from overtime_request_details where request_id=?",request);
        long period=id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id",date,date,ownerId,f.schedule());
        clock.time.set(at(date,19,0,0));
        for(var event:List.of(new CreateManualLogRequest(date,CHECK_IN,at(date,8,0,0),"Normal in",code(),null),new CreateManualLogRequest(date,CHECK_OUT,at(date,12,0,0),"Normal out",code(),null),new CreateManualLogRequest(date,CHECK_IN,at(date,18,0,0),"OT in",code(),null)))manual.create(f.employee(),event,OWNER);
        if(!mode.equals("MISSING"))manual.create(f.employee(),new CreateManualLogRequest(date,CHECK_OUT,clock.instant(),"OT out",code(),null),OWNER);
        if(mode.equals("OVERDUE"))clock.time.set(at(date,20,31,0));
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_auto_ot() returns trigger language plpgsql as $$ begin if NEW.action='OVERTIME_CALCULATE' then raise exception 'OT commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_auto_ot after insert on audit_logs deferrable initially deferred for each row execute function fail_auto_ot()");
        }
        automationQueue.enqueue(f.employee(),date,date.plusDays(1),UUID.randomUUID(),"Automatic OT source",OWNER);
        if (mode.equals("INTERRUPTED")) {
            // Simulate a stopped worker after attendance commits and before OT starts.
            var claim = automationQueue.claim(1, OWNER).getFirst();
            automationProcessor.process(claim, OWNER);
            assertThat(count("select count(*) from current_attendance_calculations")).isOne();
            assertThat(count("select count(*) from overtime_calculations")).isZero();
            assertThat(automationQueue.claim(1, OWNER)).isEmpty();
            clock.time.set(clock.instant().plusSeconds(121));
            var replacement = automationQueue.claim(1, OWNER).getFirst();
            assertThat(replacement.token()).isNotEqualTo(claim.token());
            automationQueue.finishOvertime(claim, true, OWNER);
            assertThat(automationQueue.status(f.employee(),date,date.plusDays(1),OWNER).getFirst().state()).isEqualTo("RUNNING");
            clock.time.set(clock.instant().plusSeconds(121));
            assertThat(automation.drain(1, OWNER).calculated()).isOne();
            assertThat(automationQueue.status(f.employee(),date,date.plusDays(1),OWNER).getFirst().state()).isEqualTo("DONE");
            assertThat(automation.drain(1, OWNER).claimed()).isZero();
            assertThat(count("select count(*) from overtime_calculations")).isOne();
        } else {
            automation.drain(10,OWNER);
        }
        if(mode.equals("ROLLBACK")) {
            assertThat(count("select count(*) from overtime_calculations")).isZero();assertThat(count("select count(*) from current_attendance_calculations")).isOne();
            assertThat(automationQueue.status(f.employee(),date,date.plusDays(1),OWNER).getFirst().state()).isEqualTo("WAITING");
            jdbc.execute("drop trigger fail_auto_ot on audit_logs");jdbc.execute("drop function fail_auto_ot()");clock.time.set(clock.instant().plusSeconds(31));automation.drain(10,OWNER);
        }
        assertThat(count("select count(*) from overtime_confirmation_versions")).isZero();assertThat(count("select count(*) from overtime_postings")).isZero();
        long calculated=id("select id from overtime_calculations where detail_id=?",detail);
        if(mode.equals("MISSING")) {
            assertThat(jdbc.queryForObject("select exception_code from overtime_calculations where id=?",String.class,calculated)).isEqualTo("MISSING_OR_OUTSIDE");
            assertThat(count("select count(*) from overtime_calculations where calculated_span is null")).isOne();
        }else assertThat(jdbc.queryForObject("select extract(epoch from upper(calculated_span)-lower(calculated_span)) from overtime_calculations where id=?",BigDecimal.class,calculated)).isEqualByComparingTo("3600");
        if(mode.equals("OVERDUE")) {
            assertThat(count("select count(*) from overtime_deadline_events where detail_id=?",detail)).isOne();
            overtimeAutomation.processDay(f.employee(),date,OWNER);assertThat(count("select count(*) from overtime_deadline_events where detail_id=?",detail)).isOne();
            var confirmed=calculationOtConfirm.act(f.employee(),request,detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM,0,calculated,null,null,null,"Late confirmation reviewed"),reviewer);
            assertThat(confirmed.overdue()).isTrue();assertThat(count("select count(*) from overtime_issues where detail_id=? and code='OVERDUE_CONFIRMATION' and resolved_at is null",detail)).isZero();
            long confirmation=id("select id from overtime_confirmation_versions where detail_id=? and version_no=1",detail);
            calculationOtPosting.act(f.employee(),request,new com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Command(UUID.randomUUID(),com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Operation.POST_PAID,List.of(confirmation),null,null,"Authorized paid source after late review"),reviewer);
            for(long issue:jdbc.queryForList("select issue_id from reviewable_attendance_issues where employee_id=? and code='UNMATCHED'",Long.class,f.employee()))
                reviews.review(f.employee(),issue,new ReviewRequest(ReviewAction.MATCHED_TO_OVERTIME,"Evidence belongs to approved and human-confirmed OT"),OWNER);
            clock.time.set(at(date.plusDays(1),0,0,0));periodService.review(period,new StartReview(0L,"Review automatic Attendance and human-confirmed OT"),OWNER);
            var readiness=periodReadiness.read(period,OWNER);assertThat(readiness.ready()).as("%s",readiness).isTrue();
            assertThat(periodService.finalizePeriod(period,new FinalizeRequest(1L,"Publish reconciled source"),OWNER).employeeDayCount()).isOne();
            assertThat(count("select count(*) from overtime_postings where detail_id=? and posting_kind='GRANT'",detail)).isOne();
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"MISSING","STALE","LEAVE","OT","APPLIED"})
    void correctedSourcesPinMissingAndExposeBenefitReconciliation(String mode) {
        var f=fixture(true,true,false);String person=account(f.employee());grant(person,"SELF",MissingAttendanceService.CREATE);
        com.peoplebase.api.attendance.dto.MissingAttendanceDtos.Receipt old=null;
        if(mode.equals("STALE"))old=missing.submitSelf(missingInput(f,8),person);
        if(mode.equals("APPLIED")) {
            missingPeriod(f);old=missing.submitSelf(missingInput(f,8),person);
            assertThat(missingWorkflow.act(old.requestId(),workflowCommand(old,Operation.APPROVE),OWNER).status()).isEqualTo("COMPLETED");
        }
        if(mode.equals("LEAVE"))approveMorningLeave(f);
        if(mode.equals("OT")) {
            clock.time.set(at(DAY,8,0,0));laborContract(f.employee(),DAY,null);calculationPaidOtRequest(f.employee(),f.schedule(),DAY,member());endDay();
        }
        var corrected=readerCorrection(f);
        if(mode.equals("MISSING")) {
            var input=new com.peoplebase.api.attendance.dto.MissingAttendanceDtos.SelfRequest(UUID.randomUUID(),f.base(),CHECK_IN,at(DAY,8,0,0),"Missing on corrected source",corrected.id());
            var receipt=missing.submitSelf(input,person);
            id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id",DAY,DAY.plusDays(6),ownerId,corrected.scheduleId());
            var result=missingWorkflow.act(receipt.requestId(),workflowCommand(receipt,Operation.APPROVE),OWNER);
            assertThat(result.status()).isEqualTo("COMPLETED");
            assertThat(missingQueries.detail(f.employee(),receipt.requestId(),OWNER).sourceType()).isEqualTo("CORRECTED");
            assertThat(missingQueries.detail(f.employee(),receipt.requestId(),OWNER).request().sourceCorrectionId()).isEqualTo(corrected.id());
            assertThat(count("select count(*) from attendance_logs where missing_request_id=? and source='MANUAL'",receipt.requestId())).isOne();
            assertThat(count("select count(*) from current_schedule_source_reconciliations where employee_id=?",f.employee())).isOne();
            assertThat(count("select count(*) from missing_attendance_schedule_sources where request_id=? and source_correction_id=?",receipt.requestId(),corrected.id())).isOne();
            consumerReconciliation.refresh(f.employee(),DAY,OWNER);
        }else if(mode.equals("STALE")) {
            var stale=old;
            assertThatThrownBy(()->missingWorkflow.act(stale.requestId(),workflowCommand(stale,Operation.APPROVE),OWNER)).isInstanceOf(ConflictException.class);
            assertThat(count("select count(*) from attendance_logs")).isZero();
        }else if(mode.equals("APPLIED")) {
            automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),UUID.randomUUID(),"Re-evaluate applied raw history",OWNER);
            assertThat(automation.drain(10,OWNER).calculated()).isOne();
            assertThat(count("select count(*) from current_schedule_source_reconciliations where employee_id=?",f.employee())).isOne();
            assertThat(count("select count(*) from attendance_logs where missing_request_id=?",old.requestId())).isOne();
            assertThat(missingQueries.detail(f.employee(),old.requestId(),OWNER).sourceType()).isEqualTo("BASE");
        }else {
            automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),UUID.randomUUID(),"Review corrected benefits",OWNER);
            assertThat(automation.drain(10,OWNER).failed()).isOne();
            assertThat(count("select count(*) from overtime_confirmation_versions")).isZero();
            if(mode.equals("LEAVE"))assertThat(count("select count(*) from leave_effective_slots where employee_id=?",f.employee())).isOne();
        }
        assertThat(consumerReconciliation.read(f.employee(),DAY,OWNER).sourceType()).isEqualTo("CORRECTED");
        assertThat(count("select count(*) from attendance_schedule_consumer_reviews where correction_id=?",corrected.id())).isPositive();
        if(!Set.of("MISSING","APPLIED").contains(mode))assertThat(count("select count(*) from attendance_schedule_consumer_reviews where correction_id=? and status='REQUIRES_REVIEW'",corrected.id())).isPositive();
    }

    @Test
    void approvedLeaveCorrectionReleasesCorrectedDayWithoutErasingSourceHistory() throws Exception {
        var f=fixture(true,true,false);
        long request=approveMorningLeave(f);
        var corrected=readerCorrection(f);
        clock.time.set(at(DAY.plusDays(2),9,0,0));
        mvc.perform(get("/api/leave/employees/{employee}/requests/{request}/reconciliation",f.employee(),request).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.slots[0].correctionId").value(corrected.id()));
        var moved=leaveCorrections.correct(f.employee(),request,new LeaveRequestDtos.Correction(UUID.randomUUID(),0L,f.base(),
                new LeaveRequestDtos.Detail(DAY.plusDays(1),LeaveRequestDtos.Unit.MORNING_SHIFT),asset(ownerId),"Move leave off corrected source"),OWNER);
        var run=reconciliations.reconcile(f.employee(),DAY,new com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.ReconcileRequest(corrected.id(),"Reconcile after rights correction"),OWNER);
        assertThat(run.id()).isPositive();
        assertThat(count("select scheduled_shift_id from leave_effective_slots where request_id=?",request)).isEqualTo(moved.afterShiftId());
        assertThat(count("select scheduled_shift_id from leave_request_days where request_id=?",request)).isEqualTo(f.base());
        assertThat(count("select count(*) from attendance_schedule_consumer_reviews where correction_id=? and leave_request_id=?",corrected.id(),request)).isOne();
        assertThat(consumerReconciliation.read(f.employee(),DAY,OWNER).consumers()).isEmpty();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","ROLLBACK","RACE"})
    void periodReconciliationQueuesAtomicallyWithFullAuthority(String mode) throws Exception {
        var f=fixture(true,true,false);long period=reviewOneDay(f.schedule());
        var request=new com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReconciliationRequest(UUID.randomUUID(),1L,DAY,DAY.plusDays(1),"Period source reconciliation");
        String actor=member();grant(actor,"SELF","attendance.calculate");
        assertThatThrownBy(()->periodService.reconcile(period,request,actor)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        grant(actor,"ORGANIZATION","attendance.calculate");
        String workspace = "/api/attendance/periods/"+period;
        String preview = workspace+"/reconciliation-preview?from="+DAY+"&to="+DAY.plusDays(1)+"&expectedVersion=";
        mvc.perform(get(preview+"1").with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION",AttendanceReadService.VIEW);
        mvc.perform(get(preview+"0").with(user(actor))).andExpect(status().isConflict());
        mvc.perform(get(preview+"1").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeCount").value(1)).andExpect(jsonPath("$.employeeDayCount").value(1))
                .andExpect(jsonPath("$.schedules[0].id").value(f.schedule()));
        mvc.perform(get(workspace+"/reconciliation-progress").with(user(actor))).andExpect(status().isNoContent());
        assertThat(count("select count(*) from attendance_automation_tasks")).isZero();
        if(mode.equals("ROLLBACK")) {
            jdbc.execute("create function fail_period_reconcile() returns trigger language plpgsql as $$ begin if NEW.action='ATTENDANCE_PERIOD_RECONCILIATION_QUEUED' then raise exception 'period queue commit rollback'; end if; return null; end $$");
            jdbc.execute("create constraint trigger fail_period_reconcile after insert on audit_logs deferrable initially deferred for each row execute function fail_period_reconcile()");
            assertThatThrownBy(()->periodService.reconcile(period,request,actor)).hasStackTraceContaining("period queue commit rollback");
            assertThat(count("select count(*) from attendance_automation_tasks")).isZero();assertThat(count("select count(*) from attendance_period_reconciliation_commands")).isZero();
            jdbc.execute("drop trigger fail_period_reconcile on audit_logs");jdbc.execute("drop function fail_period_reconcile()");
        }
        if(mode.equals("RACE"))try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);Callable<com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReconciliationQueued> command=()->{gate.await(10,TimeUnit.SECONDS);return periodService.reconcile(period,request,actor);};
            var first=pool.submit(command);var second=pool.submit(command);assertThat(first.get(30,TimeUnit.SECONDS)).isEqualTo(second.get(30,TimeUnit.SECONDS));
        }
        var result=periodService.reconcile(period,request,actor);assertThat(result.taskCount()).isOne();assertThat(result.status()).isEqualTo("QUEUED");
        assertThat(periodService.reconcile(period,request,actor)).isEqualTo(result);assertThat(count("select count(*) from attendance_automation_tasks")).isOne();
        mvc.perform(post("/api/attendance/periods/"+period+"/reconcile").with(user(actor)).contentType("application/json").content(json.writeValueAsString(request))).andExpect(status().isOk());
        String progress = workspace+"/reconciliation-progress?requestKey="+request.requestKey();
        mvc.perform(get(progress).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(1)).andExpect(jsonPath("$.done").value(0));
        if(mode.equals("NORMAL")) {
            assertThat(automation.drain(10,OWNER).calculated()).isOne();
            mvc.perform(get(progress).with(user(actor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.ready").value(0)).andExpect(jsonPath("$.done").value(1));
        }
        assertThatThrownBy(()->periodService.reconcile(period,new com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReconciliationRequest(UUID.randomUUID(),0L,DAY,DAY.plusDays(1),"Stale period"),actor)).isInstanceOf(ConflictException.class);
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void automationRespectsFinalizeReopenAndRetainsBothPublishedVersions(SourceType source) {
        var f=fixture(true,true,false);long schedule=f.schedule();if(source==SourceType.CORRECTED)schedule=readerCorrection(f).scheduleId();
        long period=reviewOneDay(schedule);var first=manual.create(f.employee(),input(CHECK_IN,8,0,0),OWNER);manual.create(f.employee(),input(CHECK_OUT,12,0,0),OWNER);
        var sealed=periodService.finalizePeriod(period,new FinalizeRequest(1L,"First published source"),OWNER);
        var oldDays=jdbc.queryForList("select * from attendance_finalized_days where period_version_id=?",sealed.periodVersionId());
        assertThatThrownBy(()->periodService.reconcile(period,new com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReconciliationRequest(UUID.randomUUID(),2L,DAY,DAY.plusDays(1),"Forbidden while finalized"),OWNER)).isInstanceOf(ConflictException.class);
        periodService.reopen(period,new ReopenRequest(2L,"Authorized source revision"),OWNER);
        revisions.edit(f.employee(),first.id(),edit(0,DAY,DAY,8,15,0),OWNER);
        var request=new com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReconciliationRequest(UUID.randomUUID(),3L,DAY,DAY.plusDays(1),"Reconcile reopened source");
        assertThat(periodService.reconcile(period,request,OWNER).taskCount()).isOne();assertThat(automation.drain(10,OWNER).calculated()).isOne();
        periodService.review(period,new StartReview(3L,"Review revised source"),OWNER);
        var second=periodService.finalizePeriod(period,new FinalizeRequest(4L,"Second published source"),OWNER);
        assertThat(second.currentFinalizedVersionNo()).isEqualTo(2);assertThat(second.periodVersionId()).isNotEqualTo(sealed.periodVersionId());
        assertThat(jdbc.queryForList("select * from attendance_finalized_days where period_version_id=?",sealed.periodVersionId())).isEqualTo(oldDays);
        assertThat(periodService.reconcile(period,request,OWNER).status()).isEqualTo("QUEUED");
        assertThat(jdbc.queryForObject("select count(*) from attendance_period_versions where period_id=? and sealed",Long.class,period)).isEqualTo(2);
    }

    @Test
    void automationBackgroundTickCompletesPendingSelfEvidence() throws Exception {
        assertThat(automationContext.getBeansOfType(com.peoplebase.api.attendance.service.AttendanceAutomationJob.class)).isEmpty();
        var f=fixture(true,true,false);var date=DAY.plusDays(1);String person=account(f.employee()),token=deviceKey();
        grant(person,"SELF","attendance.register_device");grant(person,"SELF","attendance.self_checkin");clock.time.set(at(date,8,0,0));
        var device=deviceManagement.register(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Register(UUID.randomUUID(),"Background self",token),person);
        deviceManagement.manage(f.employee(),device.id(),new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Manage(UUID.randomUUID(),com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.DeviceAction.ACTIVATE,"Independent activation"),OWNER);
        deviceManagement.network(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Network(UUID.randomUUID(),"BACKGROUND",0,"192.0.2.0/24",clock.instant(),null,asset(ownerId),"Approved fixture network"),OWNER);
        var peer=new org.springframework.mock.web.MockHttpServletRequest();peer.setRemoteAddr("192.0.2.1");
        selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_IN,device.id()),token,peer,person);
        clock.time.set(at(date,11,59,0));var out=selfCheckin.record(new com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.Checkin(UUID.randomUUID(),CHECK_OUT,device.id()),token,peer,person);
        assertThat(out.status()).isEqualTo("PENDING_SHIFT_END");assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        var raw=jdbc.queryForList("select * from attendance_logs order by id");clock.time.set(at(date,12,1,0));
        assertThatThrownBy(()->new com.peoplebase.api.attendance.service.AttendanceAutomationJob(automation,automationCalendar,clock,"",0)).isInstanceOf(IllegalStateException.class);
        var job=new com.peoplebase.api.attendance.service.AttendanceAutomationJob(automation,automationCalendar,clock,OWNER,1);
        new com.peoplebase.api.attendance.service.AttendanceAutomationJob(automation,automationCalendar,clock,"unassigned-automation@peoplebase.test",1).tick();
        assertThat(count("select count(*) from attendance_automation_tasks")).isZero();
        var completed=new java.util.concurrent.CountDownLatch(1);var scheduler=Executors.newSingleThreadScheduledExecutor();
        var scheduled=scheduler.scheduleWithFixedDelay(()->{job.tick();if(count("select count(*) from current_attendance_calculations where employee_id=? and work_date=?",f.employee(),date)==1)completed.countDown();},0,50,TimeUnit.MILLISECONDS);
        try{assertThat(completed.await(25,TimeUnit.SECONDS)).isTrue();}finally{scheduled.cancel(false);scheduler.shutdown();assertThat(scheduler.awaitTermination(25,TimeUnit.SECONDS)).isTrue();}
        assertThat(jdbc.queryForObject("select normal_working_seconds from attendance_calculation_results where employee_id=? and work_date=?",BigDecimal.class,f.employee(),date)).isEqualByComparingTo("14340");
        assertThat(jdbc.queryForList("select * from attendance_logs order by id")).isEqualTo(raw);
        assertThat(count("select count(*) from attendance_automation_attempts where outcome='CALCULATED'")).isOne();
    }

    @Test
    void automationClaimIdentityAndFairRecoveryProtectNewWork() {
        var f=fixture(true,false,false);automationQueue.enqueue(f.employee(),DAY,DAY.plusDays(1),UUID.randomUUID(),"Missing policy source",OWNER);
        assertThat(automation.drain(1,OWNER).failed()).isOne();clock.time.set(clock.instant().plusSeconds(31));policy();
        automationQueue.enqueue(f.employee(),DAY.plusDays(1),DAY.plusDays(2),UUID.randomUUID(),"Fresh source first",OWNER);
        var claim=automationQueue.claim(1,OWNER).getFirst();assertThat(claim.date()).isEqualTo(DAY.plusDays(1));
        long other=id("select employee_id from user_accounts where username=?",member());
        var forged=new com.peoplebase.api.attendance.service.AttendanceAutomationQueue.Claim(claim.id(),other,claim.date(),claim.sequence(),claim.token(),claim.reason());
        assertThatThrownBy(()->automationProcessor.process(forged,OWNER)).isInstanceOf(ConflictException.class);
        assertThat(automationProcessor.process(claim,OWNER)).isEqualTo("PENDING_SHIFT_END");
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        String tokyo=tx().execute(s->{jdbc.execute("set local time zone 'Asia/Tokyo'");return jdbc.queryForObject("select attendance_automation_source_key(?,?,?)",String.class,f.employee(),DAY,Timestamp.from(clock.instant()));});
        String newYork=tx().execute(s->{jdbc.execute("set local time zone 'America/New_York'");return jdbc.queryForObject("select attendance_automation_source_key(?,?,?)",String.class,f.employee(),DAY,Timestamp.from(clock.instant()));});
        assertThat(tokyo).isEqualTo(newYork);
    }

    @Test
    void automationUpgradePreservesV48ResultsMissingDraftAndGrants() {
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(jdbc.getDataSource()).target("48").load().migrate();seedOrganization();
        var f=fixture(true,true,false);manual.create(f.employee(),input(CHECK_IN,8,0,0),OWNER);
        String sender=account(f.employee());grant(sender,"SELF","attendance.calculate");long senderId=id("select id from user_accounts where username=?",sender);
        tx().executeWithoutResult(s->{
            long request=id("insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason) values (?,'MISSING_ATTENDANCE',?,?,'Legacy missing draft') returning id",code(),senderId,f.employee());
            jdbc.update("insert into missing_attendance_requests(request_id,target_employee_id,scheduled_shift_id,event_type,proposed_event_at,intake_source,received_at) values (?,?,?,'CHECK_OUT',?,'SELF_SERVICE',?)",request,f.employee(),f.base(),Timestamp.from(at(DAY,12,0,0)),Timestamp.from(clock.instant()));
        });
        var missingBefore=jdbc.queryForList("select to_jsonb(m)-'source_correction_id' snapshot from missing_attendance_requests m");
        var logs=jdbc.queryForList("select * from attendance_logs");var runs=jdbc.queryForList("select * from attendance_calculation_runs");var results=jdbc.queryForList("select * from attendance_calculation_results");
        var audit=jdbc.queryForList("select * from audit_logs");var roles=jdbc.queryForList("select * from role_permissions");var levels=jdbc.queryForList("select * from management_level_permissions");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT-48);flyway.validate();assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForList("select to_jsonb(m)-'source_correction_id' snapshot from missing_attendance_requests m")).isEqualTo(missingBefore);
        assertThat(jdbc.queryForList("select * from attendance_logs")).isEqualTo(logs);assertThat(jdbc.queryForList("select * from attendance_calculation_runs")).isEqualTo(runs);
        assertThat(jdbc.queryForList("select * from attendance_calculation_results")).isEqualTo(results);assertThat(jdbc.queryForList("select * from audit_logs")).isEqualTo(audit);
        assertThat(jdbc.queryForList("select * from role_permissions")).isEqualTo(roles);assertThat(jdbc.queryForList("select * from management_level_permissions")).isEqualTo(levels);
        assertThat(count("select count(*) from attendance_automation_tasks")).isZero();assertThat(count("select count(*) from missing_attendance_schedule_sources")).isZero();
    }

    @Test
    void leaveOvertimeUpgradePreservesV49LedgerApprovalsAndSourceReviews() {
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(jdbc.getDataSource()).target("49").load().migrate();
        seedOrganization();
        var f=fixture(true,true,false);
        long leave=approveMorningLeave(f);
        var correction=readerCorrection(f);
        long year=id("insert into leave_entitlements(employee_id,year_start,next_year_start,created_by_id) values (?,?,?,?) returning id",
                f.employee(),DAY.withDayOfYear(1),DAY.withDayOfYear(1).plusYears(1),ownerId);
        jdbc.update("""
                insert into leave_balance_transactions(entitlement_id,entry_no,employee_id,transaction_kind,days,available_before,
                  business_date,actor_id,reason,evidence_asset_id,idempotency_key)
                values (?,1,?,'ADJUSTMENT',2,0,?,?,'Legacy verified balance',?,?)
                """,year,f.employee(),DAY,ownerId,asset(ownerId),code());
        var ledger=jdbc.queryForList("select to_jsonb(l) snapshot from leave_balance_transactions l order by entitlement_id,entry_no");
        var tables=List.of("leave_request_days","leave_current_days","leave_approval_evidence","attendance_schedule_consumer_reviews",
                "schedule_source_corrections","audit_logs","role_permissions","management_level_permissions");
        var before=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(String table:tables) before.put(table,jdbc.queryForList("select * from "+table+" order by 1"));
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT-49); flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForList("select to_jsonb(l)-'correction_key' snapshot from leave_balance_transactions l order by entitlement_id,entry_no")).isEqualTo(ledger);
        for(String table:tables) assertThat(jdbc.queryForList("select * from "+table+" order by 1")).isEqualTo(before.get(table));
        assertThat(count("select count(*) from leave_correction_funding")).isZero();
        assertThat(count("select count(*) from compensatory_reconciliations")).isZero();
        assertThat(count("select count(*) from attendance_schedule_consumer_reviews where correction_id=? and leave_request_id=?",correction.id(),leave)).isOne();
    }

    @Test
    void automationApiUsesCurrentScopedAuthorityAndRejectsClientActorFields() throws Exception {
        var f=fixture(true,true,false);String actor=member();String path="/api/attendance/employees/"+f.employee()+"/automation";
        var body=Map.of("requestKey",UUID.randomUUID(),"from",DAY,"to",DAY.plusDays(1),"reason","Authorized API reconciliation");String content=json.writeValueAsString(body);
        mvc.perform(post(path).contentType("application/json").content(content)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/attendance/automation/process").with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"SELF","attendance.calculate");mvc.perform(post(path).with(user(actor)).contentType("application/json").content(content)).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","attendance.calculate");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(content.replace("}",",\"actorId\":1}"))).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(content)).andExpect(status().isOk());
        mvc.perform(get(path).with(user(actor)).param("from",DAY.toString()).param("to",DAY.plusDays(1).toString())).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","attendance.view");
        mvc.perform(get(path).with(user(actor)).param("from",DAY.toString()).param("to",DAY.plusDays(1).toString())).andExpect(status().isOk()).andExpect(jsonPath("$[0].employeeId").value(f.employee()));
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",f.employee());
        mvc.perform(post("/api/attendance/automation/process").with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.claimed").value(0));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(content)).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION","attendance.calculate_protected");
        mvc.perform(post("/api/attendance/automation/process").with(user(actor)).param("limit","0")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/attendance/automation/process").with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.calculated").value(1)).andExpect(jsonPath("$.overtimeFailed").value(0));
        assertThat(jdbc.queryForObject("select a.username from current_attendance_calculations r join user_accounts a on a.id=r.actor_id where r.employee_id=?",String.class,f.employee())).isEqualTo(actor);
    }

    @Test
    void selfCheckinFoundationPreservesLegacyDeviceNetworkAndGrantsOnUpgrade() {
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(jdbc.getDataSource()).target("47").load().migrate();
        seedOrganization(); String person=member(); long employee=id("select employee_id from user_accounts where username=?",person);
        jdbc.update("""
                insert into registered_devices(employee_id,device_key_hash,status,activated_at,created_by_id)
                values (?,'legacy-unverified-key','ACTIVE',clock_timestamp(),?)
                """,employee,ownerId);
        jdbc.update("""
                insert into allowed_company_networks(code,revision_no,network,effective_from,created_by_id)
                values ('LEGACY',1,'192.0.2.0/24',clock_timestamp(),?)
                """,ownerId);
        var devices=jdbc.queryForList("select id,employee_id,device_key_hash,status,activated_at,revoked_at,created_by_id,created_at from registered_devices");
        var networks=jdbc.queryForList("select * from allowed_company_networks");
        jdbc.update("""
                insert into attendance_logs(employee_id,source,event_type,event_at,device_id,network_id,actor_id,idempotency_key)
                select ?,'SELF_CHECKIN','CHECK_IN',clock_timestamp(),d.id,n.id,a.id,'legacy-self'
                from registered_devices d cross join allowed_company_networks n join user_accounts a on a.employee_id=d.employee_id
                where d.employee_id=?
                """,employee,employee);
        var rawLogs=jdbc.queryForList("select * from attendance_logs");var audit=jdbc.queryForList("select * from audit_logs");
        var grants=jdbc.queryForList("select * from role_permissions"); var levels=jdbc.queryForList("select * from management_level_permissions");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT-47); flyway.validate(); assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForList("select id,employee_id,device_key_hash,status,activated_at,revoked_at,created_by_id,created_at from registered_devices")).isEqualTo(devices);
        assertThat(jdbc.queryForList("select * from allowed_company_networks")).isEqualTo(networks);
        assertThat(jdbc.queryForList("select * from attendance_logs")).isEqualTo(rawLogs);
        assertThat(jdbc.queryForList("select * from audit_logs")).isEqualTo(audit);
        assertThat(jdbc.queryForList("select * from role_permissions")).isEqualTo(grants);
        assertThat(jdbc.queryForList("select * from management_level_permissions")).isEqualTo(levels);
        assertThat(count("select count(*) from attendance_device_credentials")).isZero();
        assertThat(count("select count(*) from attendance_device_commands")).isZero();
        assertThat(count("select count(*) from attendance_self_log_receipts")).isZero();
    }

    @Test
    void payslipUpgradePreservesLegacyPublicationAndDoesNotGrantAccess() {
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(jdbc.getDataSource()).target("46").load().migrate();
        seedOrganization(); long period=openSalaryPeriod(); long employee=eligibleInputEmployee();
        long snapshot=sealedBonusSnapshot(period,1);
        jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot,period);
        long run=id("""
                insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,calculation_version,gross_amount,deduction_amount,net_amount)
                values (?,?,1,?,current_timestamp,'LEGACY-PUBLISHED',17,12,5) returning id
                """,period,snapshot,ownerId);
        long slip=id("""
                insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date)
                select ?,p.id,?,?,17,12,5,p.payout_target_date from payroll_periods p where p.id=? returning id
                """,run,snapshot,employee,period);
        String approver=member(); long role=grant(approver,"ORGANIZATION","payroll.approve");
        long actor=id("select id from user_accounts where username=?",approver); long proof=payrollDecision(actor);
        tx().executeWithoutResult(s->{
            jdbc.update("update payroll_runs set status='IN_REVIEW',reviewed_by_id=?,reviewed_at=clock_timestamp() where id=?",ownerId,run);
            jdbc.update("""
                    update payroll_runs set status='APPROVED',approved_by_id=?,approved_at=clock_timestamp(),
                        approval_role_grant_id=(select id from account_roles where role_id=?),approval_role_id=?,
                        approval_permission_id=(select id from permissions where code='payroll.approve'),approval_scope='ORGANIZATION',approval_evidence_asset_id=? where id=?
                    """,actor,role,role,proof,run);
            jdbc.update("update payroll_periods set status='APPROVED',selected_run_id=? where id=?",run,period);
        });
        jdbc.update("""
                insert into payroll_payslip_publications(payslip_id,run_id,period_id,employee_id,published_by_id,published_at,artifact_asset_id)
                values (?,?,?,?,?,clock_timestamp(),?)
                """,slip,run,period,employee,ownerId,proof);
        var tables=List.of("payroll_periods","payroll_runs","payroll_payslips","payroll_payslip_publications","document_assets","account_roles", "role_permissions","management_level_permissions","audit_logs");
        var before=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(String table:tables) before.put(table,jdbc.queryForList("select * from "+table+" order by 1"));
        assertThat(flyway.migrate().migrationsExecuted).isOne(); flyway.validate(); assertThat(flyway.migrate().migrationsExecuted).isZero();
        for(String table:tables) assertThat(jdbc.queryForList("select * from "+table+" order by 1")).isEqualTo(before.get(table));
        assertThat(count("select count(*) from payroll_payslip_document_events")).isZero();
        assertThat(count("select count(*) from role_permissions rp join permissions p on p.id=rp.permission_id where p.code in ('payroll.view_payslip','payroll.view_report')")).isZero();
        assertThatThrownBy(()->payslipQueries.detail(period,employee,1,"Legacy needs reconciliation",OWNER)).isInstanceOf(ConflictException.class);
        String own=account(employee); grant(own,"SELF","payslip.view_self");
        assertThat(ownPayslips.history(null,20,own).items()).isEmpty();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"44","45"})
    void payrollCalculationUpgradePreservesLegacySnapshotsRunsInputsAndGrants(String baseline) {
        // Only this guard-matched disposable database is cleaned. Legacy data are SQL fixtures.
        Flyway.configure().dataSource(jdbc.getDataSource()).cleanDisabled(false).load().clean();
        var previous=Flyway.configure().dataSource(jdbc.getDataSource()).target(baseline).load();
        previous.migrate();
        seedOrganization();
        long period=openSalaryPeriod();
        long employee=eligibleInputEmployee();
        jdbc.update("""
                insert into payroll_deduction_inputs(period_id,employee_id,version_no,bhxh_amount,bhyt_amount,bhtn_amount,pit_amount,
                    source_note,entered_by_id,entered_at,confirmed_by_id,confirmed_at)
                values (?,?,1,1,2,3,4,'Legacy statement',?,current_timestamp,?,current_timestamp)
                """,period,employee,ownerId,ownerId);
        long snapshot=sealedBonusSnapshot(period,1);
        jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot,period);
        long run=id("""
                insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,
                    calculation_version,gross_amount,deduction_amount,net_amount)
                values (?,?,1,?,CURRENT_TIMESTAMP,'LEGACY-FIXTURE',17,12,5) returning id
                """,period,snapshot,ownerId);
        jdbc.update("""
                insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,
                    net_amount,original_due_date) select ?,p.id,?,?,17,12,5,p.payout_target_date from payroll_periods p where p.id=?
                """,run,snapshot,employee,period);
        var tables=List.of("payroll_periods","payroll_source_snapshots","payroll_runs","payroll_payslips","payroll_deduction_inputs",
                "payroll_policies","work_credit_policies","role_permissions","management_level_permissions","audit_logs");
        var before=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(String table:tables) before.put(table,jdbc.queryForList("select * from "+table));
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT-Integer.parseInt(baseline));
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        for(String table:tables) {
            var old=before.get(table);
            String columns=old.isEmpty()?"*":String.join(",",old.getFirst().keySet());
            assertThat(jdbc.queryForList("select "+columns+" from "+table)).isEqualTo(old);
        }
        assertThat(count("select count(*) from payroll_runs where workflow_version=0 and approval_authority_source is null")).isOne();
        assertThat(count("select count(*) from payroll_run_commands")).isZero();
        assertThat(count("select count(*) from payroll_calculation_receipts")).isZero();
        assertThat(count("select count(*) from payroll_run_work_credits")).isZero();
        assertThatThrownBy(()->calculationEngine.preview(period,1,OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test
    void workCreditStandardMinutesKeepFullPeriodAfterExitAndScheduledHoliday() {
        long period = openSalaryPeriod();
        workCalendar.create(new CreateCalendarDayRequest(LocalDate.of(2031, 2, 3),
                CalendarDayType.PUBLIC_HOLIDAY, "Holiday", "Approved"), OWNER);
        var f = fixture(false, false, false);
        approveExit(f.employee(), LocalDate.of(2031, 2, 10));
        String actor = member();
        assertThatThrownBy(() -> standardWork.calculate(actor, period, f.employee()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> payableWork.preview(actor, period, f.employee()))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        var summary = standardWork.calculate(actor, period, f.employee()).summary();
        assertThat(summary.blockers()).isEmpty();
        assertThat(summary.standardMinutes()).isEqualTo(24 * 240);
        assertThat(summary.days()).hasSize(28);
        assertThat(summary.days().get(1).minutes()).isZero();
        assertThat(summary.days().get(2).source().calendarType()).isEqualTo("PUBLIC_HOLIDAY");
        assertThat(summary.days().get(2).minutes()).isEqualTo(240);
        assertThat(summary.days().getLast().minutes()).isEqualTo(240);
        assertThat(count("select count(*) from scheduled_shifts")).isZero();
    }

    @Test
    void workCreditScheduleResolvesCalendarRevisionsAndOffDaysWithoutGeneratingShifts() {
        long period = openSalaryPeriod();
        var monday = LocalDate.of(2031, 2, 3);
        var holiday = workCalendar.create(new CreateCalendarDayRequest(monday, CalendarDayType.PUBLIC_HOLIDAY,
                "Holiday", "Approved"), OWNER);
        calendarAdjustments.adjust(holiday.id(), new AdjustCalendarDayRequest(0, true,
                CalendarDayType.COMPANY_DAY_OFF, "Company day", "Revised"), OWNER);
        var removed = workCalendar.create(new CreateCalendarDayRequest(monday.plusDays(1),
                CalendarDayType.PUBLIC_HOLIDAY, "Old", "Approved"), OWNER);
        calendarAdjustments.adjust(removed.id(), new AdjustCalendarDayRequest(0, false,
                CalendarDayType.PUBLIC_HOLIDAY, "Old", "Cancelled"), OWNER);
        var f = fixture(false, false, false);
        String actor = member();
        assertThatThrownBy(() -> creditSchedules.resolve(actor, period, f.employee()))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        var days = creditSchedules.resolve(actor, period, f.employee());
        assertThat(days).hasSize(28).allSatisfy(d -> {
            assertThat(d.blockers()).isEmpty();
            assertThat(d.scheduleId()).isEqualTo(f.schedule());
            assertThat(d.inclusionId()).isNotNull();
            assertThat(d.settingsId()).isNotNull();
            assertThat(d.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        });
        assertThat(days.get(1).pattern()).isEqualTo(Pattern.OFF);
        assertThat(days.get(1).slots()).isEmpty();
        var day = days.get(2);
        assertThat(day.date()).isEqualTo(monday);
        assertThat(day.calendarId()).isEqualTo(holiday.id());
        assertThat(day.calendarType()).isEqualTo("COMPANY_DAY_OFF");
        assertThat(day.calendarRevision()).isOne();
        assertThat(day.pattern()).isEqualTo(Pattern.SCHEDULED);
        var slot = day.slots().getFirst();
        assertThat(slot.shiftId()).isEqualTo(f.shift());
        assertThat(slot.revisionId()).isNotNull();
        assertThat(slot.start()).isEqualTo(LocalTime.of(8, 0));
        assertThat(slot.end()).isEqualTo(LocalTime.NOON);
        assertThat(slot.scheduledShiftId()).isNull();
        assertThat(days.get(3).calendarId()).isNull();
        assertThat(days.get(3).calendarType()).isNull();
        assertThat(days.get(3).calendarRevision()).isOne();
        assertThat(count("select count(*) from scheduled_shifts")).isZero();
    }

    @Test
    void workCreditSchedulePreservesGapsAndReplacesTheWholeCorrectedDay() {
        long period = januaryCreditPeriod();
        var f = fixture(true, true, false);
        var original = creditSchedules.resolve(OWNER, period, f.employee());
        assertThat(original).hasSize(31);
        var summary = standardWork.calculate(OWNER, period, f.employee()).summary();
        assertThat(summary.standardMinutes()).isNull();
        assertThat(summary.blockers()).containsExactly("PAYROLL_CALCULATION_BLOCKING");
        assertThat(summary.days().getFirst().minutes()).isNull();
        assertThat(summary.days().getFirst().blockers()).contains("ASSIGNMENT_MISSING");
        assertThat(original.subList(0, 5)).allSatisfy(d -> {
            assertThat(d.pattern()).isEqualTo(Pattern.UNRESOLVED);
            assertThat(d.blockers()).contains("ASSIGNMENT_MISSING");
        });
        assertThat(original.get(5).date()).isEqualTo(DAY);
        assertThat(original.get(5).slots().getFirst().scheduledShiftId()).isEqualTo(f.base());
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var correction = readerCorrection(f);
        var before = readerCounts();
        var days = creditSchedules.resolve(OWNER, period, f.employee());
        var corrected = days.get(5);
        assertThat(corrected.correctionId()).isEqualTo(correction.id());
        assertThat(corrected.correctionRevision()).isOne();
        assertThat(corrected.scheduleId()).isNotEqualTo(f.schedule());
        assertThat(corrected.slots()).hasSize(1);
        assertThat(corrected.slots().getFirst().scheduledShiftId()).isNull();
        assertThat(corrected.slots().getFirst().revisionId()).isEqualTo(original.get(5).slots().getFirst().revisionId());
        assertThat(corrected.blockers()).contains("PENDING_SOURCE_RECONCILIATION");
        assertThat(days.get(6)).isEqualTo(original.get(6));
        assertThat(readerCounts()).isEqualTo(before);
    }

    @Test
    void workCreditFoundationPinsPolicyAndSeparatesDecisionFromView() {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        grant(actor, "ORGANIZATION", "payroll.manage_work_credit_policy");
        grant(actor, "SELF", WorkCreditFoundation.RESOLVE);
        assertThatThrownBy(() -> tx().execute(s -> credits.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        var original = tx().execute(s -> credits.view(actor, period, employee));
        workCredit.register(new Register(1, DAY.plusDays(1), null, payrollDecision(ownerId), "New"), OWNER);
        assertThat(original.policy().workCreditVersion()).isOne();
        assertThatThrownBy(() -> tx().execute(s -> credits.lockDecision(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", WorkCreditFoundation.RESOLVE);
        var proof = tx().execute(s -> credits.lockDecision(actor, period, employee));
        assertThat(proof.policy()).isEqualTo(original.policy());
        assertThat(proof.authority().grant().roleId()).isEqualTo(role);
        assertThatThrownBy(() -> tx().execute(s -> credits.lockDecision(actor, period, self)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> credits.auditDecision(actor, proof, 999999)))
                .isInstanceOf(AccessDeniedException.class);
        prepareSalarySnapshot(period);
        assertThatThrownBy(() -> tx().execute(s -> credits.lockDecision(actor, period, employee)))
                .isInstanceOf(ConflictException.class);
        assertThat(tx().execute(s -> credits.view(actor, period, employee)).policy()).isEqualTo(original.policy());
    }

    @Test
    void workCreditFoundationProtectsInteriorDatesAndRejectsUnverifiedPolicyEvidence() throws Exception {
        long period = openSalaryPeriod();
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var mid = LocalDate.of(2031, 2, 12);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", mid, employee);
        placement(employee, "CEO", null, null, mid, mid.plusDays(1));
        placement(employee, "EMPLOYEE", departmentId, teamId, mid.plusDays(1), null);
        String actor = member();
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        grant(actor, "ORGANIZATION", WorkCreditFoundation.RESOLVE);
        grant(actor, "ORGANIZATION", "payroll.view_payslip");
        String history = publishedHistoryPath(period, employee);
        mvc.perform(get(history).with(user(actor)).param("purpose", "Protected historical period"))
                .andExpect(status().isForbidden());
        assertThatThrownBy(() -> tx().execute(s -> credits.view(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> payrollReadiness.read(period, actor)).isInstanceOf(AccessDeniedException.class);
        String path = "/api/payroll/periods/" + period + "/employees/" + employee + "/work-credit";
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(path + "-decisions").with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(salaryPreviewPath(period, employee)).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW);
        mvc.perform(get(salaryPreviewPath(period, employee)).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(allowancePreviewPath(period, employee, AllowanceCode.PHONE_ALLOWANCE)).with(user(actor)))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", CompensationFoundation.VIEW_PROTECTED);
        mvc.perform(get(history).with(user(actor)).param("purpose", "Protected historical period"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(28));
        mvc.perform(get(salaryPreviewPath(period, employee)).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").doesNotExist())
                .andExpect(jsonPath("$.segments").isEmpty());
        mvc.perform(get(path + "-decisions").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        assertThat(payrollReadiness.read(period, actor).workCreditComplete()).isFalse();
        assertThat(tx().execute(s -> credits.view(actor, period, employee)).authority().protectedGrant()).isNotNull();
        assertThatThrownBy(() -> tx().execute(s -> credits.lockDecision(actor, period, employee)))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", CompensationFoundation.UPDATE_PROTECTED);
        assertThat(tx().execute(s -> credits.lockDecision(actor, period, employee)).authority().protectedGrant()).isNotNull();
        long invalid = id("""
                insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at)
                values (2,daterange(?,null,'[)'),?,?,current_timestamp) returning id
                """, DAY, asset(ownerId), ownerId);
        long policy = salaryPolicy("B", 0, DAY, null, invalid, id("select id from overtime_basis_policies"));
        long bad = salaryPeriods.create(new Create("BAD", "2031-02", policy, mid.plusMonths(1), "Legacy"), OWNER).id();
        assertThatThrownBy(() -> tx().execute(s -> credits.view(OWNER, bad, employee)))
                .isInstanceOf(ConflictException.class);
        var invalidPolicy = payrollReadiness.read(bad, OWNER);
        assertThat(invalidPolicy.blockers()).contains("INVALID_WORK_CREDIT_POLICY");
        assertThat(invalidPolicy.workCreditComplete()).isFalse();
        assertThat(invalidPolicy.workCreditPreviews()).isNotEmpty().allSatisfy(p -> {
            assertThat(p.payableMinutes()).isNull();
            assertThat(p.workCreditPolicyId()).isNull();
        });
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void workCreditDecisionRequiresExactAcceptedSourceAndSerializesRevisions(SourceType source) throws Exception {
        long period = januaryCreditPeriod();
        var f = fixture(true, true, false);
        long employee = f.employee();
        long schedule = f.schedule();
        if (source == SourceType.CORRECTED) {
            var correction = readerCorrection(f);
            schedule = id("select schedule_id from schedule_source_corrections where id=?", correction.id());
        }
        long attendance = reviewOneDay(schedule);
        manual.create(employee, input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where employee_id=? and state='OPEN' and code='INCOMPLETE'", employee);
        reviews.review(employee, issue, new ReviewRequest(ReviewAction.ACCEPT_AS_INCOMPLETE, "Evidence"), OWNER);
        var sealed = periodService.finalizePeriod(attendance, new FinalizeRequest(1L, "Finalize"), OWNER);
        var shift = creditSources.read(OWNER, period, employee).days().get(5).shifts().getFirst();
        var type = WorkCreditDecisionDtos.Source.valueOf(source.name());
        long result = shift.attendance().resultId();
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long asset = payrollDecision(account);
        var first = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result, issue, 0, 0, asset, "  Accepted zero  ");
        String path = "/api/payroll/periods/" + period + "/employees/" + employee + "/work-credit-decisions";
        String query = "/api/payroll/periods/" + period + "/employees/" + employee + "/work-credit";
        mvc.perform(get(query)).andExpect(status().isUnauthorized());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(query).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        String body = json.writeValueAsString(first);
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", WorkCreditFoundation.VIEW);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", WorkCreditFoundation.RESOLVE);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        laborContract(employee, DAY, null);
        long policy = id("select policy_id from payroll_periods where id=?", period);
        planAssignments.assign(new PayrollPlanDtos.Assign(employee, policy, DAY, null, payrollDecision(ownerId), "Plan"), OWNER);
        var wrong = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result + 1, issue, 0, 60, asset, "Wrong result");
        assertThatThrownBy(() -> creditDecisions.resolve(period, employee, wrong, actor)).isInstanceOf(ConflictException.class);
        var foreign = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result, issue, 0, 60, payrollDecision(ownerId), "Wrong owner");
        assertThatThrownBy(() -> creditDecisions.resolve(period, employee, foreign, actor)).isInstanceOf(BusinessRuleException.class);
        var over = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result, issue, 0, 241, asset, "Over limit");
        assertThatThrownBy(() -> creditDecisions.resolve(period, employee, over, actor)).isInstanceOf(BusinessRuleException.class);
        tx().executeWithoutResult(s -> {
            creditDecisions.resolve(period, employee, first, actor);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from payroll_work_credit_decisions")).isZero();
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_WORK_CREDIT_RESOLVE'")).isZero();
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        var resolved = creditSources.read(actor, period, employee).days().get(5);
        assertThat(payrollReadiness.read(period, OWNER).blockers()).doesNotContain("WORK_CREDIT_DECISION_REQUIRED");
        assertThat(resolved.blockers()).isEmpty();
        assertThat(resolved.shifts().getFirst().decision().minutes()).isZero();
        var preview = payableWork.preview(actor, period, employee);
        assertThat(preview.days().get(5).minutes()).isZero();
        assertThat(preview.days().get(5).credits().getFirst().reason()).isEqualTo("ACCEPTED_INCOMPLETE");
        assertThat(preview.payableMinutes()).isNull();
        assertThat(preview.blockers()).contains("PAYROLL_CALCULATION_BLOCKING");
        var next = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result, issue, 1, 240, asset, "Updated evidence");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var waiting = tx().execute(s -> {
                assertThat(creditDecisions.resolve(period, employee, next, actor).revision()).isEqualTo(2);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> creditDecisions.resolve(period, employee, next, actor)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(creditSources.read(actor, period, employee).days().get(5).shifts().getFirst()
                .decision().minutes()).isEqualTo(240);
        assertThat(count("select count(*) from payroll_work_credit_decisions")).isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_WORK_CREDIT_RESOLVE'")).isEqualTo(2);
        periodService.reopen(attendance, new ReopenRequest(2L, "Recheck"), OWNER);
        var stale = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, sealed.periodVersionId(),
                result, issue, 2, 90, asset, "Old source");
        assertThatThrownBy(() -> creditDecisions.resolve(period, employee, stale, actor)).isInstanceOf(ConflictException.class);
        assertThat(creditSources.read(actor, period, employee).days().get(5).shifts()).isEmpty();
        periodService.review(attendance, new StartReview(3L, "Verify again"), OWNER);
        var revised = periodService.finalizePeriod(attendance, new FinalizeRequest(4L, "Republish"), OWNER);
        var published = creditSources.read(actor, period, employee).days().get(5);
        assertThat(published.blockers()).containsExactly("WORK_CREDIT_DECISION_REQUIRED");
        assertThat(payrollReadiness.read(period, OWNER).blockers()).contains("WORK_CREDIT_DECISION_REQUIRED");
        assertThat(published.shifts().getFirst().decision()).isNull();
        assertThat(published.shifts().getFirst().lastRevision()).isEqualTo(2);
        mvc.perform(get(query).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.days[5].attendanceVersionId").value(revised.periodVersionId()))
                .andExpect(jsonPath("$.days[5].shifts[0].lastRevision").value(2))
                .andExpect(jsonPath("$.days[5].shifts[0].decisionId").doesNotExist());
        assertThatThrownBy(() -> creditDecisions.resolve(period, employee, stale, actor)).isInstanceOf(ConflictException.class);
        var current = new WorkCreditDecisionDtos.Resolve(DAY, shift.slot(), type, revised.periodVersionId(),
                result, issue, 2, 90, asset, "New version");
        var recorded = creditDecisions.resolve(period, employee, current, actor);
        assertThat(recorded.revision()).isEqualTo(3);
        var detail = mvc.perform(get(query).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(31))
                .andExpect(jsonPath("$.days[5].sourceType").value(type.name()))
                .andExpect(jsonPath("$.days[5].shifts[0].attendanceResultId").value(result))
                .andExpect(jsonPath("$.days[5].shifts[0].acceptedIssueId").value(issue))
                .andExpect(jsonPath("$.days[5].shifts[0].decisionId").value(recorded.id()))
                .andExpect(jsonPath("$.days[5].shifts[0].payableMinutes").value(90))
                .andExpect(jsonPath("$.days[5].shifts[0].reasonCode").value("ACCEPTED_INCOMPLETE")).andReturn();
        assertThat(detail.getResponse().getContentAsString()).doesNotContain("checkIn", "checkOut", "New version", "evidenceAssetId");
        mvc.perform(get(path).with(user(actor)).param("workDate", DAY.toString()).param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nextBeforeId").value(recorded.id()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reason").value("New version"))
                .andExpect(jsonPath("$.items[0].decidedById").value(account));
        mvc.perform(get(path).with(user(actor)).param("beforeId", Long.toString(recorded.id())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].revision").value(2))
                .andExpect(jsonPath("$.items[1].attendanceVersionId").value(sealed.periodVersionId()))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(path).with(user(actor)).param("workDate", DAY.plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path).with(user(actor)).param("limit", "101")).andExpect(status().isBadRequest());
        mvc.perform(get(path).with(user(actor)).param("beforeId", "0")).andExpect(status().isBadRequest());
        mvc.perform(get(path).with(user(actor)).param("workDate", DAY.plusMonths(1).toString()))
                .andExpect(status().isBadRequest());
        assertThat(payrollReadiness.read(period, OWNER).blockers()).doesNotContain("WORK_CREDIT_DECISION_REQUIRED");
        assertThat(payableWork.preview(actor, period, employee).days().get(5).minutes()).isEqualTo(90);
        assertThat(hourlyBasis.preview(OWNER, period, employee).blockers()).contains("OT_ACTUAL_HOURS_UNRESOLVED");
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
    }

    @Test
    void workCreditFoundationBindsImmutableDecisionAndAuditToSealedAttendance() {
        var from = DAY.withDayOfMonth(1);
        long work = workCredit.register(new Register(0, from, null, payrollDecision(ownerId), "Work"), OWNER).id();
        long policy = salaryPolicy("JAN", 0, from, null, work, registerBasis(from, null));
        long period = salaryPeriods.create(new Create("JAN", "2031-01", policy, from.plusMonths(1), "Open"), OWNER).id();
        var f = fixture(true, true, false);
        long attendance = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY, ownerId, f.schedule());
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where employee_id=? and state='OPEN'", f.employee());
        periodService.review(attendance, new StartReview(0L, "Review"), OWNER);
        reviews.review(f.employee(), issue, new ReviewRequest(ReviewAction.ACCEPT_AS_INCOMPLETE, "Evidence"), OWNER);
        var sealed = periodService.finalizePeriod(attendance, new FinalizeRequest(1L, "Finalize"), OWNER);
        var source = creditSources.read(OWNER, period, f.employee()).days().get(5);
        assertThat(source.blockers()).containsExactly("WORK_CREDIT_DECISION_REQUIRED");
        assertThat(source.shifts().getFirst().attendance().acceptedIssueId()).isEqualTo(issue);
        long evidence = payrollDecision(ownerId);
        String insert = """
                insert into payroll_work_credit_decisions(period_id,policy_id,employee_id,work_date,slot,
                    source_type,attendance_version_id,attendance_result_id,accepted_issue_id,revision_no,
                    payable_minutes,evidence_asset_id,reason,decided_by_id,decided_at)
                select ?,?,r.employee_id,r.work_date,r.slot,'BASE',?,r.id,i.id,1,
                       30,?,'Credit evidence',?,current_timestamp
                from attendance_issues i join attendance_calculation_results r on r.id=i.calculation_result_id
                where i.id=? returning id
                """;
        assertThatThrownBy(() -> id(insert, period, policy, 999999L, evidence, ownerId, issue))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> id(insert.replace("'BASE'", "'CORRECTED'"), period, policy,
                sealed.periodVersionId(), evidence, ownerId, issue))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        long decision = tx().execute(s -> {
            var proof = credits.lockDecision(OWNER, period, f.employee());
            long key = id(insert, period, policy, sealed.periodVersionId(), evidence, ownerId, issue);
            credits.auditDecision(OWNER, proof, key);
            return key;
        });
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_WORK_CREDIT_RESOLVE' and entity_id=?
                and after_data->'values'->>'acceptedIssueId'=? and after_data->'values'->>'workCreditPolicyId'=?
                """, decision, Long.toString(issue), Long.toString(work))).isOne();
        assertThatThrownBy(() -> jdbc.update("delete from payroll_work_credit_decisions where id=?", decision))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count("select count(*) from payroll_work_credit_results")).isZero();
        assertThat(count("select count(*) from payroll_source_snapshots")).isZero();
    }

    @Test
    void workCreditApiSeparatesReadAndRegistrationAndPinsEvidence() throws Exception {
        String path = "/api/payroll/work-credit-policies";
        String actor = member();
        long account = id("select id from user_accounts where username=?", actor);
        long decision = payrollDecision(account);
        var request = new Register(0, DAY, DAY.plusMonths(1), decision, "  Approved  ");
        String body = json.writeValueAsString(request);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        grant(actor, "ORGANIZATION", Command.MANAGE_POLICY.permission);
        grant(actor, "SELF", Command.MANAGE_WORK_CREDIT_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Command.MANAGE_WORK_CREDIT_POLICY.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.approvedById").value(account))
                .andExpect(jsonPath("$.decisionAssetId").value(decision)).andExpect(jsonPath("$.versionNo").value(1));
        long policy = id("select id from work_credit_policies");
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", "payroll.view");
        mvc.perform(get(path + "/" + policy).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveFrom").value(DAY.toString()));
        mvc.perform(get(path + "/999999").with(user(actor))).andExpect(status().isNotFound());
        mvc.perform(get(path).with(user(actor)).param("effectiveOn", DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(policy));
        mvc.perform(get(path).with(user(actor)).param("effectiveOn", DAY.plusMonths(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_MANAGE_WORK_CREDIT_POLICY'
                and entity_id=? and actor_id=? and reason='Approved' and after_data->'values'->>'decisionAssetId'=?
                """, policy, account, Long.toString(decision))).isOne();
    }

    @Test
    void workCreditRejectsInvalidEvidenceDatesAndForgedApproval() throws Exception {
        long asset = payrollDecision(ownerId);
        long other = id("select id from user_accounts where username=?", member());
        for (var request : List.of(new Register(0, DAY, DAY, asset, "Empty"),
                new Register(0, LocalDate.of(2020, 1, 1), null, asset, "Past"),
                new Register(0, DAY, null, asset(ownerId), "Wrong classification"),
                new Register(0, DAY, null, payrollDecision(other), "Wrong uploader"),
                new Register(0, DAY, null, 999999L, "Missing")))
            assertThatThrownBy(() -> workCredit.register(request, OWNER)).isInstanceOf(BusinessRuleException.class);
        String path = "/api/payroll/work-credit-policies";
        String body = json.writeValueAsString(new Register(0, DAY, null, asset, "Evidence"));
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json")
                .content(body.replace("{", "{\"approvedById\":1,"))).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from work_credit_policies")).isZero();
    }

    @Test
    void workCreditRollsBackAndSerializesCompetingVersions() throws Exception {
        long asset = payrollDecision(ownerId);
        var first = new Register(0, DAY, null, asset, "First");
        tx().executeWithoutResult(s -> {
            workCredit.register(first, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from work_credit_policies")).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='WorkCreditPolicy'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var next = new Register(0, DAY.plusMonths(1), null, payrollDecision(ownerId), "Competing");
            var waiting = tx().execute(s -> {
                workCredit.register(first, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var retry = pool.submit(() -> catchThrowable(() -> workCredit.register(next, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return retry;
            });
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThatThrownBy(() -> workCredit.register(new Register(1, DAY, null, asset, "Duplicate"), OWNER))
                .isInstanceOf(ConflictException.class);
        var original = workCredit.list(null, OWNER).getFirst();
        var second = workCredit.register(new Register(1, DAY.plusMonths(1), null, payrollDecision(ownerId), "Next"), OWNER);
        assertThat(workCredit.list(DAY.plusMonths(1), OWNER)).containsExactly(second, original);
        assertThat(workCredit.detail(original.id(), OWNER)).isEqualTo(original);
        assertThatThrownBy(() -> jdbc.update("delete from work_credit_policies where id=?", original.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void payrollFoundationRequiresOneOrganizationRoleAndAuditsExactGrant() {
        String actor = member();
        var command = Command.MANAGE_POLICY;
        grant(actor, "SELF", command.permission);
        grant(actor, "ORGANIZATION", Command.CREATE_PERIOD.permission);
        // V3 allows ORGANIZATION on a management level only for CEO.
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null
                where employee_id=(select employee_id from user_accounts where username=?)
                """, actor);
        jdbc.update("""
                insert into management_level_permissions(management_level,permission_id,scope)
                select 'CEO',id,'ORGANIZATION' from permissions where code=?
                """, command.permission);
        assertThatThrownBy(() -> tx().execute(s -> payroll.lockCommand(actor, command)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", command.permission);
        tx().executeWithoutResult(s -> {
            var authority = payroll.lockCommand(actor, command);
            assertThat(authority.grant().roleId()).isEqualTo(role);
            payroll.audit(authority, 101, " Fixture ", Map.of(), Map.of("version", "1"));
        });
        assertThat(count("""
                select count(*) from audit_logs where action='PAYROLL_MANAGE_POLICY' and actor_username=?
                and entity_type='PayrollPolicy' and entity_id=101 and reason='Fixture'
                and after_data->'values'->>'permission'=? and after_data->'values'->>'version'='1'
                """, actor, command.permission)).isOne();
        assertThatThrownBy(() -> tx().execute(s -> payroll.lockCommand(actor, Command.MANAGE_PERIOD)))
                .isInstanceOf(AccessDeniedException.class);
        for (var action : Command.values()) {
            var owner = tx().execute(s -> payroll.lockCommand(OWNER, action));
            assertThat(owner.grant().source()).isEqualTo("SYSTEM_OWNER");
        }
    }

    @Test
    void payrollFoundationRechecksRoleAndRollsBackAudit() {
        String actor = member();
        var command = Command.CREATE_PERIOD;
        long role = grant(actor, "ORGANIZATION", command.permission);
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            var authority = payroll.lockCommand(actor, command);
            payroll.audit(authority, 102, "First", Map.of(), Map.of());
            jdbc.update("delete from role_permissions where role_id=?", role);
            payroll.audit(authority, 103, "Revoked", Map.of(), Map.of());
        })).isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from audit_logs where action='PAYROLL_CREATE_PERIOD'")).isZero();
        assertThat(count("select count(*) from role_permissions where role_id=?", role)).isOne();
    }

    @Test
    void payrollFoundationChecksCompleteScopeAndProtectedTargets() {
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var targets = List.of(new PayrollFoundation.Target(self, DAY), new PayrollFoundation.Target(other, DAY));
        grant(actor, "SELF", "payroll.view");
        assertThatThrownBy(() -> tx().execute(s -> payroll.viewConfiguration(actor)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> payroll.viewCoverage(actor, targets)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", "payroll.view");
        var configuration = tx().execute(s -> payroll.viewConfiguration(actor));
        assertThat(configuration.grant().roleId()).isEqualTo(role);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                other);
        assertThatThrownBy(() -> tx().execute(s -> payroll.viewCoverage(actor, targets)))
                .isInstanceOf(AccessDeniedException.class);
        long extra = grant(actor, "ORGANIZATION", "payroll.view_protected");
        var view = tx().execute(s -> payroll.viewCoverage(actor, targets));
        assertThat(view.protectedGrant().roleId()).isEqualTo(extra);
        assertThatThrownBy(() -> tx().execute(s -> payroll.viewCoverage(actor, List.of())))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void periodFoundationChecksEveryTargetAndSeparatesProtectedActions() {
        String actor = member();
        long self = id("select employee_id from user_accounts where username=?", actor);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var targets = List.of(new Target(self, DAY), new Target(other, DAY));
        grant(actor, "SELF", Action.MANAGE.permission);
        grant(actor, "ORGANIZATION", Action.FINALIZE.permission);
        assertThatThrownBy(() -> tx().execute(s -> periods.lockActor(actor, Action.REOPEN)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tx().execute(s -> periods.authorize(actor,
                periods.lockActor(actor, Action.MANAGE), Action.MANAGE, targets)))
                .isInstanceOf(AccessDeniedException.class);
        long role = grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null,
                effective_to=? where employee_id=?
                """, DAY, other);
        placement(other, "EMPLOYEE", departmentId, teamId, DAY, null);
        grant(actor, "ORGANIZATION", Action.FINALIZE.protectedPermission);
        assertThatThrownBy(() -> tx().execute(s -> periods.authorize(actor,
                periods.lockActor(actor, Action.MANAGE), Action.MANAGE, targets)))
                .isInstanceOf(AccessDeniedException.class);
        long extra = grant(actor, "ORGANIZATION", Action.MANAGE.protectedPermission);
        var result = tx().execute(s -> periods.authorize(actor,
                periods.lockActor(actor, Action.MANAGE), Action.MANAGE, targets));
        assertThat(result.grant().roleId()).isEqualTo(role);
        assertThat(result.protectedGrant().roleId()).isEqualTo(extra);
        assertThatThrownBy(() -> tx().execute(s -> periods.authorize(actor,
                periods.lockActor(actor, Action.MANAGE), Action.MANAGE, List.of())))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void periodFoundationLocksFreshRevisionAndRejectsReset() throws Exception {
        var f = fixture(true, true, false);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY.plusDays(6), ownerId, f.schedule());
        try (var pool = Executors.newSingleThreadExecutor();
                var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            int pid;
            try (var update = connection.prepareStatement("""
                    update attendance_periods set state='REVIEWING',version=version+1
                    where id=? returning pg_backend_pid()
                    """)) {
                update.setLong(1, period);
                try (var result = update.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    pid = result.getInt(1);
                }
            }
            var waiting = pool.submit(() -> catchThrowable(() -> tx().execute(s -> periods.lockPeriod(period, 0))));
            try {
                awaitBlocked(pid);
                connection.commit();
            } finally {
                connection.rollback();
            }
            assertThat(waiting.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        tx().executeWithoutResult(s -> {
            var header = periods.lockPeriod(period, 1);
            assertThat(header.getState()).isEqualTo(State.REVIEWING);
            assertThat(header.getStartDate()).isEqualTo(DAY);
            assertThat(header.getEndDate()).isEqualTo(DAY.plusDays(6));
            assertThat(header.getCurrentFinalizedVersionNo()).isNull();
        });
        assertThatThrownBy(() -> jdbc.update("update attendance_periods set state='OPEN' where id=?", period))
                .hasStackTraceContaining("cannot return to OPEN");
        assertThat(tx().execute(s -> periods.lockPeriod(period, 1)).getState()).isEqualTo(State.REVIEWING);
    }

    @Test
    void periodCreationUsesWholeMonthWithoutGeneratedShiftsAndRejectsRetry() throws Exception {
        var f = fixture(false, false, false);
        long cycle = id("select cycle_id from attendance_cycle_schedules where schedule_id=?", f.schedule());
        var start = LocalDate.of(2031, 2, 1);
        var request = new CreateRequest(cycle, start, "February review");
        String path = "/api/attendance/periods";
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("cycleId", cycle, "startDate", start,
                        "reason", "Forged", "state", "FINALIZED")))).andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(new CreateRequest(cycle, DAY, "Partial"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(OWNER)).contentType("application/json")
                .content(json.writeValueAsString(new CreateRequest(cycle, DAY.withDayOfMonth(1), "Outside"))))
                .andExpect(status().isBadRequest());
        String actor = member();
        grant(actor, "SELF", Action.MANAGE.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.endDate").value("2031-02-28"))
                .andExpect(jsonPath("$.employeeCount").value(1))
                .andExpect(jsonPath("$.employeeDayCount").value(28))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.state").value("OPEN"));
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isConflict());
        assertThat(count("select count(*) from attendance_periods")).isOne();
        assertThat(count("""
                select count(*) from audit_logs a join attendance_periods p on p.id=a.entity_id
                where a.action='ATTENDANCE_PERIOD_CREATED' and a.actor_id=p.created_by_id
                and a.reason='February review' and a.after_data->'values'->>'employeeDayCount'='28'
                """)).isOne();
    }

    @Test
    void periodCreationCoverageUsesCorrectionOnlyOnItsEffectiveDay() {
        var f = fixture(true, true, false);
        long original = id("select cycle_id from attendance_cycle_schedules where schedule_id=?", f.schedule());
        readerCorrection(f);
        long replacement = id("""
                select cs.cycle_id from current_schedule_source_corrections c
                join attendance_cycle_schedules cs on cs.id=c.cycle_inclusion_id
                where c.employee_id=? and c.work_date=?
                """, f.employee(), DAY);
        assertThat(replacement).isNotEqualTo(original);
        var base = periodCoverage.days(original, DAY, DAY.plusDays(1));
        var corrected = periodCoverage.days(replacement, DAY, DAY.plusDays(1));
        assertThat(base).singleElement().satisfies(d -> {
            assertThat(d.date()).isEqualTo(DAY.plusDays(1));
            assertThat(d.correctionId()).isNull();
        });
        assertThat(corrected).singleElement().satisfies(d -> {
            assertThat(d.date()).isEqualTo(DAY);
            assertThat(d.correctionId()).isNotNull();
            assertThat(d.scheduleId()).isNotEqualTo(f.schedule());
        });
    }

    @Test
    void periodCreationRejectsGapAfterInitialCoverageAndDoesNotRewriteSchedule() {
        var f = fixture(false, false, false);
        long schedule = schedule(f.shift());
        var cycle = cycles.create(new CycleCreateRequest(code(), (short) 26, (short) 25, (short) 1,
                DAY.plusMonths(1), null, List.of(new InclusionCreateRequest(schedule, DAY.plusMonths(1),
                LocalDate.of(2031, 3, 10))), "Short inclusion"), OWNER);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignments.create(employee, new AssignmentCreateRequest(schedule, DAY.plusMonths(1), "Assigned"), OWNER);
        var request = new CreateRequest(cycle.id(), LocalDate.of(2031, 2, 26), "Missing March");
        assertThatThrownBy(() -> periodService.create(request, OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("2031-03-10");
        assertThat(count("select count(*) from attendance_periods")).isZero();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_CREATED'")).isZero();
        assertThat(count("select count(*) from attendance_cycle_schedules where cycle_id=?", cycle.id())).isOne();
    }

    @Test
    void periodCreationTracksMidPeriodChangeAndSerializesConcurrentRetry() throws Exception {
        var f = fixture(false, false, false);
        long first = schedule(f.shift()), next = schedule(f.shift());
        var start = LocalDate.of(2031, 2, 26);
        var cycle = cycles.create(new CycleCreateRequest(code(), (short) 26, (short) 25, (short) 1,
                start, null, List.of(new InclusionCreateRequest(first, start, null),
                new InclusionCreateRequest(next, start, null)), "Two schedules"), OWNER);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        var assignment = assignments.create(employee, new AssignmentCreateRequest(first, start, "Start"), OWNER);
        scheduleChanges.changeAssignment(employee,
                new com.peoplebase.api.attendance.dto.ScheduleChangeDtos.AssignmentChangeRequest(
                        assignment.id(), next, start.plusDays(10), "Change"), OWNER);
        var request = new CreateRequest(cycle.id(), start, "Create once");
        tx().executeWithoutResult(s -> {
            periodService.create(request, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from attendance_periods")).isZero();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_CREATED'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                var created = periodService.create(request, OWNER);
                assertThat(created.employeeCount()).isOne();
                assertThat(created.employeeDayCount()).isEqualTo(28);
                assertThat(created.endDate()).isEqualTo("2031-03-25");
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() -> periodService.create(request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from attendance_periods")).isOne();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_CREATED'")).isOne();
    }

    private long openPeriod(Fixture f) {
        long cycle = id("select cycle_id from attendance_cycle_schedules where schedule_id=?", f.schedule());
        return periodService.create(new CreateRequest(cycle, LocalDate.of(2031, 2, 1), "Create"), OWNER).id();
    }

    @Test
    void periodReviewRequiresCurrentScopeAndRecordsOnlyOneUnsealedVersion() throws Exception {
        var f = fixture(false, false, false);
        long period = openPeriod(f);
        String path = "/api/attendance/periods/" + period + "/review";
        var actor = member();
        grant(actor, "SELF", Action.MANAGE.permission);
        grant(actor, "ORGANIZATION", Action.FINALIZE.permission);
        var request = new StartReview(0L, "  Begin review  ");
        String body = json.writeValueAsString(request);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        for (String invalid : List.of("{}", "{\"expectedVersion\":0,\"reason\":\" \"}",
                "{\"expectedVersion\":0,\"reason\":\"test\",\"reviewedById\":1}"))
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(new StartReview(9L, "Stale")))).andExpect(status().isConflict());
        assertThat(count("select count(*) from attendance_period_versions")).isZero();
        long reviewer = id("select id from user_accounts where username=?", actor);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVIEWING"))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.reviewVersionNo").value(1))
                .andExpect(jsonPath("$.reviewedById").value((int) reviewer));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThatThrownBy(() -> periodService.review(period, new StartReview(1L, "Retry"), actor))
                .isInstanceOf(ConflictException.class);
        assertThat(count("""
                select count(*) from attendance_periods p join attendance_period_versions v on v.period_id=p.id
                join audit_logs a on a.entity_id=p.id and a.action='ATTENDANCE_PERIOD_REVIEW_STARTED'
                where p.id=? and p.state='REVIEWING' and p.version=1 and p.current_finalized_version_no is null
                and not v.sealed and v.version_no=1 and v.reviewed_at is not null
                and v.reviewed_by_id=? and a.actor_id=v.reviewed_by_id and a.reason='Begin review'
                and a.after_data->'values'->>'previousState'='OPEN'
                """, period, reviewer)).isOne();
    }

    @Test
    void periodReviewChecksProtectedEmployeeLinkedOnlyByIssueBeforeReportingStaleVersion() {
        long period = openPeriod(fixture(false, false, false));
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null
                where employee_id=?
                """, other);
        long issue = id("""
                insert into attendance_issues(period_id,employee_id,code,blocking,details,created_by_id)
                values (?,?,'PENDING_CORRECTION',true,'Period fixture',?) returning id
                """, period, other, ownerId);
        String actor = member();
        grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        assertThatThrownBy(() -> periodService.review(period, new StartReview(9L, "Stale"), actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", Action.MANAGE.protectedPermission);
        var result = periodService.review(period, new StartReview(0L, "Inspect issue"), actor);
        assertThat(result.state()).isEqualTo(State.REVIEWING);
        assertThat(count("select count(*) from attendance_issues where id=? and blocking and state='OPEN'", issue))
                .isOne();
    }

    private long reviewOneDay(long schedule) {
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY, ownerId, schedule);
        periodService.review(period, new StartReview(0L, "First"), OWNER);
        return period;
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void periodFinalizePinsExactRunAndProtectsPublishedDays(SourceType source) throws Exception {
        long salary = januaryCreditPeriod();
        var f = fixture(true, true, false);
        long schedule = f.schedule();
        if (source == SourceType.CORRECTED) {
            var correction = readerCorrection(f);
            schedule = id("select schedule_id from schedule_source_corrections where id=?", correction.id());
        }
        long period = reviewOneDay(schedule);
        var request = new FinalizeRequest(1L, "Close day");
        String path = "/api/attendance/periods/" + period + "/finalize";
        var actor = member();
        grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        String body = json.writeValueAsString(request);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Action.FINALIZE.permission);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 1), OWNER);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        assertThat(periodReadiness.read(period, OWNER).ready()).isTrue();
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("FINALIZED"))
                .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.currentFinalizedVersionNo").value(1))
                .andExpect(jsonPath("$.employeeDayCount").value(1));
        String run = source == SourceType.BASE ? "base_run_id" : "corrected_run_id";
        String table = source == SourceType.BASE ? "attendance_calculation_results" : "schedule_source_reconciliation_results";
        var credit = creditSources.read(OWNER, salary, f.employee()).days().get(5);
        assertThat(credit.blockers()).isEmpty();
        assertThat(credit.finalized().correctedRunId() != null).isEqualTo(source == SourceType.CORRECTED);
        var result = credit.shifts().getFirst().attendance();
        assertThat(result.presence()).isEqualTo("ATTENDED");
        assertThat(result.normalSeconds()).isEqualByComparingTo("14399");
        assertThat(result.lateSeconds()).isEqualByComparingTo("1");
        assertThat(id("select " + run + " from attendance_finalized_days where period_id=?", period))
                .isEqualTo(out.calculation().runId());
        assertThat(id("select normal_working_seconds from " + table + " where run_id=?", out.calculation().runId()))
                .isEqualTo(14399L);
        assertThat(count("""
                select count(*) from attendance_period_versions v join audit_logs a on a.entity_id=v.period_id
                where v.period_id=? and v.sealed and a.action='ATTENDANCE_PERIOD_FINALIZED'
                and a.actor_id=v.finalized_by_id and a.reason='Close day'
                """, period)).isOne();
        assertThatThrownBy(() -> jdbc.update("delete from attendance_finalized_days where period_id=?", period))
                .hasStackTraceContaining("immutable");
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 9, 0, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void periodFinalizeUpgradePreservesLegacySealWithoutInventingRuns() {
        assertThat(jdbc.queryForObject("select current_database()", String.class))
                .isEqualTo("peoplebase_manual_entry_test");
        var earlier = Flyway.configure().dataSource(jdbc.getDataSource()).target("36").cleanDisabled(false).load();
        earlier.clean();
        earlier.migrate();
        assertThat(earlier.info().current().getVersion().getVersion()).isEqualTo("36");
        seedOrganization();
        var f = fixture(false, false, false);
        long period = missingPeriod(f);
        jdbc.update("update attendance_periods set state='REVIEWING',version=1 where id=?", period);
        long version = id("""
                insert into attendance_period_versions(period_id,version_no,reviewed_by_id,reviewed_at,created_by_id)
                values (?,1,?,CURRENT_TIMESTAMP,?) returning id
                """, period, ownerId, ownerId);
        jdbc.update("update attendance_period_versions set finalized_by_id=?,finalized_at=CURRENT_TIMESTAMP where id=?",
                ownerId, version);
        jdbc.update("update attendance_periods set state='FINALIZED',current_finalized_version_no=1,version=2 where id=?",
                period);
        var before = jdbc.queryForMap("select * from attendance_period_versions where id=?", version);
        var v37 = Flyway.configure().dataSource(jdbc.getDataSource()).target("37").load();
        assertThat(v37.migrate().migrationsExecuted).isOne();
        assertThatThrownBy(() -> payrollAttendance.read(f.employee(), DAY, DAY)).isInstanceOf(ConflictException.class);
        assertThat(v37.info().current().getVersion().getVersion()).isEqualTo("37");
        var roles = jdbc.queryForList("select * from role_permissions order by role_id,permission_id");
        var levels = jdbc.queryForList("select * from management_level_permissions order by id");
        var v38 = Flyway.configure().dataSource(jdbc.getDataSource()).target("38").load();
        assertThat(v38.migrate().migrationsExecuted).isOne();
        assertThat(v38.info().current().getVersion().getVersion()).isEqualTo("38");
        var components = jdbc.queryForList("select * from pay_components order by code");
        var v39 = Flyway.configure().dataSource(jdbc.getDataSource()).target("39").load();
        assertThat(v39.migrate().migrationsExecuted).isOne();
        assertThat(v39.info().current().getVersion().getVersion()).isEqualTo("39");
        var permissions = jdbc.queryForList("select * from permissions order by id");
        var v40 = Flyway.configure().dataSource(jdbc.getDataSource()).target("40").load();
        assertThat(v40.migrate().migrationsExecuted).isOne();
        assertThat(v40.info().current().getVersion().getVersion()).isEqualTo("40");
        assertThat(jdbc.queryForList("select * from permissions order by id"))
                .hasSize(permissions.size() + 4).containsAll(permissions);
        assertThat(count("""
                select count(*) from permissions where active and module='payroll' and code in
                ('payroll.view_input','payroll.manage_input','payroll.import_input','payroll.confirm_input')
                """)).isEqualTo(4);
        var previous = jdbc.queryForList("select * from permissions order by id");
        var v41 = Flyway.configure().dataSource(jdbc.getDataSource()).target("41").load();
        assertThat(v41.migrate().migrationsExecuted).isOne();
        assertThat(v41.info().current().getVersion().getVersion()).isEqualTo("41");
        assertThat(jdbc.queryForList("select * from permissions order by id"))
                .hasSize(previous.size() + 2).containsAll(previous);
        assertThat(count("select count(*) from payroll_plan_assignments")).isZero();
        assertThat(count("""
                select count(*) from permissions where active and module='payroll' and code in
                ('payroll.view_plan_assignment','payroll.manage_plan_assignment')
                """)).isEqualTo(2);
        var beforeCredit = jdbc.queryForList("select * from permissions order by id");
        var v42 = Flyway.configure().dataSource(jdbc.getDataSource()).target("42").load();
        assertThat(v42.migrate().migrationsExecuted).isOne();
        assertThat(v42.info().current().getVersion().getVersion()).isEqualTo("42");
        lockPayroll();
        long lockedPeriod = id("select id from payroll_periods where plan_code='MISSING_TEST'");
        long legacy = id("""
                insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id)
                select 'FEB',plan_code,date '2031-02-01',date '2031-02-28',date '2031-03-01',policy_id
                from payroll_periods where id=? returning id
                """, lockedPeriod);
        long untouched = id("""
                insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id)
                select 'MAR',plan_code,date '2031-03-01',date '2031-03-31',date '2031-04-01',policy_id
                from payroll_periods where id=? returning id
                """, lockedPeriod);
        jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",
                sealedBonusSnapshot(legacy, 1), legacy);
        jdbc.update("update payroll_periods set status='OPEN',input_snapshot_id=null where id=?", legacy);
        var v43 = Flyway.configure().dataSource(jdbc.getDataSource()).target("43").load();
        assertThat(v43.migrate().migrationsExecuted).isOne();
        assertThat(v43.info().current().getVersion().getVersion()).isEqualTo("43");
        assertThat(count("""
                select count(*) from payroll_periods where id in (?,?)
                and input_lock_history_unknown and first_input_locked_at is null
                """, legacy, lockedPeriod)).isEqualTo(2);
        assertThat(count("""
                select count(*) from payroll_periods where id=?
                and not input_lock_history_unknown and first_input_locked_at is null
                """, untouched)).isOne();
        assertThat(jdbc.queryForList("select * from permissions order by id"))
                .hasSize(beforeCredit.size() + 1).containsAll(beforeCredit);
        assertThat(count("select count(*) from permissions where active and code='payroll.resolve_work_credit'")).isOne();
        assertThat(count("select count(*) from payroll_work_credit_decisions")).isZero();
        var oldSnapshots = jdbc.queryForList("select * from payroll_source_snapshots order by id");
        var v44 = Flyway.configure().dataSource(jdbc.getDataSource()).target("44").load();
        assertThat(v44.migrate().migrationsExecuted).isOne();
        assertThat(v44.info().current().getVersion().getVersion()).isEqualTo("44");
        assertThat(jdbc.queryForList("select * from payroll_source_snapshots order by id")).isEqualTo(oldSnapshots);
        assertThat(count("select count(*) from payroll_snapshot_manifests")).isZero();
        assertThat(jdbc.queryForList("select * from pay_components order by code")).isEqualTo(components);
        assertThat(jdbc.queryForList("select * from role_permissions order by role_id,permission_id")).isEqualTo(roles);
        assertThat(jdbc.queryForList("select * from management_level_permissions order by id")).isEqualTo(levels);
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT - 44);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo(String.valueOf(MigrationBaseline.COUNT));
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForMap("select * from attendance_period_versions where id=?", version)).isEqualTo(before);
        assertThat(count("select count(*) from attendance_finalized_days")).isZero();
        assertThat(periodReadiness.read(period, OWNER).blockedEmployees().getFirst().days().getFirst().reasons())
                .contains("LOCKED_SOURCE");
        assertThatThrownBy(() -> periodService.reopen(period, new ReopenRequest(2L, "Legacy"), OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("đối soát");
        assertThat(count("select count(*) from attendance_period_reopens")).isZero();
    }

    @Test
    void periodFinalizeNeedsItsOwnProtectedGrantAndChecksEndDate() {
        var f = fixture(true, true, false);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null
                where employee_id=?
                """, f.employee());
        clock.time.set(at(DAY, 23, 50, 0));
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No punches"), OWNER);
        var actor = member();
        grant(actor, "ORGANIZATION", Action.FINALIZE.permission);
        grant(actor, "ORGANIZATION", Action.MANAGE.protectedPermission);
        var request = new FinalizeRequest(1L, "Close");
        assertThatThrownBy(() -> periodService.finalizePeriod(period, request, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", Action.FINALIZE.protectedPermission);
        clock.time.set(at(DAY, 23, 59, 59));
        assertThat(periodReadiness.read(period, OWNER).reasons()).containsExactly("PERIOD_NOT_ENDED");
        assertThatThrownBy(() -> periodService.finalizePeriod(period, request, actor))
                .isInstanceOf(ConflictException.class);
        endDay();
        assertThat(periodService.finalizePeriod(period, request, actor).state()).isEqualTo(State.FINALIZED);
    }

    @Test
    void periodFinalizeRollsBackAtCommitAndDoesNotTrustOldReadiness() {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        var request = new FinalizeRequest(1L, "Publish");
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No punches"), OWNER);
        assertThat(periodReadiness.read(period, OWNER).ready()).isTrue();
        assertThatThrownBy(() -> tx().executeWithoutResult(s -> {
            periodService.finalizePeriod(period, request, OWNER);
            jdbc.update("""
                    insert into attendance_issues(period_id,employee_id,code,blocking,details,created_by_id)
                    values (?,?,'PENDING_CORRECTION',true,'Late issue',?)
                    """, period, f.employee(), ownerId);
        })).hasStackTraceContaining("Attendance publication requires current evidence and audit");
        assertThat(count("select count(*) from attendance_periods where state='REVIEWING' and version=1")).isOne();
        assertThat(count("select count(*) from attendance_period_versions where sealed")).isZero();
        assertThat(count("select count(*) from attendance_finalized_days")).isZero();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_FINALIZED'")).isZero();
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        assertThatThrownBy(() -> periodService.finalizePeriod(period, request, OWNER))
                .isInstanceOf(ConflictException.class);
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        assertThatThrownBy(() -> periodService.finalizePeriod(period, new FinalizeRequest(0L, "Stale"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(periodService.finalizePeriod(period, request, OWNER).version()).isEqualTo(2);
    }

    @Test
    void periodFinalizeWaitsForManualChangeAndIncludesOffDaysWithoutInventingRuns() throws Exception {
        var f = fixture(true, true, false);
        long period = missingPeriod(f);
        clock.time.set(at(DAY.plusDays(7), 0, 0, 0));
        for (int i = 0; i < 6; i++)
            calculations.calculate(f.employee(), new CalculateRequest(DAY.plusDays(i), "Week"), OWNER);
        periodService.review(period, new StartReview(0L, "Week review"), OWNER);
        var request = new FinalizeRequest(1L, "Week close");
        assertThat(periodReadiness.read(period, OWNER).ready()).isTrue();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() -> periodService.finalizePeriod(period, request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from attendance_finalized_days")).isZero();
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        var result = periodService.finalizePeriod(period, request, OWNER);
        assertThat(result.employeeDayCount()).isEqualTo(7);
        var week = payrollAttendance.read(f.employee(), DAY, DAY.plusDays(6));
        assertThat(week).hasSize(7);
        assertThat(week.getLast().baseRunId()).isNull();
        assertThat(week.getLast().normalWorkingSeconds()).isZero();
        assertThat(week.getFirst().normalWorkingSeconds()).isEqualByComparingTo("14400");
        assertThat(count("select count(*) from attendance_finalized_days where base_run_id is not null")).isEqualTo(6);
        assertThat(count("""
                select count(*) from attendance_finalized_days
                where work_date=? and base_run_id is null and corrected_run_id is null
                """, DAY.plusDays(6))).isOne();
    }

    @Test
    void periodFinalizeSerializesManualWriterAndAllowsSeparateCycleOnSameDate() throws Exception {
        var f = fixture(true, true, false);
        clock.time.set(NOW);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        long schedule = schedule(f.shift());
        var cycle = cycles.create(new CycleCreateRequest(code(), (short) 6, (short) 6, (short) 0, DAY, null,
                List.of(new InclusionCreateRequest(schedule, DAY, null)), "Parallel cycle"), OWNER);
        assignments.create(other, new AssignmentCreateRequest(schedule, DAY, "Parallel"), OWNER);
        generation.generate(other, new GenerateRequest(DAY, DAY.plusDays(1), "Generate"), OWNER);
        endDay();
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Absence"), OWNER);
        var request = new FinalizeRequest(1L, "Close");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                periodService.finalizePeriod(period, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() ->
                        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from attendance_logs")).isZero();
        var created = periodService.create(new CreateRequest(cycle.id(), DAY, "Parallel"), OWNER);
        manual.create(other, input(CHECK_IN, 8, 0, 0), OWNER);
        manual.create(other, input(CHECK_OUT, 12, 0, 0), OWNER);
        periodService.review(created.id(), new StartReview(0L, "Review"), OWNER);
        periodService.finalizePeriod(created.id(), request, OWNER);
        assertThat(count("select count(distinct employee_id) from attendance_finalized_days")).isEqualTo(2);
    }

    @Test
    void periodReopenPreservesCorrectedSourceAndRejectsClockBeforeSeal() {
        var f = fixture(true, true, false);
        var correction = readerCorrection(f);
        long schedule = id("select schedule_id from schedule_source_corrections where id=?", correction.id());
        long period = reviewOneDay(schedule);
        var request = new ReopenRequest(2L, "New evidence");
        assertThatThrownBy(() -> periodService.reopen(period, new ReopenRequest(1L, "Premature"), OWNER))
                .isInstanceOf(ConflictException.class);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Publish"), OWNER);
        clock.time.set(at(DAY, 23, 59, 59));
        assertThatThrownBy(() -> periodService.reopen(period, request, OWNER)).isInstanceOf(ConflictException.class);
        endDay();
        periodService.reopen(period, request, OWNER);
        assertThat(id("select corrected_run_id from attendance_finalized_days where period_id=?", period))
                .isEqualTo(out.calculation().runId());
        assertThat(count("select count(*) from attendance_period_versions where sealed")).isOne();
    }

    @Test
    void periodReopenRequiresSpecialGrantAndRecordsImmutableEvidence() throws Exception {
        var f = fixture(true, true, false);
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                f.employee());
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Absent"), OWNER);
        var published = periodService.finalizePeriod(period, new FinalizeRequest(1L, "Publish"), OWNER);
        var source = jdbc.queryForMap("select * from attendance_finalized_days where period_id=?", period);
        String actor = member();
        String path = "/api/attendance/periods/" + period + "/reopen";
        var body = json.writeValueAsString(new ReopenRequest(2L, "  Late evidence  "));
        grant(actor, "ORGANIZATION", Action.FINALIZE.permission);
        grant(actor, "SELF", Action.REOPEN.permission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Action.REOPEN.permission);
        grant(actor, "ORGANIZATION", Action.FINALIZE.protectedPermission);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", Action.REOPEN.protectedPermission);
        for (String invalid : List.of("{}", "{\"expectedVersion\":2,\"reason\":\" \"}",
                "{\"expectedVersion\":2,\"reason\":\"late\",\"reopenedById\":1}"))
            mvc.perform(post(path).with(user(actor)).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        assertThatThrownBy(() -> periodService.reopen(period, new ReopenRequest(1L, "Stale"), actor))
                .isInstanceOf(ConflictException.class);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REOPENED"))
                .andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.currentFinalizedVersionNo").value(1))
                .andExpect(jsonPath("$.periodVersionId").value(published.periodVersionId()));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertThatThrownBy(() -> periodService.reopen(period, new ReopenRequest(3L, "Duplicate"), actor))
                .isInstanceOf(ConflictException.class);
        assertThat(count("""
                select count(*) from attendance_period_reopens r join audit_logs a on a.entity_id=r.period_id
                join user_accounts u on u.id=r.reopened_by_id where r.period_id=? and r.version_no=1
                and a.action='ATTENDANCE_PERIOD_REOPENED' and a.actor_id=r.reopened_by_id and u.username=?
                and a.reason=r.reason and r.reason='Late evidence' and r.reopened_at=a.occurred_at at time zone 'UTC'
                """, period, actor)).isOne();
        assertThat(jdbc.queryForMap("select * from attendance_finalized_days where period_id=?", period)).isEqualTo(source);
        assertThatThrownBy(() -> jdbc.update("delete from attendance_period_reopens where period_id=?", period))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void periodReopenRollsBackEvidenceAndRejectsPayrollLock() {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Absent"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Publish"), OWNER);
        var request = new ReopenRequest(2L, "Recheck");
        tx().executeWithoutResult(s -> {
            periodService.reopen(period, request, OWNER);
            s.setRollbackOnly();
        });
        lockPayroll();
        assertThatThrownBy(() -> periodService.reopen(period, request, OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("đối soát");
        assertThat(count("select count(*) from attendance_periods where state='FINALIZED' and version=2")).isOne();
        assertThat(count("select count(*) from attendance_period_reopens")).isZero();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_REOPENED'")).isZero();
    }

    @Test
    void periodReopenSerializesCompetingCommands() throws Exception {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Absent"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Publish"), OWNER);
        var request = new ReopenRequest(2L, "Recheck");
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                periodService.reopen(period, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() -> periodService.reopen(period, request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from attendance_period_reopens")).isOne();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_REOPENED'")).isOne();
    }

    @Test
    void periodRecalculationAllowsSameCycleCorrectionButRejectsMovingPublishedDayToAnotherCycle() {
        var f = fixture(false, true, false);
        clock.time.set(NOW);
        long original = schedule(f.shift()), replacement = schedule(f.shift());
        cycles.create(new CycleCreateRequest(code(), (short) 6, (short) 6, (short) 0, DAY, null,
                List.of(new InclusionCreateRequest(original, DAY, null),
                        new InclusionCreateRequest(replacement, DAY, null)), "Two schedules"), OWNER);
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assignments.create(employee, new AssignmentCreateRequest(original, DAY, "Start"), OWNER);
        long shift = generation.generate(employee, new GenerateRequest(DAY, DAY.plusDays(1), "Day"), OWNER)
                .shifts().getFirst().id();
        endDay();
        long period = reviewOneDay(original);
        calculations.calculate(employee, new CalculateRequest(DAY, "Original"), OWNER);
        var first = periodService.finalizePeriod(period, new FinalizeRequest(1L, "First"), OWNER);
        periodService.reopen(period, new ReopenRequest(2L, "Wrong schedule"), OWNER);
        assertThatThrownBy(() -> corrections.correct(employee,
                new CorrectSourceRequest(DAY, 0, List.of(shift), f.schedule(), "Other cycle"), OWNER))
                .isInstanceOf(ConflictException.class);
        var corrected = corrections.correct(employee,
                new CorrectSourceRequest(DAY, 0, List.of(shift), replacement, "Correct schedule"), OWNER);
        periodService.review(period, new StartReview(3L, "Check correction"), OWNER);
        assertThatThrownBy(() -> periodService.finalizePeriod(period, new FinalizeRequest(4L, "Too early"), OWNER))
                .isInstanceOf(ConflictException.class);
        calculations.calculate(employee, new CalculateRequest(DAY, "Reconcile"), OWNER);
        var second = periodService.finalizePeriod(period, new FinalizeRequest(4L, "Reconciled"), OWNER);
        assertThat(id("select schedule_id from attendance_finalized_days where period_version_id=?",
                first.periodVersionId())).isEqualTo(original);
        assertThat(id("select correction_id from attendance_finalized_days where period_version_id=?",
                second.periodVersionId())).isEqualTo(corrected.id());
    }

    @Test
    void periodRecalculationVoidBlocksUntilResolvedAndCompetingWriterCannotAlterNewSeal() throws Exception {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "First"), OWNER);
        periodService.reopen(period, new ReopenRequest(2L, "Wrong exit"), OWNER);
        revisions.voidLog(f.employee(), out.id(), voidRequest(0, DAY), OWNER);
        periodService.review(period, new StartReview(3L, "Check void"), OWNER);
        var request = new FinalizeRequest(4L, "Publish revised day");
        assertThatThrownBy(() -> periodService.finalizePeriod(period, request, OWNER))
                .isInstanceOf(ConflictException.class);
        manual.create(f.employee(), input(CHECK_OUT, 11, 45, 0), OWNER);
        tx().executeWithoutResult(s -> {
            periodService.finalizePeriod(period, request, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from attendance_finalized_days")).isOne();
        assertThat(count("select count(*) from attendance_periods where current_finalized_version_no=1 and version=4")).isOne();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                periodService.finalizePeriod(period, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() ->
                        manual.create(f.employee(), input(CHECK_OUT, 11, 50, 0), OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThatThrownBy(() -> periodService.finalizePeriod(period, request, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_period_versions where sealed")).isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_FINALIZED'")).isEqualTo(2);
    }

    @Test
    void periodRecalculationRechecksPayrollAfterReopen() {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No punches"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "First"), OWNER);
        periodService.reopen(period, new ReopenRequest(2L, "New evidence"), OWNER);
        lockPayroll();
        assertThatThrownBy(() -> manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        periodService.review(period, new StartReview(3L, "Review"), OWNER);
        assertThat(periodReadiness.read(period, OWNER).reasons()).contains("DOWNSTREAM_LOCKED");
        assertThatThrownBy(() -> periodService.finalizePeriod(period, new FinalizeRequest(4L, "Blocked"), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_period_versions where sealed")).isOne();
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void periodRecalculationPinsNewEvidenceAcrossRepeatedPublications(SourceType source) throws Exception {
        var f = fixture(true, true, false);
        long schedule = f.schedule();
        if (source == SourceType.CORRECTED) {
            var correction = readerCorrection(f);
            schedule = id("select schedule_id from schedule_source_corrections where id=?", correction.id());
        }
        long period = reviewOneDay(schedule);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        var first = periodService.finalizePeriod(period, new FinalizeRequest(1L, "First"), OWNER);
        String run = source == SourceType.BASE ? "base_run_id" : "corrected_run_id";
        String published = "/api/attendance/periods/" + period;
        String firstResults = published + "/versions/1/results";
        String comparison = published + "/version-comparison?fromVersion=1&toVersion=2&size=1";
        var firstProjection = mvc.perform(get(firstResults).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.employeeDayCount").value(1))
                .andExpect(jsonPath("$.results.total").value(1))
                .andExpect(jsonPath("$.results.items[0].source.type").value(source.name()))
                .andReturn().getResponse().getContentAsString();
        String table = source == SourceType.BASE ? "attendance_calculation_results" : "schedule_source_reconciliation_results";
        String seconds = "select normal_working_seconds from attendance_finalized_days d join " + table
                + " r on r.run_id=d." + run + " where d.period_version_id=?";
        assertThat(id(seconds, first.periodVersionId())).isEqualTo(14400);
        assertThat(payrollAttendance.read(f.employee(), DAY, DAY).getFirst().periodVersionId())
                .isEqualTo(first.periodVersionId());
        periodService.reopen(period, new ReopenRequest(2L, "Correct start"), OWNER);
        mvc.perform(get(firstResults).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(content().json(firstProjection));
        mvc.perform(get(published+"/workspace").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canReopen").value(false));
        assertThatThrownBy(() -> payrollAttendance.read(f.employee(), DAY, DAY)).isInstanceOf(ConflictException.class);
        var change = edit(0, DAY, DAY, 8, 15, 0);
        String actor = member();
        grant(actor, "ORGANIZATION", Action.REOPEN.permission);
        assertThatThrownBy(() -> revisions.edit(f.employee(), in.id(), change, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        revisions.edit(f.employee(), in.id(), change, actor);
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Verify revised inputs"), OWNER);
        periodService.review(period, new StartReview(3L, "Second review"), OWNER);
        mvc.perform(get(published+"/versions/2/results").with(user(OWNER))).andExpect(status().isNotFound());
        assertThatThrownBy(() -> payrollAttendance.read(f.employee(), DAY, DAY)).isInstanceOf(ConflictException.class);
        assertThat(periodReadiness.read(period, OWNER).ready()).isTrue();
        var second = periodService.finalizePeriod(period, new FinalizeRequest(4L, "Second"), OWNER);
        assertThat(second.currentFinalizedVersionNo()).isEqualTo(2);
        assertThat(id(seconds, second.periodVersionId())).isEqualTo(13500);
        mvc.perform(get(comparison).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0)).andExpect(jsonPath("$.removed").value(0))
                .andExpect(jsonPath("$.resultChanged").value(1)).andExpect(jsonPath("$.changedSourceDays").value(1))
                .andExpect(jsonPath("$.changes.total").value(1))
                .andExpect(jsonPath("$.changes.items[0].before.outcome.checkIn").value(at(DAY,8,0,0).toString()))
                .andExpect(jsonPath("$.changes.items[0].after.outcome.checkIn").value(at(DAY,8,15,0).toString()));
        mvc.perform(get(comparison + "&page=1").with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.changes.total").value(1)).andExpect(jsonPath("$.changes.items").isEmpty());
        assertThatThrownBy(() -> revisions.edit(f.employee(), in.id(), edit(1, DAY, DAY, 8, 20, 0), OWNER))
                .isInstanceOf(ConflictException.class);
        periodService.reopen(period, new ReopenRequest(5L, "Correct again"), OWNER);
        periodService.review(period, new StartReview(6L, "Third review"), OWNER);
        revisions.edit(f.employee(), in.id(), edit(1, DAY, DAY, 8, 30, 0), OWNER);
        var third = periodService.finalizePeriod(period, new FinalizeRequest(7L, "Third"), OWNER);
        assertThat(third.currentFinalizedVersionNo()).isEqualTo(3);
        assertThat(id(seconds, first.periodVersionId())).isEqualTo(14400);
        assertThat(id(seconds, second.periodVersionId())).isEqualTo(13500);
        assertThat(id(seconds, third.periodVersionId())).isEqualTo(12600);
        var current = payrollAttendance.read(f.employee(), DAY, DAY).getFirst();
        assertThat(current.periodVersionId()).isEqualTo(third.periodVersionId());
        assertThat(current.normalWorkingSeconds()).isEqualByComparingTo("12600");
        assertThat(current.correctedRunId() != null).isEqualTo(source == SourceType.CORRECTED);
        assertThatThrownBy(() -> payrollAttendance.read(f.employee(), DAY, DAY.plusDays(1)))
                .isInstanceOf(ConflictException.class);
        mvc.perform(get("/api/attendance/periods/" + period + "/history").with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.versions.length()").value(3))
                .andExpect(jsonPath("$.versions[0].sealed").value(true))
                .andExpect(jsonPath("$.reopens[1].reason").value("Correct again"))
                .andExpect(jsonPath("$.events[7].periodVersionId").value(third.periodVersionId()))
                .andExpect(jsonPath("$.events[7].reason").value("Third"));
        assertThat(count("select count(*) from attendance_period_reopens where period_id=?", period)).isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_FINALIZED'")).isEqualTo(3);
        mvc.perform(get(firstResults).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(content().json(firstProjection));
        grant(actor,"ORGANIZATION",AttendanceReadService.VIEW);
        mvc.perform(get(comparison).with(user(actor))).andExpect(status().isOk());
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                f.employee());
        mvc.perform(get(firstResults).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(comparison).with(user(actor))).andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION",AttendanceReadService.PROTECTED);
        mvc.perform(get(comparison).with(user(actor))).andExpect(status().isOk());
    }

    @Test
    void periodQueryChecksWholeScopeAndReturnsOnlyPublicAuditFields() throws Exception {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        long cycle = id("select cycle_id from attendance_periods where id=?", period);
        String root = "/api/attendance/periods";
        String list = root + "?cycleId=" + cycle + "&from=" + DAY + "&to=" + DAY;
        String detail = root + "/" + period;
        String actor = member();
        mvc.perform(get(detail).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "SELF", AttendanceReadService.VIEW);
        mvc.perform(get(list).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        String workspace = root+"/workspace?state=REVIEWING&from="+DAY+"&to="+DAY+"&size=1";
        mvc.perform(get(workspace).with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(detail + "/history").with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        mvc.perform(get(list).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(period));
        mvc.perform(get(workspace).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.periods.total").value(1)).andExpect(jsonPath("$.periods.items[0].period.id").value(period))
                .andExpect(jsonPath("$.periods.items[0].canReconcile").value(false));
        mvc.perform(get(detail).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("REVIEWING")).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(detail + "/history").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.versions[0].sealed").value(false))
                .andExpect(jsonPath("$.events[0].grant").doesNotExist());
        mvc.perform(get(root + "?cycleId=" + cycle + "&from=" + DAY + "&to=" + DAY.minusDays(1)).with(user(actor)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(root + "/999999").with(user(actor))).andExpect(status().isNotFound());
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                f.employee());
        mvc.perform(get(list).with(user(actor))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(workspace).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.periods.total").value(0)).andExpect(jsonPath("$.cycles").isEmpty());
        mvc.perform(get(detail + "/history").with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        mvc.perform(get(detail + "/history").with(user(actor))).andExpect(status().isOk());
    }

    @Test
    void periodReviewOfReopenedPeriodPreservesPublishedVersion() {
        var f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No punches"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Publish"), OWNER);
        assertThatThrownBy(() -> periodService.review(period, new StartReview(2L, "Skip reopen"), OWNER))
                .isInstanceOf(ConflictException.class);
        var sealed = jdbc.queryForMap("select * from attendance_period_versions where period_id=?", period);
        periodService.reopen(period, new ReopenRequest(2L, "New evidence"), OWNER);
        assertThatThrownBy(() -> periodService.finalizePeriod(period, new FinalizeRequest(3L, "Skip review"), OWNER))
                .isInstanceOf(ConflictException.class);
        var result = periodService.review(period, new StartReview(3L, "Second"), OWNER);
        assertThat(result.version()).isEqualTo(4);
        assertThat(result.currentFinalizedVersionNo()).isOne();
        assertThat(result.reviewVersionNo()).isEqualTo(2);
        assertThat(jdbc.queryForMap("select * from attendance_period_versions where period_id=? and version_no=1", period))
                .isEqualTo(sealed);
        assertThat(count("select count(*) from attendance_period_versions where period_id=? and version_no=2 and not sealed",
                period)).isOne();
    }

    @Test
    void periodReviewRollsBackAndSerializesCompetingReviewers() throws Exception {
        long period = openPeriod(fixture(false, false, false));
        var request = new StartReview(0L, "Review");
        tx().executeWithoutResult(s -> {
            periodService.review(period, request, OWNER);
            s.setRollbackOnly();
        });
        assertThat(count("select count(*) from attendance_period_versions")).isZero();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_REVIEW_STARTED'")).isZero();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var retry = tx().execute(s -> {
                periodService.review(period, request, OWNER);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var waiting = pool.submit(() -> catchThrowable(() -> periodService.review(period, request, OWNER)));
                try {
                    awaitBlocked(pid);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return waiting;
            });
            assertThat(retry.get(10, TimeUnit.SECONDS)).isInstanceOf(ConflictException.class);
        }
        assertThat(count("select count(*) from attendance_period_versions")).isOne();
        assertThat(count("select count(*) from audit_logs where action='ATTENDANCE_PERIOD_REVIEW_STARTED'")).isOne();
    }

    private org.springframework.test.web.servlet.ResultActions review(Fixture f, long issue, String actor,
                                                                      String action, String reason) throws Exception {
        return mvc.perform(post("/api/attendance/employees/" + f.employee() + "/exceptions/" + issue + "/review")
                .with(user(actor)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("resolution", action, "reason", reason))));
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void exceptionReviewAcceptsOnlyInReviewingAndKeepsOriginalEvidence(SourceType source) throws Exception {
        var f = fixture(true, true, false);
        if (source == SourceType.CORRECTED) readerCorrection(f);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where employee_id=? and code='INCOMPLETE' and state='OPEN'",
                f.employee());
        String accept = "ACCEPT_AS_INCOMPLETE";
        review(f, issue, OWNER, accept, "Missing period").andExpect(status().isConflict());
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cs.cycle_id,?,?,? from attendance_cycle_schedules cs
                join reviewable_attendance_issues v on v.schedule_id=cs.schedule_id where v.issue_id=? returning id
                """, DAY, DAY.plusDays(6), ownerId, issue);
        review(f, issue, OWNER, accept, "Still open").andExpect(status().isConflict());
        periodService.review(period, new StartReview(0L, "Review incomplete attendance"), OWNER);
        review(f, issue, OWNER, accept, "  ").andExpect(status().isBadRequest());
        review(f, issue, OWNER, "ACKNOWLEDGED_NO_ACTION", "Wrong action").andExpect(status().isBadRequest());
        review(f, issue, member(), accept, "No grant").andExpect(status().isForbidden());
        assertThatThrownBy(() -> jdbc.update("""
                update attendance_issues set state='RESOLVED',resolution='ACCEPT_AS_INCOMPLETE',
                    resolved_at=clock_timestamp(),resolved_by_id=?,resolution_reason='No audit' where id=?
                """, ownerId, issue)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        review(f, issue, OWNER, accept, "  Cannot recover exit  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.periodId").value(period)).andExpect(jsonPath("$.resolution").value(accept));
        review(f, issue, OWNER, accept, "Duplicate").andExpect(status().isConflict());
        assertThat(count("select count(*) from attendance_logs where employee_id=?", f.employee())).isOne();
        assertThat(count("""
                select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=? and action=?
                  and actor_id=? and reason='Cannot recover exit'
                """, issue, accept, ownerId)).isOne();
        var day = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER).days().getFirst();
        assertThat(day.openBlockingIssues()).isEmpty();
        assertThat(day.calculation().results().getFirst().presence()).isEqualTo("INCOMPLETE");
    }

    @Test
    void acceptIncompleteRequiresReviewAndClearSourcesAndKeepsResult() throws Exception {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("""
                select id from attendance_issues where employee_id=? and code='INCOMPLETE' and state='OPEN'
                """,f.employee());
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """,DAY,DAY,ownerId,f.schedule());
        String path = "/api/attendance/employees/" + f.employee() + "/exceptions/" + issue;
        var preview = get(path + "/review-context").with(user(OWNER)).param("workDate",DAY.toString());
        var accept = new ReviewRequest(ReviewAction.ACCEPT_AS_INCOMPLETE,"Missing punch could not be recovered");
        mvc.perform(preview).andExpect(status().isOk()).andExpect(jsonPath("$.periodState").value("OPEN"))
                .andExpect(jsonPath("$.options[0].allowed").value(false));
        assertThatThrownBy(() -> reviews.review(f.employee(),issue,accept,OWNER)).isInstanceOf(ConflictException.class);
        periodService.review(period,new StartReview(0L,"Inspect incomplete fixture"),OWNER);
        String sender = account(f.employee());
        grant(sender,"SELF",MissingAttendanceService.CREATE);
        var pending = missing.submitSelf(new SelfRequest(UUID.randomUUID(),f.base(),CHECK_OUT,
                at(DAY,12,0,0),"Original evidence may still be recovered"),sender);
        mvc.perform(preview).andExpect(status().isOk()).andExpect(jsonPath("$.periodState").value("REVIEWING"))
                .andExpect(jsonPath("$.options[0].allowed").value(false));
        assertThatThrownBy(() -> reviews.review(f.employee(),issue,accept,OWNER)).isInstanceOf(ConflictException.class);
        missingWorkflow.act(pending.requestId(),workflowCommand(pending,Operation.WITHDRAW),sender);
        mvc.perform(preview).andExpect(status().isOk()).andExpect(jsonPath("$.options[0].allowed").value(true));
        long beforeLogs = count("select count(*) from attendance_logs");
        long beforeRuns = count("select count(*) from attendance_calculation_runs");
        assertThat(reviews.review(f.employee(),issue,accept,OWNER).resolution()).isEqualTo(ReviewAction.ACCEPT_AS_INCOMPLETE);
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(beforeLogs);
        assertThat(count("select count(*) from attendance_calculation_runs")).isEqualTo(beforeRuns);
        assertThat(reader.current(f.employee(),DAY,DAY.plusDays(1),OWNER).days().getFirst().calculation().results().getFirst().completion())
                .isEqualTo("INCOMPLETE");
        mvc.perform(preview).andExpect(status().isOk()).andExpect(jsonPath("$.history.issue.blocking").value(false))
                .andExpect(jsonPath("$.options").isEmpty());
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=? and action='ACCEPT_AS_INCOMPLETE'",issue))
                .isOne();
    }

    @Test
    void exceptionReviewAcknowledgesUnmatchedOnceUnderContention() throws Exception {
        var f = fixture(true, true, false);
        missingPeriod(f);
        var log = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where log_id=? and code='UNMATCHED'", log.id());
        review(f, issue, OWNER, "ACCEPT_AS_INCOMPLETE", "Wrong action").andExpect(status().isBadRequest());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Integer> command = () -> {
                start.await();
                return review(f, issue, OWNER, "ACKNOWLEDGED_NO_ACTION", "Extra log")
                        .andReturn().getResponse().getStatus();
            };
            var first = pool.submit(command);
            var second = pool.submit(command);
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=?", issue))
                .isOne();
    }

    @Test
    void exceptionReviewOffDayRollsBackAuditAndIssueTogetherThenAllowsRetry() throws Exception {
        var f = fixture(true, true, false);
        missingPeriod(f);
        var sunday = DAY.plusDays(6);
        clock.time.set(at(sunday.plusDays(1), 0, 0, 0));
        var log = manual.create(f.employee(), new CreateManualLogRequest(
                sunday, CHECK_IN, at(sunday, 8, 0, 0), "Off day", code(), null), OWNER);
        long issue = id("select id from attendance_issues where log_id=? and code='UNSCHEDULED_ATTENDANCE'", log.id());
        var action = ReviewAction.ACKNOWLEDGED_NO_ACTION;
        tx().executeWithoutResult(status -> {
            reviews.review(f.employee(), issue, new ReviewRequest(action, "No work performed"), OWNER);
            status.setRollbackOnly();
        });
        assertThat(count("select count(*) from attendance_issues where id=? and state='OPEN'", issue)).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=?", issue))
                .isZero();
        review(f, issue, OWNER, action.name(), "No work performed").andExpect(status().isOk());
        assertThat(count("select count(*) from attendance_issues where id=? and state='RESOLVED' "
                + "and resolution=? and overtime_match_id is null", issue, action.name())).isOne();
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void exceptionCorrectionExcludesOnlyReviewedLogAndRecalculates(SourceType source) throws Exception {
        var f = fixture(true, true, false);
        if (source == SourceType.CORRECTED) readerCorrection(f);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var log = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        long issue = id("select issue_id from reviewable_attendance_issues where log_id=?", log.id());
        long prior = id("select run_id from reviewable_attendance_issues where issue_id=?", issue);
        id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cs.cycle_id,?,?,? from attendance_cycle_schedules cs
                join reviewable_attendance_issues v on v.schedule_id=cs.schedule_id where v.issue_id=? returning id
                """, DAY, DAY.plusDays(6), ownerId, issue);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceExceptionFoundation.RESOLVE);
        String action = "ATTENDANCE_CORRECTION";
        review(f, issue, actor, action, "Erroneous extra punch").andExpect(status().isOk())
                .andExpect(jsonPath("$.resolution").value(action));
        review(f, issue, actor, action, "Retry").andExpect(status().isConflict());
        var run = calculations.calculate(f.employee(), new CalculateRequest(DAY, "Verify"), OWNER);
        assertThat(run.sourceType()).isEqualTo(source.name());
        assertThat(run.id()).isNotEqualTo(prior);
        assertThat(run.matches()).anyMatch(m -> m.logId().equals(log.id()) && "EXCLUDED".equals(m.status()));
        assertThat(run.blockingIssueIds()).hasSize(1);
        assertThat(count("select count(*) from reviewable_attendance_issues where issue_id=? and code='INCOMPLETE'",
                run.blockingIssueIds().getFirst())).isOne();
        assertThat(count("select count(*) from attendance_logs where employee_id=?", f.employee())).isEqualTo(2);
        assertThat(count("select count(*) from attendance_log_revisions where log_id=?", log.id())).isZero();
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=? and action=?",
                issue, action)).isOne();
    }

    @Test
    void exceptionCorrectionRollsBackWhenRecalculationCannotFinish() throws Exception {
        var f = fixture(true, true, false);
        missingPeriod(f);
        var log = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        long issue = id("select issue_id from reviewable_attendance_issues where log_id=?", log.id());
        clock.time.set(at(DAY, 11, 0, 0));
        review(f, issue, OWNER, "ATTENDANCE_CORRECTION", "Wait for shift end").andExpect(status().isConflict());
        assertThat(count("select count(*) from reviewable_attendance_issues where issue_id=?", issue)).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=?", issue))
                .isZero();
    }

    @Test
    void exceptionCorrectionRecalculatesMovedLogOnEveryAffectedDay() throws Exception {
        var f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var sunday = DAY.plusDays(6);
        clock.time.set(at(sunday.plusDays(1), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, sunday, 8, 0, 0), OWNER);
        long issue = id("select issue_id from reviewable_attendance_issues where log_id=? and code='UNSCHEDULED_ATTENDANCE'",
                raw.id());
        missingPeriod(f);
        review(f, issue, OWNER, "ATTENDANCE_CORRECTION", "Remove invalid evidence").andExpect(status().isOk());
        assertThat(count("""
                select count(distinct r.work_date) from current_attendance_calculations r
                join attendance_calculation_matches m on m.run_id=r.id where m.log_id=?
                    and r.work_date in (?,?) and m.status='EXCLUDED' and m.excluded
                """, raw.id(), DAY, sunday)).isEqualTo(2);
        assertThat(count("select count(*) from attendance_log_revisions where log_id=?", raw.id())).isOne();
    }

    @Test
    void exceptionCorrectionRequiresReplacementAtCommitEvenWithAudit() {
        var f = fixture(true, true, false);
        long period = missingPeriod(f);
        var log = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        long issue = id("select issue_id from reviewable_attendance_issues where log_id=?", log.id());
        assertThatThrownBy(() -> tx().executeWithoutResult(status -> {
            jdbc.update("""
                    insert into audit_logs(actor_id,actor_username,action,entity_type,entity_id,reason,occurred_at,after_data)
                    select ?,?,'ATTENDANCE_CORRECTION','AttendanceIssue',issue_id,'Missing run',
                        current_timestamp at time zone 'UTC',jsonb_build_object('schemaVersion',1,'values',
                            jsonb_build_object('periodId',cast(? as text),'runId',run_id::text,'sourceType',source_type))
                    from reviewable_attendance_issues where issue_id=?
                    """, ownerId, OWNER, period, issue);
            assertThat(jdbc.update("""
                    update attendance_issues set state='RESOLVED',resolution='ATTENDANCE_CORRECTION',
                        resolved_at=current_timestamp,resolved_by_id=?,resolution_reason='Missing run' where id=?
                    """, ownerId, issue)).isOne();
        })).hasStackTraceContaining("ATTENDANCE_CORRECTION_REQUIRES_RECALCULATION");
        assertThat(count("select count(*) from reviewable_attendance_issues where issue_id=?", issue)).isOne();
        assertThat(count("select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id=?", issue))
                .isZero();
    }

    private long approveMorningLeave(Fixture f) {
        clock.time.set(at(DAY.minusDays(1), 9, 0, 0));
        var draft = leaveRequests.save(f.employee(), null, new LeaveRequestDtos.Draft(UUID.randomUUID(), null,
                LeaveRequestDtos.Type.UNPAID_LEAVE, "Morning leave",
                List.of(new LeaveRequestDtos.Detail(DAY, LeaveRequestDtos.Unit.MORNING_SHIFT))), OWNER);
        var sent = leaveRequests.submit(f.employee(), draft.id(),
                new LeaveRequestDtos.Submit(UUID.randomUUID(), draft.version()), OWNER);
        String dispatcher = member(), approver = member();
        grant(dispatcher, "ORGANIZATION", "leave.reroute");
        grant(approver, "ORGANIZATION", "leave.approve_hr");
        long account = id("select id from user_accounts where username=?", approver);
        var ready = leaveWorkflow.act(f.employee(), sent.id(), new LeaveWorkflowDtos.Command(UUID.randomUUID(),
                sent.version(), LeaveWorkflowDtos.Operation.REROUTE, account, "Cover vacancy"), dispatcher);
        var approved = leaveWorkflow.act(f.employee(), sent.id(), new LeaveWorkflowDtos.Command(UUID.randomUUID(),
                ready.version(), LeaveWorkflowDtos.Operation.APPROVE, null, "Approved"), approver);
        assertThat(approved.status()).isEqualTo("APPROVED");
        endDay();
        return sent.id();
    }

    @Test
    void exceptionLeaveConflictRequiresSourceCorrection() throws Exception {
        var f = fixture(true, true, false);
        long request = approveMorningLeave(f);
        long period = missingPeriod(f);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "Replay after approval"), OWNER);
        assertThat(count("select count(*) from attendance_issues where leave_request_id=?", request)).isOne();
        long issue = id("""
                select id from attendance_issues where leave_request_id=? and scheduled_shift_id=? and log_id=?
                    and state='OPEN' and blocking and code='LEAVE_ATTENDANCE_CONFLICT' and leave_revision=0
                """, request, f.base(), raw.id());
        assertThat(periodReadiness.read(period, OWNER).blockedEmployees().getFirst().days().getFirst().reasons())
                .contains("LEAVE_ATTENDANCE_CONFLICT");
        review(f, issue, OWNER, "ACKNOWLEDGED_NO_ACTION", "Cannot waive leave").andExpect(status().isBadRequest());
        review(f, issue, OWNER, "ACCEPT_AS_INCOMPLETE", "Cannot waive leave").andExpect(status().isBadRequest());
        review(f, issue, OWNER, "ATTENDANCE_CORRECTION", "Invalid punch").andExpect(status().isOk());
        assertThat(count("select count(*) from leave_effective_slots where request_id=?", request)).isOne();
        assertThat(count("select count(*) from attendance_issues where employee_id=? and state='OPEN'", f.employee())).isZero();
        assertThat(count("select count(*) from attendance_logs where id=?", raw.id())).isOne();
    }

    @Test
    void exceptionLeaveCorrectionMovesConflictWithoutRewritingOriginal() {
        var f = fixture(true, true, false);
        long request = approveMorningLeave(f);
        var log = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var next = DAY.plusDays(1);
        clock.time.set(at(next.plusDays(1), 0, 0, 0));
        var other = manual.create(f.employee(), new CreateManualLogRequest(
                next, CHECK_IN, at(next, 8, 0, 0), "Second day", code(), null), OWNER);
        long asset = id("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('a',64),'application/pdf',12,'LEAVE',?,CURRENT_TIMESTAMP) returning id
                """, code(), ownerId);
        var command = new LeaveRequestDtos.Correction(UUID.randomUUID(), 0L, f.base(),
                new LeaveRequestDtos.Detail(next, LeaveRequestDtos.Unit.MORNING_SHIFT), asset, "Correct leave date");
        var result = leaveCorrections.correct(f.employee(), request, command, OWNER);
        assertThat(leaveCorrections.correct(f.employee(), request, command, OWNER)).isEqualTo(result);
        assertThat(count("""
                select count(*) from attendance_issues where leave_request_id=? and log_id=? and leave_revision=0
                    and scheduled_shift_id=? and state='RESOLVED' and resolution='SOURCE_RESOLVED'
                """, request, log.id(), f.base())).isOne();
        assertThat(count("""
                select count(*) from attendance_issues where leave_request_id=? and log_id=? and leave_revision=1
                    and scheduled_shift_id=? and state='OPEN' and blocking
                """, request, other.id(), result.afterShiftId())).isOne();
    }

    @Test
    void exceptionLeaveProjectionAndVoidKeepMatchedEvidenceUntilLastConflictIsGone() {
        var f = fixture(true, true, false);
        long request = approveMorningLeave(f);
        long period = missingPeriod(f);
        var day = new CalculateRequest(DAY, "Check approved coverage");
        var empty = calculations.calculate(f.employee(), day, OWNER);
        assertThat(empty.results().getFirst().presence()).isEqualTo("EXCUSED_LEAVE");
        assertThat(empty.results().getFirst().coveringReason()).isEqualTo("APPROVED_LEAVE");
        assertThat(count("select count(*) from current_attendance_leave_results where request_id=?", request)).isOne();
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        String conflicts = "select count(*) from attendance_issues where leave_request_id=? and state='OPEN'";
        assertThat(calculations.calculate(f.employee(), day, OWNER).blockingIssueIds()).hasSize(2);
        assertThat(count(conflicts, request)).isEqualTo(2);
        var blocked = reader.readiness(f.employee(), period, OWNER).days().getFirst();
        assertThat(blocked.workDate()).isEqualTo(DAY);
        assertThat(blocked.reasons()).contains("LEAVE_ATTENDANCE_CONFLICT", "OPEN_ISSUES");
        assertThat(blocked.issueIds()).hasSize(2);
        revisions.voidLog(f.employee(), in.id(), voidRequest(0, DAY), OWNER);
        assertThat(count(conflicts, request)).isOne();
        revisions.voidLog(f.employee(), out.id(), voidRequest(0, DAY), OWNER);
        assertThat(count(conflicts, request)).isZero();
        assertThat(reader.readiness(f.employee(), period, OWNER).days())
                .noneMatch(d -> d.workDate().equals(DAY));
        var result = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER)
                .days().getFirst().calculation().results().getFirst();
        assertThat(result.presence()).isEqualTo("EXCUSED_LEAVE");
        assertThat(result.normalWorkingSeconds()).isZero();
    }

    @Test
    void exceptionQueryReportsOnlyScopedHistoryAndStablePages() throws Exception {
        var f = fixture(true, true, false);
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where calculation_run_id=?", first.calculation().runId());
        var second = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        String url = "/api/attendance/employees/" + f.employee() + "/exceptions";
        String range = "?from=" + DAY + "&to=" + DAY.plusDays(1);
        String actor = member();
        mvc.perform(get(url + range)).andExpect(status().isUnauthorized());
        mvc.perform(get(url + range).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        var before = readerCounts();
        mvc.perform(get(url + range + "&size=1&page=1&state=OPEN").with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.total").value(2)).andExpect(jsonPath("$.issues.items.length()").value(1))
                .andExpect(jsonPath("$.issues.items[0].runId").value(second.calculation().runId()));
        mvc.perform(get(url + range + "&state=RESOLVED&code=INCOMPLETE").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues.total").value(1))
                .andExpect(jsonPath("$.issues.items[0].blocking").value(false));
        var response = mvc.perform(get(url + "/" + issue + "/history").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issue.resolution").value("SOURCE_RESOLVED"))
                .andExpect(jsonPath("$.issue.sourceType").value("BASE"))
                .andExpect(jsonPath("$.issue.runId").value(first.calculation().runId()))
                .andExpect(jsonPath("$.resolvingRunId").value(second.calculation().runId())).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("grant", "storageKey", "authority");
        mvc.perform(get(url + "/" + issue + "/history?workDate=" + DAY.plusDays(1)).with(user(actor)))
                .andExpect(status().isNotFound());
        mvc.perform(get(url + range + "&size=101").with(user(actor))).andExpect(status().isBadRequest());
        mvc.perform(get(url + "?from=" + DAY + "&to=" + DAY).with(user(actor))).andExpect(status().isBadRequest());
        assertThat(readerCounts()).isEqualTo(before);
    }

    @Test
    void periodReadinessAllowsCalculatedAbsenceAndReportsLateBlockingIssue() {
        var f = fixture(true, true, false);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY, ownerId, f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No attendance"), OWNER);
        periodService.review(period, new StartReview(0L, "Check absence"), OWNER);
        var before = readerCounts();
        assertThat(periodReadiness.read(period, OWNER).ready()).isTrue();
        assertThat(readerCounts()).isEqualTo(before);
        long issue = id("""
                insert into attendance_issues(period_id,employee_id,code,blocking,details,created_by_id)
                values (?,?,'PENDING_CORRECTION',true,'Late evidence',?) returning id
                """, period, f.employee(), ownerId);
        var report = periodReadiness.read(period, OWNER);
        assertThat(report.ready()).isFalse();
        assertThat(report.reasons()).contains("OPEN_ISSUES");
        assertThat(report.blockedEmployees().getFirst().days().getFirst().issueIds()).containsExactly(issue);
        assertThat(report.blockingIssuesByCode()).containsEntry("PENDING_CORRECTION",1L);
    }

    @Test
    void periodReadinessNeverFiltersOutASecondEmployeeOrAnUnreviewedPeriod() throws Exception {
        var f = fixture(false, false, false);
        long period = openPeriod(f);
        var actor = member();
        grant(actor, "SELF", AttendanceReadService.VIEW);
        grant(actor, "ORGANIZATION", Action.MANAGE.permission);
        long other = id("select employee_id from user_accounts where username=?", actor);
        assignments.create(other, new AssignmentCreateRequest(f.schedule(), LocalDate.of(2031, 2, 5), "Additional"), OWNER);
        String url = "/api/attendance/periods/" + period + "/finalization-readiness";
        mvc.perform(get(url).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        mvc.perform(get(url).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeCount").value(2))
                .andExpect(jsonPath("$.blockedEmployees.length()").value(2))
                .andExpect(jsonPath("$.blockedEmployees[1].days[0].workDate").value("2031-02-05"))
                .andExpect(jsonPath("$.ready").value(false));
        jdbc.update("update attendance_periods set state='REVIEWING',version=version+1 where id=?", period);
        assertThat(periodReadiness.read(period, actor).reasons()).contains("MISSING_REVIEW", "PERIOD_NOT_ENDED");
        jdbc.update("update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?",
                f.employee());
        mvc.perform(get(url).with(user(actor))).andExpect(status().isForbidden());
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        mvc.perform(get(url).with(user(actor))).andExpect(status().isOk());
    }

    @Test
    void exceptionQueryReadinessRequiresReviewAndNoRemainingBlocker() throws Exception {
        var f = fixture(true, true, false);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY, ownerId, f.schedule());
        String url = "/api/attendance/employees/" + f.employee() + "/periods/" + period + "/finalization-readiness";
        String whole = "/api/attendance/periods/" + period + "/finalization-readiness";
        mvc.perform(get(whole).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.reasons[0]").value("NOT_REVIEWING"))
                .andExpect(jsonPath("$.blockedEmployees[0].days[0].reasons[0]").value("NOT_CALCULATED"));
        mvc.perform(get(url).with(user(member()))).andExpect(status().isForbidden());
        mvc.perform(get(url).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeReady").value(false))
                .andExpect(jsonPath("$.reasons[0]").value("NOT_REVIEWING"))
                .andExpect(jsonPath("$.days[0].reasons[0]").value("NOT_CALCULATED"));
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where employee_id=? and state='OPEN'", f.employee());
        periodService.review(period, new StartReview(0L, "Review unresolved attendance"), OWNER);
        mvc.perform(get(whole).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.blockedEmployees[0].days[0].issueIds[0]").value(issue));
        mvc.perform(get(url).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeReady").value(false))
                .andExpect(jsonPath("$.days[0].issueIds[0]").value(issue));
        review(f, issue, OWNER, "ACCEPT_AS_INCOMPLETE", "Evidence unavailable").andExpect(status().isOk());
        var before = readerCounts();
        var resolved = reader.exceptionHistory(f.employee(), issue, null, OWNER);
        assertThat(resolved.periodId()).isEqualTo(period);
        assertThat(resolved.resolutionReason()).isEqualTo("Evidence unavailable");
        mvc.perform(get(url).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeReady").value(true)).andExpect(jsonPath("$.days.length()").value(0));
        mvc.perform(get(whole).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(true)).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.blockedEmployees.length()").value(0));
        assertThat(readerCounts()).isEqualTo(before);
        assertThat(count("select count(*) from attendance_periods where id=? and state='REVIEWING'",period)).isOne();
    }

    @Test
    void exceptionQueryMissingRequestStaysOnItsShiftEvenWithWeekLongPeriod() {
        var f = fixture(true, true, false);
        long period = missingPeriod(f);
        var self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        var request = missing.submitSelf(missingInput(f, 8), self);
        var page = reader.exceptions(f.employee(), DAY, DAY.plusDays(7), null, null, 0, 50, OWNER);
        assertThat(page.issues().total()).isOne();
        var issue = page.issues().items().getFirst();
        assertThat(issue.workDate()).isEqualTo(DAY);
        assertThat(reader.exceptionHistory(f.employee(), issue.issueId(), null, OWNER).missingRequestId())
                .isEqualTo(request.requestId());
        var report = reader.readiness(f.employee(), period, OWNER);
        assertThat(report.reasons()).contains("PERIOD_NOT_ENDED");
        assertThat(periodReadiness.read(period, OWNER).blockedEmployees().getFirst().days()).isEqualTo(report.days());
        assertThat(report.days().stream().filter(d -> d.issueIds().contains(issue.issueId()))
                .map(d -> d.workDate())).containsExactly(DAY);
        assertThat(reader.current(f.employee(), DAY.plusDays(1), DAY.plusDays(2), OWNER)
                .days().getFirst().openBlockingIssues()).isEmpty();
        missingWorkflow.act(request.requestId(), workflowCommand(request, Operation.WITHDRAW), self);
        assertThat(reader.exceptionHistory(f.employee(), issue.issueId(), null, OWNER).issue().blocking()).isFalse();
    }

    @Test
    void exceptionQuerySeparatesCorrectedHistoryFromStaleBaseAndRequiresProtectedView() throws Exception {
        var f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long original = id("select id from attendance_issues where calculation_run_id=?", raw.calculation().runId());
        var correction = readerCorrection(f);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cs.cycle_id,?,?,? from attendance_cycle_schedules cs
                join schedule_source_corrections c on c.schedule_id=cs.schedule_id where c.id=? returning id
                """, DAY, DAY, ownerId, correction.id());
        assertThat(reader.readiness(f.employee(), period, OWNER).days().getFirst().reasons())
                .contains("STALE", "OPEN_ISSUES");
        var corrected = calculations.calculate(f.employee(), new CalculateRequest(DAY, "Reconcile"), OWNER);
        var history = reader.exceptionHistory(f.employee(), original, null, OWNER);
        assertThat(history.issue().sourceType()).isEqualTo(SourceType.BASE);
        assertThat(history.resolvingSource()).isEqualTo(SourceType.CORRECTED);
        assertThat(history.resolvingRunId()).isEqualTo(corrected.id());
        assertThat(reader.exceptionHistory(f.employee(), corrected.blockingIssueIds().getFirst(), null, OWNER)
                .issue().sourceType()).isEqualTo(SourceType.CORRECTED);
        var actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        String daily = "/api/attendance/exceptions?workDate=" + DAY + "&code=INCOMPLETE&blocking=true&size=1";
        String context = "/api/attendance/employees/" + f.employee() + "/exceptions/"
                + corrected.blockingIssueIds().getFirst() + "/review-context?workDate=" + DAY;
        mvc.perform(get(daily).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.total").value(1))
                .andExpect(jsonPath("$.issues.items[0].employee.id").value(f.employee()));
        mvc.perform(get(context).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.options").isEmpty());
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null where employee_id=?
                """, f.employee());
        assertThatThrownBy(() -> reader.exceptionHistory(f.employee(), original, null, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.readiness(f.employee(), period, actor))
                .isInstanceOf(AccessDeniedException.class);
        mvc.perform(get(daily).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.total").value(0)).andExpect(jsonPath("$.issues.items").isEmpty());
        mvc.perform(get(context).with(user(actor))).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void exceptionTrackingPreservesEvidenceAcrossReplayAndRecalculation(SourceType source) {
        Fixture f = fixture(true, true, false);
        boolean corrected = source == SourceType.CORRECTED;
        if (corrected) readerCorrection(f);
        var request = new CalculateRequest(DAY, "Check exception sources");
        calculations.calculate(f.employee(), request, OWNER);
        assertThat(count("select count(*) from attendance_issues where employee_id=? and state='OPEN' and blocking",
                f.employee())).isZero();

        manual.create(f.employee(), input(CHECK_IN, 8, 10, 0), OWNER);
        var extra = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        var run = calculations.calculate(f.employee(), request, OWNER);
        String key = corrected ? "source_reconciliation_run_id" : "calculation_run_id";
        String where = " from attendance_issues where " + key + "=? and blocking";
        assertThat(run.blockingIssueIds()).containsExactlyElementsOf(
                jdbc.queryForList("select id" + where + " and state='OPEN' order by id", Long.class, run.id()));
        assertThat(count("select count(*)" + where + " and code='INCOMPLETE' and scheduled_shift_id "
                + (corrected ? "is null" : "=" + f.base()), run.id())).isOne();
        assertThat(count("select count(*)" + where + " and code='UNMATCHED' and log_id=? and scheduled_shift_id is null",
                run.id(), extra.id())).isOne();
        assertThat(calculations.calculate(f.employee(), request, OWNER).id()).isEqualTo(run.id());
        assertThat(count("select count(*)" + where, run.id())).isEqualTo(2);
        assertThat(jdbc.update("insert into attendance_issues(employee_id," + key
                + ",log_id,code,blocking,details,created_by_id) values (?,?,?,'UNMATCHED',true,'Retry',?)"
                + " on conflict do nothing", f.employee(), run.id(), extra.id(), ownerId)).isZero();

        manual.create(f.employee(), input(CHECK_OUT, 11, 55, 0), OWNER);
        var next = calculations.calculate(f.employee(), request, OWNER);
        assertThat(count("select count(*)" + where + " and state='RESOLVED'", run.id())).isEqualTo(2);
        assertThat(count("select count(*)" + where + " and state='OPEN' and code='UNMATCHED'", next.id())).isOne();
        assertThat(reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER)
                .days().getFirst().openBlockingIssues()).extracting(i -> i.code()).containsExactly("UNMATCHED");
    }
    @Test
    void exceptionFoundationLocksExactBaseResultAndRejectsResolvedIssue() {
        Fixture f = fixture(true, true, false);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where calculation_run_id=? and code='INCOMPLETE'",
                in.calculation().runId());
        var row = issueRows.findById(issue).orElseThrow();
        var ctx = tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, OWNER));
        assertThat(ctx.sourceType()).isEqualTo(SourceType.BASE);
        assertThat(ctx.workDate()).isEqualTo(DAY);
        assertThat(ctx.runId()).isEqualTo(in.calculation().runId()).isEqualTo(row.getCalculationRunId());
        assertThat(ctx.resultId()).isNotNull().isEqualTo(row.getCalculationResultId());
        assertThat(ctx.logId()).isNull();
        assertThat(ctx.actorId()).isEqualTo(ownerId);
        assertThat(ctx.grant().source()).isEqualTo("SYSTEM_OWNER");
        assertThat(count("select count(*) from attendance_issues where id=? and blocking and state='OPEN'", issue)).isOne();
        long other = joined(LocalDate.of(2020,1,1), departmentId, teamId);
        assertThatThrownBy(() -> tx().execute(status -> exceptions.lockCalculationIssue(other, issue, OWNER)))
                .isInstanceOf(ResourceNotFoundException.class);
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        assertThatThrownBy(() -> tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, OWNER)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void exceptionFoundationKeepsCorrectedRunDistinctFromSupersededBase() {
        Fixture f = fixture(true, true, false);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        long original = id("select id from attendance_issues where calculation_run_id=? and code='INCOMPLETE'",
                in.calculation().runId());
        readerCorrection(f);
        assertThatThrownBy(() -> tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), original, OWNER)))
                .isInstanceOf(ConflictException.class);
        var run = calculations.calculate(f.employee(), new CalculateRequest(DAY, "Reconcile"), OWNER);
        long issue = id("select id from attendance_issues where source_reconciliation_run_id=? and code='INCOMPLETE'",
                run.id());
        var row = issueRows.findById(issue).orElseThrow();
        var ctx = tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, OWNER));
        assertThat(ctx.sourceType()).isEqualTo(SourceType.CORRECTED);
        assertThat(ctx.runId()).isEqualTo(run.id()).isEqualTo(row.getSourceReconciliationRunId());
        assertThat(ctx.resultId()).isNotNull().isEqualTo(row.getSourceReconciliationResultId());
        assertThat(row.getCalculationRunId()).isNull();
    }

    @Test
    void exceptionFoundationRequiresScopedActionAndProtectedGrantForLog() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 10, 0, 0), OWNER);
        long issue = id("select id from attendance_issues where log_id=? and code='UNMATCHED'", raw.id());
        String actor = member();
        grant(actor, "SELF", AttendanceExceptionFoundation.RESOLVE);
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, actor)))
                .isInstanceOf(AccessDeniedException.class);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null,
                effective_to=? where employee_id=?
                """, DAY, f.employee());
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY, null);
        long role = grant(actor, "ORGANIZATION", AttendanceExceptionFoundation.RESOLVE);
        assertThatThrownBy(() -> tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, actor)))
                .isInstanceOf(AccessDeniedException.class);
        long extra = grant(actor, "ORGANIZATION", AttendanceExceptionFoundation.PROTECTED);
        var ctx = tx().execute(status -> exceptions.lockCalculationIssue(f.employee(), issue, actor));
        assertThat(ctx.logId()).isEqualTo(raw.id());
        assertThat(ctx.resultId()).isNull();
        assertThat(ctx.grant().roleId()).isEqualTo(role);
        assertThat(ctx.protectedGrant().roleId()).isEqualTo(extra);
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
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            Long run = jdbc.queryForObject("select id from current_attendance_calculations where employee_id=?",
                    Long.class, f.employee());
            for (String zone : java.util.List.of("UTC", "Asia/Bangkok", "America/New_York")) {
                jdbc.queryForObject("select set_config('TimeZone',?,true)", String.class, zone);
                assertThat(count("select count(*) from current_attendance_calculations where id=?", run)).isOne();
            }
        });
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

    private void appointDepartmentManager(String actor) {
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
    }

    @Test
    void departmentGrantUsesActualManagementAppointment() {
        Fixture f = fixture(true, true, false);
        String actor = member();
        appointDepartmentManager(actor);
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
    void missingQueryPagesByWorkDateAndStatusAndPreservesTerminalHistory() throws Exception {
        Fixture f = fixture(true, true, false);
        String self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        var first = missing.submitSelf(missingInput(f, 8), self);
        missingWorkflow.act(first.requestId(), workflowCommand(first, Operation.WITHDRAW), self);
        var second = missing.submitSelf(missingInput(f, 8), self);
        missingWorkflow.act(second.requestId(), workflowCommand(second, Operation.REJECT), OWNER);
        var last = missing.submitSelf(missingInput(f, 8), self);
        assertThat(count("""
                select count(*) from attendance_issues where code='PENDING_MISSING_ATTENDANCE'
                and missing_request_id in (?,?) and state='RESOLVED' and resolution='SOURCE_RESOLVED'
                """, first.requestId(), second.requestId())).isEqualTo(2);
        assertThat(count("""
                select count(*) from attendance_issues where code='PENDING_MISSING_ATTENDANCE'
                and missing_request_id=? and state='OPEN' and blocking
                """, last.requestId())).isOne();
        String base = "/api/attendance/missing-requests/employees/" + f.employee();
        String range = "?from=" + DAY + "&to=" + DAY.plusDays(1);
        String detail = base + "/" + last.requestId();
        for (String path : List.of(base+range, detail, detail+"/history")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(user(self))).andExpect(status().isForbidden());
        }
        grant(self, "SELF", AttendanceReadService.VIEW);
        long audits = count("select count(*) from audit_logs");
        assertThat(reader.current(f.employee(), DAY, DAY.plusDays(1), self)
                .days().getFirst().openBlockingIssues()).extracting(issue -> issue.code())
                .containsExactly("PENDING_MISSING_ATTENDANCE");
        mvc.perform(get(base + range + "&size=1&page=1").with(user(self)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].requestId").value(second.requestId()))
                .andExpect(jsonPath("$.items[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.items[0].reason").doesNotExist());
        mvc.perform(get(base + range + "&status=PENDING").with(user(self)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].requestId").value(last.requestId()));
        mvc.perform(get(base + range + "&size=1&page=9").with(user(self)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(detail).with(user(self))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingTaskId").isNumber())
                .andExpect(jsonPath("$.reason").value("Missing entry"))
                .andExpect(jsonPath("$.request.version").value(last.version()));
        mvc.perform(get(base+"/"+first.requestId()+"/history").with(user(self)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events[1].action").value("WITHDRAWN"))
                .andExpect(jsonPath("$.events[1].reason").value("Review missing attendance"));
        var rejection = missingQueries.history(f.employee(), second.requestId(), self).events().getLast();
        assertThat(rejection.action()).isEqualTo("REJECTED");
        assertThat(rejection.actorId()).isEqualTo(ownerId);
        assertThat(missingQueries.list(f.employee(), DAY.minusDays(1), DAY, null, 0, 10, self).total()).isZero();
        for (String invalid : List.of("", range+"&page=-1", range+"&size=101", range+"&status=UNKNOWN",
                "?from="+DAY+"&to="+DAY.plusDays(367)))
            mvc.perform(get(base+invalid).with(user(self))).andExpect(status().isBadRequest());
        assertThat(count("select count(*) from audit_logs")).isEqualTo(audits);
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void missingQueryChecksTargetOwnershipScopeAndProtectedHistory() throws Exception {
        Fixture f = fixture(true, true, false);
        String self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), self);
        String other = member();
        long otherId = id("select employee_id from user_accounts where username=?", other);
        grant(other, "SELF", AttendanceReadService.VIEW);
        grant(other, "ORGANIZATION", MissingAttendanceService.APPROVE);
        String base = "/api/attendance/missing-requests/employees/";
        String queue = "/api/attendance/missing-requests/queue";
        mvc.perform(get(queue).with(user(other))).andExpect(status().isForbidden());
        for (String suffix : List.of("", "/history")) {
            mvc.perform(get(base+f.employee()+"/"+r.requestId()+suffix).with(user(other)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(base+otherId+"/"+r.requestId()+suffix).with(user(other)))
                    .andExpect(status().isNotFound());
        }
        grant(other, "ORGANIZATION", AttendanceReadService.VIEW);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null,
                    effective_to=? where employee_id=?
                """, DAY, f.employee());
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY, null);
        assertThatThrownBy(() -> missingQueries.list(f.employee(), DAY, DAY.plusDays(1), null, 0, 10, other))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> missingQueries.history(f.employee(), r.requestId(), other))
                .isInstanceOf(AccessDeniedException.class);
        mvc.perform(get(queue).with(user(other))).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.total").value(0)).andExpect(jsonPath("$.departments").isEmpty());
        grant(other, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(missingQueries.history(f.employee(), r.requestId(), other).events()).hasSize(1);
        mvc.perform(get(queue).param("status","PENDING").param("search","#"+r.requestId()).param("size","1").with(user(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requests.total").value(1))
                .andExpect(jsonPath("$.requests.items[0].employee.id").value(f.employee()));
        mvc.perform(get(base+f.employee()+"/"+r.requestId()+"/review").with(user(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void missingQueryChecksDepartmentAcrossWholeRangeAndShowsDeferredApproval() {
        Fixture f = fixture(true, true, false);
        String self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), self);
        var decision = missingWorkflow.act(r.requestId(), workflowCommand(r, Operation.APPROVE), OWNER);
        String manager = member();
        grant(manager, "DEPARTMENT", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> missingQueries.detail(f.employee(), r.requestId(), manager))
                .isInstanceOf(AccessDeniedException.class);
        appointDepartmentManager(manager);
        var detail = missingQueries.detail(f.employee(), r.requestId(), manager);
        assertThat(detail.request().status().name()).isEqualTo("APPROVED");
        assertThat(detail.decisionId()).isEqualTo(decision.decisionId());
        assertThat(detail.logId()).isNull();
        assertThat(detail.runId()).isNull();
        assertThat(missingQueries.history(f.employee(), r.requestId(), manager).events())
                .extracting(event -> event.action()).containsExactly("SUBMITTED", "APPROVED");
        long department = id("insert into departments(code,name) values (?,?) returning id", code(), code());
        long team = id("insert into teams(code,name,department_id) values (?,?,?) returning id",
                code(), code(), department);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?",
                DAY.plusDays(1), f.employee());
        placement(f.employee(), "EMPLOYEE", department, team, DAY.plusDays(1), DAY.plusDays(2));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(2), null);
        assertThat(missingQueries.list(f.employee(), DAY, DAY.plusDays(1), null, 0, 10, manager).total()).isOne();
        assertThatThrownBy(() -> missingQueries.list(f.employee(), DAY, DAY.plusDays(3), null, 0, 10, manager))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void missingQueryPinsOriginalRunAndSeparatesIntakeFromApprovalAndApplication() throws Exception {
        Fixture f = fixture(true, true, false);
        missingPeriod(f);
        String hr = member();
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        long sender = id("select id from user_accounts where username=?", hr);
        long evidence = asset(sender);
        Instant received = at(DAY, 9, 0, 0);
        var r = missing.submitOnBehalf(f.employee(), new OnBehalfRequest(
                missingInput(f, 8), received, evidence), hr);
        var approved = missingWorkflow.act(r.requestId(), workflowCommand(r, Operation.APPROVE), OWNER);
        long original = id("select id from current_attendance_calculations where employee_id=?", f.employee());
        String self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        grant(self, "SELF", AttendanceReadService.VIEW);
        var out = missing.submitSelf(new SelfRequest(UUID.randomUUID(), f.base(), CHECK_OUT,
                at(DAY, 12, 0, 0), "Missing checkout"), self);
        missingWorkflow.act(out.requestId(), workflowCommand(out, Operation.APPROVE), OWNER);
        assertThat(id("select id from current_attendance_calculations where employee_id=?", f.employee()))
                .isNotEqualTo(original);
        var detail = missingQueries.detail(f.employee(), r.requestId(), self);
        assertThat(detail.runId()).isEqualTo(original);
        assertThat(detail.evidenceAssetId()).isEqualTo(evidence);
        assertThat(detail.pendingTaskId()).isNull();
        assertThat(detail.decisionId()).isEqualTo(approved.decisionId());
        var events = missingQueries.history(f.employee(), r.requestId(), self).events();
        assertThat(events).extracting(e -> e.action()).containsExactly("RECEIVED", "SUBMITTED", "APPROVED", "APPLIED");
        assertThat(events.getFirst().occurredAt()).isEqualTo(received);
        assertThat(events.get(1).actorId()).isEqualTo(sender);
        assertThat(events.get(2).actorId()).isEqualTo(ownerId);
        assertThat(events.getLast().runId()).isEqualTo(original);
        assertThat(events.getLast().logId()).isEqualTo(detail.logId()).isNotNull();
        var response = mvc.perform(get("/api/attendance/missing-requests/employees/"+f.employee()+"/"+r.requestId()
                +"/history").with(user(self))).andExpect(status().isOk()).andReturn();
        assertThat(response.getResponse().getContentAsString())
                .doesNotContain("requestKey", "storageKey", "authority", "routingSnapshot", "idempotencyKey");
    }

    @Test
    void missingApplicationRecalculatesBothEventsAndReplaysWithoutDuplication() throws Exception {
        Fixture f = fixture(true, true, false);
        missingPeriod(f);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var in = missing.submitSelf(missingInput(f, 8), sender);
        var out = missing.submitSelf(new SelfRequest(UUID.randomUUID(), f.base(), CHECK_OUT,
                at(DAY, 12, 0, 0), "Missing checkout"), sender);
        String approver = member();
        grant(approver, "ORGANIZATION", MissingAttendanceService.APPROVE);
        String inbox = "/api/my-tasks/work";
        mvc.perform(get(inbox).with(user(approver))).andExpect(status().isForbidden());
        grant(approver, "ORGANIZATION", AttendanceReadService.VIEW);
        mvc.perform(get(inbox).param("size","1").with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(2)).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].requestId").value(out.requestId()));
        mvc.perform(get(inbox).param("size","1").param("page","1").with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].requestId").value(in.requestId()));
        mvc.perform(get(inbox).param("page","-1").with(user(approver))).andExpect(status().isBadRequest());
        mvc.perform(get(inbox).param("kind","OVERTIME").with(user(approver))).andExpect(status().isForbidden());
        var command = workflowCommand(in, Operation.APPROVE);
        var first = missingWorkflow.act(in.requestId(), command, approver);
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(count("""
                select count(*) from attendance_issues where missing_request_id=? and state='OPEN' and blocking
                """, out.requestId())).isOne();
        assertThat(missingWorkflow.act(in.requestId(), command, approver)).isEqualTo(first);
        assertThat(missingWorkflow.act(out.requestId(), workflowCommand(out, Operation.APPROVE), approver)
                .status()).isEqualTo("COMPLETED");
        mvc.perform(get(inbox).with(user(approver))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
        assertThat(count("""
                select count(*) from current_attendance_calculations c
                join attendance_calculation_results r on r.run_id=c.id
                join attendance_logs i on i.id=r.in_log_id join attendance_logs o on o.id=r.out_log_id
                where r.scheduled_shift_id=? and i.missing_request_id=? and o.missing_request_id=?
                and i.source='MANUAL' and o.source='MANUAL' and i.event_at=? and o.event_at=?
                """, f.base(), in.requestId(), out.requestId(), Timestamp.from(at(DAY,8,0,0)),
                Timestamp.from(at(DAY,12,0,0)))).isOne();
        assertThat(count("select count(*) from attendance_logs")).isEqualTo(2);
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_APPLIED'")).isEqualTo(2);
    }

    private long missingPeriod(Fixture f) {
        return id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=? returning id
                """, DAY, DAY.plusDays(6), ownerId, f.schedule());
    }

    @Test
    void missingApplicationRespectsSealAndRequiresExplicitRetryAfterAuthorizedReopen() throws Exception {
        Fixture f = fixture(true, true, false);
        long period = reviewOneDay(f.schedule());
        calculations.calculate(f.employee(), new CalculateRequest(DAY, "No punches"), OWNER);
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Before cutoff"), OWNER);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        grant(sender, "SELF", AttendanceReadService.VIEW);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        LocalDate created = LocalDate.parse(jdbc.queryForObject("""
                select (created_at at time zone 'Asia/Ho_Chi_Minh')::date::text
                from workflow_requests where id=?
                """, String.class, r.requestId()));
        var personal = get("/api/me/attendance/requests").with(user(sender))
                .param("from", created.toString()).param("to", created.plusDays(1).toString())
                .param("approvalStatus", "APPROVED");
        var approved = missingWorkflow.act(r.requestId(), workflowCommand(r, Operation.APPROVE), OWNER);
        assertThat(approved.status()).isEqualTo("APPROVED");
        String review = "/api/attendance/missing-requests/employees/" + f.employee() + "/" + r.requestId() + "/review";
        mvc.perform(get(review).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.periodState").value("FINALIZED")).andExpect(jsonPath("$.actions").isEmpty())
                .andExpect(jsonPath("$.applicationBlocker").isString());
        mvc.perform(personal).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.total").value(1))
                .andExpect(jsonPath("$.requests.items[0].approvalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.requests.items[0].applicationStatus").value("AWAITING_REOPEN"))
                .andExpect(jsonPath("$.requests.items[0].applied").value(false));
        var apply = new WorkflowCommand(UUID.randomUUID(), approved.version(), Operation.APPLY, "Apply after reopen");
        assertThat(count("""
                select count(*) from attendance_issues where missing_request_id=? and period_id=?
                and state='OPEN' and blocking
                """, r.requestId(), period)).isOne();
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), apply, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_calculation_runs")).isOne();
        periodService.reopen(period, new ReopenRequest(2L, "Apply approved request"), OWNER);
        mvc.perform(get(review).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.periodState").value("REOPENED")).andExpect(jsonPath("$.actions[0]").value("APPLY"));
        mvc.perform(personal).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.items[0].applicationStatus").value("PENDING_APPLICATION"));
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), apply, sender))
                .isInstanceOf(AccessDeniedException.class);
        var result = missingWorkflow.act(r.requestId(), apply, OWNER);
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.decisionId()).isEqualTo(approved.decisionId());
        mvc.perform(get(review).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.logId").isNumber()).andExpect(jsonPath("$.detail.runId").isNumber())
                .andExpect(jsonPath("$.actions").isEmpty());
        mvc.perform(personal).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests.total").value(1))
                .andExpect(jsonPath("$.requests.items[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.requests.items[0].approvalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.requests.items[0].applicationStatus").value("APPLIED"));
        mvc.perform(get("/api/me/attendance/requests").with(user(sender))
                .param("from", created.toString()).param("to", created.plusDays(1).toString()).param("status", "APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requests.total").value(0));
        assertThat(count("""
                select count(*) from attendance_issues where missing_request_id=? and state='RESOLVED'
                and resolution='SOURCE_RESOLVED' and resolved_by_id=?
                """, r.requestId(), ownerId)).isOne();
        assertThat(missingWorkflow.act(r.requestId(), apply, OWNER)).isEqualTo(result);
        assertThat(count("select count(*) from attendance_period_versions where period_id=? and sealed",period)).isOne();
        assertThat(count("select count(*) from attendance_logs where missing_request_id=?",r.requestId())).isOne();
        assertThat(count("select count(*) from approval_decisions")).isOne();
        periodService.review(period, new StartReview(3L, "Review applied request"), OWNER);
        long incomplete = id("select id from attendance_issues where code='INCOMPLETE' and state='OPEN' and employee_id=?",
                f.employee());
        reviews.review(f.employee(), incomplete, new ReviewRequest(ReviewAction.ACCEPT_AS_INCOMPLETE,
                "No exit evidence"), OWNER);
        var second = periodService.finalizePeriod(period, new FinalizeRequest(4L, "After application"), OWNER);
        assertThat(second.currentFinalizedVersionNo()).isEqualTo(2);
        assertThat(count("select count(distinct base_run_id) from attendance_finalized_days where period_id=?", period))
                .isEqualTo(2);
    }

    @Test
    void missingApplicationWaitsForShiftEndAndConcurrentApplyCommitsOnce() throws Exception {
        Fixture f = fixture(true, true, false);
        long period = missingPeriod(f);
        jdbc.update("update attendance_periods set state='REVIEWING',version=version+1 where id=?", period);
        clock.time.set(at(DAY, 10, 0, 0));
        String hr = member();
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        long evidence = asset(id("select id from user_accounts where username=?", hr));
        var receipt = missing.submitOnBehalf(f.employee(), new OnBehalfRequest(
                missingInput(f, 8), at(DAY, 9, 0, 0), evidence), hr);
        var approved = missingWorkflow.act(receipt.requestId(), workflowCommand(receipt, Operation.APPROVE), OWNER);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(count("select count(*) from attendance_logs")).isZero();
        var cmd = new WorkflowCommand(UUID.randomUUID(), approved.version(), Operation.APPLY, "Shift ended");
        assertThatThrownBy(() -> missingWorkflow.act(receipt.requestId(), cmd, OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Chưa kết thúc");
        endDay();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<String> submit = () -> {
                start.await();
                return missingWorkflow.act(receipt.requestId(), cmd, OWNER).status();
            };
            var one = pool.submit(submit);
            var two = pool.submit(submit);
            start.countDown();
            assertThat(one.get(15, TimeUnit.SECONDS)).isEqualTo("COMPLETED");
            assertThat(two.get(15, TimeUnit.SECONDS)).isEqualTo("COMPLETED");
        }
        assertThat(count("""
                select count(*) from attendance_logs where missing_request_id=? and evidence_asset_id=?
                  and actor_id=? and reason='Missing entry'
                """, receipt.requestId(), evidence, ownerId)).isOne();
        assertThat(count("select count(*) from attendance_calculation_runs")).isOne();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_APPLIED'")).isOne();
    }

    @Test
    void missingApplicationHoldsLockedPayrollEvenWithoutIndividualCreditRows() {
        Fixture f = fixture(true, true, false);
        long attendancePeriod = missingPeriod(f);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        lockPayroll();
        assertThat(periodReadiness.read(attendancePeriod, OWNER).blockedEmployees().getFirst().days().getFirst().reasons())
                .contains("LOCKED_SOURCE");
        var approved = missingWorkflow.act(r.requestId(), workflowCommand(r, Operation.APPROVE), OWNER);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), new WorkflowCommand(
                UUID.randomUUID(), approved.version(), Operation.APPLY, "Locked"), OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("đối soát");
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
    }

    private void lockPayroll() {
        long evidence = asset(ownerId);
        long work = id("""
                insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at)
                values (1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,CURRENT_TIMESTAMP) returning id
                """, evidence, ownerId);
        long basis = id("""
                insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,
                    decision_asset_id,approved_by_id,approved_at)
                values (1,daterange(DATE '2020-01-01',NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],
                    ?,?,CURRENT_TIMESTAMP) returning id
                """, evidence, ownerId);
        long policy = id("""
                insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,
                    overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at)
                values ('MISSING_TEST',1,daterange(DATE '2020-01-01',NULL,'[)'),?,?,?,?,CURRENT_TIMESTAMP) returning id
                """, work, basis, evidence, ownerId);
        long period = id("""
                insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id)
                values (?,'MISSING_TEST',?,?,?,?) returning id
                """, code(), DAY, DAY.plusDays(6), DAY.plusDays(7), policy);
        long snapshot = id("""
                insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,
                    overtime_basis_policy_id,prepared_by_id) values (?,1,?,?,?,?) returning id
                """, period, policy, work, basis, ownerId);
        tx().executeWithoutResult(status -> {
            jdbc.update("update payroll_source_snapshots set sealed_by_id=?,sealed_at=CURRENT_TIMESTAMP where id=?",
                    ownerId, snapshot);
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?", snapshot, period);
        });
    }

    @Test
    void missingApplicationFailureRollsBackApprovalLogAndCalculation() {
        Fixture f = fixture(true, true, false);
        missingPeriod(f);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        jdbc.execute("""
                alter table attendance_calculation_runs add constraint fixture_fail_calculation
                check (employee_id <> %d)
                """.formatted(f.employee()));
        var command = workflowCommand(r, Operation.APPROVE);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), command, OWNER))
                .hasStackTraceContaining("fixture_fail_calculation");
        assertThat(count("select count(*) from workflow_requests where status='PENDING' and id=?", r.requestId())).isOne();
        assertThat(count("select count(*) from attendance_issues where missing_request_id=? and state='OPEN'",
                r.requestId())).isOne();
        assertThat(count("select count(*) from approval_decisions")).isZero();
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_APPLIED'")).isZero();
    }

    @Test
    void missingWorkflowApprovesOnceViaHttpWithGrantEvidenceAndNoManualWrite() throws Exception {
        Fixture f = fixture(true, true, false);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        String approver = member();
        long role = grant(approver, "ORGANIZATION", MissingAttendanceService.APPROVE);
        var cmd = workflowCommand(r, Operation.APPROVE);
        String path = "/api/attendance/missing-requests/" + r.requestId() + "/workflow";
        clock.time.set(at(DAY.plusDays(5), 9, 0, 0));
        mvc.perform(post(path).with(user(approver)).contentType("application/json")
                .content(json.writeValueAsString(cmd)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.version").value((int) r.version()+1));
        var replay = missingWorkflow.act(r.requestId(), cmd, approver);
        assertThat(count("""
                select count(*) from approval_decisions where id=? and request_id=? and role_id=?
                and authority_source='ROLE' and authority_scope='ORGANIZATION' and decision='APPROVE'
                """, replay.decisionId(), r.requestId(), role)).isOne();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_APPROVE'")).isOne();
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(),
                new WorkflowCommand(cmd.requestKey(), r.version(), Operation.APPROVE, "Changed"), approver))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), workflowCommand(r, Operation.WITHDRAW), sender))
                .isInstanceOf(ConflictException.class);
        jdbc.update("update roles set active=false where id=?", role);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), cmd, approver))
                .isInstanceOf(AccessDeniedException.class);
    }

    private WorkflowCommand workflowCommand(Receipt r, Operation op) {
        return new WorkflowCommand(UUID.randomUUID(), r.version(), op, "Review missing attendance");
    }

    @Test
    void missingWorkflowRejectsOnlyByIndependentAssignedApprover() {
        Fixture f = fixture(true, true, false);
        String target = account(f.employee());
        String hr = member();
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        long actor = id("select id from user_accounts where username=?", hr);
        var r = missing.submitOnBehalf(f.employee(), new OnBehalfRequest(
                missingInput(f, 8), at(DAY, 9, 0, 0), asset(actor)), hr);
        var reject = workflowCommand(r, Operation.REJECT);
        for (String name : List.of(hr, target)) {
            grant(name, "ORGANIZATION", MissingAttendanceService.APPROVE);
            assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), reject, name))
                    .isInstanceOf(AccessDeniedException.class);
        }
        String outsider = member();
        grant(outsider, "SELF", MissingAttendanceService.APPROVE);
        grant(outsider, "ORGANIZATION", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), reject, outsider))
                .isInstanceOf(AccessDeniedException.class);
        String reviewer = member();
        grant(reviewer, "ORGANIZATION", MissingAttendanceService.APPROVE);
        jdbc.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=? where request_id=?
                """, ownerId, Timestamp.from(clock.instant()), r.requestId());
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), reject, reviewer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(),
                new WorkflowCommand(UUID.randomUUID(),r.version()-1,Operation.REJECT,"Stale"),OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from approval_decisions")).isZero();
        var result = missingWorkflow.act(r.requestId(), reject, OWNER);
        assertThat(result.status()).isEqualTo("REJECTED");
        assertThat(count("select count(*) from approval_decisions where id=? and reason=?",
                result.decisionId(), reject.reason())).isOne();
        assertThat(missing.submitOnBehalf(f.employee(), new OnBehalfRequest(
                missingInput(f, 8), at(DAY, 9, 0, 0), asset(actor)), hr).status()).isEqualTo("PENDING");
    }

    @Test
    void missingWorkflowWithdrawalIsSenderOnlyAndAtomic() {
        Fixture f = fixture(true, true, false);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        var cmd = workflowCommand(r, Operation.WITHDRAW);
        assertThatThrownBy(() -> missingWorkflow.act(r.requestId(), cmd, OWNER))
                .isInstanceOf(AccessDeniedException.class);
        tx().executeWithoutResult(status -> {
            missingWorkflow.act(r.requestId(), cmd, sender);
            status.setRollbackOnly();
        });
        assertThat(count("select count(*) from approval_tasks where status='PENDING'")).isOne();
        var result = missingWorkflow.act(r.requestId(), cmd, sender);
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(missingWorkflow.act(r.requestId(), cmd, sender)).isEqualTo(result);
        assertThat(count("select count(*) from approval_decisions")).isZero();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_WITHDRAW'")).isOne();
        assertThat(missing.submitSelf(missingInput(f, 8), sender).status()).isEqualTo("PENDING");
    }

    @Test
    void missingWorkflowConcurrentDecisionsHaveOneWinner() throws Exception {
        Fixture f = fixture(true, true, false);
        String sender = account(f.employee());
        grant(sender, "SELF", MissingAttendanceService.CREATE);
        var r = missing.submitSelf(missingInput(f, 8), sender);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var results = List.of(Operation.APPROVE, Operation.REJECT).stream().map(op -> pool.submit(() -> {
                start.await();
                try {
                    missingWorkflow.act(r.requestId(), workflowCommand(r, op), OWNER);
                    return true;
                } catch (ConflictException conflict) {
                    return false;
                }
            })).toList();
            start.countDown();
            assertThat(List.of(results.getFirst().get(15, TimeUnit.SECONDS), results.getLast().get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(count("select count(*) from approval_decisions")).isOne();
        assertThat(count("select count(*) from approval_tasks where status='PENDING'")).isZero();
    }

    @Test
    void missingHrDepartmentRequiresAppointmentAndCannotDuplicateSelfSubmission() throws Exception {
        Fixture f = fixture(true, true, false);
        String hr = member();
        grant(hr, "DEPARTMENT", MissingAttendanceService.CREATE);
        var input = new OnBehalfRequest(missingInput(f, 8), at(DAY, 9, 0, 0),
                asset(id("select id from user_accounts where username=?", hr)));
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(), input, hr))
                .isInstanceOf(AccessDeniedException.class);
        appointDepartmentManager(hr);
        String self = account(f.employee());
        grant(self, "SELF", MissingAttendanceService.CREATE);
        var own = missingInput(f, 8);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> {
                start.await();
                return missing.submitOnBehalf(f.employee(), input, hr);
            });
            var second = pool.submit(() -> {
                start.await();
                return missing.submitSelf(own, self);
            });
            start.countDown();
            int accepted = 0;
            for (var result : List.of(first, second)) {
                try {
                    assertThat(result.get(15, TimeUnit.SECONDS).status()).isEqualTo("PENDING");
                    accepted++;
                } catch (ExecutionException ex) {
                    assertThat(ex.getCause()).isInstanceOf(ConflictException.class)
                            .hasMessageContaining("Đã có yêu cầu");
                }
            }
            assertThat(accepted).isOne();
        }
        assertThat(count("select count(*) from approval_tasks")).isOne();
        assertThat(count("select count(*) from missing_attendance_requests")).isOne();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_SUBMITTED'")).isOne();
    }

    @Test
    void missingHrRecordsActualReceiptForDisabledFormerEmployeeWithoutImpersonation() throws Exception {
        Fixture f = fixture(true, true, false);
        String former = account(f.employee());
        resign(f.employee(), DAY);
        jdbc.update("update user_accounts set status='DISABLED' where username=?", former);
        String hr = member();
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        long actor = id("select id from user_accounts where username=?", hr);
        long evidence = asset(actor);
        Instant received = at(DAY.plusDays(3), 23, 59, 59);
        Instant entered = at(DAY.plusDays(4), 9, 0, 0);
        clock.time.set(entered);
        var input = new OnBehalfRequest(missingInput(f, 8), received, evidence);
        String path = "/api/attendance/missing-requests/employees/" + f.employee();
        mvc.perform(get(path + "/on-behalf-options").param("workDate",DAY.toString()).with(user(hr)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cutoffDate").value(DAY.plusDays(3).toString()))
                .andExpect(jsonPath("$.shifts[0].scheduledShiftId").value(f.base()))
                .andExpect(jsonPath("$.blockers").isEmpty());
        mvc.perform(post(path).with(user(hr)).contentType("application/json")
                        .content(json.writeValueAsString(input)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        var replay = missing.submitOnBehalf(f.employee(), input, hr);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.receivedAt()).isEqualTo(received);
        assertThat(count("""
                select count(*) from workflow_requests w join missing_attendance_requests m on m.request_id=w.id
                join audit_logs a on a.entity_id=w.id and a.action='MISSING_ATTENDANCE_SUBMITTED'
                where w.id=? and w.requester_id=? and w.target_employee_id=? and w.evidence_asset_id=?
                and w.submitted_at=? and m.received_at=? and m.intake_source='HR_ON_BEHALF'
                and a.actor_id=? and a.after_data->'values'->>'evidenceAssetId'=?
                """, replay.requestId(), actor, f.employee(), evidence, Timestamp.from(entered),
                Timestamp.from(received), actor, Long.toString(evidence))).isOne();
        assertThat(count("select count(*) from user_accounts where username=? and status='DISABLED'", former)).isOne();
        assertThat(count("select count(*) from attendance_logs")).isZero();
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(),
                new OnBehalfRequest(input.request(), received.minusSeconds(1), evidence), hr))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(),
                new OnBehalfRequest(input.request(), received, asset(actor)), hr))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void missingHrRequiresEvidenceAndActualIntakeInsideCutoff() throws Exception {
        Fixture f = fixture(true, true, false);
        String hr = member();
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        long evidence = asset(id("select id from user_accounts where username=?", hr));
        var request = missingInput(f, 8);
        Instant received = at(DAY, 9, 0, 0);
        String path = "/api/attendance/missing-requests/employees/" + f.employee();
        mvc.perform(post(path).with(user(hr)).contentType("application/json")
                .content(json.writeValueAsString(new OnBehalfRequest(request, received, null))))
                .andExpect(status().isBadRequest());
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(),
                new OnBehalfRequest(request, received, asset(ownerId)), hr))
                .isInstanceOf(ResourceNotFoundException.class);
        for (Instant invalid : List.of(at(DAY, 7, 59, 59), at(DAY.plusDays(1), 1, 0, 0))) {
            assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(),
                    new OnBehalfRequest(request, invalid, evidence), hr))
                    .isInstanceOf(BusinessRuleException.class);
        }
        clock.time.set(at(DAY.plusDays(4), 9, 0, 0));
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(),
                new OnBehalfRequest(request, at(DAY.plusDays(4), 0, 0, 0), evidence), hr))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("quá hạn");
        assertThat(count("select count(*) from missing_attendance_requests")).isZero();
    }

    @Test
    void missingHrCannotBorrowScopeTargetSelfOrBypassProtectedTarget() {
        Fixture f = fixture(true, true, false);
        String hr = member();
        String self = account(f.employee());
        var input = new OnBehalfRequest(missingInput(f, 8), at(DAY, 9, 0, 0),
                asset(id("select id from user_accounts where username=?", hr)));
        grant(self, "ORGANIZATION", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(), input, self))
                .isInstanceOf(AccessDeniedException.class);
        grant(hr, "SELF", MissingAttendanceService.CREATE);
        grant(hr, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(), input, hr))
                .isInstanceOf(AccessDeniedException.class);
        jdbc.update("""
                update employee_assignments set management_level='CEO',department_id=null,team_id=null,
                effective_to=? where employee_id=?
                """, DAY, f.employee());
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY, null);
        grant(hr, "ORGANIZATION", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(), input, hr))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from workflow_requests")).isZero();
    }

    @Test
    void missingHrCannotSubmitAfterApprovedLastWorkingDate() {
        Fixture f = fixture(true, true, false);
        resign(f.employee(), DAY.minusDays(1));
        var input = new OnBehalfRequest(missingInput(f, 8), at(DAY, 9, 0, 0), asset(ownerId));
        assertThatThrownBy(() -> missing.submitOnBehalf(f.employee(), input, OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Lifecycle");
        assertThat(count("select count(*) from missing_attendance_requests")).isZero();
    }

    @Test
    void missingSelfSubmissionQueuesOnceAndRejectsChangedRetry() throws Exception {
        Fixture f = fixture(true, true, false);
        String actor = account(f.employee());
        grant(actor, "SELF", MissingAttendanceService.CREATE);
        var input = missingInput(f, 8);
        String path = "/api/attendance/missing-requests";
        String body = json.writeValueAsString(input);
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(post(path).with(user(actor)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("Missing entry", "Changed reason"))).andExpect(status().isConflict());
        mvc.perform(post(path).with(user(actor)).contentType("application/json")
                .content(body.replace("{", "{\"employeeId\":42,"))).andExpect(status().isBadRequest());
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 8), actor))
                .isInstanceOf(ConflictException.class);
        assertThat(count("""
                select count(*) from approval_tasks t join permissions p on p.id=t.required_permission_id
                join missing_attendance_requests m on m.request_id=t.request_id
                where p.code=? and t.status='PENDING' and m.intake_source='SELF_SERVICE'
                """, MissingAttendanceService.APPROVE)).isOne();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_SUBMITTED'")).isOne();
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    private SelfRequest missingInput(Fixture f, int hour) {
        return new SelfRequest(
                UUID.randomUUID(), f.base(), CHECK_IN, at(DAY, hour, 0, 0), "Missing entry");
    }

    @Test
    void missingSelfRequiresSelfGrantOwnShiftAndValidTime() {
        Fixture f = fixture(true, true, false);
        String actor = account(f.employee());
        grant(actor, "ORGANIZATION", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 8), actor))
                .isInstanceOf(AccessDeniedException.class);
        String other = member();
        grant(other, "SELF", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 8), other))
                .isInstanceOf(ResourceNotFoundException.class);
        grant(actor, "SELF", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 10), actor))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("cửa sổ");
        clock.time.set(at(DAY.plusDays(4), 0, 0, 0));
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 8), actor))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("quá hạn");
        assertThat(count("select count(*) from workflow_requests")).isZero();
    }

    @Test
    void missingSelfRejectsExistingManualEventAndAcceptsMissingCheckout() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 5, 0), OWNER);
        String actor = account(f.employee());
        grant(actor, "SELF", MissingAttendanceService.CREATE);
        assertThatThrownBy(() -> missing.submitSelf(missingInput(f, 8), actor))
                .isInstanceOf(ConflictException.class).hasMessageContaining("đã có lượt");
        var out = new SelfRequest(
                UUID.randomUUID(), f.base(), CHECK_OUT, at(DAY, 12, 0, 0), "Missing checkout");
        assertThat(missing.submitSelf(out, actor).status()).isEqualTo("PENDING");
        assertThat(count("select count(*) from attendance_logs")).isOne();
    }

    @Test
    void missingSelfRollbackAndConcurrentRetryAreAtomic() throws Exception {
        Fixture f = fixture(true, true, false);
        String actor = account(f.employee());
        grant(actor, "SELF", MissingAttendanceService.CREATE);
        var input = missingInput(f, 8);
        tx().executeWithoutResult(status -> {
            assertThat(missing.submitSelf(input, actor).replayed()).isFalse();
            status.setRollbackOnly();
        });
        assertThat(count("select count(*) from workflow_requests")).isZero();
        assertThat(count("select count(*) from approval_tasks")).isZero();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_SUBMITTED'")).isZero();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> submit = () -> {
                start.await();
                return missing.submitSelf(input, actor).replayed();
            };
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(false, true);
        }
        assertThat(count("select count(*) from missing_attendance_requests")).isOne();
        assertThat(count("select count(*) from approval_tasks")).isOne();
        assertThat(count("select count(*) from audit_logs where action='MISSING_ATTENDANCE_SUBMITTED'")).isOne();
    }

    @Test
    void missingDraftSharesWorkflowIdentityAndRollsBackOnWrongShift() {
        Fixture f = fixture(true, true, false);
        Instant proposed = at(DAY, 8, 0, 0);
        Instant received = proposed.plusSeconds(3600);
        Long request = tx().execute(status -> {
            long id = missingDraft(f.employee());
            assertThat(missingRequests.insertDraftPayload(
                    id, f.base(), "CHECK_IN", proposed, "SELF_SERVICE", received)).isOne();
            return id;
        });
        var payload = missingRequests.findWithWorkflow(request).orElseThrow();
        assertThat(payload.getTargetEmployeeId()).isEqualTo(f.employee());
        assertThat(payload.getScheduledShiftId()).isEqualTo(f.base());
        assertThat(payload.getEventType()).isEqualTo(CHECK_IN);
        assertThat(payload.getProposedEventAt()).isEqualTo(proposed);
        assertThat(payload.getReceivedAt()).isEqualTo(received);
        assertThat(payload.getIntakeSource().name()).isEqualTo("SELF_SERVICE");
        var workflow = payload.getWorkflowRequest();
        assertThat(workflow.getId()).isEqualTo(request);
        assertThat(workflow.getRequestType()).isEqualTo(payload.getRequestType());
        assertThat(workflow.getVersion()).isOne();
        assertThat(workflow.getStatus().name()).isEqualTo("DRAFT");

        assertThatThrownBy(() -> tx().executeWithoutResult(status ->
                missingRequests.insertDraftPayload(missingDraft(f.employee()), -1L,
                        "CHECK_IN", proposed, "HR_ON_BEHALF", received)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasStackTraceContaining("fk_missing_attendance_shift");
        assertThat(count("select count(*) from workflow_requests")).isOne();
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    private long missingDraft(long employee) {
        return id("""
                insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                values (?,'MISSING_ATTENDANCE',?,?,'Missing fixture') returning id
                """, code(), ownerId, employee);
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

    @Test
    void readerApiReturnsRealEvidenceAndCurrentCalculationWithViewGrantOnly() throws Exception {
        Fixture f = fixture(true, true, false);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 5, 30), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        var counts = readerCounts();
        String prefix = "/api/attendance/employees/" + f.employee();
        var logs =
                mvc.perform(
                                get(prefix + "/logs")
                                        .with(user(actor))
                                        .param("from", DAY.toString())
                                        .param("to", DAY.plusDays(1).toString()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.logs.total").value(2))
                        .andExpect(jsonPath("$.logs.items[0].logId").value(in.id()))
                        .andExpect(jsonPath("$.logs.items[0].effective.revisionNo").value(0))
                        .andReturn();
        assertThat(logs.getResponse().getContentAsString())
                .doesNotContain("idempotencyKey", "storageKey", "deviceKey", "passwordHash");
        mvc.perform(get(prefix + "/logs/" + in.id()).with(user(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raw.eventAt").value(in.eventAt().toString()))
                .andExpect(jsonPath("$.revisions.total").value(0));
        mvc.perform(
                        get(prefix + "/results")
                                .with(user(actor))
                                .param("from", DAY.toString())
                                .param("to", DAY.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].status").value("CALCULATED"))
                .andExpect(jsonPath("$.days[0].calculation.current").value(true))
                .andExpect(
                        jsonPath("$.days[0].calculation.results[0].normalWorkingSeconds")
                                .value(14070));
        mvc.perform(
                        get(prefix + "/results/history")
                                .with(user(actor))
                                .param("from", DAY.toString())
                                .param("to", DAY.plusDays(1).toString())
                                .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculations.total").value(2))
                .andExpect(jsonPath("$.calculations.items[0].id").value(out.calculation().runId()));
        mvc.perform(
                        get(prefix + "/results/runs/BASE/" + out.calculation().runId())
                                .with(user(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceType").value("BASE"));
        assertThatThrownBy(
                        () ->
                                calculations.calculate(
                                        f.employee(),
                                        new CalculateRequest(DAY, "Reader has no command grant"),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerSelfScopeCanReadOwnAttendanceAndCannotReadCoworker() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = account(f.employee());
        grant(actor, "SELF", AttendanceReadService.VIEW);
        assertThat(reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor).logs().total())
                .isEqualTo(1);
        assertThat(reader.log(f.employee(), raw.id(), 0, 50, actor).logId()).isEqualTo(raw.id());
        assertThat(
                        reader.current(f.employee(), DAY, DAY.plusDays(1), actor)
                                .days()
                                .getFirst()
                                .calculation()
                                .current())
                .isTrue();
        assertThat(
                        reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor)
                                .calculations()
                                .total())
                .isEqualTo(1);
        assertThat(
                        reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        raw.calculation().runId(),
                                        actor)
                                .employeeId())
                .isEqualTo(f.employee());
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assertThatThrownBy(() -> reader.logs(other, DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.current(other, DAY, DAY.plusDays(1), actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readerCannotBorrowOrganizationScopeOrUseWriterAndLegacyReaderGrants() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = member();
        grant(actor, "SELF", AttendanceReadService.VIEW);
        grant(actor, "ORGANIZATION", AttendanceCalculationService.CALCULATE);
        assertThatThrownBy(() -> reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.log(f.employee(), raw.id(), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(
                        () ->
                                reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        raw.calculation().runId(),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        String writer = member();
        grant(writer, "ORGANIZATION", ManualAttendanceRevisionService.EDIT);
        grant(writer, "ORGANIZATION", ScheduleSourceReconciliationService.VIEW);
        assertThatThrownBy(() -> reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 50, writer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.current(f.employee(), DAY, DAY.plusDays(1), writer))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readerRequiresProtectedPermissionAtResourceDate() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY, DAY.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> reader.current(f.employee(), DAY, DAY.plusDays(1), actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.log(f.employee(), raw.id(), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(reader.current(f.employee(), DAY, DAY.plusDays(1), actor).days()).hasSize(1);
    }

    @Test
    void dailyOverviewGuardsRowsAndCountsAndUsesPinnedResults() throws Exception {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        long period = reviewOneDay(f.schedule());
        periodService.finalizePeriod(period, new FinalizeRequest(1L, "Overview fixture"), OWNER);
        var path = "/api/attendance/daily-overview";
        String viewer = member();
        grant(viewer, "SELF", AttendanceReadService.VIEW);
        mvc.perform(get(path).with(user(viewer)).param("workDate", DAY.toString())).andExpect(status().isForbidden());
        grant(viewer, "ORGANIZATION", AttendanceReadService.VIEW);
        String managementDay = "/api/attendance/employees/" + f.employee() + "/management-day";
        mvc.perform(get(managementDay).with(user(OWNER)).param("workDate", DAY.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.state").value("FINALIZED"))
                .andExpect(jsonPath("$.resultStatus").value("FINALIZED"))
                .andExpect(jsonPath("$.shifts[0].slot").value("MORNING_SHIFT"))
                .andExpect(jsonPath("$.canCreate").value(false))
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.canVoid").value(false));
        mvc.perform(get("/api/attendance/manual-targets").with(user(viewer)).param("workDate", DAY.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(viewer)).param("workDate", DAY.toString()).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.scheduledShifts").value(1))
                .andExpect(jsonPath("$.summary.attended").value(1))
                .andExpect(jsonPath("$.shifts.items[0].completion").value("COMPLETE"))
                .andExpect(jsonPath("$.shifts.items[0].resultSource").value("FINALIZED"));
        var appointmentDate = LocalDate.of(2020, 1, 2);
        long teamManager = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", appointmentDate, teamManager);
        placement(teamManager, "TEAM_MANAGER", departmentId, teamId, appointmentDate, null);
        jdbc.update("""
                insert into manager_assignments(manager_id,team_id,management_level,effective_from)
                values (?,?,'TEAM_MANAGER',?)
                """, teamManager, teamId, appointmentDate);
        String teamViewer = account(teamManager);
        grant(teamViewer, "TEAM", AttendanceReadService.VIEW);
        mvc.perform(get(path).with(user(teamViewer)).param("workDate", DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shifts.total").value(1));
        long otherTeam = id("insert into teams(code,name,department_id) values (?,?,?) returning id",code(),code(),departmentId);
        long otherManager = joined(LocalDate.of(2020, 1, 1), departmentId, otherTeam);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", appointmentDate, otherManager);
        placement(otherManager, "TEAM_MANAGER", departmentId, otherTeam, appointmentDate, null);
        jdbc.update("""
                insert into manager_assignments(manager_id,team_id,management_level,effective_from)
                values (?,?,'TEAM_MANAGER',?)
                """, otherManager, otherTeam, appointmentDate);
        String otherTeamViewer = account(otherManager);
        grant(otherTeamViewer, "TEAM", AttendanceReadService.VIEW);
        mvc.perform(get(path).with(user(otherTeamViewer)).param("workDate", DAY.toString()).param("departmentId", String.valueOf(departmentId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shifts.total").value(0))
                .andExpect(jsonPath("$.summary.scheduledShifts").value(0));
        long departmentManager = joined(LocalDate.of(2020, 1, 1), departmentId, otherTeam);
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", appointmentDate, departmentManager);
        placement(departmentManager, "DEPARTMENT_MANAGER", departmentId, otherTeam, appointmentDate, null);
        jdbc.update("""
                insert into manager_assignments(manager_id,department_id,management_level,effective_from)
                values (?,?,'DEPARTMENT_MANAGER',?)
                """, departmentManager, departmentId, appointmentDate);
        String departmentViewer = account(departmentManager);
        grant(departmentViewer, "DEPARTMENT", AttendanceReadService.VIEW);
        mvc.perform(get(path).with(user(departmentViewer)).param("workDate", DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shifts.total").value(1));
        jdbc.update("update employee_assignments set effective_to=? where employee_id=?", DAY, f.employee());
        placement(f.employee(), "CEO", null, null, DAY, DAY.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        mvc.perform(get(managementDay).with(user(viewer)).param("workDate", DAY.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(viewer)).param("workDate", DAY.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.scheduledShifts").value(0))
                .andExpect(jsonPath("$.summary.blockingIssues").value(0))
                .andExpect(jsonPath("$.shifts.total").value(0));
        grant(viewer, "ORGANIZATION", AttendanceReadService.PROTECTED);
        mvc.perform(get(path).with(user(viewer)).param("workDate", DAY.toString()).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.attended").value(1))
                .andExpect(jsonPath("$.shifts.total").value(1))
                .andExpect(jsonPath("$.shifts.items").isEmpty());
    }

    @Test
    void readerChecksCurrentProtectedTargetEvenWhenHistoricalDayIsOrdinary() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set"
                    + " management_level='CEO',department_id=null,team_id=null,effective_to=? where"
                    + " employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY, null);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(
                        () ->
                                reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        raw.calculation().runId(),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(reader.log(f.employee(), raw.id(), 0, 50, actor).effective().revisionNo())
                .isZero();
    }

    @Test
    void readerChecksEveryRequestedDayEvenOnEmptyHistoryPage() {
        Fixture f = fixture(true, true, false);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY.plusDays(1),
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY.plusDays(1), DAY.plusDays(2));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(2), null);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> reader.history(f.employee(), DAY, DAY.plusDays(3), 10, 1, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.logs(f.employee(), DAY, DAY.plusDays(3), 10, 1, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(
                        reader.history(f.employee(), DAY, DAY.plusDays(3), 10, 1, actor)
                                .calculations()
                                .items())
                .isEmpty();
    }

    @Test
    void readerDepartmentScopeRequiresActualManagementAppointment() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = member();
        long manager = id("select employee_id from user_accounts where username=?", actor);
        grant(actor, "DEPARTMENT", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        jdbc.update(
                "update employee_assignments set effective_to=DATE '2020-01-02' where"
                        + " employee_id=?",
                manager);
        placement(
                manager,
                "DEPARTMENT_MANAGER",
                departmentId,
                teamId,
                LocalDate.of(2020, 1, 2),
                null);
        jdbc.update(
                "insert into"
                    + " manager_assignments(manager_id,department_id,management_level,effective_from)"
                    + " values (?,?,'DEPARTMENT_MANAGER',DATE '2020-01-02')",
                manager,
                departmentId);
        assertThat(reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor).logs().total())
                .isEqualTo(1);
        long dept =
                id("insert into departments(code,name) values (?,?) returning id", code(), code());
        long team =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        dept);
        long other = joined(LocalDate.of(2020, 1, 1), dept, team);
        assertThatThrownBy(() -> reader.current(other, DAY, DAY.plusDays(1), actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readerTeamScopeDoesNotCoverAnotherTeam() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = member();
        long manager = id("select employee_id from user_accounts where username=?", actor);
        jdbc.update(
                "update employee_assignments set effective_to=DATE '2020-01-02' where"
                        + " employee_id=?",
                manager);
        placement(manager, "TEAM_MANAGER", departmentId, teamId, LocalDate.of(2020, 1, 2), null);
        jdbc.update(
                "insert into"
                        + " manager_assignments(manager_id,team_id,management_level,effective_from)"
                        + " values (?,?,'TEAM_MANAGER',DATE '2020-01-02')",
                manager,
                teamId);
        grant(actor, "TEAM", AttendanceReadService.VIEW);
        assertThat(
                        reader.current(f.employee(), DAY, DAY.plusDays(1), actor)
                                .days()
                                .getFirst()
                                .calculation()
                                .current())
                .isTrue();
        long team =
                id(
                        "insert into teams(code,name,department_id) values (?,?,?) returning id",
                        code(),
                        code(),
                        departmentId);
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, team);
        assertThatThrownBy(() -> reader.logs(other, DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readerLogHistoryKeepsRawAndEveryRevisionWithPagedHistoryAndTerminalVoid() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY, 8, 1, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(1, DAY, DAY.plusDays(1), 8, 2, 0), OWNER);
        var last =
                revisions.voidLog(f.employee(), raw.id(), voidRequest(2, DAY.plusDays(1)), OWNER);
        var counts = readerCounts();
        var history = reader.log(f.employee(), raw.id(), 0, 2, OWNER);
        assertThat(history.raw().eventAt()).isEqualTo(raw.eventAt());
        assertThat(history.raw().revisionNo()).isZero();
        assertThat(history.revisions().items()).extracting(LogVersion::previousEventAt)
                .containsExactly(raw.eventAt(), at(DAY, 8, 1, 0));
        assertThat(history.effective().revisionId()).isEqualTo(last.id());
        assertThat(history.effective().voided()).isTrue();
        assertThat(history.effective().eventAt()).isEqualTo(at(DAY.plusDays(1), 8, 2, 0));
        assertThat(history.revisions().total()).isEqualTo(3);
        assertThat(history.revisions().items())
                .extracting(LogVersion::revisionNo)
                .containsExactly(1, 2);
        assertThat(reader.log(f.employee(), raw.id(), 1, 2, OWNER).revisions().items())
                .extracting(LogVersion::revisionNo)
                .containsExactly(3);
        assertThat(history.relatedWorkDates()).containsExactly(DAY, DAY.plusDays(1));
        assertThat(reader.logs(f.employee(), DAY, DAY.plusDays(2), 0, 50, OWNER).logs().items())
                .allMatch(e -> e.status().equals("VOIDED") && e.effective().revisionNo() == 3);
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerMovedEvidenceHasExplicitOldDayMembershipAndNewEffectiveDay() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        var old =
                reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, OWNER)
                        .logs()
                        .items()
                        .getFirst();
        var next =
                reader.logs(f.employee(), DAY.plusDays(1), DAY.plusDays(2), 0, 50, OWNER)
                        .logs()
                        .items()
                        .getFirst();
        assertThat(old.status()).isEqualTo("OUT_OF_DAY");
        assertThat(old.workDate()).isEqualTo(DAY);
        assertThat(old.effective().workDate()).isEqualTo(DAY.plusDays(1));
        assertThat(next.status()).isEqualTo("ACTIVE");
        assertThat(old.logId()).isEqualTo(next.logId());
    }

    @Test
    void readerLogPaginationHasStableTimestampAndIdOrdering() {
        Fixture f = fixture(true, true, false);
        var a = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var b = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var c = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var first = reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 1, OWNER);
        assertThat(first.logs().total()).isEqualTo(3);
        assertThat(first.logs().items().getFirst().logId()).isEqualTo(a.id());
        assertThat(
                        reader.logs(f.employee(), DAY, DAY.plusDays(1), 1, 1, OWNER)
                                .logs()
                                .items()
                                .getFirst()
                                .logId())
                .isEqualTo(b.id());
        assertThat(
                        reader.logs(f.employee(), DAY, DAY.plusDays(1), 2, 1, OWNER)
                                .logs()
                                .items()
                                .getFirst()
                                .logId())
                .isEqualTo(c.id());
    }

    @Test
    void readerCalculationHistoryKeepsBaseAndCorrectedIdsIndependentAndRetainsOldSnapshots() {
        Fixture f = fixture(true, true, false);
        var in = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var out = manual.create(f.employee(), input(CHECK_OUT, 12, 0, 0), OWNER);
        var correction = readerCorrection(f);
        var corrected =
                calculations.calculate(
                        f.employee(), new CalculateRequest(DAY, "Reader corrected fixture"), OWNER);
        assertThat(corrected.id()).isEqualTo(in.calculation().runId());
        var base =
                reader.calculation(f.employee(), SourceType.BASE, in.calculation().runId(), OWNER);
        var actual = reader.calculation(f.employee(), SourceType.CORRECTED, corrected.id(), OWNER);
        assertThat(base.current()).isFalse();
        assertThat(base.sourceCorrectionId()).isNull();
        assertThat(actual.current()).isTrue();
        assertThat(actual.sourceCorrectionId()).isEqualTo(correction.id());
        var history = reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 1, OWNER);
        assertThat(history.calculations().total()).isEqualTo(3);
        assertThat(history.calculations().items().getFirst().sourceType())
                .isEqualTo(SourceType.CORRECTED);
        assertThat(
                        reader.history(f.employee(), DAY, DAY.plusDays(1), 1, 1, OWNER)
                                .calculations()
                                .items()
                                .getFirst()
                                .id())
                .isEqualTo(out.calculation().runId());
        assertThat(
                        reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER)
                                .days()
                                .getFirst()
                                .calculation()
                                .sourceType())
                .isEqualTo(SourceType.CORRECTED);
    }

    @Test
    void readerStaleInputNeverFallsBackToOldCalculationOrPublishesAbsence() {
        Fixture f = fixture(true, true, true);
        var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        manual.create(f.employee(), input(CHECK_OUT, 7, 45, 0), OWNER);
        long period = missingPeriod(f);
        assertThat(periodReadiness.read(period, OWNER).blockedEmployees().getFirst().days().getFirst().reasons())
                .contains("STALE");
        var counts = readerCounts();
        var day = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER).days().getFirst();
        assertThat(day.status()).isEqualTo("STALE");
        assertThat(day.calculation()).isNull();
        assertThat(day.lastAttempt().status()).isEqualTo("PENDING_SOURCE");
        assertThat(day.lastAttempt().pendingCode()).isEqualTo("CALCULATION_INPUT_CONFLICT");
        assertThat(day.openBlockingIssues())
                .anyMatch(i -> i.code().equals("ATTENDANCE_CALCULATION_PENDING"));
        assertThat(
                        reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        first.calculation().runId(),
                                        OWNER)
                                .current())
                .isFalse();
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerUnreconciledCorrectionIsStaleAndPreservesItsBlockingIssue() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var correction = readerCorrection(f);
        long period = id("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cs.cycle_id,?,?,? from current_schedule_source_corrections c
                join attendance_cycle_schedules cs on cs.id=c.cycle_inclusion_id where c.id=? returning id
                """, DAY, DAY, ownerId, correction.id());
        assertThat(periodReadiness.read(period, OWNER).blockedEmployees().getFirst().days().getFirst().reasons())
                .contains("STALE", "OPEN_ISSUES");
        var counts = readerCounts();
        var day = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER).days().getFirst();
        assertThat(day.status()).isEqualTo("STALE");
        assertThat(day.calculation()).isNull();
        assertThat(day.sourceCorrectionId()).isEqualTo(correction.id());
        assertThat(day.openBlockingIssues()).anyMatch(i -> i.code().equals("PENDING_CORRECTION"));
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerDoesNotCalculateOrResolvePendingWhenMissingPolicyBecomesAvailable() {
        Fixture f = fixture(true, false, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var day = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER).days().getFirst();
        assertThat(day.status()).isEqualTo("NOT_CALCULATED");
        assertThat(day.lastAttempt().pendingCode()).isEqualTo("POLICY_NOT_READY");
        assertThat(day.calculation()).isNull();
        policy();
        var counts = readerCounts();
        assertThat(
                        reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER)
                                .days()
                                .getFirst()
                                .status())
                .isEqualTo("NOT_CALCULATED");
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerLastPendingShiftAttemptRemainsHistoricalAfterTheShiftHasEnded() {
        Fixture f = fixture(true, true, false);
        clock.time.set(at(DAY, 9, 0, 0));
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        endDay();
        var counts = readerCounts();
        var day = reader.current(f.employee(), DAY, DAY.plusDays(1), OWNER).days().getFirst();
        assertThat(day.status()).isEqualTo("NOT_CALCULATED");
        assertThat(day.calculation()).isNull();
        assertThat(day.lastAttempt().status()).isEqualTo("PENDING_SHIFT_END");
        assertThat(readerCounts()).isEqualTo(counts);
    }

    @Test
    void readerLogHistoryProtectsOriginalDateOutsideTheRequestedEffectiveDay() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY,
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY, DAY.plusDays(1));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(1), null);
        clock.time.set(at(DAY.plusDays(2), 0, 0, 0));
        revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThat(
                        reader.logs(f.employee(), DAY.plusDays(1), DAY.plusDays(2), 0, 50, actor)
                                .logs()
                                .items())
                .hasSize(1);
        assertThatThrownBy(() -> reader.log(f.employee(), raw.id(), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(reader.log(f.employee(), raw.id(), 0, 50, actor).raw().workDate())
                .isEqualTo(DAY);
    }

    @Test
    void readerReturnedOutOfDayMatchRequiresProtectedPermissionBeyondRange() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        jdbc.update(
                "update employee_assignments set effective_to=? where employee_id=?",
                DAY.plusDays(1),
                f.employee());
        placement(f.employee(), "CEO", null, null, DAY.plusDays(1), DAY.plusDays(2));
        placement(f.employee(), "EMPLOYEE", departmentId, teamId, DAY.plusDays(2), null);
        clock.time.set(at(DAY.plusDays(3), 0, 0, 0));
        var move =
                revisions.edit(
                        f.employee(), raw.id(), edit(0, DAY, DAY.plusDays(1), 8, 0, 0), OWNER);
        String actor = member();
        grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThatThrownBy(() -> reader.current(f.employee(), DAY, DAY.plusDays(1), actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(
                        () ->
                                reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        move.calculations().getFirst().calculation().runId(),
                                        actor))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(
                        reader.calculation(
                                        f.employee(),
                                        SourceType.BASE,
                                        raw.calculation().runId(),
                                        actor)
                                .matches())
                .hasSize(1);
        grant(actor, "ORGANIZATION", AttendanceReadService.PROTECTED);
        assertThat(
                        reader.current(f.employee(), DAY, DAY.plusDays(1), actor)
                                .days()
                                .getFirst()
                                .calculation()
                                .current())
                .isTrue();
    }

    @Test
    void readerUsesReadOnlyRepeatableReadTransactionEvenInsideAmbientWriter() {
        Fixture f = fixture(true, true, false);
        org.mockito.Mockito.doAnswer(
                        call -> {
                            assertThat(
                                            jdbc.queryForObject(
                                                    "show transaction_read_only", String.class))
                                    .isEqualTo("on");
                            assertThat(
                                            jdbc.queryForObject(
                                                    "show transaction_isolation", String.class))
                                    .isEqualTo("repeatable read");
                            return call.callRealMethod();
                        })
                .when(readRepository)
                .logs(org.mockito.ArgumentMatchers.anyMap());
        tx().executeWithoutResult(
                        status -> {
                            manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
                            assertThat(
                                            reader.logs(
                                                            f.employee(),
                                                            DAY,
                                                            DAY.plusDays(1),
                                                            0,
                                                            50,
                                                            OWNER)
                                                    .logs()
                                                    .total())
                                    .isZero();
                            status.setRollbackOnly();
                        });
        assertThat(count("select count(*) from attendance_logs")).isZero();
    }

    @Test
    void readerSnapshotIsNotTornWhenARealRevisionCommitsBetweenQueries() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        var paused = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(
                        call -> {
                            paused.countDown();
                            if (!resume.await(10, TimeUnit.SECONDS))
                                throw new IllegalStateException("Reader resume timeout");
                            return call.callRealMethod();
                        })
                .when(readRepository)
                .logs(org.mockito.ArgumentMatchers.anyMap());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result =
                    pool.submit(
                            () -> reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, OWNER));
            try {
                assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();
                revisions.edit(f.employee(), raw.id(), edit(0, DAY, DAY, 8, 2, 0), OWNER);
                resume.countDown();
                var observed = result.get(15, TimeUnit.SECONDS);
                assertThat(observed.logs().items().getFirst().effective().revisionNo()).isZero();
                assertThat(observed.logs().items().getFirst().effective().eventAt())
                        .isEqualTo(raw.eventAt());
            } finally {
                resume.countDown();
            }
        }
        assertThat(
                        reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, OWNER)
                                .logs()
                                .items()
                                .getFirst()
                                .effective()
                                .revisionNo())
                .isEqualTo(1);
    }

    @Test
    void readerDoesNotTakeCommandOwnerLock() throws Exception {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        try (var connection = jdbc.getDataSource().getConnection();
                var pool = Executors.newSingleThreadExecutor()) {
            connection.setAutoCommit(false);
            try (var s = connection.createStatement()) {
                s.executeQuery(
                                "select id from user_accounts where account_type='SYSTEM_OWNER' for"
                                        + " update")
                        .close();
            }
            try {
                assertThat(
                                pool.submit(
                                                () ->
                                                        reader.current(
                                                                f.employee(),
                                                                DAY,
                                                                DAY.plusDays(1),
                                                                OWNER))
                                        .get(5, TimeUnit.SECONDS)
                                        .days()
                                        .getFirst()
                                        .calculation()
                                        .current())
                        .isTrue();
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void readerRevokedViewGrantIsNotCachedAcrossRequests() {
        Fixture f = fixture(true, true, false);
        manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String actor = member();
        long role = grant(actor, "ORGANIZATION", AttendanceReadService.VIEW);
        assertThat(reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor).logs().total())
                .isEqualTo(1);
        jdbc.update(
                "update account_roles set valid_to=CURRENT_TIMESTAMP,revoked_by_id=? where"
                        + " role_id=?",
                ownerId,
                role);
        assertThatThrownBy(() -> reader.logs(f.employee(), DAY, DAY.plusDays(1), 0, 50, actor))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readerPinnedTimezoneAndLegacyResolutionUseLocalDateRatherThanUtcDate() {
        Fixture f = fixture(true, true, false);
        var request =
                new CreateManualLogRequest(
                        DAY, CHECK_IN, at(DAY, 0, 15, 0), "Local midnight", code(), null);
        var raw = manual.create(f.employee(), request, OWNER);
        var version = reader.log(f.employee(), raw.id(), 0, 50, OWNER).effective();
        assertThat(version.workDate()).isEqualTo(DAY);
        assertThat(version.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(version.dateSource()).isEqualTo("PINNED");
        assertThat(reader.logs(f.employee(), DAY.minusDays(1), DAY, 0, 50, OWNER).logs().total())
                .isZero();
        long legacy =
                id(
                        "insert into"
                            + " attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)"
                            + " values (?,'MANUAL','CHECK_IN',?,?,'Legacy local fixture',?)"
                            + " returning id",
                        f.employee(),
                        Timestamp.from(at(DAY, 0, 30, 0)),
                        ownerId,
                        code());
        var old = reader.log(f.employee(), legacy, 0, 50, OWNER);
        assertThat(old.raw().dateSource()).isEqualTo("AS_OF_SETTINGS");
        assertThat(old.raw().workDate()).isEqualTo(DAY);
    }

    @Test
    void readerMissingSettingsDoesNotInventADefaultTimezoneOrAbsence() {
        long employee = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        LocalDate before = LocalDate.of(2019, 1, 1);
        assertThatThrownBy(() -> reader.logs(employee, before, before.plusDays(1), 0, 50, OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> reader.current(employee, before, before.plusDays(1), OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from attendance_calculation_runs")).isZero();
    }

    @Test
    void readerHistoricalResignedEmployeeDoesNotNeedAccountReactivation() {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String account = account(f.employee());
        resign(f.employee(), DAY.plusDays(1));
        jdbc.update("update user_accounts set status='DISABLED' where username=?", account);
        assertThat(reader.log(f.employee(), raw.id(), 0, 50, OWNER).raw().eventAt())
                .isEqualTo(raw.eventAt());
        assertThat(
                        reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 50, OWNER)
                                .calculations()
                                .total())
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "select status from user_accounts where username=?",
                                String.class,
                                account))
                .isEqualTo("DISABLED");
    }

    @Test
    void readerOffDayKeepsUnscheduledEvidenceWithoutNormalWorkOrOtClaim() {
        Fixture f = fixture(true, true, false);
        LocalDate sunday = DAY.plusDays(6);
        clock.time.set(at(sunday.plusDays(1), 0, 0, 0));
        manual.create(
                f.employee(),
                new CreateManualLogRequest(
                        sunday, CHECK_IN, at(sunday, 8, 0, 0), "Off day evidence", code(), null),
                OWNER);
        var day = reader.current(f.employee(), sunday, sunday.plusDays(1), OWNER).days().getFirst();
        assertThat(day.status()).isEqualTo("CALCULATED");
        assertThat(day.calculation().results()).isEmpty();
        assertThat(day.calculation().matches().getFirst().status())
                .isEqualTo("UNSCHEDULED_ATTENDANCE");
        assertThat(day.openBlockingIssues())
                .anyMatch(i -> i.code().equals("UNSCHEDULED_ATTENDANCE"));
    }

    @Test
    void readerApiRejectsMissingInvalidRangePagingSourceAndAnonymousRequests() throws Exception {
        Fixture f = fixture(true, true, false);
        var raw = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
        String prefix = "/api/attendance/employees/" + f.employee();
        for (String path :
                List.of(
                        "/logs",
                        "/logs/" + raw.id(),
                        "/results",
                        "/results/history",
                        "/results/runs/BASE/" + raw.calculation().runId()))
            mvc.perform(get(prefix + path)).andExpect(status().isUnauthorized());
        mvc.perform(get(prefix + "/logs").with(user(OWNER))).andExpect(status().isBadRequest());
        for (String path : List.of("/logs", "/results", "/results/history")) {
            mvc.perform(
                            get(prefix + path)
                                    .with(user(OWNER))
                                    .param("from", DAY.toString())
                                    .param("to", DAY.toString()))
                    .andExpect(status().isBadRequest());
            mvc.perform(
                            get(prefix + path)
                                    .with(user(OWNER))
                                    .param("from", DAY.toString())
                                    .param("to", DAY.plusDays(367).toString()))
                    .andExpect(status().isBadRequest());
        }
        for (String path : List.of("/logs", "/results/history"))
            for (String size : List.of("0", "101"))
                mvc.perform(
                                get(prefix + path)
                                        .with(user(OWNER))
                                        .param("from", DAY.toString())
                                        .param("to", DAY.plusDays(1).toString())
                                        .param("size", size))
                        .andExpect(status().isBadRequest());
        mvc.perform(get(prefix + "/logs/" + raw.id()).with(user(OWNER)).param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(prefix + "/results/runs/FAKE/1").with(user(OWNER)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(prefix + "/results/runs/BASE/-1").with(user(OWNER)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(prefix + "/results/runs/CORRECTED/999999").with(user(OWNER)))
                .andExpect(status().isNotFound());
        mvc.perform(get(prefix + "/logs/999999").with(user(OWNER)))
                .andExpect(status().isNotFound());
        long other = joined(LocalDate.of(2020, 1, 1), departmentId, teamId);
        assertThatThrownBy(() -> reader.log(other, raw.id(), 0, 50, OWNER))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(
                        () ->
                                reader.calculation(
                                        other, SourceType.BASE, raw.calculation().runId(), OWNER))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(SourceType.class)
    void readerHistoryOrdersBusinessRevisionsWhenTransactionStartTimesAreReversed(SourceType source)
            throws Exception {
        Fixture f = fixture(true, true, false);
        if (source == SourceType.CORRECTED) readerCorrection(f);
        var olderStarted = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var later =
                    pool.submit(
                            () ->
                                    tx().execute(
                                                    status -> {
                                                        jdbc.queryForObject(
                                                                "select current_timestamp",
                                                                Timestamp.class);
                                                        olderStarted.countDown();
                                                        try {
                                                            if (!resume.await(10, TimeUnit.SECONDS))
                                                                throw new IllegalStateException(
                                                                        "Writer resume timeout");
                                                        } catch (InterruptedException e) {
                                                            Thread.currentThread().interrupt();
                                                            throw new IllegalStateException(e);
                                                        }
                                                        return manual.create(
                                                                f.employee(),
                                                                input(CHECK_OUT, 12, 0, 0),
                                                                OWNER);
                                                    }));
            try {
                assertThat(olderStarted.await(10, TimeUnit.SECONDS)).isTrue();
                var first = manual.create(f.employee(), input(CHECK_IN, 8, 0, 0), OWNER);
                resume.countDown();
                var second = later.get(15, TimeUnit.SECONDS);
                var history =
                        reader.history(f.employee(), DAY, DAY.plusDays(1), 0, 50, OWNER)
                                .calculations()
                                .items();
                assertThat(history)
                        .extracting(CalculationVersion::revisionNo)
                        .containsExactly(2, 1);
                assertThat(history).allMatch(version -> version.sourceType() == source);
                assertThat(history.getFirst().id()).isEqualTo(second.calculation().runId());
                assertThat(history.getLast().id()).isEqualTo(first.calculation().runId());
                assertThat(history.getFirst().calculatedAt())
                        .isBefore(history.getLast().calculatedAt());
            } finally {
                resume.countDown();
            }
        }
    }

    private SourceCorrectionResponse readerCorrection(Fixture f) {
        clock.time.set(NOW);
        long replacement = schedule(f.shift());
        cycle(replacement);
        endDay();
        return corrections.correct(
                f.employee(),
                new CorrectSourceRequest(
                        DAY, 0, List.of(f.base()), replacement, "Reader source correction"),
                OWNER);
    }

    private Map<String, Long> readerCounts() {
        var counts = new TreeMap<String, Long>();
        for (String table :
                List.of(
                        "attendance_logs",
                        "attendance_log_revisions",
                        "attendance_calculation_runs",
                        "attendance_calculation_matches",
                        "attendance_calculation_results",
                        "attendance_calculation_resolutions",
                        "schedule_source_reconciliations",
                        "schedule_source_reconciliation_matches",
                        "schedule_source_reconciliation_results",
                        "schedule_source_reconciliation_resolutions",
                        "attendance_issues",
                        "attendance_manual_log_receipts",
                        "attendance_manual_revision_commands",
                        "attendance_manual_revision_days",
                        "audit_logs")) counts.put(table, count("select count(*) from " + table));
        return counts;
    }

    private record Fixture(long employee, long schedule, long shift, Long base) {}

    private Fixture fixture(boolean materialize, boolean withPolicy, boolean broad) {
        return fixture(materialize,withPolicy,broad,DAY);
    }
    private Fixture fixture(boolean materialize, boolean withPolicy, boolean broad, LocalDate fixtureDay) {
        return fixture(materialize, withPolicy, broad, fixtureDay, LocalTime.NOON);
    }
    private Fixture fixture(boolean materialize, boolean withPolicy, boolean broad, LocalDate fixtureDay, LocalTime end) {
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
                                end,
                                LocalTime.of(7, 30),
                                LocalTime.of(8, 30),
                                broad ? LocalTime.of(7, 30) : LocalTime.of(11, 30),
                                LocalTime.of(12, 30),
                                (short) 0,
                                (short) 0,
                                "Manual fixture"),
                        OWNER);
        long schedule = schedule(shift.id());
        cycle(schedule,fixtureDay);
        assignments.create(
                employee,
                new AssignmentCreateRequest(schedule, fixtureDay, "Manual fixture assignment"),
                OWNER);
        if (withPolicy) policy();
        Long base = null;
        if (materialize)
            base =
                    generation
                            .generate(
                                    employee,
                                    new GenerateRequest(
                                            fixtureDay, fixtureDay.plusDays(7), "Manual fixture generation"),
                                    OWNER)
                            .shifts()
                            .getFirst()
                            .id();
        clock.time.set(at(fixtureDay.plusDays(1),0,0,0));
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
        cycle(schedule,DAY);
    }
    private void cycle(long schedule,LocalDate effective) {
        cycles.create(
                new CycleCreateRequest(
                        code(),
                        (short) 1,
                        null,
                        (short) 0,
                        effective,
                        null,
                        List.of(new InclusionCreateRequest(schedule, effective, null)),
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

    private long pendingEmployee(LocalDate join) {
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
        return employee;
    }

    private long joined(LocalDate join, long department, long team) {
        long employee = pendingEmployee(join);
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

    private long approveExit(long employee, LocalDate lwd) {
        return tx().execute(status -> {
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
            return source;
        });
    }

    private void resign(long employee, LocalDate lwd) {
        tx().executeWithoutResult(
                        status -> {
                            long source = approveExit(employee, lwd);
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
