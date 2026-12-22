package com.peoplebase.api;

import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.entity.EmployeeHistory;
import com.peoplebase.api.employee.entity.EmployeeStatusPeriod;
import com.peoplebase.api.employee.entity.EmployeeType;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.entity.OrganizationSettings;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.organization.entity.Team;
import org.flywaydb.core.Flyway;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@EnabledIfSystemProperty(named = "employee.test.pg",
        matches = "jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_employee_refactor_[a-z0-9_]+")
@Tag("integration")
@Tag("postgres")
class EmployeePostgresMigrationTests {

    private static final String USER = "stage02_test";
    private static final String URL = System.getProperty("employee.test.pg");

    @BeforeAll
    static void migrateCleanBaseline() {
        var flyway = Flyway.configure().dataSource(URL, USER, "").target("2").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);
        flyway.validate();
    }

    @Test
    void constrainsIdentifiersAndEmploymentFacts() throws SQLException {
        try (Connection c = database()) {
            long id = employee(c, "ONE");
            rejected(c, "23505", employeeSql("ONE").replace("one@peoplebase.test", "other@peoplebase.test")
                    .replace("md5('ONE')", "md5('OTHER')"));
            rejected(c, "23505", employeeSql("TWO").replace("two@peoplebase.test", "one@peoplebase.test"));
            rejected(c, "23505", employeeSql("TWO").replace("md5('TWO')", "md5('ONE')"));
            rejected(c, "23514", "UPDATE employees SET status='ACTIVE' WHERE id=" + id);
            rejected(c, "23514", "UPDATE employees SET status='INACTIVE' WHERE id=" + id);
            rejected(c, "23514", "UPDATE employees SET status='RESIGNED', actual_join_date=DATE '2025-01-20', termination_date=DATE '2025-01-19' WHERE id=" + id);
            exec(c, "UPDATE employees SET status='ACTIVE', actual_join_date=DATE '2025-01-20' WHERE id=" + id);
        }
    }

    @Test
    void constrainsCeoUnitHierarchyAndMutuallyExclusiveAppointments() throws SQLException {
        try (Connection c = database()) {
            var org = organization(c);
            long first = employee(c, "CEO_A");
            long second = employee(c, "CEO_B");
            rejected(c, "23514", assignment(first, org.department(), org.team(), org.position(), "CEO", "2025-01-01", null));
            rejected(c, "23514", assignment(first, null, null, org.position(), "MANAGER", "2025-01-01", null));
            exec(c, assignment(first, null, null, org.position(), "CEO", "2025-01-01", "2026-01-01"));
            rejected(c, "23P01", assignment(second, null, null, org.position(), "CEO", "2025-12-31", "2027-01-01"));
            exec(c, assignment(second, null, null, org.position(), "CEO", "2026-01-01", "2027-01-01"));
        }
    }

    @Test
    void temporalForeignKeysRejectWrongUnitAndKeepHistoricalMembership() throws SQLException {
        try (Connection c = database()) {
            var org = organization(c);
            long manager = employee(c, "MANAGER_A");
            long nextTeam = row(c, "INSERT INTO teams(code,name,department_id) VALUES ('B','Team B'," + org.department() + ") RETURNING id");
            long otherDepartment = row(c, "INSERT INTO departments(code,name) VALUES ('OTHER','Other') RETURNING id");
            rejected(c, "23503", assignment(manager, otherDepartment, org.team(), org.position(), "TEAM_MANAGER", "2025-01-01", null));
            exec(c, assignment(manager, org.department(), org.team(), org.position(), "TEAM_MANAGER", "2025-01-01", "2026-01-01"));
            rejected(c, "23P01", assignment(manager, org.department(), nextTeam, org.position(), "EMPLOYEE", "2025-12-31", null));
            exec(c, assignment(manager, org.department(), nextTeam, org.position(), "TEAM_MANAGER", "2026-01-01", null));

            String appointment = "INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from,effective_to) VALUES ";
            rejected(c, "23503", appointment + "(" + manager + "," + nextTeam + ",'TEAM_MANAGER',DATE '2025-06-01',DATE '2026-01-01')");
            rejected(c, "23503", appointment + "(" + manager + "," + org.team() + ",'TEAM_MANAGER',DATE '2025-01-01',DATE '2026-02-01')");
            rejected(c, "23514", appointment + "(" + manager + "," + org.team() + ",'DEPARTMENT_MANAGER',DATE '2025-01-01',DATE '2026-01-01')");
            exec(c, appointment + "(" + manager + "," + org.team() + ",'TEAM_MANAGER',DATE '2025-01-01',DATE '2026-01-01')");
            exec(c, appointment + "(" + manager + "," + nextTeam + ",'TEAM_MANAGER',DATE '2026-01-01',NULL)");
            rejected(c, "23503", "DELETE FROM employee_assignments WHERE employee_id=" + manager + " AND effective_to IS NOT NULL");
            assertThat(row(c, "SELECT count(*) FROM employee_assignments WHERE employee_id=" + manager)).isEqualTo(2);
        }
    }

    @Test
    void protectsHistoryAndRollsBackMissingEvidence() throws SQLException {
        try (Connection c = database()) {
            long employee = employee(c, "HISTORY");
            exec(c, "INSERT INTO employee_history(employee_id,action,actor_username) VALUES (" + employee + ",'CREATED','actor')");
            rejected(c, "23514", "DELETE FROM employee_history WHERE employee_id=" + employee);
            rejected(c, "23503", """
                    INSERT INTO employee_history(employee_id,action,actor_username,reason,evidence_asset_id)
                    VALUES (%d,'ONBOARDING_CANCELLED','actor','no show',99999999)
                    """.formatted(employee));
            exec(c, "INSERT INTO employee_history(employee_id,action,actor_username) VALUES (" + employee + ",'JOIN_CONFIRMED','actor')");
            rejected(c, "23505", "INSERT INTO employee_history(employee_id,action,actor_username) VALUES (" + employee + ",'JOIN_CONFIRMED','other')");
        }
    }

    @Test
    void competingCeoAssignmentsCanCommitOnlyOne() throws Exception {
        try (Connection first = database(); Connection second = database(); var executor = Executors.newSingleThreadExecutor()) {
            long firstCeo = employee(first, "CEO_RACE_A");
            long secondCeo = employee(first, "CEO_RACE_B");
            long position = row(first, "INSERT INTO positions(code,name) VALUES ('CEO_RACE','CEO fixture') RETURNING id");
            first.commit();

            exec(first, assignment(firstCeo, null, null, position, "CEO", "2040-01-01", "2041-01-01"));
            var competitor = executor.submit(() -> {
                exec(second, "SET LOCAL statement_timeout = '8s'");
                try {
                    exec(second, assignment(secondCeo, null, null, position, "CEO", "2040-01-01", "2041-01-01"));
                    second.commit();
                    return "committed";
                } catch (SQLException conflict) {
                    second.rollback();
                    return conflict.getSQLState();
                }
            });
            first.commit();
            assertThat(competitor.get(10, TimeUnit.SECONDS)).isEqualTo("23P01");
        }
    }

    @Test
    void hibernateValidatesEmployeeMappingsAndPersistsOnPostgres() {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", URL)
                .applySetting("hibernate.connection.username", USER)
                .applySetting("hibernate.hbm2ddl.auto", "validate").build();
        try (var factory = new MetadataSources(registry)
                .addAnnotatedClasses(Employee.class, EmployeeType.class, EmployeeHistory.class, EmployeeStatusPeriod.class,
                        Position.class, Department.class, Team.class, OrganizationSettings.class,
                        EmployeeAssignment.class, ManagerAssignment.class)
                .buildMetadata().buildSessionFactory()) {
            Long id = factory.fromTransaction(session -> {
                Employee person = new Employee();
                person.setEmployeeCode("PERSIST");
                person.setCompanyEmail("persist@peoplebase.test");
                person.setFirstName("Fixture");
                person.setLastName("Employee");
                person.setGender(Gender.OTHER);
                person.setPhone("123456");
                person.setPersonalEmail("persist@personal.test");
                person.setAddress("Synthetic address");
                person.setDateOfBirth(LocalDate.of(1990, 1, 1));
                person.setHireDate(LocalDate.of(2025, 1, 1));
                person.setCccdCiphertext(new byte[29]);
                person.setCccdFingerprint("c".repeat(64));
                person.setCreatedAt(LocalDateTime.now());
                person.setUpdatedAt(person.getCreatedAt());
                person.setEmployeeType(session.createQuery("from EmployeeType where code='INTERN'", EmployeeType.class).getSingleResult());
                session.persist(person);
                return person.getId();
            });
            factory.inTransaction(session -> {
                Employee person = session.find(Employee.class, id);
                assertThat(person.getFullName()).isEqualTo("Fixture Employee");
                assertThat(person.getCccdCiphertext()).hasSize(29);
                assertThat(person.getEmployeeType().getCode()).isEqualTo("INTERN");
            });
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private Connection database() throws SQLException {
        Connection c = DriverManager.getConnection(URL, USER, "");
        c.setAutoCommit(false);
        return c;
    }

    private record Organization(long department, long team, long position) {
    }

    private Organization organization(Connection c) throws SQLException {
        long department = row(c, "INSERT INTO departments(code,name) VALUES ('D','Department') RETURNING id");
        long team = row(c, "INSERT INTO teams(code,name,department_id) VALUES ('T','Team'," + department + ") RETURNING id");
        long position = row(c, "INSERT INTO positions(code,name) VALUES ('P','Position') RETURNING id");
        return new Organization(department, team, position);
    }

    private long employee(Connection c, String code) throws SQLException {
        return row(c, employeeSql(code) + " RETURNING id");
    }

    private String employeeSql(String code) {
        return """
                INSERT INTO employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,
                  phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date)
                VALUES ('%s','%s@peoplebase.test','Test','Person',DATE '1990-01-01','OTHER','p@personal.test',
                  '01234','Address',decode(repeat('ab', 29),'hex'),repeat(md5('%s'),2),
                  (SELECT id FROM employee_types WHERE code='INTERN'),DATE '2025-01-01')
                """.formatted(code, code.toLowerCase(java.util.Locale.ROOT), code);
    }

    private String assignment(long employee, Long department, Long team, long position, String level, String start, String end) {
        return """
                INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,management_level,
                  effective_from,effective_to,reason,provenance)
                VALUES (%d,%s,%s,%d,'%s',DATE '%s',%s,'fixture','TEST')
                """.formatted(employee, department, team, position, level, start, end == null ? "NULL" : "DATE '" + end + "'");
    }

    private void rejected(Connection c, String sqlState, String sql) throws SQLException {
        Savepoint savepoint = c.setSavepoint();
        assertThatThrownBy(() -> exec(c, sql)).isInstanceOfSatisfying(SQLException.class,
                failure -> assertThat(failure.getSQLState()).isEqualTo(sqlState));
        c.rollback(savepoint);
        c.releaseSavepoint(savepoint);
    }

    private void exec(Connection c, String sql) throws SQLException {
        try (Statement statement = c.createStatement()) { statement.execute(sql); }
    }

    private long row(Connection c, String sql) throws SQLException {
        try (Statement statement = c.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
