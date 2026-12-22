package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/** Historical upgrade only. Never mix these scripts with the current application baseline. */
@Tag("integration")
@Tag("migration")
@EnabledIfSystemProperty(named = "declarations.test.upgrade.url",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:55441/peoplebase_declarations_upgrade_[a-z0-9_]+")
@Tag("postgres")
class EntityDeclarationMigrationTests {
    private static final String URL = System.getProperty("declarations.test.upgrade.url");
    private static final String USER = "entity_declarations";
    // Unmodified V1-V5 from 2a5d1a45a83d5ca036d5c4379d36e7992c2cb19c, the original test revision.
    private static final String LEGACY = "classpath:legacy/declarations";

    @Test
    void v4ToV5PreservesLegacyIdentityAndMapsAll51Tables() throws SQLException {
        Flyway v4 = legacyTarget("4");
        assertThat(v4.info().applied()).as("upgrade database must be fresh").isEmpty();
        assertThat(v4.migrate().migrationsExecuted).isEqualTo(4);
        assertThat(v4.info().current().getScript()).isEqualTo("V4__employee_access_lifecycle.sql");
        seedLegacyV4();

        Flyway v5 = legacyTarget("5");
        assertThat(v5.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(v5.info().current().getScript()).isEqualTo("V5__reviewed_entity_foundation.sql");
        assertThat(v5.validateWithResult().validationSuccessful).isTrue();
        assertThat(v5.migrate().migrationsExecuted).isZero();

        try (Connection connection = DriverManager.getConnection(URL, USER, "");
             Statement sql = connection.createStatement()) {
            assertThat(count(sql, "SELECT count(*) FROM account_roles WHERE account_id=1 AND role='HR'")).isOne();
            assertThat(count(sql, """
                    SELECT count(*) FROM leave_requests l
                    JOIN leave_types t ON t.id = l.leave_type_id
                    JOIN workflow_requests w ON w.id = l.workflow_request_id
                    WHERE t.code = l.legacy_leave_type AND w.status = l.legacy_status
                      AND w.target_employee_id = l.legacy_requester_id
                      AND w.request_code = 'LEGACY-LEAVE-' || l.id
                    """)).isEqualTo(4);
            assertThat(count(sql, "SELECT count(*) FROM approval_decisions")).isZero();
            assertThat(count(sql, """
                    SELECT count(*) FROM information_schema.tables
                    WHERE table_schema='public' AND table_type='BASE TABLE' AND table_name<>'flyway_schema_history'
                    """)).isEqualTo(51);
            assertThat(count(sql, "SELECT count(*) FROM employee_assignments WHERE employee_id=1")).isOne();
        }
    }

    private static Flyway legacyTarget(String version) {
        return Flyway.configure().dataSource(URL, USER, "").locations(LEGACY)
                .failOnMissingLocations(true).cleanDisabled(true).baselineOnMigrate(false)
                .target(version).load();
    }

    private static void seedLegacyV4() throws SQLException {
        try (Connection connection = DriverManager.getConnection(URL, USER, "");
             Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                sql.executeUpdate("INSERT INTO departments(id, code, name) VALUES (1, 'DECL', 'Declaration fixture')");
                sql.executeUpdate("INSERT INTO positions(id, code, name) VALUES (1, 'DECL', 'Declaration fixture')");
                sql.executeUpdate("""
                        INSERT INTO employees(id, employee_code, full_name, first_name, last_name, hire_date,
                                              status, department_id, position_id)
                        VALUES (1, 'DECL', 'Fixture Person', 'Fixture', 'Person', DATE '2026-01-01', 'ACTIVE', 1, 1)
                        """);
                sql.executeUpdate("""
                        INSERT INTO user_accounts(id, username, password_hash, role, status, employee_id)
                        VALUES (1, 'declaration-fixture', 'fixture-hash', 'HR', 'ACTIVE', 1)
                        """);
                int leaves = sql.executeUpdate("""
                        INSERT INTO leave_requests(start_date, end_date, leave_type, reason, status, requester_id)
                        SELECT DATE '2026-01-01', DATE '2026-01-02', code, 'fixture', 'PENDING', 1
                        FROM (VALUES ('ANNUAL'), ('SICK'), ('UNPAID'), ('OTHER')) t(code)
                        """);
                assertThat(leaves).isEqualTo(4);
                connection.commit();
            } catch (SQLException | AssertionError failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static long count(Statement sql, String query) throws SQLException {
        try (ResultSet rows = sql.executeQuery(query)) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
