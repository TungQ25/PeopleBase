package com.peoplebase.api;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtTokenService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.employee.dto.EmployeeCreateRequest;
import com.peoplebase.api.employee.dto.EmployeeResponse;
import com.peoplebase.api.employee.dto.EmployeeUpdateRequest;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.List;
import java.util.UUID;

@SpringBootTest(properties = "APP_EMPLOYEE_PII_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class LifecycleTestSupport {

    protected static final LocalDate HIRE_DATE = LocalDate.of(2025, 1, 10);
    protected static final String PASSWORD = "IntegrationPassword123!";

    @Autowired protected EmployeeService employeeService;
    @Autowired protected AccountService accountService;
    @Autowired protected EmployeeRepository employees;
    @Autowired protected UserAccountRepository accounts;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected PasswordEncoder passwordEncoder;
    @Autowired protected JwtTokenService tokens;
    @Autowired protected RoleAdministrationService roles;

    protected long department;
    protected long team;
    protected long position;
    protected String tag;
    protected Authentication actor;

    @BeforeEach
    void fixtures() {
        jdbc.update("DELETE FROM account_roles WHERE hr_appointment_id IS NOT NULL");
        jdbc.update("DELETE FROM manager_assignments");
        jdbc.update("DELETE FROM employee_assignments");
        tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS employee_code_seq");
        jdbc.execute("CREATE TABLE IF NOT EXISTS document_assets(id BIGINT PRIMARY KEY, uploaded_by_id BIGINT, content_type VARCHAR(100))");
        if (jdbc.queryForObject("SELECT count(*) FROM organization_settings", Integer.class) == 0) {
            jdbc.execute("""
                    INSERT INTO organization_settings(id, singleton_key, revision, version, business_timezone, email_domain,
                        employee_code_format, email_naming_rule, effective_from, approved_at,
                        max_advance_months, morning_cutoff, afternoon_cutoff, day_cutoff)
                    VALUES (1, 1, 1, 0, 'Asia/Bangkok', 'peoplebase.test', JSON '{"prefix":"EMP-","minimumDigits":4}',
                        JSON '{"pattern":"FIRST_DOT_LAST"}', DATE '2020-01-01', CURRENT_TIMESTAMP,
                        1, TIME '12:00', TIME '17:30', TIME '12:00')
                    """);
            jdbc.execute("""
                    INSERT INTO employee_types(code, name, active, auto_create_account, created_at, updated_at, version)
                    VALUES ('REGULAR','Regular',true,true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0),
                           ('INTERN','Intern',true,false,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
                    """);
        }

        jdbc.update("INSERT INTO departments(code,name,active,is_hr_department,created_at,updated_at) VALUES (?,?,true,false,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", tag, tag);
        department = jdbc.queryForObject("SELECT id FROM departments WHERE code = ?", Long.class, tag);
        jdbc.update("INSERT INTO teams(code,name,department_id,active,created_at,updated_at,version) VALUES (?,?,?,true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)", tag, tag, department);
        team = jdbc.queryForObject("SELECT id FROM teams WHERE code = ?", Long.class, tag);
        jdbc.update("INSERT INTO positions(code,name,active,created_at,updated_at) VALUES (?,?,true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", tag, tag);
        position = jdbc.queryForObject("SELECT id FROM positions WHERE code = ?", Long.class, tag);
        seedPermissions();
        accountService.createBootstrapOwner("stage03-owner", PASSWORD);
        actor = principal("stage03-owner");
    }

    protected EmployeeCreateRequest request(String cccd, String type) {
        return new EmployeeCreateRequest("Nguyễn" + tag, "An", LocalDate.of(1994, 2, 3), Gender.OTHER,
                "0900123456", "person@peoplebase.test", "Test address", cccd, HIRE_DATE,
                department, team, position, type, null);
    }

    protected EmployeeUpdateRequest update(EmployeeResponse e, String phone) {
        return new EmployeeUpdateRequest(e.firstName(), e.lastName(), e.dateOfBirth(), e.gender(),
                phone, e.personalEmail(), e.address(), null, e.version());
    }

    protected Authentication principal(String username) {
        return UsernamePasswordAuthenticationToken.authenticated(username, null, List.of());
    }

    protected UserAccount owner() {
        return accounts.findByUsernameIgnoreCase(actor.getName()).orElseThrow();
    }

    protected UserAccount member(EmployeeResponse employee, boolean started) {
        if (started) {
            jdbc.update("UPDATE employees SET actual_join_date=?,status='ACTIVE' WHERE id=?", HIRE_DATE, employee.id());
        }
        UserAccount account = new UserAccount();
        account.setUsername(employee.companyEmail());
        account.setAccountType(AccountType.MEMBER);
        account.setEmployee(employees.findById(employee.id()).orElseThrow());
        LocalDateTime now = LocalDateTime.now();
        account.setActivatedAt(now);
        account.changePassword(passwordEncoder.encode(PASSWORD), now);
        account.setStatus(AccountStatus.ACTIVE);
        return accounts.saveAndFlush(account);
    }

    protected RoleAdministrationService.RoleEntry grant(UserAccount account, DataScopeType scope, String... permissions) {
        var role = roles.saveRole(null, "TEST_" + UUID.randomUUID().toString().replace("-", "").toUpperCase(),
                "Test role", null, scope, true, Set.of(permissions), null, "fixture", actor.getName());
        roles.grant(account.getId(), role.id(), null, null, "fixture", actor.getName());
        return role;
    }

    protected UserAccount refresh(UserAccount account) {
        return accounts.findById(account.getId()).orElseThrow();
    }

    private void seedPermissions() {
        if (jdbc.queryForObject("SELECT count(*) FROM permissions", Integer.class) > 0) return;
        List<String> codes = List.of("employee.view_self", "employee.update_self", "employee.view", "employee.create", "employee.update",
                "employee.confirm_join", "employee.cancel_onboarding", "employee.view_protected", "employee.update_protected",
                "organization.view", "department.update", "account.view", "account.provision", "account.manage_protected",
                "account.resend_activation", "account.lock", "account.unlock", "account.disable", "account.revoke_sessions",
                "role.view", "role.assign", "role.configure", "management_level.configure", "payroll.view", "leave.approve");
        for (String code : codes) {
            jdbc.update("""
                    INSERT INTO permissions(code,name,module,active,created_at,updated_at,version)
                    VALUES (?,?, 'test',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
                    """, code, code);
        }
        for (String level : List.of("EMPLOYEE", "TEAM_MANAGER", "DEPARTMENT_MANAGER", "CEO")) {
            jdbc.update("""
                    INSERT INTO management_level_permissions(management_level,permission_id,scope,mandatory,created_at,updated_at,version)
                    SELECT ?, id, 'SELF', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0 FROM permissions
                    WHERE code IN ('employee.view_self','employee.update_self')
                    """, level);
        }
        jdbc.execute("""
                INSERT INTO management_level_permissions(management_level,permission_id,scope,mandatory,created_at,updated_at,version)
                SELECT 'TEAM_MANAGER',id,'TEAM',FALSE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0 FROM permissions WHERE code='employee.view'
                UNION ALL SELECT 'DEPARTMENT_MANAGER',id,'DEPARTMENT',FALSE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0 FROM permissions WHERE code='employee.view'
                """);
    }

    protected String bearer(UserAccount account) {
        return "Bearer " + tokens.issue(account).value();
    }
}
