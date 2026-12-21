package com.peoplebase.api;

import com.peoplebase.api.overtime.dto.OvertimeCompensationDtos;
import com.peoplebase.api.attendance.service.ManualAttendanceService;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.CreateManualLogRequest;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import static com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Operation.*;

import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos;
import static com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.*;

import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.*;
import com.peoplebase.api.overtime.service.OvertimeRequestService;
import com.peoplebase.api.overtime.service.OvertimeWorkflowService;
import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.*;
import static com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation.*;

import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.enums.*;
import com.peoplebase.api.payroll.dto.CompensationDtos;
import com.peoplebase.api.payroll.dto.PayrollPlanDtos;
import com.peoplebase.api.payroll.service.CompensationService;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService;
import com.peoplebase.api.payroll.service.PayrollOvertimeReconciliationService;
import com.peoplebase.api.payroll.service.PayrollReadinessService;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.Outcome;
import com.peoplebase.api.payroll.service.PayrollPlanAssignmentService;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService;
import com.peoplebase.api.payroll.service.PayrollOvertimeSourceResolver;
import java.math.BigDecimal;
import com.peoplebase.api.overtime.service.OvertimePolicyService;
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

import static com.peoplebase.api.overtime.enums.OvertimeDayContext.*;
import static com.peoplebase.api.overtime.enums.OvertimeCompensationType.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Guarded disposable PostgreSQL only. No test transaction: service/API writes must really COMMIT. */
@EnabledIfSystemProperty(named = "ot.policy.test.url", matches =
        "jdbc:postgresql://127[.]0[.]0[.]1:55474/peoplebase_ot_policy_test")
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false", "logging.level.org.hibernate.SQL=WARN",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.bootstrap.admin.username=", "app.bootstrap.admin.password="
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class OvertimePolicyIntegrationTests {
    private static final LocalDate START = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
    private static final String OWNER = "ot.owner@peoplebase.test";
    private static final String PERMISSION = OvertimePolicyService.MANAGE;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getProperty("ot.policy.test.url", "");
        if (!url.equals("jdbc:postgresql://127.0.0.1:55474/peoplebase_ot_policy_test"))
            throw new IllegalStateException("Requires the dedicated disposable OT policy database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> "postgres");
        properties.add("spring.datasource.password", () -> "");
    }

    @Test void attendanceReviewRejectsStaleCalculationAndUsesOnlyCurrentMatch() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var date = today.minusDays(1);
        var t = historical(today);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,20)),OWNER));
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),reviewer());
        attendancePolicy();
        period(t,date);
        long detail = count("select id from overtime_request_details where request_id=?",past.id());
        var start = date.atTime(18,0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        var in = manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_IN,start,
                "OT start",code(),null),OWNER);
        manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_OUT,start.plusSeconds(7200),
                "OT end",code(),null),OWNER);
        var previous = calculations.calculate(t.id(),past.id(),detail,OWNER);
        assertThat(previous.exceptionCode()).isNull();
        String actual = "/api/overtime/employees/"+t.id()+"/requests/"+past.id()+"/details/"+detail+"/actual";
        var viewer = member();
        grant(viewer,"ORGANIZATION","overtime.view");
        mvc.perform(get(actual).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.calculation.seconds").value(7200))
                .andExpect(jsonPath("$.row.line.calculation.evidenceMatched").value(true))
                .andExpect(jsonPath("$.row.line.calculation.evidence").doesNotExist())
                .andExpect(jsonPath("$.row.line.calculation.outsideSeconds").doesNotExist())
                .andExpect(jsonPath("$.canConfirm").value(false));
        grant(viewer,"ORGANIZATION","attendance.view");
        mvc.perform(get(actual).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.calculation.evidence.start").value(start.toString()))
                .andExpect(jsonPath("$.row.line.calculation.outsideSeconds").value(0));
        String open = "select id from attendance_issues where log_id=? and state='OPEN'";
        long oldIssue = count(open,in.id());
        manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_IN,start.plusSeconds(9000),
                "Separate evidence",code(),null),OWNER);
        mvc.perform(get(actual).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.calculation.stale").value(true))
                .andExpect(jsonPath("$.canCalculate").value(true))
                .andExpect(jsonPath("$.canConfirm").value(false));
        long issue = count(open,in.id());
        assertThat(issue).isNotEqualTo(oldIssue);
        String actor = member();
        grant(actor,"ORGANIZATION","attendance.resolve_exception");
        reviewOvertime(t,oldIssue,actor).andExpect(status().isConflict());
        reviewOvertime(t,issue,actor).andExpect(status().isConflict());
        var current = calculations.calculate(t.id(),past.id(),detail,OWNER);
        assertThat(current.attendanceRunId()).isNotEqualTo(previous.attendanceRunId());
        assertThatThrownBy(() -> jdbc.update("""
                update attendance_issues set state='RESOLVED',resolution='MATCHED_TO_OVERTIME',
                    resolved_by_id=?,resolved_at=clock_timestamp(),resolution_reason='No audit',
                    overtime_match_id=(select in_match_id from overtime_calculations where id=?) where id=?
                """,ownerId,current.calculationId(),issue))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        reviewOvertime(t,issue,actor).andExpect(status().isOk());
        assertThat(count("""
                select count(*) from attendance_issues i join overtime_calculations c on c.in_match_id=i.overtime_match_id
                where i.id=? and c.id=? and i.calculation_run_id=c.attendance_run_id
                """,issue,current.calculationId())).isOne();
    }

    @Autowired OvertimePolicyService policies;
    @Autowired OvertimeRequestService requests;
    @Autowired OvertimeWorkflowService workflow;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    private long ownerId;
    @Autowired PayrollOvertimeEligibilityService payrollEligibility;
    @Autowired PayrollOvertimeReconciliationService reconciliation;
    @Autowired PayrollReadinessService readiness;
    @Autowired PayrollPlanAssignmentService payrollPlans;
    @Autowired CompensationService salaries;
    @Autowired PayrollOvertimePostingService payrollPostings;
    @Autowired PayrollOvertimeSourceResolver payrollSources;

    private long salaryPeriod(LocalDate date) {
        var start = date.withDayOfMonth(1);
        var existing = jdbc.queryForList("select id from payroll_periods where start_date=?", Long.class, start);
        if (!existing.isEmpty()) return existing.getFirst();
        long asset = count("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('1',64),'application/pdf',100,'PAYROLL_DECISION',?,current_timestamp) returning id
                """, code(), ownerId);
        long work = count("""
                insert into work_credit_policies(version_no,effective_period,decision_asset_id,approved_by_id,approved_at)
                select coalesce(max(version_no),0)+1,daterange(?,null,'[)'),?,?,current_timestamp
                from work_credit_policies returning id
                """, start, asset, ownerId);
        long basis = count("""
                insert into overtime_basis_policies(version_no,effective_period,basis_component_codes,
                    decision_asset_id,approved_by_id,approved_at)
                select coalesce(max(version_no),0)+1,daterange(?,null,'[)'),array['BASE_SALARY']::varchar[],
                    ?,?,current_timestamp from overtime_basis_policies returning id
                """, start, asset, ownerId);
        String plan = code();
        long policy = count("""
                insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,
                    overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at)
                values (?,1,daterange(?,null,'[)'),?,?,?,?,current_timestamp) returning id
                """, plan, start, work, basis, asset, ownerId);
        return count("""
                insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id)
                values (?,?,?,?,?,?) returning id
                """, code(), plan, start, start.plusMonths(1).minusDays(1), start.plusMonths(1), policy);
    }

    @BeforeAll
    void verifyIsolatedDatabaseAndPermission() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_ot_policy_test");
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
        jdbc.update("""
                insert into organization_settings(singleton_key,revision,business_timezone,effective_from,
                    created_by_id,approved_by_id,approved_at)
                values (1,1,'Asia/Ho_Chi_Minh',DATE '2020-01-01',?,?,TIMESTAMPTZ '2020-01-01 00:00Z')
                """,ownerId,ownerId);
    }

    private static final String URL = "/api/overtime/policies";
    private static final Limits STANDARD = new Limits(240,480,480,600,1200,null,null,null);

    private long schedule() {
        return count("insert into work_schedules(code,revision_no,name,created_by_id) values (?,1,'fixture',?) returning id",
                code(),ownerId);
    }

    private long asset() {
        return asset(ownerId);
    }

    private long asset(long uploader) {
        return count("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('0',64),'application/pdf',123,'INTERNAL',?,current_timestamp-interval '1 minute') returning id
                """,code(),uploader);
    }

    private Window paid(long schedule, int start, int end) {
        return new Window(schedule,NORMAL_WORKING_DAY,PAID,LocalTime.of(start,0),LocalTime.of(end,0),new BigDecimal("1.5"));
    }

    private Publish input(String code, Long previous, LocalDate from, Limits limits, List<Conversion> rates, Window... windows) {
        return new Publish(UUID.randomUUID(),previous,code,"Overtime",from,null,2,90,3,15,limits,List.of(windows),rates,"policy test");
    }

    private Publish standard(long schedule) {
        return input(code(),null,START,STANDARD,List.of(),paid(schedule,18,22));
    }

    @Test void apiRequiresOrganizationScopeAndDoesNotAcceptServerFields() throws Exception {
        var actor = member();
        var payload = json.writeValueAsString(standard(schedule()));
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        grant(actor,"SELF",PERMISSION);
        mvc.perform(post(URL).with(user(actor)).contentType("application/json").content(payload))
                .andExpect(status().isForbidden());
        grant(actor,"ORGANIZATION",PERMISSION);
        mvc.perform(post(URL).with(user(actor)).contentType("application/json")
                .content("{\"approvedById\":42,"+payload.substring(1))).andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(user(actor)).contentType("application/json").content(payload))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.limits.calendarMonthMinutes").value(2400))
                .andExpect(jsonPath("$.limits.yearMinutes").value(12000)).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(get(URL).with(user(actor)).param("effectiveOn",START.toString())).andExpect(status().isOk());
    }

    @Test void revisionRetainsOriginalSnapshotAndClosesBothIntervals() {
        long id = schedule();
        var rate = new Conversion(NORMAL_WORKING_DAY,new BigDecimal("1.125"),asset());
        var comp = new Window(id,NORMAL_WORKING_DAY,COMPENSATORY_LEAVE,LocalTime.of(18,0),LocalTime.of(22,0),null);
        var initial = input(code(),null,START,STANDARD,List.of(rate),paid(id,6,8),paid(id,18,22),comp);
        var old = policies.publish(initial,OWNER);
        assertThat(old.windows()).hasSize(3);
        assertThat(old.windows().getLast().creditMinutesPerOtMinute()).isEqualByComparingTo("1.125");
        var nextDay = START.plusDays(10);
        var next = policies.publish(input(old.code(),old.id(),nextDay,STANDARD,List.of(rate),comp),OWNER);
        assertThat(next.revision()).isEqualTo(2);
        assertThat(policies.list(nextDay,old.code(),OWNER)).extracting(Policy::id).containsExactly(next.id());
        assertThat(policies.find(old.id(),OWNER).effectiveTo()).isEqualTo(nextDay);
        assertThat(policies.publish(initial,OWNER)).isEqualTo(old);
        assertThat(count("select count(*) from compensatory_policies where code=? and effective_to=?",old.code(),nextDay)).isOne();
        assertThatThrownBy(() -> policies.publish(input(old.code(),old.id(),nextDay.plusDays(1),
                STANDARD,List.of(),paid(id,6,8)),OWNER)).isInstanceOf(ConflictException.class);
        var close = new Close(UUID.randomUUID(),nextDay.plusDays(2),"retire");
        var closed = policies.close(next.id(),close,OWNER);
        assertThat(policies.close(next.id(),close,OWNER)).isEqualTo(closed);
        assertThat(policies.list(close.effectiveTo(),old.code(),OWNER)).isEmpty();
        assertThat(count("select count(*) from audit_logs where entity_type='OvertimePolicy' and entity_id=?",next.id())).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("update overtime_windows set end_time='21:00' where policy_id=?",next.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test void rejectsInvalidTimesCompensationAndAmbiguousScope() {
        long id = schedule();
        for (var invalid : List.of(paid(id,5,8),paid(id,18,23),paid(id,19,18),
                new Window(id,HOLIDAY,COMPENSATORY_LEAVE,LocalTime.NOON,LocalTime.of(14,0),null),
                new Window(id,HOLIDAY,PAID,LocalTime.NOON,LocalTime.of(14,0),null))) {
            assertThatThrownBy(() -> policies.publish(input(code(),null,START,STANDARD,List.of(),invalid),OWNER))
                    .isInstanceOf(BusinessRuleException.class);
        }
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,STANDARD,List.of(),paid(id,6,9),paid(id,8,10)),OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var original = policies.publish(input(code(),null,START,STANDARD,List.of(),paid(id,6,8),paid(id,8,10)),OWNER);
        assertThatThrownBy(() -> policies.publish(standard(id),OWNER)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,end_time,paid_multiplier)
                values (?,?,'HOLIDAY','PAID','06:00','08:00',2)
                """,original.id(),id)).hasStackTraceContaining("sealed");
    }

    @Test void exceptionalAnnualLimitRequiresOwnedEvidence() {
        long id = schedule();
        var noProof = new Limits(240,480,480,600,1200,2400,18000,null);
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,noProof,List.of(),paid(id,18,22)),OWNER))
                .isInstanceOf(BusinessRuleException.class);
        var high = new Limits(240,480,480,600,1200,2400,18001,asset());
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,high,List.of(),paid(id,18,22)),OWNER))
                .isInstanceOf(ConstraintViolationException.class);
        var allowed = new Limits(240,480,480,600,1200,2400,18000,asset());
        var input = input(code(),null,START,allowed,List.of(),paid(id,18,22));
        String other = member();
        grant(other,"ORGANIZATION",PERMISSION);
        assertThatThrownBy(() -> policies.publish(input,other)).isInstanceOf(BusinessRuleException.class);
        assertThat(policies.publish(input,OWNER).limits().yearMinutes()).isEqualTo(18000);
    }

    @Test void managementPolicyContextAndUsageRequireIndependentPermissions() throws Exception {
        var date = START.plusDays(2);
        var target = target(true,START,date);
        var manager = member();
        var context = "/api/overtime/policies/context";
        var usage = "/api/overtime/policies/limit-usage";
        grant(manager,"DEPARTMENT",PERMISSION);
        mvc.perform(get(context).with(user(manager))).andExpect(status().isForbidden());
        grant(manager,"ORGANIZATION",PERMISSION);
        mvc.perform(get(context).with(user(manager))).andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").isString())
                .andExpect(jsonPath("$.schedules[?(@.id == "+target.schedule()+")]").isNotEmpty());
        mvc.perform(get(usage).param("employeeId",Long.toString(target.id())).param("effectiveOn",date.toString())
                .with(user(manager))).andExpect(status().isForbidden());
        grant(manager,"ORGANIZATION","overtime.view");
        mvc.perform(get(usage).param("employeeId",Long.toString(target.id())).param("effectiveOn",date.toString())
                .with(user(manager))).andExpect(status().isForbidden());
        grant(manager,"ORGANIZATION","overtime.view_protected");
        mvc.perform(get(usage).param("employeeId",Long.toString(target.id())).param("effectiveOn",date.toString())
                .with(user(manager))).andExpect(status().isOk())
                .andExpect(jsonPath("$.month.confirmedSeconds").value(0))
                .andExpect(jsonPath("$.year.confirmedSeconds").value(0));
    }

    @Test void concurrentPublicationAllowsOnlyOnePolicyForScheduleAndContext() throws Exception {
        long id = schedule();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(standard(id),standard(id)).stream().map(p -> pool.submit(() -> {
                start.await();
                try { policies.publish(p,OWNER); return true; }
                catch (ConflictException expected) { return false; }
            })).toList();
            start.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(count("select count(*) from overtime_windows where schedule_id=?",id)).isOne();
    }

    @Test void deferredAuditFailureRestoresPriorVersionAndReceipt() {
        long id = schedule();
        var original = policies.publish(standard(id),OWNER);
        var next = input(original.code(),original.id(),START.plusDays(1),STANDARD,List.of(),paid(id,17,20));
        jdbc.execute("""
                create function fail_ot_audit() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_POLICY_PUBLISH' then raise exception 'OT_ROLLBACK'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger fail_ot after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_audit()");
        try {
            assertThatThrownBy(() -> policies.publish(next,OWNER)).hasStackTraceContaining("OT_ROLLBACK");
        } finally {
            jdbc.execute("drop trigger fail_ot on audit_logs");
        }
        assertThat(policies.find(original.id(),OWNER).effectiveTo()).isNull();
        assertThat(count("select count(*) from overtime_policy_commands where request_key=?",next.requestKey())).isZero();
        assertThat(policies.publish(next,OWNER).revision()).isEqualTo(2);
    }

    @Test void failedReplacementCannotTruncateOldPolicyOrBypassScheduleAvailability() {
        var old = policies.publish(standard(schedule()),OWNER);
        long future = count("""
                insert into work_schedules(code,revision_no,name,created_by_id,available_from)
                values (?,1,'future',?,?) returning id
                """,code(),ownerId,START.plusDays(5));
        var early = input(old.code(),old.id(),START.plusDays(1),STANDARD,List.of(),paid(future,6,9));
        assertThatThrownBy(() -> policies.publish(early,OWNER)).isInstanceOf(BusinessRuleException.class);
        var other = policies.publish(input(code(),null,START.plusDays(5),STANDARD,List.of(),paid(future,18,21)),OWNER);
        var overlapping = input(old.code(),old.id(),START.plusDays(7),STANDARD,List.of(),paid(future,6,9));
        assertThatThrownBy(() -> policies.publish(overlapping,OWNER)).isInstanceOf(ConflictException.class);
        assertThat(policies.find(old.id(),OWNER).effectiveTo()).isNull();
        assertThat(policies.find(other.id(),OWNER).effectiveTo()).isNull();
        assertThat(count("select count(*) from overtime_policy_commands where request_key=?",overlapping.requestKey())).isZero();
    }

    @Test void rejectsChangedRetryAndCrossActorReplay() throws Exception {
        var command = standard(schedule());
        var policy = policies.publish(command,OWNER);
        var other = member();
        grant(other,"ORGANIZATION",PERMISSION);
        assertThatThrownBy(() -> policies.publish(command,other)).isInstanceOf(ConflictException.class);
        String changed = json.writeValueAsString(command).replace("policy test","changed");
        mvc.perform(post(URL).with(user(OWNER)).contentType("application/json").content(changed))
                .andExpect(status().isConflict());
        mvc.perform(get(URL+"/"+policy.id()).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.windows[0].window.paidMultiplier").value(1.5));
        assertThat(count("select count(*) from overtime_policies where code=?",command.code())).isOne();
    }

    @Test void matchesConversionsToDayContextAndRequiresValidLimits() {
        long id = schedule();
        var comp = new Window(id,HOLIDAY,COMPENSATORY_LEAVE,LocalTime.of(6,0),LocalTime.of(10,0),null);
        var wrong = new Conversion(SCHEDULED_DAY_OFF,BigDecimal.ONE,asset());
        var zero = new Conversion(HOLIDAY,BigDecimal.ZERO,asset());
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,STANDARD,List.of(wrong),comp),OWNER))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,STANDARD,List.of(zero),comp),OWNER))
                .isInstanceOf(ConstraintViolationException.class);
        var limit = new Limits(240,480,480,600,1200,2401,12000,null);
        assertThatThrownBy(() -> policies.publish(input(code(),null,START,limit,List.of(),paid(id,18,22)),OWNER))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(count("select count(*) from overtime_windows where schedule_id=?",id)).isZero();
    }

    private record Target(long id, String username, long schedule) {}

    private Target target(boolean contract) {
        return target(contract,START);
    }

    private Target target(boolean contract,LocalDate effectiveFrom) {
        return target(contract,effectiveFrom,null);
    }

    private Target target(boolean contract,LocalDate effectiveFrom,LocalDate protectedDate) {
        String username = member(true);
        long employee = count("select employee_id from user_accounts where username=?",username);
        // All protected targets share the HR department. Each appointment needs its own day.
        boolean hrHead = protectedDate!=null;
        long department = hrHead
                ? jdbc.queryForList("select id from departments where is_hr_department",Long.class).stream().findFirst()
                    .orElseGet(() -> count("insert into departments(code,name,is_hr_department) values (?,?,true) returning id",code(),code()))
                : count("insert into departments(code,name) values (?,?) returning id",code(),code());
        long team = count("insert into teams(code,name,department_id) values (?,?,?) returning id",code(),code(),department);
        long position = count("insert into positions(code,name) values (?,?) returning id",code(),code());
        jdbc.update("""
                insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance)
                values (?,?,?,?,?,DATE '2020-01-01','fixture','INITIAL_ONBOARDING')
                """,employee,department,team,position,hrHead?"DEPARTMENT_MANAGER":"EMPLOYEE");
        employees.confirmJoin(employee,LocalDate.of(2020,1,1),"OT onboarding",null,
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(OWNER,"",List.of()));
        if (hrHead) jdbc.update("""
                insert into manager_assignments(manager_id,department_id,management_level,effective_from,effective_to)
                values (?,?,'DEPARTMENT_MANAGER',?,?)
                """,employee,department,protectedDate,protectedDate.plusDays(1));
        if (contract) {
            long id = count("""
                    insert into contracts(contract_code,employee_id,contract_type,start_date,updated_by_id)
                    values (?,?,'INDEFINITE_TERM',DATE '2020-01-01',?) returning id
                    """,code(),employee,ownerId);
            jdbc.update("""
                    update contracts set status='ACTIVE',signed_date=DATE '2020-01-01',finalized_by_id=?,
                        finalized_at=current_timestamp-interval '1 minute',version=version+1 where id=?
                    """,ownerId,id);
        }
        long schedule = schedule();
        jdbc.update("""
                insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,created_by_id,reason)
                values (?,?,DATE '2020-01-01',?,'fixture')
                """,employee,schedule,ownerId);
        long cycle = count("""
                insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,
                    organization_settings_id,business_timezone,created_by_id)
                select ?,1,1,0,DATE '2020-01-01',id,business_timezone,? from organization_settings where revision=1 returning id
                """,code(),ownerId);
        jdbc.update("insert into attendance_cycle_schedules(cycle_id,schedule_id,effective_from) values (?,?,DATE '2020-01-01')",
                cycle,schedule);
        var conversion = new Conversion(SCHEDULED_DAY_OFF,BigDecimal.ONE,asset());
        policies.publish(input(code(),null,effectiveFrom,STANDARD,List.of(conversion),
                new Window(schedule,SCHEDULED_DAY_OFF,PAID,LocalTime.of(6,0),LocalTime.of(22,0),BigDecimal.TWO),
                new Window(schedule,SCHEDULED_DAY_OFF,COMPENSATORY_LEAVE,LocalTime.of(6,0),LocalTime.of(22,0),null),
                new Window(schedule,HOLIDAY,PAID,LocalTime.of(6,0),LocalTime.of(22,0),BigDecimal.TEN),
                paid(schedule,6,22)),OWNER);
        return new Target(employee,username,schedule);
    }

    private Detail hours(LocalDate date,int from,int to) {
        return new Detail(date,LocalTime.of(from,0),LocalTime.of(to,0));
    }

    private Draft draft(Detail... details) {
        return new Draft(UUID.randomUUID(),null,PAID,"support",List.of(details));
    }

    private RequestView submit(RequestView draft) {
        return requests.submit(draft.employeeId(),draft.id(),new Submit(UUID.randomUUID(),draft.version()),OWNER);
    }

    @Test void draftEditSubmitFreezesChoiceAndRetriesWithoutASecondTask() {
        var t = target(true);
        var input = draft(hours(START,6,8),hours(START,8,9));
        var first = requests.save(t.id(),null,input,OWNER);
        assertThat(requests.save(t.id(),null,input,OWNER)).isEqualTo(first);
        assertThat(first.status()).isEqualTo("DRAFT");
        assertThat(first.details().getFirst().dayContext()).isEqualTo(SCHEDULED_DAY_OFF);
        var edit = new Draft(UUID.randomUUID(),first.version(),COMPENSATORY_LEAVE,"time off",input.details());
        var changed = requests.save(t.id(),first.id(),edit,OWNER);
        assertThat(changed.version()).isGreaterThan(first.version());
        assertThatThrownBy(() -> requests.submit(t.id(),first.id(),new Submit(UUID.randomUUID(),first.version()),OWNER))
                .isInstanceOf(ConflictException.class);
        var command = new Submit(UUID.randomUUID(),changed.version());
        var pending = requests.submit(t.id(),changed.id(),command,OWNER);
        assertThat(requests.submit(t.id(),changed.id(),command,OWNER)).isEqualTo(pending);
        assertThat(pending.compensationType()).isEqualTo(COMPENSATORY_LEAVE);
        assertThat(pending.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(count("select count(*) from approval_tasks where request_id=? and status='PENDING'",pending.id())).isOne();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and blocks_overlap",pending.id())).isEqualTo(2);
        assertThatThrownBy(() -> requests.save(t.id(),pending.id(),new Draft(UUID.randomUUID(),pending.version(),
                PAID,"late",input.details()),OWNER)).isInstanceOf(ConflictException.class);
    }

    @Test void requestHttpSeparatesSelfAndDelegatedPermissions() throws Exception {
        var t = target(true);
        var url = "/api/overtime/employees/"+t.id()+"/requests";
        var body = json.writeValueAsString(draft(hours(START,18,20)));
        mvc.perform(post(url).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user(t.username())).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        grant(t.username(),"SELF","overtime.create");
        mvc.perform(post(url).with(user(t.username())).contentType("application/json")
                .content("{\"policyId\":1,"+body.substring(1))).andExpect(status().isBadRequest());
        mvc.perform(post(url).with(user(t.username())).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT"));
        var delegate = member();
        grant(delegate,"ORGANIZATION","overtime.create");
        assertThatThrownBy(() -> requests.save(t.id(),null,draft(hours(START,18,20)),delegate))
                .isInstanceOf(AccessDeniedException.class);
        grant(delegate,"ORGANIZATION","overtime.create_for_others");
        var saved = requests.save(t.id(),null,draft(hours(START,18,20)),delegate);
        assertThatThrownBy(() -> submit(saved)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void rejectsMissingContractInvalidTimesAndDuplicateDetails() {
        var missing = target(false);
        assertThatThrownBy(() -> requests.save(missing.id(),null,draft(hours(START,18,20)),OWNER))
                .isInstanceOf(ConflictException.class);
        var t = target(true);
        for (var invalid : List.of(draft(hours(START,21,1)),draft(hours(START,18,23)),
                draft(hours(START,6,8),hours(START,7,9)),draft(hours(START,6,7),hours(START,7,8),
                        hours(START,8,9),hours(START,9,10)),
                draft(new Detail(START,LocalTime.of(6,0),LocalTime.of(6,14))))) {
            assertThatThrownBy(() -> requests.save(t.id(),null,invalid,OWNER)).isInstanceOf(BusinessRuleException.class);
        }
        assertThat(count("select count(*) from overtime_requests where employee_id=?",t.id())).isZero();
    }

    @Test void pendingTimeCountsOnceAndOverlappingDraftDoesNotReserve() {
        var t = target(true);
        submit(requests.save(t.id(),null,draft(hours(START,6,10)),OWNER));
        var overlap = requests.save(t.id(),null,draft(hours(START,9,11)),OWNER);
        assertThat(overlap.warnings()).contains("OVERTIME_OVERLAP");
        assertThatThrownBy(() -> submit(overlap)).isInstanceOf(ConflictException.class);
        var overLimit = requests.save(t.id(),null,draft(hours(START,10,15)),OWNER);
        assertThatThrownBy(() -> submit(overLimit)).isInstanceOf(ConflictException.class).hasMessageContaining("hạn mức");
        submit(requests.save(t.id(),null,draft(hours(START,10,14)),OWNER));
        assertThat(count("select count(*) from overtime_request_details where employee_id=? and blocks_overlap",t.id())).isEqualTo(2);
    }

    @Test void simultaneousSubmitsDoNotDoubleBook() throws Exception {
        var t = target(true);
        var first = requests.save(t.id(),null,draft(hours(START,18,20)),OWNER);
        var second = requests.save(t.id(),null,draft(hours(START,19,21)),OWNER);
        var latch = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(first,second).stream().map(d -> pool.submit(() -> {
                latch.await();
                try { submit(d); return true; } catch (ConflictException expected) { return false; }
            })).toList();
            latch.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
    }

    @Test void workingHoursAreHalfOpenAndSundayHolidayChangesRequireDraftRefresh() {
        var t = target(true);
        var monday = START.plusWeeks(1).with(java.time.DayOfWeek.MONDAY);
        long shift = count("insert into shifts(code,name,slot) values (?,'morning','MORNING_SHIFT') returning id",code());
        jdbc.update("""
                insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,checkin_from,
                    checkin_to,checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id)
                values (?,1,DATE '2020-01-01','08:00','12:00','07:30','08:30','11:30','12:30',0,0,?)
                """,shift,ownerId);
        jdbc.update("insert into work_schedule_days(schedule_id,weekday,slot,shift_id) values (?,1,'MORNING_SHIFT',?)",
                t.schedule(),shift);
        assertThatThrownBy(() -> requests.save(t.id(),null,draft(hours(monday,7,9)),OWNER))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("trùng ca");
        var regular = submit(requests.save(t.id(),null,draft(hours(monday,6,8),hours(monday,12,14)),OWNER));
        assertThat(regular.details().getFirst().dayContext()).isEqualTo(NORMAL_WORKING_DAY);
        var sunday = monday.plusDays(6);
        var input = draft(hours(sunday,10,11));
        var original = requests.save(t.id(),null,input,OWNER);
        assertThat(original.details().getFirst().dayContext()).isEqualTo(SCHEDULED_DAY_OFF);
        jdbc.update("""
                insert into work_calendar_days(calendar_date,day_type,name,created_by_id)
                values (?,'PUBLIC_HOLIDAY','fixture',?)
                """,sunday,ownerId);
        assertThatThrownBy(() -> submit(original)).isInstanceOf(ConflictException.class).hasMessageContaining("thay đổi");
        var edited = requests.save(t.id(),original.id(),new Draft(UUID.randomUUID(),original.version(),
                PAID,"updated",input.details()),OWNER);
        assertThat(submit(edited).details().getFirst().dayContext()).isEqualTo(HOLIDAY);
    }

    @Test void weeklyLimitIncludesEveryCandidateOnceAndResetsOnMonday() {
        var t = target(true);
        var monday = START.plusWeeks(4).with(java.time.DayOfWeek.MONDAY);
        submit(requests.save(t.id(),null,draft(hours(monday,6,14)),OWNER));
        var more = requests.save(t.id(),null,draft(hours(monday.plusDays(1),6,7),hours(monday.plusDays(6),6,8)),OWNER);
        assertThatThrownBy(() -> submit(more)).isInstanceOf(ConflictException.class).hasMessageContaining("hạn mức");
        submit(requests.save(t.id(),null,draft(hours(monday.plusDays(6),6,8)),OWNER));
        submit(requests.save(t.id(),null,draft(hours(monday.plusDays(7),6,14)),OWNER));
    }

    @Test void cycleLimitsApplyBeforeOpeningAndSeparatelyFromCalendarMonth() {
        var t = target(true);
        var day = START.plusMonths(3).withDayOfMonth(1);
        var limits = new Limits(240,480,480,600,60,2400,12000,null);
        var old = policies.list(START,null,OWNER).stream().filter(p -> p.windows().stream()
                .anyMatch(w -> w.window().scheduleId()==t.schedule())).findFirst().orElseThrow();
        policies.publish(input(old.code(),old.id(),day,limits,List.of(),
                new Window(t.schedule(),SCHEDULED_DAY_OFF,PAID,LocalTime.of(6,0),LocalTime.of(22,0),BigDecimal.ONE)),OWNER);
        submit(requests.save(t.id(),null,draft(hours(day,6,7)),OWNER));
        var more = requests.save(t.id(),null,draft(hours(day.plusDays(10),6,7)),OWNER);
        assertThatThrownBy(() -> submit(more)).isInstanceOf(ConflictException.class).hasMessageContaining("hạn mức");
        submit(requests.save(t.id(),null,draft(hours(day.plusMonths(1),6,7)),OWNER));
    }

    @Test void deferredSubmitFailureLeavesEditableDraftAndNoTask() {
        var t = target(true);
        var draft = requests.save(t.id(),null,draft(hours(START,18,20)),OWNER);
        var command = new Submit(UUID.randomUUID(),draft.version());
        jdbc.execute("""
                create function fail_ot_submit() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_REQUEST_SUBMIT' then raise exception 'SUBMIT_ROLLBACK'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger fail_ot_submit after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_submit()");
        try {
            assertThatThrownBy(() -> requests.submit(t.id(),draft.id(),command,OWNER)).hasStackTraceContaining("SUBMIT_ROLLBACK");
        } finally {
            jdbc.execute("drop trigger fail_ot_submit on audit_logs");
        }
        assertThat(count("select count(*) from approval_tasks where request_id=?",draft.id())).isZero();
        assertThat(count("select count(*) from overtime_request_commands where request_key=?",command.requestKey())).isZero();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and blocks_overlap",draft.id())).isZero();
        assertThat(requests.submit(t.id(),draft.id(),command,OWNER).status()).isEqualTo("PENDING_APPROVAL");
    }

    @Autowired com.peoplebase.api.overtime.service.OvertimeCalculationService calculations;

    @Test void calculationRequiresCurrentBaseAndKeepsImmutableEvidence() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var t = historical(today);
        var date = today.minusDays(1);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,20)),OWNER));
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),reviewer());
        long detail = count("select id from overtime_request_details where request_id=?",past.id());
        assertThatThrownBy(() -> calculations.calculate(t.id(),past.id(),detail,t.username()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> calculations.calculate(t.id(),past.id(),detail,OWNER))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from overtime_calculations where detail_id=?",detail)).isZero();
        attendancePolicy();
        base(detail,1);
        var missing = calculations.calculate(t.id(),past.id(),detail,OWNER);
        assertThat(missing.exceptionCode()).isEqualTo("MISSING_OR_OUTSIDE");
        assertThat(missing.issueId()).isNotNull();
        assertThat(missing.start()).isNull();
        var start = date.atTime(18,7,1).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        punch(t.id(),"CHECK_IN",start);
        punch(t.id(),"CHECK_OUT",start.plusSeconds(9000));
        assertThat(queries.request(t.id(),past.id(),OWNER).details().getFirst().stale()).isTrue();
        assertThatThrownBy(() -> calculations.calculate(t.id(),past.id(),detail,OWNER))
                .isInstanceOf(ConflictException.class);
        base(detail,2);
        jdbc.execute("""
                create function fail_ot_calculation() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_CALCULATE' then raise exception 'CALCULATION_ROLLBACK'; end if;
                return new; end $$;
                """);
        jdbc.execute("create constraint trigger fail_calc after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_calculation()");
        try {
            assertThatThrownBy(() -> calculations.calculate(t.id(),past.id(),detail,OWNER))
                    .hasStackTraceContaining("CALCULATION_ROLLBACK");
            assertThat(count("select count(*) from attendance_log_matches where overtime_detail_id=?",detail)).isZero();
            assertThat(count("select count(*) from overtime_issues where detail_id=?",detail)).isEqualTo(1);
        } finally {
            jdbc.execute("drop trigger fail_calc on audit_logs");
            jdbc.execute("drop function fail_ot_calculation()");
        }
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> calculations.calculate(t.id(),past.id(),detail,OWNER));
            var second = executor.submit(() -> calculations.calculate(t.id(),past.id(),detail,OWNER));
            assertThat(first.get(10,TimeUnit.SECONDS)).isEqualTo(second.get(10,TimeUnit.SECONDS));
        }
        var result = calculations.calculate(t.id(),past.id(),detail,OWNER);
        assertThat(result.exceptionCode()).isEqualTo("PARTIAL_COVERAGE");
        assertThat(result.start()).isEqualTo(start);
        assertThat(result.end()).isEqualTo(start.plusSeconds(6779));
        mvc.perform(post("/api/overtime/employees/{employee}/requests/{request}/details/{detail}/calculate",
                t.id(),past.id(),detail).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.calculationId").value(result.calculationId()));
        assertThat(count("select count(*) from attendance_log_matches where overtime_detail_id=?",detail)).isEqualTo(2);
        assertThat(count("select count(*) from overtime_calculations where detail_id=?",detail)).isEqualTo(2);
        assertThat(count("select count(*) from overtime_confirmation_versions where detail_id=?",detail)).isZero();
    }

    private void punch(long employee,String event,java.time.Instant at) {
        jdbc.update("""
                insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,reason,idempotency_key)
                values (?,'MANUAL',?,?,?,'fixture',?)
                """,employee,event,java.sql.Timestamp.from(at),ownerId,code());
    }

    private void base(long detail,int revision) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            long run = count("""
                    insert into attendance_calculation_runs(employee_id,work_date,revision_no,schedule_assignment_id,
                        schedule_id,organization_settings_id,business_timezone,policy_id,input_key,match_count,
                        result_count,evaluated_at,actor_id,reason)
                    select employee_id,work_date,?,schedule_assignment_id,schedule_id,settings_id,business_timezone,
                        (select id from attendance_policy_versions where revision_no=1),
                        attendance_calculation_input_key(employee_id,work_date,business_timezone),
                        (select count(*) from attendance_day_inputs(employee_id,work_date,business_timezone)),
                        0,clock_timestamp(),?,'fixture' from overtime_request_details where id=? returning id
                    """,revision,ownerId,detail);
            jdbc.update("""
                    insert into attendance_calculation_matches(run_id,employee_id,log_id,log_revision_id,event_type,
                        event_at,voided,excluded,status)
                    select r.id,r.employee_id,i.*,'UNSCHEDULED_ATTENDANCE' from attendance_calculation_runs r
                    cross join lateral attendance_day_inputs(r.employee_id,r.work_date,r.business_timezone) i where r.id=?
                    """,run);
        });
    }

    private Target historical(LocalDate today) {
        var t = target(true,today);
        long prior = count("""
                insert into overtime_policies(code,revision_no,name,effective_from,effective_to,backdate_days,
                    confirmation_deadline_minutes,max_details,normal_day_limit_minutes,scheduled_day_off_limit_minutes,
                    holiday_limit_minutes,week_limit_minutes,attendance_cycle_limit_minutes,approved_by_id,approved_at)
                values (?,1,'historical',?,?,2,90,3,240,480,480,600,1200,?,current_timestamp-interval '10 days') returning id
                """,code(),today.minusDays(10),today,ownerId);
        jdbc.update("""
                insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,end_time,paid_multiplier)
                values (?,?,'SCHEDULED_DAY_OFF','PAID','06:00','22:00',2)
                """,prior,t.schedule());
        long conversion = count("""
                insert into compensatory_policies(code,revision_no,day_context,effective_from,effective_to,
                    credit_minutes_per_ot_minute,approved_by_id,approved_at,evidence_asset_id)
                values (?,1,'SCHEDULED_DAY_OFF',?,?,1.5,?,current_timestamp-interval '10 days',?) returning id
                """,code(),today.minusDays(10),today,ownerId,asset());
        jdbc.update("""
                insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,end_time,compensatory_policy_id)
                values (?,?,'SCHEDULED_DAY_OFF','COMPENSATORY_LEAVE','06:00','22:00',?)
                """,prior,t.schedule(),conversion);
        return t;
    }

    @Test void submittedTimeUsesCurrentBusinessDateAndBackdateBoundary() {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var t = historical(today);
        var day = draft(hours(today,6,7));
        var view = requests.save(t.id(),null,day,OWNER);
        assertThat(submit(view).status()).isEqualTo("PENDING_APPROVAL");
        var past = submit(requests.save(t.id(),null,draft(hours(today.minusDays(2),6,7)),OWNER));
        var approved = workflow.act(t.id(),past.id(),action(past.version(),APPROVE),reviewer());
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> workflow.act(t.id(),past.id(),action(approved.version(),CANCEL),OWNER))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> requests.save(t.id(),null,draft(hours(today.minusDays(3),6,7)),OWNER))
                .isInstanceOf(BusinessRuleException.class);
    }

    private Command action(long version,Operation operation) {
        return new Command(UUID.randomUUID(),version,operation,"reviewed");
    }

    private String reviewer() {
        String user = member();
        grant(user,"ORGANIZATION","overtime.approve");
        return user;
    }

    private RequestView pending(Target t) {
        return submit(requests.save(t.id(),null,draft(hours(START,18,20)),OWNER));
    }

    @Test void approvalPinsAuthorityAndBoundsAndFutureCancellationKeepsEvidence() {
        var t = target(true);
        var pending = pending(t);
        String reviewer = reviewer();
        var input = action(pending.version(),APPROVE);
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),input,OWNER)).isInstanceOf(AccessDeniedException.class);
        grant(t.username(),"ORGANIZATION","overtime.approve");
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),input,t.username())).isInstanceOf(AccessDeniedException.class);
        var approved = workflow.act(t.id(),pending.id(),input,reviewer);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(workflow.act(t.id(),pending.id(),input,reviewer)).isEqualTo(approved);
        assertThat(count("""
                select count(*) from approval_decisions where id=? and authority_source='ROLE'
                and role_grant_id is not null and authority_scope='ORGANIZATION'
                """,approved.decisionId())).isOne();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and approved_span=requested_span and last_confirmation_no=0",
                pending.id())).isOne();
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),action(approved.version(),CANCEL),reviewer))
                .isInstanceOf(AccessDeniedException.class);
        var cancel = action(approved.version(),CANCEL);
        var result = workflow.act(t.id(),pending.id(),cancel,OWNER);
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(workflow.act(t.id(),pending.id(),cancel,OWNER)).isEqualTo(result);
        assertThat(count("select count(*) from overtime_approvals where request_id=?",pending.id())).isOne();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and blocks_overlap",pending.id())).isZero();
    }

    @Test void withdrawalArchivesRoundThenEmployeeChangesChoiceAndResubmits() {
        var t = target(true);
        var pending = pending(t);
        var withdraw = action(pending.version(),WITHDRAW);
        var delegate = member();
        grant(delegate,"ORGANIZATION","overtime.create_for_others");
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),withdraw,delegate)).isInstanceOf(AccessDeniedException.class);
        grant(t.username(),"SELF","overtime.create");
        var draft = workflow.act(t.id(),pending.id(),withdraw,t.username());
        assertThat(draft.status()).isEqualTo("DRAFT");
        assertThat(count("""
                select count(*) from overtime_workflow_commands where request_id=? and operation='WITHDRAW'
                    and prior_state->'task'->>'status'='PENDING' and prior_state->'workflow'->>'submitted_at' is not null
                    and prior_state->'request'->>'compensation_type'='PAID'
                """,pending.id())).isOne();
        var changed = requests.save(t.id(),pending.id(),new Draft(UUID.randomUUID(),draft.version(),COMPENSATORY_LEAVE,
                "new choice",List.of(hours(START,18,19))),t.username());
        var next = requests.submit(t.id(),pending.id(),new Submit(UUID.randomUUID(),changed.version()),t.username());
        assertThat(workflow.act(t.id(),pending.id(),withdraw,t.username())).isEqualTo(draft);
        var approver = reviewer();
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),action(pending.version(),APPROVE),approver))
                .isInstanceOf(ConflictException.class);
        var approved = workflow.act(t.id(),next.id(),action(next.version(),APPROVE),approver);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(count("select count(*) from approval_tasks where request_id=?",pending.id())).isOne();
        var events = queries.history(t.id(),pending.id(),OWNER).events();
        assertThat(events).extracting(e -> e.operation()).containsExactly("CREATE","SUBMIT","WITHDRAW","EDIT","SUBMIT","APPROVE");
        assertThat(events.getFirst().snapshot().compensationType()).isEqualTo(PAID);
        assertThat(events.get(4).snapshot().compensationType()).isEqualTo(COMPENSATORY_LEAVE);
        assertThat(count("select count(*) from overtime_request_details where request_id=? and compensation_type='COMPENSATORY_LEAVE'",pending.id())).isOne();
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),action(approved.version(),WITHDRAW),OWNER))
                .isInstanceOf(ConflictException.class);
    }

    @Test void rejectionViaHttpEndsWorkflowWithoutApprovalAndReleasesInterval() throws Exception {
        var t = target(true);
        var pending = pending(t);
        var url = "/api/overtime/employees/"+t.id()+"/requests/"+pending.id()+"/actions";
        var input = json.writeValueAsString(action(pending.version(),REJECT));
        var reviewer = reviewer();
        mvc.perform(post(url).contentType("application/json").content(input)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user(reviewer)).contentType("application/json").content(input.replace("reviewed"," ")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).with(user(reviewer)).contentType("application/json").content(input))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(count("select count(*) from overtime_approvals where request_id=?",pending.id())).isZero();
        assertThat(pending(t).status()).isEqualTo("PENDING_APPROVAL");
    }

    @Test void draftAndPendingCanCancelButCannotBypassWithdrawalEvidence() {
        var t = target(true);
        var first = requests.save(t.id(),null,draft(hours(START,18,20)),OWNER);
        assertThat(workflow.act(t.id(),first.id(),action(first.version(),CANCEL),OWNER).status()).isEqualTo("CANCELLED");
        var pending = pending(t);
        assertThatThrownBy(() -> jdbc.update("""
                update workflow_requests set status='DRAFT',submitted_at=null,current_step_no=null,routing_snapshot=null,
                    version=version+1 where id=?
                """,pending.id())).hasStackTraceContaining("Unproven overtime withdrawal");
        assertThat(workflow.act(t.id(),pending.id(),action(pending.version(),CANCEL),OWNER).status()).isEqualTo("CANCELLED");
        assertThat(count("select count(*) from approval_tasks where request_id=? and status='CANCELLED'",pending.id())).isOne();
    }

    @Test void personalEditorAndCancellationUseIndependentSelfPermissions() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var t = target(true,today);
        var editor = "/api/me/overtime/editor-context";
        grant(t.username(),"SELF","overtime.view");
        mvc.perform(get(editor).param("date",today.toString()).with(user(t.username()))).andExpect(status().isForbidden());
        mvc.perform(get(editor).param("date",today.toString()).with(user(OWNER))).andExpect(status().isForbidden());
        grant(t.username(),"SELF","overtime.create");
        mvc.perform(get(editor).param("date",today.toString(),today.plusDays(1).toString(),today.toString())
                        .with(user(t.username())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].workDate").value(today.toString()))
                .andExpect(jsonPath("$[0].maxDetails").isNumber())
                .andExpect(jsonPath("$[0].windows[0].startTime").isString())
                .andExpect(jsonPath("$[0].windows[0].compensationType").isString());
        var lineA = hours(today.plusDays(1),18,19);
        var lineB = hours(today.plusDays(2),18,19);
        var draft = requests.save(t.id(),null,draft(lineA,lineB),t.username());
        var pending = requests.submit(t.id(),draft.id(),new Submit(UUID.randomUUID(),draft.version()),t.username());
        var requestUrl = "/api/overtime/employees/"+t.id()+"/requests/"+pending.id();
        mvc.perform(get(requestUrl).with(user(t.username()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canCancel").value(false));
        var cancel = action(pending.version(),CANCEL);
        assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),cancel,t.username()))
                .isInstanceOf(AccessDeniedException.class);
        grant(t.username(),"SELF","overtime.cancel");
        var month = java.time.YearMonth.from(lineA.workDate());
        mvc.perform(get("/api/me/overtime/requests").param("month",month.toString()).with(user(t.username())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].canCancel").value(true));
        mvc.perform(get(requestUrl).with(user(t.username()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canCancel").value(true));
        var result = workflow.act(t.id(),pending.id(),cancel,t.username());
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(workflow.act(t.id(),pending.id(),cancel,t.username())).isEqualTo(result);
        assertThat(count("select count(*) from overtime_request_details where request_id=? and blocks_overlap",pending.id())).isZero();
        assertThat(count("select count(*) from overtime_workflow_commands where request_id=? and operation='CANCEL'",pending.id())).isOne();
        mvc.perform(get(requestUrl).with(user(t.username()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canCancel").value(false));
    }

    @Test void approvedResignationBlocksApprovalAndCreatesOneAuditedIssue() {
        var t = target(true);
        var pending = pending(t);
        resign(t,START.minusDays(1));
        checkBlockedApproval(t,pending);
    }

    private void resign(Target t,LocalDate last) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            long id = count("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason)
                    values (?,'RESIGNATION',?,?,'fixture') returning id
                    """,code(),ownerId,t.id());
            jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values (?,?,?,?)",
                    id,t.id(),last,last);
            jdbc.update("""
                    update workflow_requests set status='APPROVED',submitted_at=current_timestamp-interval '1 hour',
                        routing_snapshot='{}',decided_at=current_timestamp,effective_date=? where id=?
                    """,last.plusDays(1),id);
        });
    }

    @Test void resignationAfterApprovalBlocksPositiveTimeEvenWithRecalculatedEvidence() {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var date = today.minusDays(1);
        var t = historical(today);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,20)),OWNER));
        var actor = reviewer();
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),actor);
        grant(actor,"ORGANIZATION","overtime.confirm");
        resign(t,date.minusDays(1));
        assertThat(queries.request(t.id(),past.id(),OWNER).details().getFirst().resignationConflict()).isTrue();
        long detail = past.details().getFirst().id();
        attendancePolicy();
        period(t,date);
        base(detail,1);
        long calc = calculations.calculate(t.id(),past.id(),detail,OWNER).calculationId();
        var from = date.atTime(18,0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        var input = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,0,calc,from,from.plusSeconds(600),
                asset(count("select id from user_accounts where username=?",actor)),"late evidence");
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,input,actor))
                .isInstanceOf(ConflictException.class).hasMessageContaining("không đủ điều kiện");
        var zero = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM_NO_OVERTIME,0,calc,null,null,null,"no work");
        confirmations.act(t.id(),past.id(),detail,zero,actor);
        assertThat(queries.request(t.id(),past.id(),OWNER).details().getFirst().resignationConflict()).isFalse();
    }

    private void checkBlockedApproval(Target t,RequestView pending) {
        var reviewer = reviewer();
        var blocked = workflow.act(t.id(),pending.id(),action(pending.version(),APPROVE),reviewer);
        assertThat(blocked.issueId()).isNotNull();
        assertThat(blocked.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(workflow.act(t.id(),pending.id(),action(pending.version(),APPROVE),reviewer)).isEqualTo(blocked);
        assertThat(count("select count(*) from approval_decisions where request_id=?",pending.id())).isZero();
        workflow.act(t.id(),pending.id(),action(pending.version(),WITHDRAW),OWNER);
        assertThat(count("select count(*) from workflow_issues where request_id=? and state='RESOLVED'",pending.id())).isOne();
    }

    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Test void simultaneousDecisionsHaveOneWinner() throws Exception {
        var t = target(true);
        var pending = pending(t);
        var reviewer = reviewer();
        var latch = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(APPROVE,REJECT).stream().map(op -> pool.submit(() -> {
                latch.await();
                try { workflow.act(t.id(),pending.id(),action(pending.version(),op),reviewer); return true; }
                catch (ConflictException expected) { return false; }
            })).toList();
            latch.countDown();
            assertThat(List.of(attempts.getFirst().get(10,TimeUnit.SECONDS),attempts.getLast().get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(count("select count(*) from approval_decisions where request_id=?",pending.id())).isOne();
    }

    @Test void failedApprovalCommitLeavesNoDecisionOrApprovedTime() {
        var t = target(true);
        var pending = pending(t);
        var reviewer = reviewer();
        var input = action(pending.version(),APPROVE);
        jdbc.execute("""
                create function fail_ot_decision() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_APPROVE' then raise exception 'OT_DECISION_ROLLBACK'; end if;
                return NEW; end $$
                """);
        jdbc.execute("create constraint trigger fail_decision after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_decision()");
        try {
            assertThatThrownBy(() -> workflow.act(t.id(),pending.id(),input,reviewer)).hasStackTraceContaining("OT_DECISION_ROLLBACK");
        } finally {
            jdbc.execute("drop trigger fail_decision on audit_logs");
        }
        assertThat(count("select count(*) from approval_decisions where request_id=?",pending.id())).isZero();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and approved_span is not null",pending.id())).isZero();
        assertThat(workflow.act(t.id(),pending.id(),input,reviewer).status()).isEqualTo("APPROVED");
    }

    @Autowired com.peoplebase.api.overtime.service.OvertimeConfirmationService confirmations;

    @Test void confirmationRequiresIndependenceAndAnApprovedSource() {
        var t = target(true);
        var pending = pending(t);
        long detail = count("select id from overtime_request_details where request_id=?",pending.id());
        var command = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,0,1L,null,null,null,"review");
        for (var user : List.of(OWNER,t.username(),reviewer())) {
            assertThatThrownBy(() -> confirmations.act(t.id(),pending.id(),detail,command,user))
                    .isInstanceOf(AccessDeniedException.class);
        }
        String independent = member();
        grant(independent,"ORGANIZATION","overtime.confirm");
        assertThatThrownBy(() -> confirmations.act(t.id(),pending.id(),detail,command,independent))
                .isInstanceOf(ConflictException.class);
    }

    @Test void confirmationHistoryAndControlledCorrection() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var date = today.minusDays(1);
        var t = historical(today);
        grant(t.username(),"SELF","overtime.view");
        long salary = salaryPeriod(date);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,20)),OWNER));
        assertThat(payrollSources.resolve(OWNER,salary,t.id()).sources()).isEmpty();
        String actor = reviewer();
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),actor);
        assertThatThrownBy(() -> payrollSources.resolve(actor,salary,t.id())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> payrollPostings.validate(actor,salary,t.id())).isInstanceOf(AccessDeniedException.class);
        var pending = payrollSources.resolve(OWNER,salary,t.id()).sources().getFirst();
        assertThat(pending.blockers()).containsExactly("OT_PENDING_CONFIRMATION");
        var review = readiness.read(salary,OWNER);
        assertThat(review.overtimeComplete()).isFalse();
        assertThat(review.blockers()).contains("OT_PENDING_CONFIRMATION");
        assertThat(review.checkedSourcesReady()).isFalse();
        assertThat(review.overtimeSummaries()).filteredOn(s -> s.employeeId() == t.id()).singleElement().satisfies(summary -> {
            assertThat(summary.employeeId()).isEqualTo(t.id());
            assertThat(summary.blocked()).isOne();
        });
        assertThat(pending.detail().current()).isNull();
        long detail = count("select id from overtime_request_details where request_id=?",past.id());
        grant(actor,"ORGANIZATION","overtime.confirm");
        grant(t.username(),"ORGANIZATION","overtime.confirm");
        var invalid = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,0,1L,null,null,null,"review");
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,invalid,t.username()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,invalid,actor))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from overtime_confirmation_deadlines where detail_id=? and effective_status='OVERDUE_CONFIRMATION'",detail)).isOne();
        String issues = "/api/overtime/management/issues";
        mvc.perform(get(issues).with(user(t.username()))).andExpect(status().isForbidden());
        mvc.perform(get(issues).param("source","DEADLINE").param("search",past.requestCode()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].issue.detailId").value(detail))
                .andExpect(jsonPath("$.items[0].acknowledgementConfirmationId").doesNotExist());
        period(t,date);
        attendancePolicy();
        base(detail,1);
        long calc = calculations.calculate(t.id(),past.id(),detail,OWNER).calculationId();
        String actual = "/api/overtime/employees/"+t.id()+"/requests/"+past.id()+"/details/"+detail+"/actual";
        grant(actor,"ORGANIZATION","overtime.view");
        mvc.perform(get(actual).with(user(t.username()))).andExpect(status().isForbidden());
        mvc.perform(get(actual).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.calculation.seconds").doesNotExist())
                .andExpect(jsonPath("$.canConfirm").value(true))
                .andExpect(jsonPath("$.versions.length()").value(0));
        var zero = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM_NO_OVERTIME,0,calc,null,null,null,"no work");
        var first = confirmations.act(t.id(),past.id(),detail,zero,actor);
        assertThat(first.status()).isEqualTo("CONFIRMED_NO_OVERTIME");
        var month = java.time.YearMonth.from(date);
        var zeroOverview = queries.personalOverview(month,t.username());
        assertThat(zeroOverview.totals().approvedSeconds()).isEqualByComparingTo("7200");
        assertThat(zeroOverview.totals().confirmedSeconds()).isZero();
        assertThat(zeroOverview.confirmedIntervals()).isOne();
        assertThat(zeroOverview.totals().pendingConfirmation()).isZero();
        var zeroDetail = queries.request(t.id(),past.id(),t.username()).details().getFirst();
        assertThat(zeroDetail.confirmationStatus()).isEqualTo("CONFIRMED_NO_OVERTIME");
        assertThat(zeroDetail.compensationState()).isEqualTo("NONE");
        var confirmed = payrollSources.resolve(OWNER,salary,t.id()).sources().getFirst();
        assertThat(confirmed.blockers()).isEmpty();
        assertThat(confirmed.detail().current().status()).isEqualTo("CONFIRMED_NO_OVERTIME");
        assertThat(confirmed.detail().current().seconds()).isZero();
        assertThat(confirmed.detail().current().start()).isNull();
        var noWork = payrollPostings.validate(OWNER,salary,t.id()).checks().getFirst();
        assertThat(noWork.status()).isEqualTo(PayrollOvertimePostingService.Status.NO_OVERTIME);
        assertThat(noWork.paidPostingId()).isNull();
        assertThat(noWork.blockers()).isEmpty();
        assertThat(payrollSources.resolve(OWNER,salaryPeriod(date.plusMonths(1)),t.id()).sources()).isEmpty();
        assertThat(first.overdue()).isTrue();
        assertThat(count("select count(*) from overtime_issues where detail_id=? and resolved_at is not null",detail)).isOne();
        assertThatThrownBy(() -> jdbc.update("update overtime_issues set details='rewrite' where detail_id=?",detail))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(confirmations.act(t.id(),past.id(),detail,zero,actor)).isEqualTo(first);
        var open = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),UNCONFIRM,1,calc,null,null,null,"review evidence");
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,open,actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor,"ORGANIZATION","overtime.unconfirm");
        mvc.perform(get(actual).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.currentVersion").value(1))
                .andExpect(jsonPath("$.versions[0].seconds").value(0))
                .andExpect(jsonPath("$.canUnconfirm").value(true));
        assertThat(confirmations.act(t.id(),past.id(),detail,open,actor).status()).isEqualTo("OVERDUE_CONFIRMATION");
        assertThat(queries.personalOverview(month,t.username()).confirmedIntervals()).isZero();
        mvc.perform(get(actual).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.line.currentVersion").doesNotExist())
                .andExpect(jsonPath("$.versions[0].reopenReason").value("review evidence"));
        var reopened = payrollSources.resolve(OWNER,salary,t.id()).sources().getFirst();
        assertThat(reopened.detail().current()).isNull();
        assertThat(reopened.detail().lastVersion()).isOne();
        String url = "/api/payroll/periods/" + salary + "/employees/" + t.id() + "/overtime-sources";
        mvc.perform(get(url + "/history").with(user(actor))).andExpect(status().isForbidden());
        mvc.perform(get(url).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.details[0].lastVersion").value(1))
                .andExpect(jsonPath("$.details[0].confirmationId").doesNotExist())
                .andExpect(jsonPath("$.details[0].status").value("BLOCKED"))
                .andExpect(jsonPath("$.details[0].blockers[0]").value("OT_PENDING_CONFIRMATION"));
        assertThat(reopened.blockers()).containsExactly("OT_PENDING_CONFIRMATION");
        assertThat(payrollPostings.validate(OWNER,salary,t.id()).checks().getFirst().blockers())
                .containsExactly("OT_PENDING_CONFIRMATION");
        var start = date.atTime(12,0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        var end = start.plusSeconds(8*3600+1);
        var missing = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,1,calc,start,end,null,"adjust");
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,missing,actor)).isInstanceOf(BusinessRuleException.class);
        long proof = asset(count("select id from user_accounts where username=?",actor));
        var correction = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,1,calc,start,end,proof,"adjust");
        mvc.perform(post("/api/overtime/employees/{employee}/requests/{request}/details/{detail}/confirmations",
                t.id(),past.id(),detail).with(user(actor)).contentType("application/json").content(json.writeValueAsString(correction)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.limitIssueId").isNumber());
        assertThat(count("select confirmed_seconds from overtime_confirmation_versions where detail_id=? and version_no=2",detail)).isEqualTo(28801);
        mvc.perform(get("/api/overtime/management/confirmation-queue").param("workDate",date.toString())
                        .param("search",past.requestCode()).param("confirmation","CONFIRMED").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].line.currentVersion").value(2));
        mvc.perform(get(actual).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.versions.length()").value(2))
                .andExpect(jsonPath("$.versions[0].seconds").value(28801))
                .andExpect(jsonPath("$.versions[0].adjustmentEvidence").value(true))
                .andExpect(jsonPath("$.versions[1].outcome").value("CONFIRMED_NO_OVERTIME"));
        var correctedOverview = queries.personalOverview(month,t.username());
        assertThat(correctedOverview.totals().approvedSeconds()).isEqualByComparingTo("7200");
        assertThat(correctedOverview.totals().confirmedSeconds()).isEqualByComparingTo("28801");
        assertThat(queries.request(t.id(),past.id(),t.username()).details().getFirst().confirmedSeconds()).isEqualByComparingTo("28801");
        var blocked = compensation.read(t.id(),past.id(),OWNER).benefits().getFirst();
        var updated = payrollSources.resolve(OWNER,salary,t.id()).sources();
        assertThat(updated).hasSize(1);
        assertThat(updated.getFirst().blockers()).contains("OT_BLOCKED_SOURCE");
        long latest = updated.getFirst().detail().current().id();
        var page = mvc.perform(get(url + "/history").with(user(OWNER)).param("workDate", date.toString())
                        .param("limit","1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextBeforeId").value(latest))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].current").value(true))
                .andExpect(jsonPath("$.items[0].version").value(2)).andReturn();
        assertThat(page.getResponse().getContentAsString()).doesNotContain("adjustmentAssetId","reason","actorId","hourlyRate");
        mvc.perform(get(url + "/history").with(user(OWNER)).param("beforeId",Long.toString(latest)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].version").value(1))
                .andExpect(jsonPath("$.items[0].current").value(false))
                .andExpect(jsonPath("$.items[0].reopenedAt").isNotEmpty())
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        assertThat(payrollPostings.validate(OWNER,salary,t.id()).checks().getFirst().blockers())
                .containsExactly("OT_BLOCKED_SOURCE");
        assertThat(updated.getFirst().detail().current().id()).isEqualTo(blocked.confirmationId());
        assertThat(updated.getFirst().detail().current().version()).isEqualTo(2);
        assertThat(updated.getFirst().detail().current().seconds()).isEqualByComparingTo("28801");
        assertThat(blocked.blocked()).isTrue();
        assertThat(count("select count(*) from overtime_period_blockers where detail_id=?",detail)).isOne();
        long issue = count("select id from overtime_issues where detail_id=? and code='POLICY_LIMIT'",detail);
        var ack = new OvertimeCompensationDtos.Command(UUID.randomUUID(),ACKNOWLEDGE_LIMIT,
                List.of(blocked.confirmationId()),null,issue,"reviewed excess");
        mvc.perform(get(issues).param("state","BLOCKING").param("search",past.requestCode()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].issue.id").value(issue))
                .andExpect(jsonPath("$.items[0].acknowledgementConfirmationId").doesNotExist());
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),ack,actor)).isInstanceOf(AccessDeniedException.class);
        grant(actor,"ORGANIZATION","overtime.resolve_exception");
        mvc.perform(get(issues).param("state","BLOCKING").param("search",past.requestCode()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].acknowledgementConfirmationId").value(blocked.confirmationId()));
        mvc.perform(get(issues).param("state","BLOCKING").param("search",past.requestCode()).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].acknowledgementConfirmationId").doesNotExist());
        String policyUsage = "/api/overtime/policies/limit-usage";
        grant(actor,"ORGANIZATION",PERMISSION);
        mvc.perform(get(policyUsage).param("employeeId",Long.toString(t.id())).param("effectiveOn",date.toString()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.month.confirmedSeconds").value(28801))
                .andExpect(jsonPath("$.year.confirmedSeconds").value(28801));
        mvc.perform(post("/api/overtime/employees/{employee}/requests/{request}/compensation",t.id(),past.id())
                        .with(user(actor)).contentType("application/json").content(json.writeValueAsString(ack)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.benefits[0].blocked").value(false));
        mvc.perform(get(issues).param("state","RESOLVED").param("search",past.requestCode()).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].issue.resolutionReason").value("reviewed excess"));
        assertThat(count("select count(*) from overtime_period_blockers where detail_id=?",detail)).isZero();
        assertThat(count("select count(*) from overtime_confirmation_versions where detail_id=?",detail)).isEqualTo(2);
        assertThat(count("select count(*) from overtime_unconfirmation_events where detail_id=?",detail)).isOne();
        assertThat(count("select count(*) from overtime_request_details where id=? and approved_start=time '18:00' and approved_end=time '20:00'",detail)).isOne();
        assertThat(count("select count(*) from overtime_postings where detail_id=?",detail)).isZero();
    }

    private void period(Target t,LocalDate date) {
        jdbc.update("""
                insert into attendance_periods(cycle_id,start_date,end_date,created_by_id)
                select cycle_id,?,?,? from attendance_cycle_schedules where schedule_id=?
                """,date.withDayOfMonth(1),date.withDayOfMonth(date.lengthOfMonth()),ownerId,t.schedule());
    }

    @Test void calculatedConfirmationIsAtomicAndSerializesConcurrentWriters() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var t = historical(today);
        var date = today.minusDays(1);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,20)),OWNER));
        String actor = reviewer();
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),actor);
        long detail = count("select id from overtime_request_details where request_id=?",past.id());
        grant(actor,"ORGANIZATION","overtime.confirm");
        attendancePolicy();
        period(t,date);
        var start = date.atTime(18,7,1).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        punch(t.id(),"CHECK_IN",start);
        punch(t.id(),"CHECK_OUT",start.plusSeconds(3601));
        base(detail,1);
        long calc = calculations.calculate(t.id(),past.id(),detail,OWNER).calculationId();
        var input = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,0,calc,null,null,null,"reviewed");
        jdbc.execute("""
                create function fail_ot_confirmation() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_CONFIRM' then raise exception 'CONFIRM_ROLLBACK'; end if;
                return new; end $$;
                """);
        jdbc.execute("create constraint trigger fail_confirm after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_confirmation()");
        try {
            assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,input,actor)).hasStackTraceContaining("CONFIRM_ROLLBACK");
            assertThat(count("select count(*) from overtime_confirmation_versions where detail_id=?",detail)).isZero();
            assertThat(count("select count(*) from overtime_confirmation_commands where detail_id=?",detail)).isZero();
        } finally {
            jdbc.execute("drop trigger fail_confirm on audit_logs");
            jdbc.execute("drop function fail_ot_confirmation()");
        }
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> confirmations.act(t.id(),past.id(),detail,input,actor));
            var second = executor.submit(() -> confirmations.act(t.id(),past.id(),detail,input,actor));
            assertThat(first.get(10,TimeUnit.SECONDS)).isEqualTo(second.get(10,TimeUnit.SECONDS));
        }
        assertThat(count("""
                select confirmed_seconds from overtime_confirmation_versions where detail_id=?
                and calculated_period=confirmed_period and adjustment_asset_id is null
                """,detail)).isEqualTo(3601);
        var stale = new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,0,calc,null,null,null,"reviewed");
        assertThatThrownBy(() -> confirmations.act(t.id(),past.id(),detail,stale,actor)).isInstanceOf(ConflictException.class);
    }

    private void attendancePolicy() {
        jdbc.update("""
                insert into attendance_policy_versions(revision_no,effective_from,approved_by_id,approved_at)
                values (1,date '2020-01-01',?,timestamp '2020-01-01') on conflict do nothing
                """,ownerId);
    }

    @Autowired com.peoplebase.api.overtime.service.OvertimeCompensationService compensation;
    @Autowired com.peoplebase.api.leave.service.CompensatoryReconciliationService compReconciliation;

    @Autowired com.peoplebase.api.leave.service.CompensatoryLeaveService leaveCredit;
    @Autowired ManualAttendanceService manual;

    private org.springframework.test.web.servlet.ResultActions reviewOvertime(Target target, long issue, String actor)
            throws Exception {
        return mvc.perform(post("/api/attendance/employees/{employee}/exceptions/{issue}/review",target.id(),issue)
                .with(user(actor)).contentType("application/json")
                .content("""
                        {"resolution":"MATCHED_TO_OVERTIME","reason":"Reconciled approved interval"}
                        """));
    }

    @Test void attendanceReviewRequiresCompleteCoverageAndDoesNotConfirmOt() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var date = today.minusDays(1);
        var t = historical(today);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,19),hours(date,19,20)),OWNER));
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),reviewer());
        attendancePolicy();
        period(t,date);
        var start = date.atTime(18,7,1).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        var in = manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_IN,start,
                "OT check in",code(),null),OWNER);
        var out = manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_OUT,start.plusSeconds(6500),
                "OT check out",code(),null),OWNER);
        String open = "select id from attendance_issues where employee_id=? and log_id=? and state='OPEN'";
        long first = count(open,t.id(),in.id()), last = count(open,t.id(),out.id());
        reviewOvertime(t,first,t.username()).andExpect(status().isForbidden());
        reviewOvertime(t,first,OWNER).andExpect(status().isConflict());
        var details = jdbc.queryForList("select id from overtime_request_details where request_id=? order by detail_no",
                Long.class,past.id());
        var left = calculations.calculate(t.id(),past.id(),details.getFirst(),OWNER);
        assertThat(left.exceptionCode()).isEqualTo("PARTIAL_COVERAGE");
        reviewOvertime(t,first,OWNER).andExpect(status().isConflict());
        assertThat(count("select count(*) from attendance_issues where id in (?,?) and state='OPEN' and blocking",
                first,last)).isEqualTo(2);
        var right = calculations.calculate(t.id(),past.id(),details.getLast(),OWNER);
        reviewOvertime(t,first,OWNER).andExpect(status().isOk()).andExpect(jsonPath("$.resolution").value("MATCHED_TO_OVERTIME"));
        reviewOvertime(t,first,OWNER).andExpect(status().isConflict());
        assertThat(count(open,t.id(),out.id())).isEqualTo(last);
        reviewOvertime(t,last,OWNER).andExpect(status().isOk());
        assertThat(count("""
                select count(*) from attendance_issues i join attendance_log_matches m on m.id=i.overtime_match_id
                where i.log_id=m.log_id and i.state='RESOLVED' and i.resolution='MATCHED_TO_OVERTIME'
                  and ((i.id=? and m.overtime_detail_id=?) or (i.id=? and m.overtime_detail_id=?))
                """,first,left.detailId(),last,right.detailId())).isEqualTo(2);
        assertThat(count("""
                select count(*) from audit_logs where entity_type='AttendanceIssue' and entity_id in (?,?)
                  and action='MATCHED_TO_OVERTIME' and after_data->'values'->>'overtimeCalculationIds'=?
                """,first,last,left.calculationId()+","+right.calculationId())).isEqualTo(2);
        assertThat(count("select count(*) from overtime_issues where id in (?,?) and resolved_at is null",
                left.issueId(),right.issueId())).isEqualTo(2);
        assertThat(count("select count(*) from overtime_confirmation_versions where detail_id in (?,?)",
                left.detailId(),right.detailId())).isZero();
        assertThat(count("select count(*) from overtime_period_blockers where detail_id in (?,?)",
                left.detailId(),right.detailId())).isEqualTo(2);
        long period = count("""
                select p.id from attendance_periods p join attendance_cycle_schedules cs on cs.cycle_id=p.cycle_id
                where cs.schedule_id=? and p.period_span @> cast(? as date)
                """, t.schedule(),date);
        mvc.perform(get("/api/attendance/employees/{employee}/periods/{period}/finalization-readiness",
                t.id(),period).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employeeReady").value(false))
                .andExpect(jsonPath("$.days[0].workDate").value(date.toString()))
                .andExpect(jsonPath("$.days[0].reasons[0]").value("OVERTIME_BLOCKED"))
                .andExpect(jsonPath("$.days[0].issueIds.length()").value(0));
        mvc.perform(get("/api/attendance/periods/{period}/finalization-readiness",period).with(user(OWNER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.reasons").value(org.hamcrest.Matchers.hasItem("OVERTIME_BLOCKED")));
    }

    @Test void benefitsRequireStableSourcesAndWholeRequestCorrection() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var date = today.minusDays(1);
        var t = historical(today);
        var past = submit(requests.save(t.id(),null,draft(hours(date,18,19),hours(date,19,20)),OWNER));
        var actor = reviewer();
        workflow.act(t.id(),past.id(),action(past.version(),APPROVE),actor);
        var invalid = new OvertimeCompensationDtos.Command(UUID.randomUUID(),POST_PAID,List.of(1L),null,null,"post");
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),invalid,actor)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),invalid,OWNER)).isInstanceOf(AccessDeniedException.class);
        grant(actor,"ORGANIZATION","overtime.post_paid");
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),invalid,actor)).isInstanceOf(ConflictException.class);
        assertThat(compensation.read(t.id(),past.id(),OWNER).benefits()).isEmpty();
        grant(actor,"ORGANIZATION","overtime.confirm");
        grant(actor,"ORGANIZATION","overtime.correct_compensation");
        grant(actor,"ORGANIZATION","overtime.view");
        attendancePolicy();
        period(t,date);
        // Lifecycle facts are fixtures owned by the other backend; rights writers below are real.
        resign(t,date);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{
            long exit=count("select request_id from resignation_requests where target_employee_id=?",t.id());
            jdbc.update("update employee_status_periods set effective_to=? where employee_id=? and effective_to is null",date.plusDays(1),t.id());
            jdbc.update("insert into employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username) values (?,'RESIGNED',?,?,?)",
                    t.id(),date.plusDays(1),exit,OWNER);
            jdbc.update("update employees set status='RESIGNED',termination_date=? where id=?",date,t.id());
            jdbc.update("update user_accounts set status='DISABLED' where employee_id=?",t.id());
        });
        var start = date.atTime(18,7,1).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_IN,start,
                "OT check in",code(),asset()),OWNER);
        manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_OUT,start.plusSeconds(6500),
                "OT check out",code(),asset()),OWNER);
        var details = jdbc.queryForList("select id from overtime_request_details where request_id=? order by detail_no",Long.class,past.id());
        String outcomes = "/api/overtime/management/outcomes";
        String outcome = outcomes + "/" + details.getFirst();
        mvc.perform(get(outcomes).with(user(t.username()))).andExpect(status().isForbidden());
        mvc.perform(get(outcomes).param("search",past.requestCode()).param("month",date.toString().substring(0,7))
                        .param("status","PENDING").param("limit","1").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].confirmedSeconds").doesNotExist())
                .andExpect(jsonPath("$.nextBeforeId").value(details.getLast()));
        for (long detail : details) {
            long calc = calculations.calculate(t.id(),past.id(),detail,OWNER).calculationId();
            confirmations.act(t.id(),past.id(),detail,new OvertimeConfirmationDtos.Command(
                    UUID.randomUUID(),CONFIRM,0,calc,null,null,null,"review"),actor);
        }
        var ids = compensation.read(t.id(),past.id(),OWNER).benefits().stream()
                .map(OvertimeCompensationDtos.Benefit::confirmationId).toList();
        long salary = salaryPeriod(date);
        var paidSources = payrollSources.resolve(OWNER,salary,t.id()).sources();
        assertThat(paidSources).hasSize(2).allSatisfy(s -> {
            assertThat(s.blockers()).isEmpty();
            assertThat(s.detail().current().outcome()).isEqualTo("PAID");
        });
        assertThat(paidSources.getFirst().detail().current().start()).isEqualTo(start);
        assertThat(paidSources.getFirst().detail().current().seconds()).isEqualByComparingTo("3179");
        assertThat(payrollPostings.validate(OWNER,salary,t.id()).checks()).hasSize(2).allSatisfy(check -> {
            assertThat(check.blockers()).containsExactly("OT_PAID_POSTING_MISSING");
            assertThat(check.paidPostingId()).isNull();
        });
        assertThatThrownBy(() -> manual.create(t.id(),new CreateManualLogRequest(date,AttendanceEventType.CHECK_OUT,
                start.plusSeconds(6600),"late evidence",code(),asset()),OWNER))
                .isInstanceOf(ConflictException.class).hasMessageContaining("consumer");
        assertThat(count("select count(*) from attendance_logs where employee_id=?",t.id())).isEqualTo(2);
        var post = new OvertimeCompensationDtos.Command(UUID.randomUUID(),POST_PAID,List.of(ids.getFirst()),null,null,"post");
        jdbc.execute("""
                create function fail_ot_paid() returns trigger language plpgsql as $$
                begin if NEW.action='OVERTIME_POST_PAID' then raise exception 'POST_ROLLBACK'; end if;
                return new; end $$;
                """);
        jdbc.execute("create constraint trigger fail_paid after insert on audit_logs deferrable initially deferred for each row execute function fail_ot_paid()");
        try {
            assertThatThrownBy(() -> compensation.act(t.id(),past.id(),post,actor)).hasStackTraceContaining("POST_ROLLBACK");
            assertThat(count("select count(*) from overtime_postings where confirmation_id=?",ids.getFirst())).isZero();
        } finally {
            jdbc.execute("drop trigger fail_paid on audit_logs");
            jdbc.execute("drop function fail_ot_paid()");
        }
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> compensation.act(t.id(),past.id(),post,actor));
            var b = executor.submit(() -> compensation.act(t.id(),past.id(),post,actor));
            assertThat(a.get(10,TimeUnit.SECONDS).benefits().getFirst().postingId())
                    .isEqualTo(b.get(10,TimeUnit.SECONDS).benefits().getFirst().postingId());
        }
        var result = compensation.act(t.id(),past.id(),post,actor);
        assertThat(result.benefits().getFirst().paidMultiplier()).isEqualByComparingTo("2");
        assertThat(compensation.act(t.id(),past.id(),post,actor).benefits().getFirst().postingId())
                .isEqualTo(result.benefits().getFirst().postingId());
        assertThat(count("select confirmed_seconds from overtime_payroll_sources where request_id=?",past.id())).isEqualTo(3179);
        var checked = payrollPostings.validate(OWNER,salary,t.id());
        assertThat(checked.checks()).hasSize(2);
        var granted = checked.checks().getFirst();
        assertThat(granted.status()).isEqualTo(PayrollOvertimePostingService.Status.PAID_GRANT);
        assertThat(granted.paidPostingId()).isEqualTo(result.benefits().getFirst().postingId());
        assertThat(granted.source().detail().current().id()).isEqualTo(ids.getFirst());
        assertThat(granted.blockers()).isEmpty();
        assertThat(checked.checks().getLast().blockers()).containsExactly("OT_PAID_POSTING_MISSING");
        assertThat(payrollPostings.validate(OWNER,salary,t.id())).isEqualTo(checked);
        assertThatThrownBy(() -> payrollEligibility.evaluate(actor,salary,t.id())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> reconciliation.reconcile(actor,salary,t.id())).isInstanceOf(AccessDeniedException.class);
        verifyPayrollEligibility(salary,t.id(),date);
        mvc.perform(get(outcome).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.status").value("PAID_PREPARED"))
                .andExpect(jsonPath("$.row.confirmedSeconds").value(3179))
                .andExpect(jsonPath("$.versions[0].id").value(ids.getFirst()))
                .andExpect(jsonPath("$.payroll.length()").value(0))
                .andExpect(jsonPath("$.sourceHistory.length()").value(0))
                .andExpect(jsonPath("$.leave").doesNotExist());
        mvc.perform(get(outcome).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.payroll[0].periodId").value(salary))
                .andExpect(jsonPath("$.payroll[0].sourceSeconds").value(3179))
                .andExpect(jsonPath("$.payroll[0].deltaSeconds").value(0))
                .andExpect(jsonPath("$.sourceHistory[0].operation").value("GRANT"))
                .andExpect(jsonPath("$.payroll[0].sourceAction").doesNotExist());
        var change = new OvertimeCompensationDtos.Command(UUID.randomUUID(),CORRECT_TYPE,ids,COMPENSATORY_LEAVE,null,"correct");
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),change,actor)).isInstanceOf(ConflictException.class);
        var reverse = new OvertimeCompensationDtos.Command(UUID.randomUUID(),REVERSE_PAID,List.of(ids.getFirst()),null,null,"reverse");
        compensation.act(t.id(),past.id(),reverse,actor);
        assertThat(count("select count(*) from overtime_payroll_sources where request_id=?",past.id())).isZero();
        var reversed = payrollPostings.validate(OWNER,salary,t.id()).checks().getFirst();
        mvc.perform(get(outcome).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.status").value("PAID_REVERSED"))
                .andExpect(jsonPath("$.correctionConfirmationIds.length()").value(2));
        assertThat(reversed.blockers()).containsExactly("OT_PAID_POSTING_REVERSED");
        assertThat(reversed.paidPostingId()).isNull();
        assertThat(reversed.source().detail().current().grantId()).isEqualTo(granted.paidPostingId());
        assertThat(reversed.source().detail().current().reversalId()).isNotNull();
        String historyUrl = "/api/payroll/periods/" + salary + "/employees/" + t.id() + "/overtime-sources/history";
        mvc.perform(get(historyUrl).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].postingId").value(granted.paidPostingId()))
                .andExpect(jsonPath("$.items[1].reversalId").value(reversed.source().detail().current().reversalId()));
        assertThat(payrollEligibility.evaluate(OWNER,salary,t.id()).details().getFirst().blockers())
                .containsExactly("OT_PAID_POSTING_REVERSED");
        var partial = new OvertimeCompensationDtos.Command(UUID.randomUUID(),CORRECT_TYPE,List.of(ids.getFirst()),COMPENSATORY_LEAVE,null,"partial");
        assertThatThrownBy(() -> compensation.act(t.id(),past.id(),partial,actor)).isInstanceOf(ConflictException.class);
        var corrected = compensation.act(t.id(),past.id(),change,actor);
        var resolved = reconciliation.reconcile(OWNER,salary,t.id());
        var correctedReview = readiness.read(salary,OWNER);
        assertThat(correctedReview.overtimeSummaries()).filteredOn(s -> s.employeeId() == t.id())
                .singleElement().satisfies(s -> {
                    assertThat(s.excluded()).isEqualTo(2);
                    assertThat(s.blockers()).isEmpty();
                });
        assertThat(correctedReview.overtimeComplete()).isEqualTo(
                correctedReview.overtimeSummaries().stream().allMatch(s -> s.blockers().isEmpty()));
        assertThat(correctedReview.inputLockReady()).isFalse();
        assertThat(resolved.blockers()).isEmpty();
        assertThat(resolved.entries()).hasSize(2).allSatisfy(entry ->
                assertThat(entry.status()).isEqualTo(PayrollOvertimeReconciliationService.Status.EXCLUDED));
        assertThat(payrollEligibility.evaluate(OWNER,salary,t.id()).details()).hasSize(2).allSatisfy(d -> {
            assertThat(d.outcome()).isEqualTo(Outcome.EXCLUDED);
            assertThat(d.multiplier()).isNull();
        });
        assertThat(payrollPostings.validate(OWNER,salary,t.id()).checks()).hasSize(2).allSatisfy(check -> {
            assertThat(check.status()).isEqualTo(PayrollOvertimePostingService.Status.COMPENSATORY_LEAVE);
            assertThat(check.paidPostingId()).isNull();
            assertThat(check.blockers()).isEmpty();
        });
        assertThat(count("select count(*) from payroll_source_snapshots where period_id=?",salary)).isZero();
        assertThat(payrollSources.resolve(OWNER,salary,t.id()).sources()).hasSize(2).allSatisfy(s -> {
            assertThat(s.detail().originalType()).isEqualTo("PAID");
            assertThat(s.detail().current().outcome()).isEqualTo("COMPENSATORY_LEAVE");
            assertThat(s.detail().current().version()).isEqualTo(2);
            assertThat(ids).doesNotContain(s.detail().current().id());
        });
        assertThat(corrected.benefits()).hasSize(2).allSatisfy(b -> {
            assertThat(b.type()).isEqualTo(COMPENSATORY_LEAVE);
            assertThat(b.version()).isEqualTo(2);
            assertThat(b.creditDeltaSeconds()).isEqualByComparingTo(b.creditSeconds());
        });
        assertThat(corrected.benefits().getFirst().creditSeconds()).isEqualByComparingTo("4768.5");
        mvc.perform(get(outcome).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leave.expectedSeconds").value("4768.5"))
                .andExpect(jsonPath("$.leave.netSeconds").value("0"))
                .andExpect(jsonPath("$.leave.canCredit").value(true))
                .andExpect(jsonPath("$.versions[0].type").value("COMPENSATORY_LEAVE"))
                .andExpect(jsonPath("$.versions[1].type").value("PAID"));
        mvc.perform(get(outcome).with(user(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leave").doesNotExist());
        var record = queries.request(t.id(),past.id(),OWNER);
        assertThat(record.originalType()).isEqualTo("PAID");
        assertThat(record.decision()).isEqualTo("APPROVE");
        assertThat(record.details().getFirst().effectiveType()).isEqualTo("COMPENSATORY_LEAVE");
        assertThat(record.details().getFirst().confirmedSeconds()).isEqualByComparingTo("3179");
        var history = queries.history(t.id(),past.id(),OWNER);
        assertThat(history.confirmations()).hasSize(4);
        assertThat(history.confirmations().getFirst().reopenedBy()).isNotNull();
        assertThat(history.confirmations().getFirst().paidMultiplier()).isEqualByComparingTo("2");
        assertThat(history.confirmations().get(1).conversionRate()).isEqualByComparingTo("1.5");
        assertThat(history.calculations()).hasSize(2);
        assertThat(history.postings()).hasSize(2);
        assertThat(history.postings().getLast().reversesPostingId()).isEqualTo(history.postings().getFirst().id());
        assertThat(history.issues()).allSatisfy(issue -> assertThat(issue.resolvedAt()).isNotNull());
        assertThat(queries.list(t.id(),null,null,null,null,20,OWNER).items().getFirst().confirmedSeconds())
                .isEqualByComparingTo("6500");
        assertThat(count("select count(*) from overtime_leave_proposals where request_id=?",past.id())).isEqualTo(2);
        assertThat(count("select count(*) from compensatory_leave_ledger where employee_id=?",t.id())).isZero();
        assertThat(count("select count(*) from overtime_request_details where request_id=? and compensation_type='PAID'",past.id())).isEqualTo(2);
        mvc.perform(get("/api/overtime/employees/{employee}/requests/{request}/compensation",t.id(),past.id())
                .with(user(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.benefits[0].version").value(2));
        var credit = new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Credit(UUID.randomUUID(),
                corrected.benefits().getFirst().confirmationId(),asset(),"HR confirmation");
        var receipt = leaveCredit.credit(t.id(),credit,OWNER);
        assertThat(receipt.creditedSeconds()).isEqualByComparingTo("4768.5");
        assertThat(leaveCredit.credit(t.id(),credit,OWNER).postingId()).isEqualTo(receipt.postingId());
        assertThat(compensation.read(t.id(),past.id(),OWNER).benefits().getFirst().creditDeltaSeconds()).isZero();
        assertThat(count("select count(*) from compensatory_leave_ledger where employee_id=?",t.id())).isOne();
        // UNCONFIRM leaves the credit intact and does not produce an authoritative zero.
        grant(actor,"ORGANIZATION","overtime.unconfirm");
        long firstDetail=corrected.benefits().getFirst().detailId();
        long firstCalc=count("select calculation_id from overtime_confirmation_versions where id=?",credit.confirmationId());
        confirmations.act(t.id(),past.id(),firstDetail,new OvertimeConfirmationDtos.Command(UUID.randomUUID(),UNCONFIRM,2,
                firstCalc,null,null,null,"revisit actual time"),actor);
        assertThatThrownBy(()->compReconciliation.source(t.id(),credit.confirmationId(),OWNER)).isInstanceOf(ConflictException.class);
        assertThat(leaveCredit.balance(t.id(),OWNER).availableSeconds()).isEqualByComparingTo("4768.5");
        confirmations.act(t.id(),past.id(),firstDetail,new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM,2,
                firstCalc,null,null,null,"reconfirm actual time"),actor);
        // Preserve the credit until HR reconciles the new authoritative PAID source.
        var compIds=compensation.read(t.id(),past.id(),OWNER).benefits().stream().map(OvertimeCompensationDtos.Benefit::confirmationId).toList();
        var paidAgain=compensation.act(t.id(),past.id(),new OvertimeCompensationDtos.Command(UUID.randomUUID(),CORRECT_TYPE,
                compIds,PAID,null,"return whole request to paid"),actor);
        var paid=paidAgain.benefits().getFirst();
        var paidCommand=new OvertimeCompensationDtos.Command(UUID.randomUUID(),POST_PAID,List.of(paid.confirmationId()),null,null,"pay corrected source");
        assertThatThrownBy(()->compensation.act(t.id(),past.id(),paidCommand,actor)).isInstanceOf(ConflictException.class);
        var source=compReconciliation.source(t.id(),paid.confirmationId(),OWNER);
        assertThat(source.expectedSeconds()).isZero();
        assertThat(source.deltaSeconds()).isEqualByComparingTo("-4768.5");
        mvc.perform(get(outcome).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leave.deltaSeconds").value("-4768.5"))
                .andExpect(jsonPath("$.leave.canReconcile").value(true))
                .andExpect(jsonPath("$.payroll[0].sourceAction").doesNotExist());
        compReconciliation.reconcile(t.id(),new com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.Reconcile(UUID.randomUUID(),
                paid.confirmationId(),source.netSeconds(),source.deltaSeconds(),asset(),"HR signed reduction"),OWNER);
        mvc.perform(get(outcome).with(user(OWNER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leave").doesNotExist())
                .andExpect(jsonPath("$.sourceHistory[0].amountSeconds").value("-4768.5"))
                .andExpect(jsonPath("$.sourceHistory[0].operation").value("ADJUSTMENT"));
        assertThat(compensation.act(t.id(),past.id(),paidCommand,actor).benefits().getFirst().postingId()).isNotNull();
        assertThat(count("select count(*) from overtime_postings where confirmation_id=? and posting_kind='GRANT'",credit.confirmationId())).isOne();
        assertThat(count("select count(*) from overtime_payroll_sources where confirmation_id=?",paid.confirmationId())).isOne();
        compensation.act(t.id(),past.id(),new OvertimeCompensationDtos.Command(UUID.randomUUID(),REVERSE_PAID,
                List.of(paid.confirmationId()),null,null,"reverse before no overtime"),actor);
        confirmations.act(t.id(),past.id(),firstDetail,new OvertimeConfirmationDtos.Command(UUID.randomUUID(),UNCONFIRM,paid.version(),
                firstCalc,null,null,null,"reopen after reversal"),actor);
        confirmations.act(t.id(),past.id(),firstDetail,new OvertimeConfirmationDtos.Command(UUID.randomUUID(),CONFIRM_NO_OVERTIME,paid.version(),
                firstCalc,null,null,asset(count("select id from user_accounts where username=?",actor)),"explicit no overtime"),actor);
        long zero=compensation.read(t.id(),past.id(),OWNER).benefits().getFirst().confirmationId();
        assertThat(compReconciliation.source(t.id(),zero,OWNER).deltaSeconds()).isZero();
    }

    @Autowired com.peoplebase.api.overtime.service.OvertimeQueryService queries;

    @Test void managementOutcomesExcludeProtectedDatesAndKeepIndependentDirectoryScope() throws Exception {
        var date = START.plusDays(3);
        var target = target(true,START,date);
        var pending = submit(requests.save(target.id(),null,draft(hours(date,18,19)),OWNER));
        var reviewer = reviewer();
        grant(reviewer,"ORGANIZATION","overtime.approve_protected");
        workflow.act(target.id(),pending.id(),action(pending.version(),APPROVE),reviewer);
        long detail = count("select id from overtime_request_details where request_id=?",pending.id());
        var reader = member();
        grant(reader,"ORGANIZATION","overtime.view");
        String path = "/api/overtime/management/outcomes";
        mvc.perform(get(path).param("month",date.toString().substring(0,7)).param("search",pending.requestCode())
                        .param("limit","1").with(user(reader)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(path+"/"+detail).with(user(reader))).andExpect(status().isNotFound());
        grant(reader,"ORGANIZATION","overtime.view_protected");
        mvc.perform(get(path+"/"+detail).with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.row.status").value("PENDING"))
                .andExpect(jsonPath("$.row.employee.name").doesNotExist())
                .andExpect(jsonPath("$.row.confirmedSeconds").doesNotExist());
    }

    @Test void personalOverviewUsesWorkMonthAndSeparatesSelfFromManagement() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        var t = target(true,today);
        grant(t.username(),"SELF","overtime.view");
        var month = java.time.YearMonth.from(today).plusMonths(1);
        var following = month.plusMonths(1);
        var split = requests.save(t.id(),null,draft(hours(month.atEndOfMonth(),18,19),hours(following.atDay(1),18,20)),OWNER);
        var sent = submit(requests.save(t.id(),null,draft(hours(month.atDay(2),18,20)),OWNER));
        workflow.act(t.id(),sent.id(),action(sent.version(),APPROVE),reviewer());
        String personal = "/api/me/overtime";
        mvc.perform(get(personal)).andExpect(status().isUnauthorized());
        mvc.perform(get(personal).with(user(OWNER))).andExpect(status().isForbidden());
        mvc.perform(get(personal).param("month",month.toString()).with(user(t.username())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totals.requestedSeconds").value(10800))
                .andExpect(jsonPath("$.totals.approvedSeconds").value(7200))
                .andExpect(jsonPath("$.confirmedIntervals").value(0))
                .andExpect(jsonPath("$.totals.pendingConfirmation").value(1))
                .andExpect(jsonPath("$.currentMonth.committedSeconds").value(0))
                .andExpect(jsonPath("$.policy.monthMinutes").value(2400));
        mvc.perform(get(personal+"/requests").param("month",following.toString()).param("employeeId","-1").with(user(t.username())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(split.id()))
                .andExpect(jsonPath("$.items[0].requestedSeconds").value(10800));
        mvc.perform(get(personal+"/requests").param("month",month.toString()).param("status","APPROVED").with(user(t.username())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(sent.id()));
        var noSchedule = member();
        grant(noSchedule,"SELF","overtime.view");
        mvc.perform(get(personal).with(user(noSchedule))).andExpect(status().isOk())
                .andExpect(jsonPath("$.policy").doesNotExist()).andExpect(jsonPath("$.totals.requestedSeconds").value(0));
    }

    @Test void requestReaderPaginatesAndChecksScopeBeforeReturningSnapshots() throws Exception {
        var t = target(true);
        var first = pending(t);
        var second = requests.save(t.id(),null,draft(hours(START,6,7),hours(START,8,9)),OWNER);
        String path = "/api/overtime/employees/"+t.id()+"/requests";
        String reader = member();
        grant(reader,"SELF","overtime.view");
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user(reader))).andExpect(status().isForbidden());
        mvc.perform(get(path+"/"+first.id()+"/history").with(user(reader))).andExpect(status().isForbidden());
        mvc.perform(get(path).param("limit","101").with(user(OWNER))).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("from",START.toString()).param("to",START.minusDays(1).toString())
                .with(user(OWNER))).andExpect(status().isBadRequest());
        long grantId = grant(reader,"ORGANIZATION","overtime.view");
        mvc.perform(get(path).param("limit","1").with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(second.id()))
                .andExpect(jsonPath("$.items[0].details").value(2))
                .andExpect(jsonPath("$.nextBeforeId").value(second.id()));
        mvc.perform(get(path).param("beforeId",Long.toString(second.id())).with(user(reader)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first.id()))
                .andExpect(jsonPath("$.items[0].status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get(path).param("status","PENDING_APPROVAL").param("from",START.toString())
                .param("to",START.toString()).with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        assertThat(queries.list(t.id(),START.plusDays(1),null,null,null,20,reader).items()).isEmpty();
        mvc.perform(get(path+"/"+second.id()).with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.details.length()").value(2))
                .andExpect(jsonPath("$.details[0].confirmationStatus").doesNotExist());
        mvc.perform(get(path+"/"+first.id()+"/history").with(user(reader))).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].operation").value("CREATE"))
                .andExpect(jsonPath("$.events[1].operation").value("SUBMIT"))
                .andExpect(jsonPath("$.events[1].snapshot.id").value(first.id()))
                .andExpect(jsonPath("$.events[0].requestKey").doesNotExist());
        var other = target(true);
        mvc.perform(get("/api/overtime/employees/{employee}/requests/{id}",other.id(),first.id())
                .with(user(reader))).andExpect(status().isNotFound());
        jdbc.update("update roles set active=false where id=?",grantId);
        mvc.perform(get(path+"/"+first.id()).with(user(reader))).andExpect(status().isForbidden());
    }

    @Test void managementQueueCountsOnlyReviewableRequestsAndProtectsDirectoryAndDates() throws Exception {
        var open = target(true);
        var protectedDate = START.plusDays(4);
        var protectedTarget = target(true,START,protectedDate);
        var reviewer = reviewer();
        grant(reviewer,"ORGANIZATION","overtime.view");
        grant(reviewer,"ORGANIZATION","overtime.create_for_others");
        var first = pending(open);
        var protectedRequest = submit(requests.save(protectedTarget.id(),null,draft(hours(protectedDate,18,20)),OWNER));
        var created = requests.save(open.id(),null,draft(hours(START.plusDays(1),18,19)),reviewer);
        var delegated = requests.submit(open.id(),created.id(),new Submit(UUID.randomUUID(),created.version()),reviewer);
        var dates = java.time.YearMonth.from(START);
        var protectedMonth = java.time.YearMonth.from(protectedDate);
        var base = "/api/overtime/management";
        var listing = base + "/requests";
        var queue = base + "/approval-queue";
        grant(open.username(),"SELF","overtime.view");
        mvc.perform(get(listing).with(user(open.username()))).andExpect(status().isForbidden());
        mvc.perform(get(queue).with(user(open.username()))).andExpect(status().isForbidden());
        var otherTeam = target(true);
        var otherRequest = pending(otherTeam);
        var teamViewer = member();
        long manager = count("select employee_id from user_accounts where username=?",teamViewer);
        jdbc.update("""
                insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance)
                select ?,department_id,team_id,position_id,'TEAM_MANAGER',DATE '2020-01-01','fixture','INITIAL_ONBOARDING'
                from employee_assignments where employee_id=?
                """,manager,otherTeam.id());
        jdbc.update("""
                insert into manager_assignments(manager_id,team_id,management_level,effective_from)
                select employee_id,team_id,'TEAM_MANAGER',effective_from from employee_assignments where employee_id=?
                """,manager);
        grant(teamViewer,"TEAM","overtime.view");
        mvc.perform(get(listing).param("month",dates.toString()).param("search",first.requestCode()).with(user(teamViewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totals.requestedSeconds").value(0))
                .andExpect(jsonPath("$.matchingRequests").value(0));
        mvc.perform(get(listing).param("month",dates.toString()).param("search",otherRequest.requestCode()).with(user(teamViewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].request.id").value(otherRequest.id()));

        mvc.perform(get(listing).param("month",dates.toString()).param("search",first.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].canReview").value(true))
                .andExpect(jsonPath("$.items[0].employee.name").doesNotExist())
                .andExpect(jsonPath("$.totals.confirmedSeconds").value(0));
        mvc.perform(get(queue).param("month",dates.toString()).param("search",delegated.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totals.requestedSeconds").value(0))
                .andExpect(jsonPath("$.matchingRequests").value(0));
        var ownAction = action(delegated.version(),APPROVE);
        assertThatThrownBy(() -> workflow.act(open.id(),delegated.id(),ownAction,reviewer))
                .isInstanceOf(AccessDeniedException.class);
        mvc.perform(get(listing).param("month",protectedMonth.toString()).param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totals.requestedSeconds").value(0));
        grant(reviewer,"ORGANIZATION","overtime.view_protected");
        mvc.perform(get(listing).param("month",protectedMonth.toString()).param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].canReview").value(false));
        mvc.perform(get(queue).param("month",protectedMonth.toString()).param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.matchingRequests").value(0));
        String inbox = "/api/my-tasks/work";
        mvc.perform(get(inbox).param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(inbox).param("search",delegated.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        grant(reviewer,"ORGANIZATION","overtime.approve_protected");
        mvc.perform(get(queue).param("month",protectedMonth.toString()).param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].canReview").value(true))
                .andExpect(jsonPath("$.matchingRequests").value(1));
        mvc.perform(get(inbox).param("kind","OVERTIME").param("search",protectedRequest.requestCode()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].requestId").value(protectedRequest.id()))
                .andExpect(jsonPath("$.items[0].employee.name").doesNotExist());

        mvc.perform(get(base+"/request-targets").with(user(reviewer))).andExpect(status().isForbidden());
        grant(reviewer,"ORGANIZATION","employee.view");
        String code = jdbc.queryForObject("select employee_code from employees where id=?",String.class,open.id());
        mvc.perform(get(base+"/request-targets").param("search",code).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(open.id()));
        mvc.perform(get(listing).param("month",dates.toString()).param("search",code).param("limit","1").with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].request.id").value(delegated.id()))
                .andExpect(jsonPath("$.matchingRequests").value(2))
                .andExpect(jsonPath("$.nextBeforeId").value(delegated.id()));
        mvc.perform(get(listing).param("month",dates.toString()).param("search",code)
                        .param("beforeId",Long.toString(delegated.id())).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].request.id").value(first.id()))
                .andExpect(jsonPath("$.matchingRequests").value(2))
                .andExpect(jsonPath("$.nextBeforeId").doesNotExist());
        mvc.perform(get("/api/overtime/employees/"+open.id()+"/requests/editor-context")
                        .param("date",START.toString()).with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].windows[0].startTime").isString());
        mvc.perform(get("/api/overtime/employees/"+protectedTarget.id()+"/requests/editor-context")
                        .param("date",protectedDate.toString()).with(user(reviewer)))
                .andExpect(status().isForbidden());

        var spanning = requests.save(open.id(),null,
                draft(hours(dates.atEndOfMonth(),18,19),hours(dates.plusMonths(1).atDay(1),18,20)),OWNER);
        mvc.perform(get(listing).param("month",dates.toString()).param("search",spanning.requestCode())
                        .param("compensation","PAID").with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].request.requestedSeconds").value(10800))
                .andExpect(jsonPath("$.totals.requestedSeconds").value(3600));
        mvc.perform(get(listing).param("month",dates.toString()).param("search",spanning.requestCode())
                        .param("confirmation","CONFIRMED").with(user(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test void managementIssuesFilterProtectedTargetsBeforeTheCursorAndRedactDirectory() throws Exception {
        var ordinary = target(true);
        var protectedDate = START.plusDays(1);
        var protectedTarget = target(true,START,protectedDate);
        var first = requests.save(ordinary.id(),null,draft(hours(START,18,19)),OWNER);
        var second = requests.save(ordinary.id(),null,draft(hours(START.plusDays(1),18,19)),OWNER);
        var hidden = requests.save(protectedTarget.id(),null,draft(hours(protectedDate,18,19)),OWNER);
        String marker = code();
        String insert = "insert into workflow_issues(request_id,code,blocking,reason,created_by_id) values(?,?,true,'fixture',?) returning id";
        long firstIssue = count(insert,first.id(),marker,ownerId);
        long secondIssue = count(insert,second.id(),marker,ownerId);
        count(insert,hidden.id(),marker,ownerId);
        var viewer = member();
        grant(viewer,"ORGANIZATION","overtime.view");
        String path = "/api/overtime/management/issues";
        mvc.perform(get(path).param("source","WORKFLOW").param("search",marker).param("limit","1").with(user(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].issue.id").value(secondIssue))
                .andExpect(jsonPath("$.items[0].employee.name").doesNotExist())
                .andExpect(jsonPath("$.next.id").value(secondIssue));
        mvc.perform(get(path).param("source","WORKFLOW").param("search",marker).param("limit","1").param("beforeSource","WORKFLOW")
                        .param("beforeId",Long.toString(secondIssue)).with(user(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].issue.id").value(firstIssue))
                .andExpect(jsonPath("$.next").doesNotExist());
        mvc.perform(get(path).param("search",hidden.requestCode()).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        grant(viewer,"ORGANIZATION","overtime.view_protected");
        mvc.perform(get(path).param("search",hidden.requestCode()).with(user(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].requestId").value(hidden.id()))
                .andExpect(jsonPath("$.items[0].acknowledgementConfirmationId").doesNotExist());
    }

    @Test void protectedDatesAreFilteredBeforePaginationAndRecheckedForOldDrafts() {
        var t = target(true,START,START);
        var visible = requests.save(t.id(),null,draft(hours(START.plusDays(1),6,7)),OWNER);
        var hidden = requests.save(t.id(),null,draft(hours(START,8,9)),OWNER);
        String reader = member();
        grant(reader,"ORGANIZATION","overtime.view");
        var page = queries.list(t.id(),null,null,null,null,1,reader);
        assertThat(page.items()).extracting(row -> row.id()).containsExactly(visible.id());
        assertThat(page.nextBeforeId()).isNull();
        assertThatThrownBy(() -> queries.request(t.id(),hidden.id(),reader)).isInstanceOf(AccessDeniedException.class);
        requests.save(t.id(),hidden.id(),new Draft(UUID.randomUUID(),hidden.version(),PAID,"rescheduled",
                List.of(hours(START.plusDays(1),8,9))),OWNER);
        assertThat(queries.request(t.id(),hidden.id(),reader).reason()).isEqualTo("rescheduled");
        assertThatThrownBy(() -> queries.history(t.id(),hidden.id(),reader)).isInstanceOf(AccessDeniedException.class);
        grant(reader,"ORGANIZATION","overtime.view_protected");
        assertThat(queries.history(t.id(),hidden.id(),reader).events()).hasSize(2);
    }

    @Autowired com.peoplebase.api.employee.service.EmployeeService employees;

    private String member() { return member(false); }

    private String member(boolean pending) {
        String unique = code();
        long employee = jdbc.queryForObject("""
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,
                    personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','Schedule',DATE '1990-01-01','OTHER','fixture@personal.test','0123','Synthetic',
                    decode(repeat('00',29),'hex'),?,(select id from employee_types where code='REGULAR'),
                    DATE '2020-01-01',cast(? as date),?) returning id
                """, Long.class, unique, unique.toLowerCase() + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2),
                pending?null:LocalDate.of(2020,1,1),pending?"PENDING_ONBOARDING":"ACTIVE");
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

    private void verifyPayrollEligibility(long period, long employee, LocalDate date) {
        var missing = payrollEligibility.evaluate(OWNER,period,employee).details().getFirst();
        assertThat(missing.outcome()).isEqualTo(Outcome.BLOCKED);
        assertThat(missing.blockers()).containsExactly("MISSING_PLAN_ASSIGNMENT","MISSING_OR_OVERLAP_SALARY");
        assertThat(missing.multiplier()).isNull();
        long contract = count("select id from contracts where employee_id=?",employee);
        long policy = count("select policy_id from payroll_periods where id=?",period);
        long proof = count("select decision_asset_id from payroll_policies where id=?",policy);
        long other = count("""
                insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,
                    overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at)
                select ?,1,effective_period,work_credit_policy_id,overtime_basis_policy_id,
                       decision_asset_id,approved_by_id,approved_at from payroll_policies where id=? returning id
                """,code(),policy);
        payrollPlans.assign(new PayrollPlanDtos.Assign(employee,other,date,date.plusDays(1),proof,"Other plan"),OWNER);
        assertThat(readiness.read(period,OWNER).overtimeSummaries()).noneMatch(s -> s.employeeId() == employee);
        assertThat(payrollEligibility.evaluate(OWNER,period,employee).details()).allSatisfy(d ->
                assertThat(d.outcome()).isEqualTo(Outcome.EXCLUDED));
        long assignment = payrollPlans.assign(new PayrollPlanDtos.Assign(employee,policy,date,date.plusDays(1),
                proof,"OT day"),OWNER).id();
        assertThat(payrollEligibility.evaluate(OWNER,period,employee).details().getFirst().blockers())
                .containsExactly("MISSING_OR_OVERLAP_SALARY");
        salaries.assignBaseSalary(new CompensationDtos.Assign(employee,contract,BigDecimal.TEN,date,
                date.plusDays(1),proof,"OT salary"),OWNER);
        var checks = payrollEligibility.evaluate(OWNER,period,employee).details();
        assertThat(checks).hasSize(2);
        var eligible = checks.getFirst();
        assertThat(eligible.blockers()).isEmpty();
        assertThat(eligible.outcome()).isEqualTo(Outcome.ELIGIBLE);
        assertThat(eligible.assignmentId()).isEqualTo(assignment);
        assertThat(eligible.contractId()).isEqualTo(contract);
        assertThat(eligible.multiplier()).isEqualByComparingTo("2");
        assertThat(eligible.posting().source().detail().policyRevision()).isOne();
        assertThat(checks.getLast().blockers()).containsExactly("OT_PAID_POSTING_MISSING");
        assertThat(checks.getLast().multiplier()).isNull();
        var report = reconciliation.reconcile(OWNER,period,employee);
        var summary = readiness.read(period,OWNER).overtimeSummaries().stream()
                .filter(s -> s.employeeId() == employee).findFirst().orElseThrow();
        assertThat(summary.blockers()).containsExactlyElementsOf(report.blockers());
        assertThat(summary.blocked()).isEqualTo(2);
        assertThat(report.entries()).hasSize(2);
        assertThat(report.entries().getFirst().status()).isEqualTo(PayrollOvertimeReconciliationService.Status.BLOCKED);
        assertThat(report.entries().getFirst().blockers()).isNotEmpty();
        assertThat(report.entries().getLast().blockers()).containsExactly("OT_PAID_POSTING_MISSING");
        assertThat(reconciliation.reconcile(OWNER,period,employee)).isEqualTo(report);
    }

    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private String code() { return "OT" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(); }
}
