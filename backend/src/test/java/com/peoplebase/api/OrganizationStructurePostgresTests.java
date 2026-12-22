package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtTokenService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.organization.dto.*;
import com.peoplebase.api.organization.service.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Opt-in, committed PostgreSQL fixture only. Never points at Native or Docker Development. */
@SpringBootTest(classes=OrganizationStructurePostgresTests.OrganizationFixtureApplication.class,
  webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
    "server.address=127.0.0.1", "server.port=18085", "spring.datasource.url=${org01.test.pg}",
    "spring.datasource.username=base01_test", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.postgresql.Driver", "spring.flyway.enabled=true", "spring.flyway.target=20",
    "spring.flyway.locations=filesystem:${org01.migrations}",
    "spring.jpa.hibernate.ddl-auto=validate", "app.bootstrap.admin.username=", "app.bootstrap.admin.password=",
    "app.cors.allowed-origins=http://127.0.0.1:5175", "APP_EMPLOYEE_PII_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@ActiveProfiles("test")
@EnabledIfSystemProperty(named="org01.test.pg", matches="jdbc:postgresql://127\\.0\\.0\\.1:55443/peoplebase_org01_acceptance_[a-f0-9]+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Tag("acceptance")
class OrganizationStructurePostgresTests {
    /** Production Organization/Auth/Employee services and security, with only their managed entity graph.
     * The unrelated Attendance source currently requires post-V20 schema. No relevant service is mocked.
     */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
    @org.springframework.boot.autoconfigure.EnableAutoConfiguration(exclude=org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration.class)
    @org.springframework.context.annotation.ComponentScan(basePackages={"com.peoplebase.api.organization", "com.peoplebase.api.auth",
      "com.peoplebase.api.employee", "com.peoplebase.api.audit", "com.peoplebase.api.common", "com.peoplebase.api.config"},
      excludeFilters={@org.springframework.context.annotation.ComponentScan.Filter(type=org.springframework.context.annotation.FilterType.ASSIGNABLE_TYPE,
        classes=com.peoplebase.api.config.PersistenceConfiguration.class),
        @org.springframework.context.annotation.ComponentScan.Filter(type=org.springframework.context.annotation.FilterType.REGEX,pattern=".*Tests.*")})
    @org.springframework.data.jpa.repository.config.EnableJpaRepositories(basePackages={"com.peoplebase.api.organization.repository", "com.peoplebase.api.auth.repository", "com.peoplebase.api.employee.repository"})
    static class OrganizationFixtureApplication {
        @org.springframework.context.annotation.Bean
        org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes organizationManagedTypes() {
            return org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes.of(java.util.stream.Stream.of(
              com.peoplebase.api.organization.entity.Department.class,com.peoplebase.api.organization.entity.Team.class,
              com.peoplebase.api.organization.entity.Position.class,com.peoplebase.api.organization.entity.EmployeeAssignment.class,
              com.peoplebase.api.organization.entity.ManagerAssignment.class,com.peoplebase.api.organization.entity.OrganizationSettings.class,
              com.peoplebase.api.employee.entity.Employee.class,com.peoplebase.api.employee.entity.EmployeeType.class,
              com.peoplebase.api.employee.entity.EmployeeStatusPeriod.class,com.peoplebase.api.employee.entity.EmployeeHistory.class,
              com.peoplebase.api.auth.entity.UserAccount.class,com.peoplebase.api.auth.entity.Role.class,com.peoplebase.api.auth.entity.Permission.class,
              com.peoplebase.api.auth.entity.AccountRole.class,com.peoplebase.api.auth.entity.RolePermission.class,
              com.peoplebase.api.auth.entity.ManagementLevelPermission.class,com.peoplebase.api.auth.entity.AccountActionToken.class,
              com.peoplebase.api.audit.entity.AuditLog.class).map(Class::getName).toArray(String[]::new));
        }
    }
    static final String OWNER="org01-fixture-owner", PASSWORD="Org01FixtureOnly!";
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountService accounts;
    @Autowired DepartmentService departments;
    @Autowired PositionService positions;
    @Autowired EmployeeAssignmentService assignments;
    @Autowired OrganizationStructureService structure;
    @Autowired OrganizationLifecycleService lifecycle;
    @Autowired AuthorizationService authorization;
    @Autowired UserAccountRepository accountRepository;
    @Autowired JwtTokenService tokens;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired Flyway flyway;
    final ObjectMapper json=new ObjectMapper();
    final HttpClient http=HttpClient.newHttpClient();
    long ownerId, engineering, hrDepartment, engineeringTeam, hrTeam, position;
    Person hr, hrManager, ceo, member;
    record Person(long employee, long account, String username) {}
    String policy;

    String policy() {
        return jdbc.queryForObject("SELECT jsonb_build_object('permissions',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM permissions t),'roles',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM roles t),'roleLinks',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM role_permissions t),'levelLinks',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM management_level_permissions t))::text",String.class);
    }
    @BeforeAll void fixture() {
        assertThat(jdbc.queryForObject("SELECT system_identifier::text FROM pg_control_system()",String.class)).isEqualTo("7718115533448976248");
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).startsWith("peoplebase_org01_acceptance_");
        assertThat(flyway.info().applied()).hasSize(20); flyway.validate();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_accounts",Integer.class)).isZero();
        policy=policy(); accounts.createBootstrapOwner(OWNER,PASSWORD); ownerId=authorization.access(OWNER).accountId();
        engineering=departments.create(new DepartmentCreateRequest("ENG","Engineering","Product engineering"),OWNER).id();
        hrDepartment=departments.create(new DepartmentCreateRequest("HR","Human Resources","People operations"),OWNER).id();
        jdbc.update("UPDATE departments SET is_hr_department=true WHERE id=?",hrDepartment);
        engineeringTeam=jdbc.queryForObject("INSERT INTO teams(code,name,department_id,description) VALUES ('PLATFORM','Platform',?,'Shared platform') RETURNING id",Long.class,engineering);
        hrTeam=jdbc.queryForObject("INSERT INTO teams(code,name,department_id) VALUES ('PEOPLE','People Operations',?) RETURNING id",Long.class,hrDepartment);
        position=positions.create(new PositionCreateRequest("ENGINEER","Engineer","Engineering role","Build and maintain services"),OWNER).id();
        member=person("Member","EMPLOYEE",engineering,engineeringTeam);
        hr=person("HR Specialist","EMPLOYEE",hrDepartment,hrTeam);
        hrManager=person("HR Manager","DEPARTMENT_MANAGER",hrDepartment,hrTeam);
        ceo=person("CEO","CEO",null,null);
        jdbc.update("INSERT INTO manager_assignments(manager_id,department_id,management_level,effective_from) VALUES (?,?,'DEPARTMENT_MANAGER',DATE '2020-01-01')",hrManager.employee(),hrDepartment);
        grant(hr,"HR_SPECIALIST",null); grant(hrManager,"HR_MANAGER",jdbc.queryForObject("SELECT id FROM manager_assignments WHERE manager_id=?",Long.class,hrManager.employee()));
    }
    Person person(String name,String level,Long department,Long team) {
        return new TransactionTemplate(transactions).execute(tx->{
            String tag=UUID.randomUUID().toString().replace("-", ""), code="ORG_"+tag.substring(0,20).toUpperCase(Locale.ROOT), username=name.toLowerCase(Locale.ROOT).replace(' ','-')+"@org01.test";
            long employee=jdbc.queryForObject("""
                INSERT INTO employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
                  cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
                VALUES (?,?,'Fixture',?,DATE '1990-01-01','OTHER','fixture@org01.test','123','Synthetic fixture',decode(repeat('ab',29),'hex'),?,
                  (SELECT id FROM employee_types WHERE code='REGULAR'),DATE '2020-01-01',DATE '2020-01-01','ACTIVE') RETURNING id
                """,Long.class,code,username,name,tag.repeat(2));
            jdbc.update("INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance) VALUES (?,?,?,?,DATE '2020-01-01',?,'ORG01 isolated fixture','ORG01_TEST')",employee,department,team,position,level);
            jdbc.update("INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username) VALUES (?,'ACTIVE',DATE '2020-01-01','org01-fixture')",employee);
            long account=jdbc.queryForObject("INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at) VALUES (?,?,'MEMBER','ACTIVE',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP) RETURNING id",Long.class,username,employee,passwords.encode(PASSWORD));
            return new Person(employee,account,username);
        });
    }
    void grant(Person person,String role,Long appointment) {
        jdbc.update("INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason,hr_appointment_id) SELECT ?,id,CURRENT_TIMESTAMP-INTERVAL '1 day',?,'ORG01 fixture approved role',? FROM roles WHERE code=?",person.account(),ownerId,appointment,role);
    }
    String bearer(String username) {return tokens.issue(accountRepository.findByUsernameIgnoreCase(username).orElseThrow()).value();}
    HttpResponse<String> request(String method,String path,Object body,String actor,String revision)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:18085"+path)).header("Content-Type","application/json");
        if(actor!=null)builder.header("Authorization","Bearer "+bearer(actor));
        if(revision!=null)builder.header("If-Match","\""+revision+"\"");
        return http.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
    }

    @Test @Order(1) void realHttpCrudRevisionValidationAndAtomicAudit()throws Exception {
        var created=request("POST","/api/departments",Map.of("code","CATALOG","name","Catalog Department"),OWNER,null);
        assertThat(created.statusCode()).isEqualTo(201);var data=json.readTree(created.body());long id=data.path("id").asLong();String revision=data.path("revision").asText();
        var update=Map.of("code","CATALOG","name","Catalog Department Updated");
        for(String invalid:Arrays.asList(null,"*","not-a-revision")) {
            assertThat(request("PUT","/api/organization/departments/"+id,update,OWNER,invalid).statusCode()).isEqualTo(400);
        }
        assertThat(request("PUT","/api/organization/departments/"+id,update,OWNER,revision).statusCode()).isEqualTo(200);
        long audit=jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_type='Department' AND entity_id=?",Long.class,id);
        assertThat(audit).isEqualTo(2);
        assertThat(request("PUT","/api/organization/departments/"+id,Map.of("code","CATALOG","name","Stale"),OWNER,revision).statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT name FROM departments WHERE id=?",String.class,id)).isEqualTo("Catalog Department Updated");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_type='Department' AND entity_id=?",Long.class,id)).isEqualTo(audit);
        assertThat(request("POST","/api/positions",Map.of("code","BAD SPACE","name","Invalid"),OWNER,null).statusCode()).isEqualTo(400);
        assertThat(request("POST","/api/departments",Map.of("code","catalog","name","Unique"),OWNER,null).statusCode()).isEqualTo(409);
        var p=positions.getById(position,OWNER);
        assertThat(request("PUT","/api/organization/positions/"+position,Map.of("code",p.code(),"name",p.name()),OWNER,null).statusCode()).isEqualTo(400);
        assertThat(request("PUT","/api/organization/positions/"+position,Map.of("code",p.code(),"name",p.name(),"responsibilities","Build reliable services"),OWNER,p.revision()).statusCode()).isEqualTo(200);
        assertThat(request("PUT","/api/organization/positions/"+position,Map.of("code",p.code(),"name","Stale Position"),OWNER,p.revision()).statusCode()).isEqualTo(409);
        assertThat(request("GET","/api/organization/departments",null,null,null).statusCode()).isEqualTo(401);
        assertThat(request("DELETE","/api/departments/"+id,null,OWNER,null).statusCode()).isIn(401,405);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM departments WHERE id=?",Integer.class,id)).isEqualTo(1);
    }
    @Test @Order(2) void approvedRolesAndProtectedEmployeeDataAreIndependent()throws Exception {
        var ceoView=structure.department(hrDepartment,ceo.username());
        assertThat(ceoView.employeeCount()).isEqualTo(1L);
        assertThat(ceoView.employees()).extracting(e->e.id()).doesNotContain(hrManager.employee());
        assertThat(ceoView.manager().state()).isEqualTo("NOT_AUTHORIZED");
        var hrView=structure.department(hrDepartment,hr.username());
        assertThat(hrView.department().canUpdate()).isFalse();
        assertThat(hrView.employees()).extracting(e->e.id()).doesNotContain(hrManager.employee());
        assertThat(hrView.manager().employeeId()).isNull();
        assertThat(structure.department(hrDepartment,OWNER).manager().employeeId()).isEqualTo(hrManager.employee());
        for(String path:List.of("/api/departments","/api/positions")) {
            assertThat(request("POST",path,Map.of("code","DENIED","name","Denied"),hr.username(),null).statusCode()).isEqualTo(403);
            assertThat(request("POST",path,Map.of("code","DENIED","name","Denied"),ceo.username(),null).statusCode()).isEqualTo(403);
        }
        var departmentRevision=departments.getById(engineering,OWNER).revision();
        var positionRevision=positions.getById(position,OWNER).revision();
        for(String actor:List.of(hr.username(),ceo.username())) {
            assertThat(request("PUT","/api/organization/departments/"+engineering,Map.of("code","ENG","name","Denied"),actor,departmentRevision).statusCode()).isEqualTo(403);
            assertThat(request("PUT","/api/organization/positions/"+position,Map.of("code","ENGINEER","name","Denied"),actor,positionRevision).statusCode()).isEqualTo(403);
        }
        assertThat(request("GET","/api/organization/departments",null,member.username(),null).statusCode()).isEqualTo(403);
        assertThat(structure.department(engineering,hrManager.username()).department().canUpdate()).isTrue();
        var hrCreated=request("POST","/api/departments",Map.of("code","HR_WRITE","name","HR Managed Department"),hrManager.username(),null);
        assertThat(hrCreated.statusCode()).isEqualTo(201);
        var saved=json.readTree(hrCreated.body());
        assertThat(request("PUT","/api/organization/departments/"+saved.path("id").asLong(),Map.of("code","HR_WRITE","name","HR Updated Department"),hrManager.username(),saved.path("revision").asText()).statusCode()).isEqualTo(200);
        assertThat(request("POST","/api/positions",Map.of("code","HR_POSITION","name","HR Managed Position"),hrManager.username(),null).statusCode()).isEqualTo(201);
        assertThat(request("GET","/api/organization/departments/"+engineering+"/teams/"+hrTeam,null,OWNER,null).statusCode()).isEqualTo(404);
        long teamCount=jdbc.queryForObject("SELECT count(*) FROM teams",Long.class);
        assertThat(request("POST","/api/organization/departments/"+engineering+"/teams",Map.of("name","Unapproved"),OWNER,null).statusCode()).isIn(401,404,405);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams",Long.class)).isEqualTo(teamCount);
        assertThat(policy()).isEqualTo(policy);
    }
    @Test @Order(2) void employeeDirectoryUnitFiltersKeepScopeAndParentRelationships()throws Exception {
        var selected=request("GET","/api/employees?departmentId="+engineering+"&teamId="+engineeringTeam,null,OWNER,null);
        assertThat(selected.statusCode()).isEqualTo(200);
        var page=json.readTree(selected.body());assertThat(page.path("total").asLong()).isEqualTo(1);
        assertThat(page.path("items").get(0).path("id").asLong()).isEqualTo(member.employee());
        assertThat(page.path("items").get(0).path("teamId").asLong()).isEqualTo(engineeringTeam);
        var mismatch=request("GET","/api/employees?departmentId="+engineering+"&teamId="+hrTeam,null,OWNER,null);
        assertThat(mismatch.statusCode()).isEqualTo(200);assertThat(json.readTree(mismatch.body()).path("total").asLong()).isZero();
        for(String actor:List.of(hr.username(),ceo.username())) {
            var filtered=request("GET","/api/employees?teamId="+hrTeam,null,actor,null);
            assertThat(filtered.statusCode()).isEqualTo(200);var visible=json.readTree(filtered.body());
            assertThat(visible.path("total").asLong()).isEqualTo(1);
            assertThat(visible.path("items").get(0).path("id").asLong()).isEqualTo(hr.employee());
        }
        assertThat(request("GET","/api/employees?teamId="+engineeringTeam,null,member.username(),null).statusCode()).isEqualTo(403);
        assertThat(policy()).isEqualTo(policy);
    }
    DepartmentResponse deactivateDepartment(long id) {
        var current=departments.getById(id,OWNER);
        lifecycle.deactivate(com.peoplebase.api.organization.dto.OrganizationCommands.Kind.DEPARTMENT,id,null,
            new com.peoplebase.api.organization.dto.OrganizationCommands.Deactivate("Owner-approved fixture deactivation",true),OWNER,"\""+current.revision()+"\"");
        return departments.getById(id,OWNER);
    }
    @Test @Order(3) void deactivationChecksCurrentAndFutureDependenciesWithoutCascade() {
        assertThatThrownBy(()->deactivateDepartment(engineering)).hasMessageContaining("active teams");
        var empty=departments.create(new DepartmentCreateRequest("EMPTY","Vacant Department",null),OWNER);
        assertThat(deactivateDepartment(empty.id()).active()).isFalse();
        var future=departments.create(new DepartmentCreateRequest("FUTURE","Future Department",null),OWNER);
        long team=jdbc.queryForObject("INSERT INTO teams(code,name,department_id,active) VALUES ('FUTURE','Future Team',?,false) RETURNING id",Long.class,future.id());
        jdbc.update("UPDATE employee_assignments SET effective_to=CURRENT_DATE+1 WHERE employee_id=?",member.employee());
        jdbc.update("INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance) VALUES (?,?,?,?,CURRENT_DATE+1,'EMPLOYEE','Future fixture','ORG01_TEST')",member.employee(),future.id(),team,position);
        assertThatThrownBy(()->deactivateDepartment(future.id())).hasMessageContaining("current/future");
        assertThat(departments.getById(future.id(),OWNER).active()).isTrue();
        assertThat(structure.department(future.id(),OWNER).employees()).isEmpty();
        assertThat(structure.department(engineering,OWNER).employees()).extracting(e->e.id()).contains(member.employee());
        assertThat(structure.department(engineering,OWNER).manager().state()).isEqualTo("UNASSIGNED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organization_settings",Integer.class)).isZero();
    }
    @Test @Order(4) void concurrentSameRevisionAllowsExactlyOneCommitAndOneAudit()throws Exception {
        var d=departments.create(new DepartmentCreateRequest("RACE","Concurrent Department",null),OWNER);
        var executor=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            List<Future<Boolean>> attempts=new ArrayList<>();
            for(int i=0;i<2;i++){final int tag=i;attempts.add(executor.submit(()->{start.await();try{
                departments.update(d.id(),new DepartmentUpdateRequest(d.code(),"Concurrent "+tag,null),OWNER,d.revision());return true;
            }catch(com.peoplebase.api.common.exception.ConflictException expected){return false;}}));}
            start.countDown();int successes=0;for(var result:attempts)if(result.get(10,TimeUnit.SECONDS))successes++;
            assertThat(successes).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_type='Department' AND entity_id=?",Integer.class,d.id())).isEqualTo(2);
        } finally {executor.shutdownNow();}
    }
    @Test @Order(5) void schemaRelationshipsAndHalfOpenWindowsStayEnforced() {
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(tx->{
            jdbc.update("INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance) VALUES (?,?,?,?,CURRENT_DATE+5,'EMPLOYEE','Mismatch fixture','ORG01_TEST')",member.employee(),engineering,hrTeam,position);return null;
        })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_assignments WHERE employee_id=? AND effective_from=CURRENT_DATE+5",Integer.class,member.employee())).isZero();
        assertThat(policy()).isEqualTo(policy);assertThat(flyway.info().applied()).hasSize(20);
    }
    @Test @Order(5) void organizationScopeCannotBorrowBroaderEmployeeScope() {
        var scopedAuthorization=org.mockito.Mockito.mock(AuthorizationService.class);
        var scopedDepartments=org.mockito.Mockito.mock(DepartmentService.class);
        var access=new AuthorizationService.Access(member.account(),member.employee(),false,LocalDate.now(),
            com.peoplebase.api.organization.enums.ManagementLevel.TEAM_MANAGER,engineeringTeam,null,engineering,List.of(),List.of(
              new AuthorizationService.Grant("organization.view",com.peoplebase.api.auth.enums.DataScopeType.TEAM,"Unit read source"),
              new AuthorizationService.Grant("employee.view",com.peoplebase.api.auth.enums.DataScopeType.ORGANIZATION,"Independent employee read source")));
        org.mockito.Mockito.when(scopedAuthorization.access("scoped")).thenReturn(access);
        org.mockito.Mockito.when(scopedDepartments.getAll(null,"scoped")).thenReturn(departments.getAll(null,OWNER));
        var scoped=new OrganizationStructureService(scopedAuthorization,scopedDepartments,assignments,entityManager);
        new TransactionTemplate(transactions).execute(tx->{
            assertThat(scoped.directory("scoped")).extracting(entry->entry.department().id()).containsExactly(engineering);
            assertThatThrownBy(()->scoped.department(hrDepartment,"scoped")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            return null;
        });
        assertThat(policy()).isEqualTo(policy);
    }
    @Test @Order(6) void liveBrowserWithActualHttpBackendAndPostgres()throws Exception {
        String script=System.getProperty("org01.browser.script");
        Assumptions.assumeTrue(script!=null,"Set org01.browser.script to run installed Chrome/CDP acceptance");
        Path evidence=Path.of(System.getProperty("org01.evidence.dir"));Files.createDirectories(evidence);
        var command=new ProcessBuilder("node",script);command.environment().put("ORG01_ENGINEERING",Long.toString(engineering));
        command.environment().put("ORG01_TEAM",Long.toString(engineeringTeam));command.environment().put("ORG01_POSITION",Long.toString(position));
        command.redirectErrorStream(true).redirectOutput(evidence.resolve("browser.log").toFile());
        var process=command.start();assertThat(process.waitFor(150,TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).isZero();
        assertThat(policy()).isEqualTo(policy);
    }
}
