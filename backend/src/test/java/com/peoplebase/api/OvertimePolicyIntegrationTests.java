package com.peoplebase.api;

import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.*;
import com.peoplebase.api.overtime.service.OvertimeRequestService;

import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.enums.*;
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

    @Autowired OvertimePolicyService policies;
    @Autowired OvertimeRequestService requests;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    private long ownerId;

    @BeforeAll
    void verifyIsolatedDatabaseAndPermission() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("peoplebase_ot_policy_test");
        assertThat(jdbc.queryForObject("show server_version", String.class)).startsWith("18.4");
        flyway.validate();
        assertThat(flyway.info().applied()).hasSize(OvertimeMigrationBaseline.COUNT);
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
        return count("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,repeat('0',64),'application/pdf',123,'INTERNAL',?,current_timestamp-interval '1 minute') returning id
                """,code(),ownerId);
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
        String username = member();
        long employee = count("select employee_id from user_accounts where username=?",username);
        long department = count("insert into departments(code,name) values (?,?) returning id",code(),code());
        long team = count("insert into teams(code,name,department_id) values (?,?,?) returning id",code(),code(),department);
        long position = count("insert into positions(code,name) values (?,?) returning id",code(),code());
        jdbc.update("""
                insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance)
                values (?,?,?,?,'EMPLOYEE',DATE '2020-01-01','fixture','INITIAL_ONBOARDING')
                """,employee,department,team,position);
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

    @Test void submittedTimeUsesCurrentBusinessDateAndBackdateBoundary() {
        var today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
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
        var day = draft(hours(today,6,7));
        var view = requests.save(t.id(),null,day,OWNER);
        assertThat(submit(view).status()).isEqualTo("PENDING_APPROVAL");
        submit(requests.save(t.id(),null,draft(hours(today.minusDays(2),6,7)),OWNER));
        assertThatThrownBy(() -> requests.save(t.id(),null,draft(hours(today.minusDays(3),6,7)),OWNER))
                .isInstanceOf(BusinessRuleException.class);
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
    private String code() { return "OT" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(); }
}
