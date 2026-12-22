package com.peoplebase.api;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

/** Disposable PostgreSQL only. SQL source fixtures are not a materialization/Lifecycle engine. */
@EnabledIfSystemProperty(named = "schedule.source.test.url",
        matches = "jdbc:postgresql://(localhost:55444|peoplebase-schedule-source-test:5432)/peoplebase_schedule_source_test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("lab")
class ScheduledShiftSourceIntegrityTests {
    private static final String URL = System.getProperty("schedule.source.test.url");
    private static final String USER = "schedule_source_test";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private Connection db;
    private Sources sources;
    private Fixture f;
    private record Sources(long owner, long shift, long revision, long schedule) {}
    private record Fixture(long employee, long assignment, long settings, LocalDate day) {}

    @BeforeAll void migrate() throws Exception {
        db = connect(URL);
        assertThat(string(db, "select current_database()")).isEqualTo("peoplebase_schedule_source_test");
        assertThat(string(db, "show server_version")).startsWith("18.4");
        var flyway = flyway(URL);
        assertThat(flyway.info().applied()).isEmpty();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        sources = sources(db);
    }
    @BeforeEach void fixture() throws Exception { f = fixture(db, sources); }
    @AfterEach void verifyAndCloseSource() throws Exception {
        assertIntegrity(db);
        update(db, "update organization_settings set effective_to=?,version=version+1 where id=? and effective_to is null", f.day().plusDays(7), f.settings());
    }
    @AfterAll void close() throws Exception { if (db != null) db.close(); }

    @Test void storesAllRevisionsAndAllowsCutoverImmediatelyAfterLastWorkDay() throws Exception {
        long first = insert(db, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 1);
        long second = insert(db, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 2);
        reject("23503", "fk_scheduled_shift_settings_period", () -> closeAt(db, f, f.day()));
        assertThat(number(db, "select count(*) from scheduled_shifts where id in (?,?)", first, second)).isEqualTo(2);
        closeAt(db, f, f.day().plusDays(1));
        assertThat(number(db, "select version from organization_settings where id=?", f.settings())).isEqualTo(1);
        assertThat(string(db, "select effective_period::text from organization_settings where id=?", f.settings()))
                .isEqualTo("[" + f.day().minusDays(1) + "," + f.day().plusDays(1) + ")");
        long next = id(db, "insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to,approved_by_id,approved_at) values (1,?,'Asia/Tokyo',?,?,?,CURRENT_TIMESTAMP) returning id",
                SEQUENCE.incrementAndGet(), f.day().plusDays(1), f.day().plusDays(7), sources.owner());
        insert(db, sources, f, f.day().plusDays(1), next, "Asia/Tokyo", 1);
        assertThat(number(db, "select organization_settings_id from scheduled_shifts where id=?", first)).isEqualTo(f.settings());
        reject("23503", "fk_scheduled_shift_assignment", () -> update(db, "update employee_schedule_assignments set effective_to=? where id=?", f.day(), f.assignment()));
        reject("23503", "fk_scheduled_shift_revision", () -> update(db, "update shift_revisions set effective_to=? where id=?", f.day(), sources.revision()));
    }

    @Test void rejectsWrongDateTimezoneMissingAndUnapprovedSources() throws Exception {
        reject("23514", "approved for the source date", () -> insert(db, sources, f, f.day().minusDays(2), f.settings(), "Asia/Ho_Chi_Minh", 1));
        reject("23503", "fk_scheduled_shift_timezone", () -> insert(db, sources, f, f.day(), f.settings(), "Asia/Tokyo", 1));
        reject("23514", "approved for the source date", () -> insert(db, sources, f, f.day(), Long.MAX_VALUE, "Asia/Ho_Chi_Minh", 1));
        closeAt(db, f, f.day().plusDays(1));
        reject("23514", "approved for the source date", () -> insert(db, sources, f, f.day().plusDays(1), f.settings(), "Asia/Ho_Chi_Minh", 1));
        long draft = id(db, "insert into organization_settings(singleton_key,revision,business_timezone,effective_from,effective_to) values (1,?,'Asia/Tokyo',?,?) returning id",
                SEQUENCE.incrementAndGet(), f.day().plusDays(1), f.day().plusDays(7));
        reject("23514", "approved for the source date", () -> insert(db, sources, f, f.day().plusDays(1), draft, "Asia/Tokyo", 1));
        assertThat(number(db, "select count(*) from scheduled_shifts where employee_id=?", f.employee())).isZero();
    }

    @Test void retainsApprovedInputImmutabilityAndOneTimeClosure() throws Exception {
        for (String assignment : List.of("business_timezone='Asia/Tokyo'", "email_domain='changed.test'", "revision=revision+100000",
                "effective_from=effective_from-1", "approved_at=null,approved_by_id=null", "created_at=created_at+interval '1 day'", "version=version+1")) {
            reject("23514", "payload is immutable", () -> update(db, "update organization_settings set " + assignment + " where id=?", f.settings()));
        }
        closeAt(db, f, f.day()); // Unused source may close before the prospective shift day.
        reject("23514", "payload is immutable", () -> closeAt(db, f, f.day().plusDays(1)));
        reject("23514", "payload is immutable", () -> update(db, "update organization_settings set effective_to=null where id=?", f.settings()));
        reject("23514", "cannot be deleted", () -> update(db, "delete from organization_settings where id=?", f.settings()));
    }

    @Test void failedChildRollsBackAnOtherwiseSafeClosureAndVersion() throws Exception {
        try (Connection writer = connect(URL)) {
            writer.setAutoCommit(false);
            closeAt(writer, f, f.day().plusDays(1));
            reject("23514", "approved for the source date", () -> insert(writer, sources, f, f.day().plusDays(1), f.settings(), "Asia/Ho_Chi_Minh", 1));
            writer.rollback();
        }
        assertThat(string(db, "select effective_to::text from organization_settings where id=?", f.settings())).isNull();
        assertThat(number(db, "select version from organization_settings where id=?", f.settings())).isZero();
    }

    @Test void shiftHistoryDoesNotBlockEmploymentStatusFacts() throws Exception {
        long shift = insert(db, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 1);
        update(db, "update employees set status='TEMPORARILY_INACTIVE' where id=?", f.employee());
        update(db, "update employees set status='RESIGNED',termination_date=? where id=?", f.day().minusDays(1), f.employee());
        assertThat(string(db, "select status from employees where id=?", f.employee())).isEqualTo("RESIGNED");
        assertThat(number(db, "select organization_settings_id from scheduled_shifts where id=?", shift)).isEqualTo(f.settings());
        reject("23514", "", () -> update(db, "update scheduled_shifts set organization_settings_id=organization_settings_id where id=?", shift));
        reject("23514", "", () -> update(db, "delete from scheduled_shifts where id=?", shift));
    }

    @Test void cycleSourceKeepsItsExistingStartDateSemantics() throws Exception {
        long cycle = id(db, "insert into attendance_cycles(code,revision_no,start_day,end_month_offset,organization_settings_id,business_timezone,effective_from,created_by_id) values ('SSI',1,1,1,?,'Asia/Ho_Chi_Minh',?,?) returning id",
                f.settings(), f.day(), sources.owner());
        closeAt(db, f, f.day().plusDays(1));
        assertThat(number(db, "select organization_settings_id from attendance_cycles where id=?", cycle)).isEqualTo(f.settings());
    }

    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void insertThenInvalidClosureCannotLoseCoverage(int isolation) throws Exception { race(isolation, true, true, false); }
    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void closureThenInsertCannotUseStaleCoverage(int isolation) throws Exception { race(isolation, false, true, false); }
    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void rolledBackInsertAllowsClosure(int isolation) throws Exception { race(isolation, true, false, false); }
    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void rolledBackClosureAllowsInsert(int isolation) throws Exception { race(isolation, false, false, false); }
    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void insertThenSafeClosurePreservesCoverage(int isolation) throws Exception { race(isolation, true, true, true); }
    @ParameterizedTest @ValueSource(ints = {Connection.TRANSACTION_READ_COMMITTED, Connection.TRANSACTION_REPEATABLE_READ, Connection.TRANSACTION_SERIALIZABLE})
    void safeClosureThenInsertPreservesCoverage(int isolation) throws Exception { race(isolation, false, true, true); }

    private void race(int isolation, boolean insertFirst, boolean commitFirst, boolean safe) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (Connection first = connect(URL); Connection second = connect(URL)) {
            first.setTransactionIsolation(isolation); second.setTransactionIsolation(isolation);
            first.setAutoCommit(false); second.setAutoCommit(false);
            long firstPid = number(first, "select pg_backend_pid()"), secondPid = number(second, "select pg_backend_pid()");
            // Establish the second transaction's snapshot before the winning write.
            number(second, "select count(*) from scheduled_shifts");
            LocalDate cutoff = safe ? f.day().plusDays(1) : f.day();
            if (insertFirst) insert(first, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 1);
            else closeAt(first, f, cutoff);
            Future<String> outcome = executor.submit(() -> {
                try {
                    if (insertFirst) closeAt(second, f, cutoff);
                    else insert(second, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 1);
                    second.commit(); return "00000";
                } catch (SQLException failure) { second.rollback(); return failure.getSQLState(); }
            });
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                boolean blocked = false;
                while (System.nanoTime() < deadline && !outcome.isDone()) {
                    blocked = number(db, "select count(*) from unnest(pg_blocking_pids(?::integer)) blocker where blocker=?", secondPid, firstPid) == 1;
                    if (blocked) break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("writer must actually wait on the competing transaction").isTrue();
            } finally { if (commitFirst) first.commit(); else first.rollback(); }
            String result = outcome.get(10, TimeUnit.SECONDS);
            if (!commitFirst) assertThat(result).isEqualTo("00000");
            else if (safe && isolation == Connection.TRANSACTION_READ_COMMITTED) assertThat(result).isEqualTo("00000");
            else if (safe) assertThat(result).isIn("00000", "40001");
            else assertThat(result).isIn("23503", "23514", "40001");
            if (safe && result.equals("40001")) {
                // A serialization failure requires a fresh transaction, never a stale retry.
                try (Connection retry = connect(URL)) {
                    retry.setTransactionIsolation(isolation); retry.setAutoCommit(false);
                    if (insertFirst) closeAt(retry, f, cutoff);
                    else insert(retry, sources, f, f.day(), f.settings(), "Asia/Ho_Chi_Minh", 1);
                    retry.commit();
                }
            }
            if (safe) {
                assertThat(number(db, "select count(*) from scheduled_shifts where employee_id=?", f.employee())).isEqualTo(1);
                assertThat(string(db, "select effective_to::text from organization_settings where id=?", f.settings())).isEqualTo(cutoff.toString());
            }
            assertIntegrity(db);
            if (commitFirst && !safe && insertFirst) {
                assertThat(string(db, "select effective_to::text from organization_settings where id=?", f.settings())).isNull();
                assertThat(number(db, "select count(*) from scheduled_shifts where employee_id=?", f.employee())).isEqualTo(1);
            } else if (commitFirst && !safe) {
                assertThat(number(db, "select count(*) from scheduled_shifts where employee_id=?", f.employee())).isZero();
            }
        } finally { executor.shutdownNow(); }
    }

    @Test void upgradesAccountResetBaselineWithSeparateSchedulePermission() throws Exception {
        String database = "peoplebase_schedule_source_upgrade_account";
        update(db, "create database " + database);
        String url = URL.substring(0, URL.lastIndexOf('/') + 1) + database;
        var legacy = Flyway.configure().dataSource(url, USER, "").cleanDisabled(true).target("12").load();
        assertThat(legacy.migrate().migrationsExecuted).isEqualTo(12);
        try (Connection old = connect(url)) {
            assertThat(number(old, "select count(*) from permissions where code='account.reset_password' and active")).isEqualTo(1);
            assertThat(number(old, "select count(*) from permissions where code='attendance.manage_schedule'")).isZero();
            var current = flyway(url);
            assertThat(current.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT - 12);
            current.validate();
            assertThat(current.migrate().migrationsExecuted).isZero();
            assertThat(string(old, "select script from flyway_schema_history where version='12'")).isEqualTo("V12__account_reset_password_permission.sql");
            assertThat(string(old, "select script from flyway_schema_history where version='19'")).isEqualTo("V19__schedule_catalog_permission.sql");
            assertThat(number(old, "select count(*) from permissions where code in ('account.reset_password','attendance.manage_schedule') and active")).isEqualTo(2);
            assertThat(number(old, "select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code in ('account.reset_password','attendance.manage_schedule')")).isZero();
            assertThat(number(old, "select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code in ('account.reset_password','attendance.manage_schedule')")).isZero();
        }
    }

    @Test void upgradesValidStoredHistoryWithoutRewritingIt() throws Exception { upgrade(false); }
    @Test void preflightRejectsLegacyGapWithIdsAndLeavesBaselineIntact() throws Exception { upgrade(true); }
    private void upgrade(boolean invalid) throws Exception {
        String database = "peoplebase_schedule_source_upgrade_" + (invalid ? "invalid" : "valid");
        update(db, "create database " + database);
        String url = URL.substring(0, URL.lastIndexOf('/') + 1) + database;
        var legacy = Flyway.configure().dataSource(url, USER, "").cleanDisabled(true).target("17").load();
        assertThat(legacy.migrate().migrationsExecuted).isEqualTo(17);
        try (Connection old = connect(url)) {
            Sources oldSources = sources(old); Fixture oldFixture = fixture(old, oldSources);
            long shift = insert(old, oldSources, oldFixture, oldFixture.day(), oldFixture.settings(), "Asia/Ho_Chi_Minh", 1);
            if (invalid) closeAt(old, oldFixture, oldFixture.day());
            var current = flyway(url);
            if (invalid) {
                assertThatThrownBy(current::migrate).hasStackTraceContaining("1 invalid rows")
                        .hasStackTraceContaining("shift=" + shift + " settings=" + oldFixture.settings() + " date=" + oldFixture.day());
                assertThat(number(old, "select count(*) from information_schema.columns where table_name='organization_settings' and column_name='effective_period'")).isZero();
                assertThat(current.info().applied()).hasSize(17);
            } else {
                assertThat(current.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT - 17);
                current.validate(); assertThat(current.migrate().migrationsExecuted).isZero();
                assertIntegrity(old);
                reject("23503", "fk_scheduled_shift_settings_period", () -> closeAt(old, oldFixture, oldFixture.day()));
            }
            assertThat(number(old, "select organization_settings_id from scheduled_shifts where id=?", shift)).isEqualTo(oldFixture.settings());
        }
    }

    private static Flyway flyway(String url) { return Flyway.configure().dataSource(url, USER, "").cleanDisabled(true).baselineOnMigrate(false).load(); }
    private static Connection connect(String url) throws SQLException { return DriverManager.getConnection(url, USER, ""); }
    private static Sources sources(Connection c) throws SQLException {
        long owner = id(c, "insert into user_accounts(username,account_type,status,password_hash,activated_at,password_changed_at) values ('source.owner@peoplebase.test','SYSTEM_OWNER','ACTIVE','fixture-hash',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) returning id");
        long shift = id(c, "insert into shifts(code,name,slot) values ('SSI','Synthetic SSI shift','MORNING_SHIFT') returning id");
        long revision = id(c, "insert into shift_revisions(shift_id,revision_no,effective_from,start_time,end_time,checkin_from,checkin_to,checkout_from,checkout_to,late_grace_minutes,early_grace_minutes,created_by_id) values (?,1,DATE '2020-01-01',TIME '08:00',TIME '12:00',TIME '07:30',TIME '08:30',TIME '11:30',TIME '12:30',0,0,?) returning id", shift, owner);
        long schedule = id(c, "insert into work_schedules(code,revision_no,name,created_by_id) values ('SSI',1,'Synthetic SSI schedule',?) returning id", owner);
        update(c, "insert into work_schedule_days(schedule_id,weekday,slot,shift_id) select ?,day,'MORNING_SHIFT',? from generate_series(1,6) day", schedule, shift);
        return new Sources(owner, shift, revision, schedule);
    }
    private static Fixture fixture(Connection c, Sources s) throws SQLException {
        int n = SEQUENCE.incrementAndGet();
        LocalDate day = LocalDate.of(2040, 1, 2).with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)).plusWeeks(n * 2L);
        long settings = id(c, "insert into organization_settings(singleton_key,revision,business_timezone,effective_from,approved_by_id,approved_at) values (1,?,'Asia/Ho_Chi_Minh',?,?,CURRENT_TIMESTAMP) returning id", n, day.minusDays(1), s.owner());
        String code = "SSI_" + n;
        long employee = id(c, """
                insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
                    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                values (?,?,'Synthetic','SSI',DATE '1990-01-01','OTHER','source@personal.test','0123','Synthetic',decode(repeat('00',29),'hex'),?,
                    (select id from employee_types where code='REGULAR'),DATE '2020-01-01',DATE '2020-01-01','ACTIVE') returning id
                """, code, code.toLowerCase(Locale.ROOT) + "@peoplebase.test", UUID.randomUUID().toString().replace("-", "").repeat(2));
        long assignment = id(c, "insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,created_by_id,reason) values (?,?,DATE '2020-01-01',?,'Synthetic SSI source') returning id", employee, s.schedule(), s.owner());
        return new Fixture(employee, assignment, settings, day);
    }
    private static long insert(Connection c, Sources s, Fixture f, LocalDate day, long settings, String timezone, int revision) throws SQLException {
        return id(c, "insert into scheduled_shifts(employee_id,work_date,slot,revision_no,schedule_assignment_id,schedule_id,shift_id,shift_revision_id,organization_settings_id,business_timezone,created_by_id) values (?,?,'MORNING_SHIFT',?,?,?,?,?,?,?,?) returning id",
                f.employee(), day, revision, f.assignment(), s.schedule(), s.shift(), s.revision(), settings, timezone, s.owner());
    }
    private static void closeAt(Connection c, Fixture f, LocalDate cutoff) throws SQLException { update(c, "update organization_settings set effective_to=?,version=version+1 where id=?", cutoff, f.settings()); }
    private static void assertIntegrity(Connection c) throws SQLException {
        assertThat(number(c, "select count(*) from scheduled_shifts s left join organization_settings o on o.id=s.organization_settings_id where o.id is null or o.approved_at is null or o.business_timezone<>s.business_timezone or not daterange(o.effective_from,o.effective_to,'[)') @> s.work_day")).isZero();
    }
    @FunctionalInterface private interface SqlAction { void run() throws SQLException; }
    private static void reject(String state, String message, SqlAction action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(SQLException.class, failure -> {
            assertThat(failure.getSQLState()).isEqualTo(state); assertThat(failure.getMessage()).contains(message);
        });
    }
    private static PreparedStatement statement(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement statement = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
        return statement;
    }
    private static long id(Connection c, String sql, Object... args) throws SQLException { return number(c, sql, args); }
    private static long number(Connection c, String sql, Object... args) throws SQLException {
        try (var statement = statement(c, sql, args); var result = statement.executeQuery()) { assertThat(result.next()).isTrue(); return result.getLong(1); }
    }
    private static String string(Connection c, String sql, Object... args) throws SQLException {
        try (var statement = statement(c, sql, args); var result = statement.executeQuery()) { assertThat(result.next()).isTrue(); return result.getString(1); }
    }
    private static void update(Connection c, String sql, Object... args) throws SQLException { try (var statement = statement(c, sql, args)) { statement.executeUpdate(); } }
}
