package com.peoplebase.api;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.*;
import com.peoplebase.api.auth.enums.*;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.common.entity.BaseEntity;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.entity.*;
import com.peoplebase.api.employee.enums.*;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.*;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Uses an explicitly provisioned disposable PostgreSQL cluster, without application startup. */
@Tag("integration")
@Tag("persistence")
@EnabledIfSystemProperty(named = "er01.test.url",
        matches = "jdbc:postgresql://(127\\.0\\.0\\.1:(?:55463|55444)|peoplebase-schedule-regression-test:5432)/peoplebase_er01_[a-f0-9]{12}")
@Tag("postgres")
class FoundationPersistenceTests {
    private static final String URL = System.getProperty("er01.test.url");
    private static final String USER = "er01_test";
    private static final LocalDate START = LocalDate.of(2025, 1, 1);
    private static final Instant TIME = Instant.parse("2025-01-01T08:00:00Z");
    private static StandardServiceRegistry registry;
    private static SessionFactory factory;
    private static Flyway flyway;
    private static Long ownerId;

    @BeforeAll
    static void migrateAndValidateFoundation() {
        flyway = Flyway.configure().dataSource(URL, USER, "")
                .locations("classpath:db/migration").failOnMissingLocations(true)
                .cleanDisabled(true).baselineOnMigrate(false).load();
        assertThat(flyway.info().applied()).isEmpty();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(MigrationBaseline.COUNT);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", URL)
                .applySetting("hibernate.connection.username", USER)
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.hbm2ddl.auto", "validate")
                .applySetting("hibernate.jdbc.time_zone", "UTC")
                .build();
        factory = new MetadataSources(registry).addAnnotatedClasses(
                Department.class, Team.class, Position.class, EmployeeAssignment.class,
                ManagerAssignment.class, OrganizationSettings.class, Employee.class,
                EmployeeType.class, EmployeeStatusPeriod.class, EmployeeHistory.class,
                UserAccount.class, Role.class, Permission.class, AccountRole.class,
                RolePermission.class, ManagementLevelPermission.class, AccountActionToken.class,
                AuditLog.class).buildMetadata().buildSessionFactory();
        ownerId = factory.fromTransaction(session -> {
            UserAccount owner = audited(new UserAccount());
            owner.setAccountType(AccountType.SYSTEM_OWNER);
            owner.setUsername("er01.owner@peoplebase.test");
            owner.setStatus(AccountStatus.ACTIVE);
            owner.setPasswordHash("fixture-hash");
            owner.setActivatedAt(LocalDateTime.of(2025, 1, 1, 8, 0));
            owner.setPasswordChangedAt(owner.getActivatedAt());
            session.persist(owner);
            return owner.getId();
        });
    }

    @AfterAll
    static void closeFactory() {
        if (factory != null) factory.close();
        if (registry != null) StandardServiceRegistryBuilder.destroy(registry);
    }

    @Test
    void validatesAllFoundationMappingsAgainstCurrentBaseline() {
        assertThat(flyway.info().applied()).hasSize(MigrationBaseline.COUNT)
                .extracting(migration -> migration.getVersion().getVersion())
                .containsExactlyElementsOf(MigrationBaseline.VERSIONS);
        assertThat(factory.getMetamodel().getEntities()).hasSize(18);
        assertThat(factory.getMetamodel().entity(EmployeeStatusPeriod.class)
                .getAttribute("status").getJavaType()).isEqualTo(EmployeePeriodStatus.class);
        assertThat(EmployeePeriodStatus.values()).containsExactly(EmployeePeriodStatus.ACTIVE,
                EmployeePeriodStatus.TEMPORARILY_INACTIVE, EmployeePeriodStatus.RESIGNED);
        assertThat(EmployeeStatus.values()).contains(EmployeeStatus.PENDING_ONBOARDING);
    }

    @Test
    void executesEmployeeAndCatalogRepositoryQueriesWithIdentityAndSpecification() {
        String code = code();
        Long id = factory.fromTransaction(session -> {
            Department department = department(session);
            Position position = position(session);
            Team team = team(session, department);
            Employee person = employee(session, code);
            session.persist(assignment(person, department, team, position,
                    ManagementLevel.EMPLOYEE, START, null));
            session.flush();
            JpaRepositoryFactory repositories = new JpaRepositoryFactory(session);
            DepartmentRepository departments = repositories.getRepository(DepartmentRepository.class);
            PositionRepository positions = repositories.getRepository(PositionRepository.class);
            EmployeeRepository employees = repositories.getRepository(EmployeeRepository.class);
            assertThat(departments.existsByCodeIgnoreCase(department.getCode().toLowerCase())).isTrue();
            assertThat(departments.existsByNameIgnoreCase(department.getName().toUpperCase())).isTrue();
            assertThat(departments.existsByCodeIgnoreCaseAndIdNot(department.getCode(), department.getId())).isFalse();
            assertThat(departments.existsByNameIgnoreCaseAndIdNot(department.getName(), -1L)).isTrue();
            assertThat(departments.findAllByActiveOrderByNameAsc(true)).extracting(Department::getId)
                    .contains(department.getId());
            assertThat(positions.existsByCodeIgnoreCase(position.getCode())).isTrue();
            assertThat(positions.existsByNameIgnoreCase(position.getName())).isTrue();
            assertThat(positions.existsByCodeIgnoreCaseAndIdNot(position.getCode(), -1L)).isTrue();
            assertThat(positions.existsByNameIgnoreCaseAndIdNot(position.getName(), position.getId())).isFalse();
            assertThat(positions.findAllByActiveOrderByNameAsc(true)).extracting(Position::getId)
                    .contains(position.getId());
            assertThat(employees.nextEmployeeCode()).isPositive();
            assertThat(employees.findByEmployeeCodeIgnoreCase(code.toLowerCase())).isPresent();
            assertThat(employees.existsByCompanyEmail(person.getCompanyEmail())).isTrue();
            assertThat(employees.findByIdForUpdate(person.getId())).isPresent();
            assertThat(employees.findAll((root, query, cb) -> cb.equal(root.get("id"), person.getId())))
                    .extracting(Employee::getId).containsExactly(person.getId());
            assertThat(employees.findForDirectory(department.getId(), EmployeeStatus.PENDING_ONBOARDING, START))
                    .extracting(Employee::getId).containsExactly(person.getId());
            assertThat(employees.findForDirectory(department.getId(), null, START.minusDays(1))).isEmpty();
            return person.getId();
        });
        factory.inTransaction(session -> {
            Employee person = session.find(Employee.class, id);
            assertThat(person.getCompanyEmail()).isEqualTo(code.toLowerCase() + "@peoplebase.test");
            person.setPhone("0987654321");
            session.flush();
        });
        factory.inTransaction(session -> assertThat(session.find(Employee.class, id).getPhone())
                .isEqualTo("0987654321"));
    }

    @Test
    void executesDatedAssignmentAndManagerQueriesAtHalfOpenBoundaries() {
        factory.inTransaction(session -> {
            Department department = department(session);
            department.setHrDepartment(true);
            Position position = position(session);
            Team firstTeam = team(session, department);
            Team secondTeam = team(session, department);
            Employee manager = employee(session, code());
            manager.setActualJoinDate(START);
            manager.setStatus(EmployeeStatus.ACTIVE);
            Employee head = employee(session, code());
            head.setActualJoinDate(START);
            head.setStatus(EmployeeStatus.ACTIVE);
            Employee ceo = employee(session, code());
            session.persist(assignment(manager, department, firstTeam, position,
                    ManagementLevel.TEAM_MANAGER, START, START.plusYears(1)));
            session.persist(assignment(manager, department, secondTeam, position,
                    ManagementLevel.TEAM_MANAGER, START.plusYears(1), null));
            session.persist(assignment(head, department, firstTeam, position,
                    ManagementLevel.DEPARTMENT_MANAGER, START, null));
            session.persist(assignment(ceo, null, null, position, ManagementLevel.CEO, START, null));
            ManagerAssignment first = manager(manager, null, firstTeam, ManagementLevel.TEAM_MANAGER,
                    START, START.plusYears(1));
            ManagerAssignment second = manager(manager, null, secondTeam, ManagementLevel.TEAM_MANAGER,
                    START.plusYears(1), null);
            ManagerAssignment hr = manager(head, department, null, ManagementLevel.DEPARTMENT_MANAGER, START, null);
            session.persist(first);
            session.persist(second);
            session.persist(hr);
            session.flush();
            JpaRepositoryFactory repositories = new JpaRepositoryFactory(session);
            EmployeeAssignmentRepository assignments = repositories.getRepository(EmployeeAssignmentRepository.class);
            ManagerAssignmentRepository managers = repositories.getRepository(ManagerAssignmentRepository.class);
            assertThat(assignments.findEffective(manager.getId(), START.minusDays(1))).isEmpty();
            assertThat(assignments.findEffective(manager.getId(), START).orElseThrow().getTeam().getId())
                    .isEqualTo(firstTeam.getId());
            assertThat(assignments.findEffective(manager.getId(), START.plusYears(1)).orElseThrow().getTeam().getId())
                    .isEqualTo(secondTeam.getId());
            assertThat(assignments.findEffectiveByLevel(ManagementLevel.CEO, START).orElseThrow().getEmployee().getId())
                    .isEqualTo(ceo.getId());
            assertThat(assignments.findEffectiveUnits(firstTeam.getId(), null, START)).hasSize(2);
            assertThat(assignments.findEffectiveUnits(null, department.getId(), START.plusYears(1))).hasSize(2);
            assertThat(managers.findEffectiveForUnit(null, firstTeam.getId(), START)).contains(first);
            assertThat(managers.findEffectiveForUnit(null, firstTeam.getId(), START.plusYears(1))).isEmpty();
            assertThat(managers.findEffectiveForUnit(null, secondTeam.getId(), START.plusYears(1))).contains(second);
            assertThat(managers.findEffectiveForUnit(department.getId(), null, START)).contains(hr);
            assertThat(managers.findEffectiveForManager(manager.getId(), START.plusYears(1))).contains(second);
            assertThat(managers.findEffectiveHrHeads(START)).containsExactly(head.getId());
            assertThat(managers.findEffectiveHrHeadAppointment(head.getId(), START)).contains(hr);
        });
    }

    @Test
    void persistsDatedStatusWithoutTreatingPendingOnboardingAsAPeriod() {
        Long id = factory.fromTransaction(session -> {
            Employee person = employee(session, code());
            session.persist(new EmployeeStatusPeriod(person, START, "er01", TIME));
            session.flush();
            return person.getId();
        });
        factory.inTransaction(session -> {
            assertThat(session.createQuery("select p.status from EmployeeStatusPeriod p where p.employee.id = :id",
                    EmployeePeriodStatus.class).setParameter("id", id).getSingleResult()).isEqualTo(EmployeePeriodStatus.ACTIVE);
            assertThat(session.createQuery("select p.recordedAt from EmployeeStatusPeriod p where p.employee.id = :id",
                    Instant.class).setParameter("id", id).getSingleResult()).isEqualTo(TIME);
            session.createMutationQuery("update EmployeeStatusPeriod p set p.effectiveTo = :end where p.employee.id = :id")
                    .setParameter("end", START.plusYears(1)).setParameter("id", id).executeUpdate();
        });
        assertSqlRejected("23514", "INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)"
                + " VALUES (" + id + ",'PENDING_ONBOARDING',DATE '2026-01-01','er01')");
        assertSqlRejected("23514", "INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)"
                + " VALUES (" + id + ",'TEMPORARILY_INACTIVE',DATE '2026-01-01','er01')");
        try (Connection connection = DriverManager.getConnection(URL, USER, "")) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("INSERT INTO employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username)"
                        + " VALUES (" + id + ",'ACTIVE',DATE '2026-01-01',9223372036854775807,'er01')");
                assertThatThrownBy(connection::commit).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("23503"));
            } finally {
                connection.rollback();
            }
        } catch (SQLException failure) {
            throw new AssertionError("The deferred source insert must succeed before COMMIT", failure);
        }
        factory.inTransaction(session -> assertThat(session.createQuery(
                "select p.effectiveTo from EmployeeStatusPeriod p where p.employee.id = :id", LocalDate.class)
                .setParameter("id", id).getSingleResult()).isEqualTo(START.plusYears(1)));
    }

    @Test
    void persistsHybridGrantTokenAndExecutesAccountRepositoryQueries() {
        Long memberId = factory.fromTransaction(session -> {
            Employee person = employee(session, code());
            UserAccount member = audited(new UserAccount());
            member.setUsername(person.getCompanyEmail());
            member.setEmployee(person);
            session.persist(member);
            Role role = audited(new Role());
            role.setCode(code());
            role.setName("ER01 supplemental role");
            role.setDefaultScope(DataScopeType.SELF);
            session.persist(role);
            Permission permission = session.createQuery("from Permission where code = 'employee.view_self'", Permission.class)
                    .getSingleResult();
            RolePermission link = audited(new RolePermission());
            link.setRole(role);
            link.setPermission(permission);
            session.persist(link);
            Permission customPermission = audited(new Permission());
            customPermission.setCode("er01.fixture");
            customPermission.setName("Synthetic permission");
            customPermission.setModule("er01");
            customPermission.setActive(true);
            session.persist(customPermission);
            ManagementLevelPermission levelGrant = audited(new ManagementLevelPermission());
            levelGrant.setManagementLevel(ManagementLevel.TEAM_MANAGER);
            levelGrant.setPermission(customPermission);
            levelGrant.setScope(DataScopeType.TEAM);
            session.persist(levelGrant);
            AccountRole grant = audited(new AccountRole());
            grant.setAccount(member);
            grant.setRole(role);
            grant.setGrantedBy(session.find(UserAccount.class, ownerId));
            grant.setValidFrom(TIME);
            grant.setValidTo(TIME.plusSeconds(3600));
            grant.setReason("Persistence fixture");
            session.persist(grant);
            AccountActionToken token = new AccountActionToken();
            token.setAccount(member);
            token.setPurpose(AccountActionToken.Purpose.ACTIVATION);
            token.setDigest(UUID.randomUUID().toString().replace("-", "").repeat(2));
            token.setEmailSnapshot(member.getUsername());
            token.setIssuedAt(TIME);
            token.setExpiresAt(TIME.plusSeconds(3600));
            session.persist(token);
            session.flush();
            JpaRepositoryFactory repositories = new JpaRepositoryFactory(session);
            UserAccountRepository accounts = repositories.getRepository(UserAccountRepository.class);
            assertThat(accounts.findByUsernameIgnoreCase(member.getUsername().toUpperCase())).contains(member);
            assertThat(accounts.findByEmployeeId(person.getId())).contains(member);
            assertThat(accounts.existsByAccountType(AccountType.SYSTEM_OWNER)).isTrue();
            assertThat(accounts.lockById(member.getId())).contains(member);
            assertThat(accounts.findByEmployeeIdForUpdate(person.getId())).contains(member);
            assertThat(accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow().getId()).isEqualTo(ownerId);
            assertThat(accounts.findAll((root, query, cb) -> cb.equal(root.get("id"), member.getId()),
                    Sort.by("username"))).containsExactly(member);
            assertThat(session.createQuery("from ManagementLevelPermission where managementLevel = :level",
                    ManagementLevelPermission.class).setParameter("level", ManagementLevel.EMPLOYEE).getResultList())
                    .isNotEmpty().allSatisfy(level -> assertThat(level.getScope()).isEqualTo(DataScopeType.SELF));
            assertThat(session.createQuery("select g.validFrom from AccountRole g where g.id = :id", Instant.class)
                    .setParameter("id", grant.getId()).getSingleResult()).isEqualTo(TIME);
            assertThat(session.createQuery("from RolePermission where role.id = :id", RolePermission.class)
                    .setParameter("id", role.getId()).getSingleResult().getPermission().getId()).isEqualTo(permission.getId());
            assertThat(session.find(ManagementLevelPermission.class, levelGrant.getId()).getScope()).isEqualTo(DataScopeType.TEAM);
            customPermission.setDescription("Updated synthetic metadata");
            token.setConsumedAt(TIME.plusSeconds(1));
            session.flush();
            return member.getId();
        });
        factory.inTransaction(session -> {
            assertThat(session.find(UserAccount.class, memberId).getAccountType()).isEqualTo(AccountType.MEMBER);
            assertThat(session.createQuery("from AccountActionToken where account.id = :id", AccountActionToken.class)
                    .setParameter("id", memberId).getSingleResult().getConsumedAt()).isEqualTo(TIME.plusSeconds(1));
        });
        assertSqlRejected("23514", "INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)"
                + " SELECT account_id,role_id,valid_from,account_id,'self grant' FROM account_roles WHERE account_id=" + memberId);
    }

    @Test
    void readsSettingsJsonAndPersistsAppendOnlyEmployeeAndAuditEvidence() {
        Long employeeId = factory.fromTransaction(session -> {
            Employee person = employee(session, code());
            session.persist(new EmployeeHistory(person, EmployeeHistory.Action.CREATED, "er01", TIME, "firstName", null, null));
            AuditLog audit = new AuditLog();
            audit.setActor(session.find(UserAccount.class, ownerId));
            audit.setActorUsername("er01");
            audit.setAction("ER01_FIXTURE");
            audit.setEntityType("Employee");
            audit.setEntityId(person.getId());
            audit.setOccurredAt(LocalDateTime.of(2025, 1, 1, 8, 0));
            audit.setCreatedAt(audit.getOccurredAt());
            audit.setCreatedBy("er01");
            audit.setAfterData(new AuditData(1, Map.of("name", "Synthetic fixture")));
            session.persist(audit);
            session.flush();
            return person.getId();
        });
        factory.inTransaction(session -> {
            AuditLog audit = session.createQuery("from AuditLog where entityId = :id and action = 'ER01_FIXTURE'", AuditLog.class)
                    .setParameter("id", employeeId).getSingleResult();
            assertThat(audit.getAfterData()).isEqualTo(new AuditData(1, Map.of("name", "Synthetic fixture")));
            assertThat(audit.getOccurredAt()).isEqualTo(LocalDateTime.of(2025, 1, 1, 8, 0));
            assertThat(session.createQuery("select h.occurredAt from EmployeeHistory h where h.employee.id = :id", Instant.class)
                    .setParameter("id", employeeId).getSingleResult()).isEqualTo(TIME);
            Long settingsId = ((Number) session.createNativeQuery("""
                    INSERT INTO organization_settings(singleton_key,revision,business_timezone,email_domain,
                        email_naming_rule,employee_code_format,effective_from,approved_by_id,approved_at)
                    VALUES (1,1,'Asia/Ho_Chi_Minh','peoplebase.test','{"format":"name"}',
                        '{"prefix":"ER"}',DATE '2025-01-01',:owner,TIMESTAMPTZ '2024-12-31 08:00:00Z') RETURNING id
                    """, Long.class).setParameter("owner", ownerId).getSingleResult()).longValue();
            OrganizationSettings settings = session.find(OrganizationSettings.class, settingsId);
            assertThat(settings.getEmailNamingRule()).containsEntry("format", "name");
            assertThat(settings.getEmployeeCodeFormat()).containsEntry("prefix", "ER");
            assertThat(settings.getApprovedAt()).isEqualTo(Instant.parse("2024-12-31T08:00:00Z"));
        });
        assertSqlRejected("23514", "UPDATE employee_history SET actor_username='changed' WHERE employee_id=" + employeeId);
        assertSqlRejected("23514", "DELETE FROM employee_history WHERE employee_id=" + employeeId);
        assertSqlRejected("23514", "UPDATE audit_logs SET action='changed' WHERE entity_id=" + employeeId);
        assertSqlRejected("23514", "DELETE FROM audit_logs WHERE entity_id=" + employeeId);
        assertThatThrownBy(() -> factory.inTransaction(session -> {
            AuditLog audit = session.createQuery("from AuditLog where entityId = :id and action = 'ER01_FIXTURE'", AuditLog.class)
                    .setParameter("id", employeeId).getSingleResult();
            session.remove(audit);
            session.flush();
        })).isInstanceOf(IllegalStateException.class).hasMessageContaining("Append-only");
    }

    @Test
    void rejectsCrossDepartmentTeamAndManagerPeriodOutsideMembership() {
        ManagerContext context = factory.fromTransaction(session -> {
            Department department = department(session);
            Department other = department(session);
            Team team = team(session, department);
            Position position = position(session);
            Employee person = employee(session, code());
            session.persist(assignment(person, department, team, position, ManagementLevel.TEAM_MANAGER,
                    START, START.plusYears(1)));
            return new ManagerContext(person.getId(), other.getId(), team.getId(), position.getId());
        });
        assertSqlRejected("23503", """
                INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,
                    management_level,effective_from,reason,provenance)
                VALUES (%d,%d,%d,%d,'TEAM_MANAGER',DATE '2026-01-01','fixture','ER01_TEST')
                """.formatted(context.employee(), context.otherDepartment(), context.team(), context.position()));
        assertSqlRejected("23503", """
                INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from,effective_to)
                VALUES (%d,%d,'TEAM_MANAGER',DATE '2025-01-01',DATE '2026-01-02')
                """.formatted(context.employee(), context.team()));
        factory.inTransaction(session -> {
            ManagerAssignment appointment = manager(session.find(Employee.class, context.employee()),
                    null, session.find(Team.class, context.team()), ManagementLevel.TEAM_MANAGER, START, START.plusYears(1));
            session.persist(appointment);
            session.flush();
        });
    }

    @Test
    void rejectsStaleOptimisticUpdateAndInvalidOrganizationReferences() {
        Long id = factory.fromTransaction(session -> employee(session, code()).getId());
        try (var first = factory.openSession(); var second = factory.openSession()) {
            var a = first.beginTransaction();
            var b = second.beginTransaction();
            Employee current = first.find(Employee.class, id);
            Employee stale = second.find(Employee.class, id);
            current.setPhone("0111111111");
            a.commit();
            stale.setPhone("0222222222");
            assertThatThrownBy(b::commit).isInstanceOf(jakarta.persistence.OptimisticLockException.class);
            if (b.isActive()) b.rollback();
        }
        factory.inTransaction(session -> assertThat(session.find(Employee.class, id).getPhone()).isEqualTo("0111111111"));
        assertSqlRejected("23503", "INSERT INTO teams(code,name,department_id) VALUES ('INVALID','Invalid',9223372036854775807)");
        assertSqlRejected("23514", "UPDATE employees SET status='INACTIVE' WHERE id=" + id);
    }

    @Test
    void rejectsOverlappingFutureAssignmentsAndAllowsAdjacentBoundary() {
        ManagerContext context = factory.fromTransaction(session -> {
            Department department = department(session);
            Team team = team(session, department);
            Position position = position(session);
            Employee person = employee(session, code());
            session.persist(assignment(person, department, team, position, ManagementLevel.EMPLOYEE,
                    LocalDate.of(2030, 1, 1), LocalDate.of(2031, 1, 1)));
            return new ManagerContext(person.getId(), department.getId(), team.getId(), position.getId());
        });
        assertSqlRejected("23P01", """
                INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,
                    management_level,effective_from,effective_to,reason,provenance)
                VALUES (%d,%d,%d,%d,'EMPLOYEE',DATE '2030-06-01',DATE '2032-01-01','overlap','ER10_TEST')
                """.formatted(context.employee(), context.otherDepartment(), context.team(), context.position()));
        factory.inTransaction(session -> session.persist(assignment(
                session.find(Employee.class, context.employee()),
                session.find(Department.class, context.otherDepartment()),
                session.find(Team.class, context.team()), session.find(Position.class, context.position()),
                ManagementLevel.EMPLOYEE, LocalDate.of(2031, 1, 1), LocalDate.of(2032, 1, 1))));
    }

    private static Employee employee(EntityManager em, String code) {
        Employee person = audited(new Employee());
        person.setEmployeeCode(code);
        person.setCompanyEmail(code.toLowerCase() + "@peoplebase.test");
        person.setFirstName("Synthetic");
        person.setLastName("Employee");
        person.setDateOfBirth(LocalDate.of(1990, 1, 1));
        person.setGender(Gender.OTHER);
        person.setPersonalEmail("fixture@personal.test");
        person.setPhone("0123456789");
        person.setAddress("Synthetic address");
        person.setCccdCiphertext(new byte[29]);
        person.setCccdFingerprint(UUID.randomUUID().toString().replace("-", "").repeat(2));
        person.setHireDate(START);
        person.setEmployeeType(em.createQuery("from EmployeeType where code = 'REGULAR'", EmployeeType.class).getSingleResult());
        em.persist(person);
        return person;
    }

    private record ManagerContext(long employee, long otherDepartment, long team, long position) {
    }

    private static Department department(EntityManager em) {
        Department value = audited(new Department());
        value.setCode(code());
        value.setName(value.getCode());
        em.persist(value);
        return value;
    }

    private static Position position(EntityManager em) {
        Position value = audited(new Position());
        value.setCode(code());
        value.setName(value.getCode());
        em.persist(value);
        return value;
    }

    private static Team team(EntityManager em, Department department) {
        Team value = audited(new Team());
        value.setDepartment(department);
        value.setCode(code());
        value.setName(value.getCode());
        value.setActive(true);
        em.persist(value);
        return value;
    }

    private static EmployeeAssignment assignment(Employee employee, Department department, Team team, Position position,
                                                 ManagementLevel level, LocalDate from, LocalDate to) {
        EmployeeAssignment value = audited(new EmployeeAssignment());
        value.setEmployee(employee);
        value.setDepartment(department);
        value.setTeam(team);
        value.setPosition(position);
        value.setManagementLevel(level);
        value.setEffectiveFrom(from);
        value.setEffectiveTo(to);
        value.setObservedAt(TIME);
        value.setProvenance("ER01_TEST");
        value.setReason("Synthetic fixture");
        return value;
    }

    private static ManagerAssignment manager(Employee employee, Department department, Team team,
                                              ManagementLevel level, LocalDate from, LocalDate to) {
        ManagerAssignment value = audited(new ManagerAssignment());
        value.setManager(employee);
        value.setDepartment(department);
        value.setTeam(team);
        value.setManagementLevel(level);
        value.setEffectiveFrom(from);
        value.setEffectiveTo(to);
        return value;
    }

    private static <T extends BaseEntity> T audited(T value) {
        value.setCreatedAt(LocalDateTime.of(2025, 1, 1, 8, 0));
        value.setUpdatedAt(value.getCreatedAt());
        value.setCreatedBy("er01");
        value.setUpdatedBy("er01");
        return value;
    }

    private static String code() {
        return "ER" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private static void assertSqlRejected(String state, String sql) {
        assertThatThrownBy(() -> {
            try (Connection connection = DriverManager.getConnection(URL, USER, "")) {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    statement.execute(sql);
                    connection.commit();
                } finally {
                    connection.rollback();
                }
            }
        }).isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo(state));
    }
}
