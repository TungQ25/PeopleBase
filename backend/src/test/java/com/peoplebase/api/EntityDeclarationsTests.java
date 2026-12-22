package com.peoplebase.api;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.common.entity.VersionedEntity;
import com.peoplebase.api.common.snapshot.Snapshots.RoutingSnapshot;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.entity.EmployeeType;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.leave.entity.LeaveRequest;
import com.peoplebase.api.leave.repository.LeaveRequestRepository;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ResourceLoader;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypesScanner;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapping checks only; no new workflow, payroll or authorization service is exercised. */
@SpringBootTest(classes = {PeoplebaseApiApplication.class, EntityDeclarationsTests.class}, properties = {
        "spring.datasource.url=${declarations.test.url:jdbc:h2:mem:entity-declarations;MODE=PostgreSQL;DB_CLOSE_DELAY=-1}",
        "spring.datasource.username=${declarations.test.username:sa}",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=${declarations.test.driver:org.h2.Driver}",
        "spring.jpa.hibernate.ddl-auto=${declarations.test.ddl:create-drop}",
        "spring.flyway.enabled=${declarations.test.flyway:false}",
        "spring.flyway.target=5",
        "spring.docker.compose.enabled=false",
        "spring.jpa.show-sql=false",
        "app.security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.org.hibernate.SQL=WARN",
        "app.bootstrap.admin.username=",
        "app.bootstrap.admin.password="
})
@Import(EntityDeclarationsTests.AllSourceDeclarations.class)
@Transactional
class EntityDeclarationsTests {
    @TestConfiguration(proxyBeanMethods = false)
    static class AllSourceDeclarations {
        @Bean @Primary
        PersistenceManagedTypes allSourceManagedTypes(ResourceLoader loader) {
            return new PersistenceManagedTypesScanner(loader).scan("com.peoplebase.api");
        }
    }
    @Autowired EntityManager em;
    @Autowired UserAccountRepository accounts;
    @Autowired LeaveRequestRepository leaves;

    @Test
    void discoversEmployeeAndPayrollEntities() {
        var entities = em.getMetamodel().getEntities();
        assertThat(entities).hasSize(81);
        assertThat(entities.stream().filter(e -> e.getJavaType().getPackageName()
                .equals("com.peoplebase.api.payroll.entity"))).hasSize(10);
        assertThat(entities).allSatisfy(e -> assertThat(e.hasSingleIdAttribute()).isTrue());
    }

    @Test
    void associationsAreLazyAndDoNotCascadeHistoricalDeletion() {
        for (var entity : em.getMetamodel().getEntities()) {
            for (Class<?> type = entity.getJavaType(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    var many = field.getAnnotation(ManyToOne.class);
                    var one = field.getAnnotation(OneToOne.class);
                    var children = field.getAnnotation(OneToMany.class);
                    if (many != null) {
                        assertThat(many.fetch()).as(field.toString()).isEqualTo(FetchType.LAZY);
                        assertThat(many.cascade()).doesNotContain(CascadeType.REMOVE, CascadeType.ALL);
                    }
                    if (one != null) {
                        assertThat(one.fetch()).as(field.toString()).isEqualTo(FetchType.LAZY);
                        assertThat(one.cascade()).doesNotContain(CascadeType.REMOVE, CascadeType.ALL);
                        assertThat(one.orphanRemoval()).isFalse();
                    }
                    if (children != null) {
                        assertThat(children.fetch()).as(field.toString()).isEqualTo(FetchType.LAZY);
                        assertThat(children.cascade()).doesNotContain(CascadeType.REMOVE, CascadeType.ALL);
                        assertThat(children.orphanRemoval()).isFalse();
                    }
                }
            }
        }
        assertThat(VersionedEntity.class.getDeclaredFields())
                .anySatisfy(f -> assertThat(f.getAnnotation(Version.class)).isNotNull());
    }

    @Test
    void draftLeaveAndVersionedJsonRoundTripWithoutInventingRequiredSubmitData() {
        Department department = new Department();
        department.setCode("DECL"); department.setName("Declaration fixture"); em.persist(department);
        Position position = new Position();
        position.setCode("DECL"); position.setName("Declaration fixture"); em.persist(position);
        Employee employee = new Employee();
        employee.setEmployeeCode("DECL"); employee.setFirstName("Fixture"); employee.setLastName("Person");
        employee.setHireDate(LocalDate.of(2026, 1, 1));
        employee.setCompanyEmail("fixture@peoplebase.test"); employee.setPersonalEmail("fixture@personal.test");
        employee.setPhone("123456"); employee.setAddress("Fixture address"); employee.setGender(Gender.OTHER);
        employee.setDateOfBirth(LocalDate.of(1990, 1, 1)); employee.setCccdCiphertext(new byte[29]);
        employee.setCccdFingerprint("a".repeat(64));
        em.createNativeQuery("""
                INSERT INTO employee_types(id,code,name,active,auto_create_account,created_at,updated_at,version)
                VALUES (92,'DECL','Fixture type',true,false,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
                """).executeUpdate();
        employee.setEmployeeType(em.getReference(EmployeeType.class, 92L)); em.persist(employee);
        // A draft needs an existing requesting account, without implying submission.
        UserAccount requester = new UserAccount();
        requester.setUsername("decl.requester@peoplebase.test");
        requester.setAccountType(AccountType.MEMBER); requester.setEmployee(employee);
        requester.setStatus(AccountStatus.PENDING_ACTIVATION); em.persist(requester);
        WorkflowRequest workflow = new WorkflowRequest();
        workflow.setRequestCode("DECL-DRAFT"); workflow.setTargetEmployee(employee);
        workflow.setRequester(requester);
        workflow.setRequestType(WorkflowRequestType.LEAVE); workflow.setStatus(WorkflowRequestStatus.DRAFT);
        workflow.setRoutingSnapshot(new RoutingSnapshot(1, List.of(), false, null, null, null, null, null));
        em.persist(workflow);
        var type = new com.peoplebase.api.leave.entity.LeaveType();
        type.setCode("UNPAID_LEAVE"); type.setName("Unpaid leave fixture");
        type.setStatus(com.peoplebase.api.leave.entity.LeaveType.Status.ACTIVE); em.persist(type);
        LeaveRequest leave = new LeaveRequest(); leave.setId(workflow.getId());
        leave.setEmployeeId(employee.getId()); leave.setLeaveTypeCode(type.getCode()); em.persist(leave);
        em.flush();
        Long leaveId = leave.getId(); Long employeeId = employee.getId(); em.clear();
        LeaveRequest loaded = em.find(LeaveRequest.class, leaveId);
        assertThat(loaded.getRegistrationSettingsId()).isNull();
        assertThat(loaded.getLeaveTypeCode()).isEqualTo("UNPAID_LEAVE");
        assertThat(loaded.getWorkflowRequest().getRoutingSnapshot().schemaVersion()).isEqualTo(1);
        assertThat(loaded.getWorkflowRequest().getRequester().getId()).isEqualTo(requester.getId());
        assertThat(loaded.getWorkflowRequest().getStatus()).isEqualTo(WorkflowRequestStatus.DRAFT);
        assertThat(loaded.getWorkflowRequest().getSubmittedAt()).isNull();
        assertThat(loaded.getWorkflowRequest().getCurrentStepNo()).isNull();
        assertThat(loaded.getWorkflowRequest().getDecidedAt()).isNull();
        assertThat(loaded.getWorkflowRequest().getApplicationKey()).isNull();
        assertThat(loaded.getWorkflowRequest().getEffectiveDate()).isNull();
        assertThat(loaded.getEmployeeId()).isEqualTo(employeeId);
        assertThat(leaves.findByRequesterIdOrderByCreatedAtDesc(requester.getId())).hasSize(1);
        assertThat(leaves.findByTargetEmployeeIdOrderByCreatedAtDesc(employeeId)).hasSize(1);
    }

    @Test
    void systemOwnerIsAnIndependentAccountType() {
        UserAccount account = new UserAccount();
        account.setUsername("declaration-fixture");
        account.setAccountType(AccountType.SYSTEM_OWNER);
        account.setStatus(AccountStatus.ACTIVE);
        em.persist(account); em.flush(); em.clear();
        UserAccount loaded = accounts.findByUsernameIgnoreCase("DECLARATION-FIXTURE").orElseThrow();
        assertThat(loaded.getAccountType()).isEqualTo(AccountType.SYSTEM_OWNER);
        assertThat(loaded.getEmployee()).isNull();
        assertThat(accounts.existsByAccountType(AccountType.SYSTEM_OWNER)).isTrue();
    }
}
