package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.sql.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in only: the URL must name a disposable, loopback-only test database. */
@EnabledIfSystemProperty(named = "entity.test.upgrade.url", matches = "jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
@EnabledIfSystemProperty(named = "entity.test.legacy.location", matches = "filesystem:.+")
@Tag("integration")
@Tag("postgres")
class PostgresMigrationTests {
    @Test
    void upgradeFromV4PreservesRolesLeaveDecisionsAndOrganizationProvenance() throws Exception {
        String url = System.getProperty("entity.test.upgrade.url");
        String location = System.getProperty("entity.test.legacy.location");
        Flyway.configure().dataSource(url, "entity_test", "").locations(location).target("4").load().migrate();
        try (Connection c = DriverManager.getConnection(url, "entity_test", ""); Statement s = c.createStatement()) {
            s.execute("INSERT INTO departments(code,name,active) VALUES ('LEGACY','Legacy',true)");
            s.execute("INSERT INTO positions(code,name,active) VALUES ('LEGACY','Legacy',true)");
            s.execute("INSERT INTO employees(employee_code,full_name,first_name,last_name,hire_date,status,department_id,position_id) VALUES ('OLD','Old Employee','Old','Employee',DATE '2024-01-01','ACTIVE',1,1)");
            s.execute("INSERT INTO user_accounts(username,password_hash,role,status,employee_id) VALUES ('legacy','not-a-real-password-hash','HR','ACTIVE',1)");
            s.execute("INSERT INTO leave_requests(start_date,end_date,leave_type,reason,status,requester_id,approver_id,decision_note,decided_at) SELECT DATE '2026-01-01',DATE '2026-01-02',code,'legacy reason','APPROVED',1,1,'original decision',TIMESTAMP '2025-12-30 10:00:00' FROM (VALUES ('ANNUAL'),('SICK'),('UNPAID'),('OTHER')) t(code)");
        }
        var result = Flyway.configure().dataSource(url, "entity_test", "").locations(location).target("6").load().migrate();
        assertThat(result.migrationsExecuted).isEqualTo(2);
        try (Connection c = DriverManager.getConnection(url, "entity_test", ""); Statement s = c.createStatement()) {
            assertThat(scalar(s,"SELECT count(*) FROM account_roles WHERE account_id=1 AND role='HR'")).isEqualTo(1);
            assertThat(scalar(s,"SELECT count(*) FROM leave_requests l JOIN leave_types t ON t.id=l.leave_type_id JOIN workflow_requests w ON w.id=l.workflow_request_id WHERE t.code=l.legacy_leave_type AND w.status=l.legacy_status AND w.target_employee_id=l.legacy_requester_id AND w.routing_snapshot->>'legacyDecisionNote'='original decision' AND w.routing_snapshot->>'legacyApproverEmployeeId'='1' AND w.submitted_by_id IS NULL")).isEqualTo(4);
            assertThat(scalar(s,"SELECT count(*) FROM approval_decisions")).isZero(); // No invented actors.
            assertThat(scalar(s,"SELECT count(*) FROM leave_types WHERE NOT active")).isEqualTo(4);
            assertThat(scalar(s,"SELECT count(*) FROM employee_assignments WHERE effective_from=CURRENT_DATE AND reason LIKE 'V4%'")).isEqualTo(1);
            assertThat(scalar(s,"SELECT count(*) FROM employees WHERE requires_system_access")).isEqualTo(1); // V4 data stays true.
            assertThat(scalar(s,"SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE' AND table_name<>'flyway_schema_history'")).isEqualTo(51);
            assertThat(scalar(s,"SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('employee_payroll_profiles','payroll_runs','payroll_input_snapshots','payroll_adjustments','payroll_payments')")).isZero();
        }
        assertThat(Flyway.configure().dataSource(url,"entity_test","").locations(location).target("6").load().validateWithResult().validationSuccessful).isTrue();
    }
    private long scalar(Statement s, String sql) throws SQLException {
        try (ResultSet r=s.executeQuery(sql)) { r.next(); return r.getLong(1); }
    }
}
