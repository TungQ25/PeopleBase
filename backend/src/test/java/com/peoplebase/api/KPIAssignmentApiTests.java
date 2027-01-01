package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPIAssignmentApiTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate sql; @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts; @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_assignment",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);
        r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");
        r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();
        r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    String owner(){return new JwtTokenService(jwt).issue(accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow()).value();}
    String member(long id){return new JwtTokenService(jwt).issue(accounts.findById(id).orElseThrow()).value();}
    int write(String path,Object body,String token)throws Exception {
        return mvc.perform(post("/api/kpi-assignments"+path).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();
    }
    JsonNode read(String path,String token)throws Exception {var r=mvc.perform(get("/api/kpi-assignments"+path).header("Authorization","Bearer "+token)).andReturn().getResponse();assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    long cycle(int offset){return sql.queryForObject("insert into performance_cycles(code,start_date,status,scoring_policy_id,rating_policy_id,created_by_id,assignment_deadline,progress_cutoff,review_deadline) values(?,?,'OPEN',1,1,?,now()+interval '5 years',now()+interval '6 years',now()+interval '7 years') returning id",Long.class,UUID.randomUUID().toString(),LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(offset),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    long definition(){return sql.queryForObject("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) values(?,1,'Quality','COUNT','HIGHER_IS_BETTER','LATEST_VALUE','NONE',?) returning id",Long.class,"TEST_"+UUID.randomUUID(),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    void grant(long role,String... permissions){for(String permission:permissions)sql.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=? on conflict do nothing",role,permission);}
    Map<String,Object> draft(long c,long d,String weight,LocalDate date){return new LinkedHashMap<>(Map.of("employeeId",102,"cycleId",c,"definitionId",d,"targetValue","100.1234567890123456789","weightPct",weight,"effectiveDate",date.toString(),"reason","Approved assignment"));}
    long create(long c,long d,String weight,LocalDate date)throws Exception {return createFor(102,c,d,weight,date);}
    long createFor(long target,long c,long d,String weight,LocalDate date)throws Exception {var body=draft(c,d,weight,date);body.put("employeeId",target);assertThat(write("",body,owner())).isEqualTo(204);return sql.queryForObject("select id from employee_kpi_assignments where cycle_id=? and kpi_code=(select code from kpi_definitions where id=?)",Long.class,c,d);}
    void reviewer(){grant(101,"kpi.review");}
    void activate(long id)throws Exception {assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Activate"),owner())).isEqualTo(204);}
    Map<String,Object> progress(long id)throws Exception {var h=read("/"+id,owner());return new LinkedHashMap<>(Map.of("assignmentRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"reportedActual","9007199254740993.123456789","observedAt",Instant.now().minusSeconds(2).truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString(),"note","Reported only","idempotencyKey",UUID.randomUUID().toString()));}
    Map<String,Object> revision(long id,long d,String weight,LocalDate date)throws Exception {var h=read("/"+id,owner());return new LinkedHashMap<>(Map.of("expectedRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"definitionId",d,"targetValue","200","weightPct",weight,"effectiveDate",date.toString(),"reason","Explicit revision"));}

    @Test @Transactional void fourPermissionsNoDefaultGrants(){
        String q="('kpi.progress_self','kpi.progress_for_others','kpi.view_protected','kpi.update_protected')";
        assertThat(sql.queryForObject("select count(*) from permissions where active and code in "+q,Integer.class)).isEqualTo(4);
        for(String table:List.of("role_permissions","management_level_permissions"))assertThat(sql.queryForObject("select count(*) from "+table+" r join permissions p on p.id=r.permission_id where p.code in "+q,Integer.class)).isZero();
    }
    @Test @Transactional void exactRevisionAndDecimalsRetainedAndUnderweightActivationAllowed()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"40",LocalDate.now(ZONE));activate(id);var h=read("/"+id,owner());
        assertThat(h.get("revision").get("definition_id").asLong()).isEqualTo(d);assertThat(h.get("revision").get("target_value").asText()).isEqualTo("100.1234567890123456789");assertThat(h.get("activeWeightTotal").asText()).isEqualTo("40");
        assertThat(sql.queryForObject("select count(*) from performance_review_versions",Integer.class)).isZero();
    }
    @Test @Transactional void plannedWeightsCannotExceed100AndNoNormalization()throws Exception {
        long c=cycle(0);create(c,definition(),"60",LocalDate.now(ZONE));long d=definition();assertThat(write("",draft(c,d,"40.0000000001",LocalDate.now(ZONE)),owner())).isEqualTo(409);create(c,d,"40",LocalDate.now(ZONE));
        assertThat(sql.queryForObject("select sum(r.weight_pct) from kpi_assignment_revisions r join employee_kpi_assignments a on a.id=r.assignment_id where a.cycle_id=?",java.math.BigDecimal.class,c)).isEqualByComparingTo("100");
    }
    @Test @Transactional void revisionAppendOnlyAndStaleVersionRejected()throws Exception {
        long c=cycle(0),d=definition(),id=create(c,d,"30",LocalDate.now(ZONE));var body=revision(id,d,"35",LocalDate.now(ZONE));assertThat(write("/"+id+"/revisions",body,owner())).isEqualTo(204);assertThat(write("/"+id+"/revisions",body,owner())).isEqualTo(409);
        var h=read("/"+id,owner());assertThat(h.get("revisions").size()).isEqualTo(2);assertThat(h.get("revisions").get(0).get("weight_pct").asText()).isEqualTo("30");
        assertThat(read("/"+id+"/history",owner()).get(1).get("before_data").asText()).contains("target_value","100.1234567890123456789");
    }
    @Test @Transactional void missingReviewerBlocksActivationAndCannotBorrowAssignmentPermission()throws Exception {
        long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Missing manager permission"),owner())).isEqualTo(409);
        grant(102,"kpi.assign");assertThat(write("/"+id+"/progress",progress(id),member(103))).isEqualTo(403);
        assertThat(write("/9223372036854775806/progress",progress(id),member(103))).isEqualTo(403);
    }
    @Test @Transactional void progressIsAppendOnlyIdempotentAndUnverified()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));activate(id);var body=progress(id);
        assertThat(write("/"+id+"/progress",body,owner())).isEqualTo(204);assertThat(write("/"+id+"/progress",body,owner())).isEqualTo(204);
        body.put("reportedActual","1");assertThat(write("/"+id+"/progress",body,owner())).isEqualTo(409);
        var h=read("/"+id,owner());assertThat(h.get("progress").size()).isEqualTo(1);assertThat(h.get("progress").get(0).get("reported_actual").asText()).isEqualTo("9007199254740993.123456789");assertThat(h.get("evidenceStatus").asText()).isEqualTo("UNVERIFIED");
        assertThat(sql.queryForObject("select count(*) from kpi_assessments",Integer.class)).isZero();assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='KPIProgress'",Integer.class)).isEqualTo(1);
    }
    @Test @Transactional void selfAndOnBehalfAreSeparateAndActorPreserved()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));activate(id);
        grant(102,"kpi.view","kpi.progress_for_others");assertThat(write("/"+id+"/progress",progress(id),member(103))).isEqualTo(204);
        assertThat(sql.queryForObject("select actor_id from kpi_progress where assignment_id=?",Long.class,id)).isEqualTo(103L);
        assertThat(write("/"+id+"/progress",progress(id),member(102))).isEqualTo(403);
    }
    @Test @Transactional void evidenceUnknownFieldsFutureTimeAndClosedCycleFailClosed()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));activate(id);var p=progress(id);p.put("evidenceIds",List.of(1));assertThat(write("/"+id+"/progress",p,owner())).isEqualTo(503);
        p=progress(id);p.put("verifiedActual",1);assertThat(write("/"+id+"/progress",p,owner())).isEqualTo(400);
        p=progress(id);p.put("observedAt",Instant.now().plusSeconds(60).toString());assertThat(write("/"+id+"/progress",p,owner())).isEqualTo(400);
        sql.update("update performance_cycles set status='EVALUATING' where id=?",c);assertThat(write("/"+id+"/progress",progress(id),owner())).isEqualTo(409);
    }
    @Test @Transactional void draftSelfHiddenAndReadOnlyChoicesDoNotExposeCatalog()throws Exception {
        long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));grant(102,"kpi.view");
        var choice=read("/choices?employeeId=102",member(103));assertThat(choice.get("definitions").size()).isZero();assertThat(choice.get("canAssign").asBoolean()).isFalse();assertThat(read("/"+id,member(103)).get("canAssign").asBoolean()).isFalse();
        assertThat(read("/choices?search=LAB102",member(103)).get("employees").size()).isEqualTo(1);
        assertThat(read("/choices?search=does-not-exist",member(103)).get("employees").size()).isZero();
        assertThat(read("/choices?page=1",member(103)).get("employees").size()).isZero();
    }
    @Test @Transactional void historicalScopeDoesNotLeakRowsCountsOrAggregate()throws Exception {
        LocalDate today=LocalDate.now(ZONE);
        // Keep both source dates in one monthly cycle, including January1/2 and month boundaries.
        LocalDate transfer=today.getDayOfMonth()<=2?today.withDayOfMonth(1).minusDays(1):today;
        sql.update("update employee_assignments set effective_to=? where employee_id=108",transfer);
        sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance) values(108,101,101,101,?,'Transfer fixture','EMPLOYEE','INITIAL')",transfer);
        sql.update("update employee_assignments set management_level='TEAM_MANAGER' where employee_id=103");
        sql.update("insert into manager_assignments(manager_id,department_id,team_id,management_level,effective_from) values(103,null,102,'TEAM_MANAGER',current_date-10)");
        grant(101,"kpi.view","kpi.review");sql.update("update roles set default_scope='TEAM' where id=101");grant(102,"kpi.review");
        int offset=java.time.YearMonth.from(transfer).equals(java.time.YearMonth.from(today))?0:-1;
        long c=cycle(offset),old=createFor(108,c,definition(),"30",transfer.minusDays(1));activate(old);long current=createFor(108,c,definition(),"30",transfer);activate(current);
        String token=member(101);assertThat(read("/"+current,token).get("activeWeightTotal").isNull()).isTrue();
        assertThat(read("?cycleId="+c,token).get("total").asInt()).isEqualTo(1);
        assertThat(mvc.perform(get("/api/kpi-assignments/"+old).header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }
    @Test @Transactional void selfProgressRequiresSelfGrantAndDraftReadIsHidden()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));
        sql.update("insert into roles(id,code,name,default_scope) values(104,'SELF_KPI','Self KPI','SELF')");grant(104,"kpi.view","kpi.progress_self");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,104,now()-interval '1 day',now()+interval '1 day',101,'Test self grant')");
        assertThat(mvc.perform(get("/api/kpi-assignments/"+id).header("Authorization","Bearer "+member(102))).andReturn().getResponse().getStatus()).isEqualTo(404);
        activate(id);assertThat(read("/"+id,member(102)).get("canReport").asBoolean()).isTrue();assertThat(write("/"+id+"/progress",progress(id),member(102))).isEqualTo(204);
        assertThat(sql.queryForObject("select actor_id from kpi_progress where assignment_id=?",Long.class,id)).isEqualTo(102L);
        sql.update("update roles set default_scope='ORGANIZATION' where id=104");assertThat(write("/"+id+"/progress",progress(id),member(102))).isEqualTo(403);
    }
    @Test @Transactional void teamScopeAndProtectedReadWriteAreIndependent()throws Exception {
        long c=cycle(0),d=definition();grant(102,"kpi.view","kpi.assign");sql.update("update roles set default_scope='TEAM' where id=102");
        assertThat(write("",draft(c,d,"20",LocalDate.now(ZONE)),member(103))).isEqualTo(403);
        sql.update("update roles set default_scope='ORGANIZATION' where id=102");var p=draft(c,d,"20",LocalDate.now(ZONE));p.put("employeeId",105);
        assertThat(write("",p,member(103))).isEqualTo(403);grant(102,"kpi.update_protected");assertThat(write("",p,member(103))).isEqualTo(204);
        long id=sql.queryForObject("select id from employee_kpi_assignments where cycle_id=?",Long.class,c);
        assertThat(mvc.perform(get("/api/kpi-assignments/"+id).header("Authorization","Bearer "+member(103))).andReturn().getResponse().getStatus()).isEqualTo(404);
        grant(102,"kpi.view_protected");assertThat(read("/"+id,member(103)).get("employee_id").asLong()).isEqualTo(105);
    }
    @Test @Transactional void selfGrantCannotSupplyProtectedOverride()throws Exception {
        long c=cycle(0),d=definition(),id=createFor(105,c,d,"20",LocalDate.now(ZONE));
        sql.update("insert into roles(id,code,name,default_scope) values(104,'INVALID_PROTECTED_SELF','Invalid protected SELF','SELF')");grant(104,"kpi.progress_self","kpi.update_protected");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(105,104,now()-interval '1 day',now()+interval '1 day',101,'Invalid scope fixture')");
        assertThat(write("/"+id+"/progress",progress(id),member(105))).isEqualTo(403);
    }
    @Test @Transactional void currentDeadlineCatalogAndExemptGuard()throws Exception {
        long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));
        assertThat(write("/"+id+"/transitions",Map.of("status","EXEMPT","version",read("/"+id,owner()).get("version").asText(),"reason","No approved exemption"),owner())).isEqualTo(409);
        sql.update("update performance_cycles set assignment_deadline=now()-interval '1 second' where id=?",c);assertThat(write("/"+id+"/revisions",revision(id,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(409);
    }
    @Test @Transactional void ceoIsExcludedRatherThanEnabledByProtectedPermission()throws Exception {
        long c=cycle(0),d=definition();var body=draft(c,d,"20",LocalDate.now(ZONE));body.put("employeeId",104);assertThat(write("",body,owner())).isEqualTo(409);
    }
    @Test @Transactional void targetAccountIsNotAnEligibilityCondition()throws Exception {
        reviewer();sql.update("delete from user_accounts where id=102");long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));activate(id);assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo("ACTIVE");
    }
    @Test @Transactional void proposedLwdDoesNotReplaceApprovedLwd()throws Exception {
        long c=cycle(0),d=definition();LocalDate lwd=LocalDate.now(ZONE).minusDays(1);
        sql.update("insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason) values(905,'KPI-LWD','RESIGNATION',103,102,'Approved boundary')");
        sql.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values(905,102,?,?)",lwd,lwd);
        long id=create(c,d,"20",LocalDate.now(ZONE));
        sql.update("update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),effective_date=? where id=905",lwd.plusDays(1));
        assertThat(write("/"+id+"/revisions",revision(id,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(409);
    }
    @Test @Transactional void staleDefinitionAndIneligibleCurrentEmploymentBlockActivation()throws Exception {
        reviewer();long c=cycle(0),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE));
        sql.update("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) select code,2,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id from kpi_definitions where id=?",d);
        assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Stale definition"),owner())).isEqualTo(409);
        long next=sql.queryForObject("select id from kpi_definitions where code=(select code from kpi_definitions where id=?) and revision_no=2",Long.class,d);
        assertThat(write("/"+id+"/revisions",revision(id,next,"20",LocalDate.now(ZONE)),owner())).isEqualTo(204);
        sql.update("update employees set status='TEMPORARILY_INACTIVE' where id=102");
        assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Missing active proof"),owner())).isEqualTo(409);
    }
    @Test @Transactional void terminatedAndPendingEligibility()throws Exception {
        reviewer();long c=cycle(0),d=definition();sql.update("update employees set termination_date=?,status='RESIGNED' where id=102",LocalDate.now(ZONE).minusDays(1));assertThat(write("",draft(c,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(409);
        sql.update("update employees set termination_date=null,actual_join_date=null,status='PENDING_ONBOARDING' where id=102");long id=create(c,d,"20",LocalDate.now(ZONE));assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Expected join is insufficient"),owner())).isEqualTo(409);
    }
    @Test void competingCommittedRevisionsKeepOneWinnerAndAtomicAudit()throws Exception {
        long c=cycle(1),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE).plusMonths(1));var body=revision(id,d,"21",LocalDate.now(ZONE).plusMonths(1));String token=owner();var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return write("/"+id+"/revisions",body,token);});var b=pool.submit(()->{start.await();return write("/"+id+"/revisions",body,token);});start.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);assertThat(read("/"+id,owner()).get("revisions").size()).isEqualTo(2);}
        finally{pool.shutdownNow();}
    }
    @Test void auditFailureRollsBackHeaderRevisionAndPointerAtCommit()throws Exception {
        long c=cycle(2),d=definition(),id=create(c,d,"20",LocalDate.now(ZONE).plusMonths(2));var body=revision(id,d,"21",LocalDate.now(ZONE).plusMonths(2));String version=read("/"+id,owner()).get("version").asText();
        sql.execute("create function reject_assignment_audit() returns trigger language plpgsql as $$ begin if NEW.entity_type='KPIAssignment' and NEW.entity_id="+id+" then raise exception using errcode='23514',message='test rollback'; end if; return NEW; end $$");sql.execute("create trigger reject_assignment_audit before insert on audit_logs for each row execute function reject_assignment_audit()");
        try{assertThat(write("/"+id+"/revisions",body,owner())).isEqualTo(409);assertThat(read("/"+id,owner()).get("version").asText()).isEqualTo(version);assertThat(read("/"+id,owner()).get("revisions").size()).isEqualTo(1);}
        finally{sql.execute("drop trigger reject_assignment_audit on audit_logs");sql.execute("drop function reject_assignment_audit()");}
    }
    @Test void concurrentAssignmentsCannotOverbookEmployeeCycle()throws Exception {
        long c=cycle(3),da=definition(),db=definition();LocalDate day=LocalDate.now(ZONE).plusMonths(3);String token=owner();var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return write("",draft(c,da,"60",day),token);});var b=pool.submit(()->{start.await();return write("",draft(c,db,"60",day),token);});start.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);assertThat(sql.queryForObject("select count(*) from employee_kpi_assignments where cycle_id=?",Integer.class,c)).isEqualTo(1);}
        finally{pool.shutdownNow();}
    }
    @Test void sessionRevokedWhileWaitingOnOwnerLockCannotWrite()throws Exception {
        long c=cycle(4),d=definition();sql.update("insert into roles(id,code,name,default_scope) values(105,'WAITING_ACTOR','Waiting actor','ORGANIZATION')");grant(105,"kpi.assign");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(107,105,now()-interval '1 day',now()+interval '1 day',101,'Concurrent session fixture')");String token=member(107);var pool=Executors.newSingleThreadExecutor();
        try(var lock=dataSource.getConnection()){
            lock.setAutoCommit(false);try(var statement=lock.createStatement()){statement.executeQuery("select id from user_accounts where account_type='SYSTEM_OWNER' for update").close();}
            var future=pool.submit(()->write("",draft(c,d,"20",LocalDate.now(ZONE).plusMonths(4)),token));
            boolean waiting=false;for(int i=0;i<100;i++){if(Boolean.TRUE.equals(sql.queryForObject("select exists(select 1 from pg_stat_activity where wait_event_type='Lock' and query like '%account_type=%' and pid<>pg_backend_pid())",Boolean.class))){waiting=true;break;}Thread.sleep(30);}
            assertThat(waiting).as("request reached the real Owner lock").isTrue();sql.update("update user_accounts set token_version=token_version+1 where id=107");lock.commit();
            assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(401);assertThat(sql.queryForObject("select count(*) from employee_kpi_assignments where cycle_id=?",Integer.class,c)).isZero();
        }finally{pool.shutdownNow();}
    }
}
