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
class KPIAssignmentCancelApiTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate sql; @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts; @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_assignment_cancel",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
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
    long cycle(int offset){var existing=sql.queryForList("select id from performance_cycles where start_date=?",Long.class,LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(offset));if(!existing.isEmpty())return existing.getFirst();return sql.queryForObject("insert into performance_cycles(code,start_date,status,scoring_policy_id,rating_policy_id,created_by_id,assignment_deadline,progress_cutoff,review_deadline) values(?,?,'OPEN',1,1,?,now()+interval '5 years',now()+interval '6 years',now()+interval '7 years') returning id",Long.class,UUID.randomUUID().toString(),LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(offset),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    long definition(){return sql.queryForObject("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) values(?,1,'Quality','COUNT','HIGHER_IS_BETTER','LATEST_VALUE','NONE',?) returning id",Long.class,"TEST_"+UUID.randomUUID(),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());}
    void grant(long role,String... permissions){for(String permission:permissions)sql.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=? on conflict do nothing",role,permission);}
    Map<String,Object> draft(long c,long d,String weight,LocalDate date){return new LinkedHashMap<>(Map.of("employeeId",102,"cycleId",c,"definitionId",d,"targetValue","100.1234567890123456789","weightPct",weight,"effectiveDate",date.toString(),"reason","Approved assignment"));}
    long create(long c,long d,String weight,LocalDate date)throws Exception {return createFor(102,c,d,weight,date);}
    long createFor(long target,long c,long d,String weight,LocalDate date)throws Exception {var body=draft(c,d,weight,date);body.put("employeeId",target);assertThat(write("",body,owner())).isEqualTo(204);return sql.queryForObject("select id from employee_kpi_assignments where cycle_id=? and kpi_code=(select code from kpi_definitions where id=?)",Long.class,c,d);}
    void reviewer(){grant(101,"kpi.review");}
    void activate(long id)throws Exception {assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Activate"),owner())).isEqualTo(204);}
    Map<String,Object> progress(long id)throws Exception {var h=read("/"+id,owner());return new LinkedHashMap<>(Map.of("assignmentRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"reportedActual","9007199254740993.123456789","observedAt",Instant.now().minusSeconds(2).truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString(),"note","Reported only","idempotencyKey",UUID.randomUUID().toString()));}
    Map<String,Object> revision(long id,long d,String weight,LocalDate date)throws Exception {var h=read("/"+id,owner());return new LinkedHashMap<>(Map.of("expectedRevision",h.get("current_revision_no").asInt(),"version",h.get("version").asText(),"definitionId",d,"targetValue","200","weightPct",weight,"effectiveDate",date.toString(),"reason","Explicit revision"));}

    @BeforeEach void reviewerPermission(){reviewer();}
    Map<String,Object> cancel(long id)throws Exception {return new LinkedHashMap<>(Map.of("status","CANCELLED","version",read("/"+id,owner()).get("version").asText(),"reason","Cancel assigned objective"));}
    int cancel(long id,Object body,String token)throws Exception {return write("/"+id+"/transitions",body,token);}
    int cancelNow(long id)throws Exception {return cancel(id,cancel(id),owner());}
    long fixture(long target,boolean active,String weight)throws Exception {
        if(active && target>=107)sql.update("update employee_assignments set team_id=101 where employee_id=?",target);
        long id=createFor(target,cycle(0),definition(),weight,LocalDate.now(ZONE));if(active)activate(id);return id;
    }
    int cancelAudits(long id){return sql.queryForObject("select count(*) from audit_logs where entity_type='KPIAssignment' and entity_id=? and action='CANCEL'",Integer.class,id);}
    String revisionsDigest(long id){return sql.queryForObject("select md5(coalesce(jsonb_agg(to_jsonb(r) order by revision_no)::text,'')) from kpi_assignment_revisions r where assignment_id=?",String.class,id);}
    long evidence(JdbcTemplate db,long id,int revision){
        long asset=db.queryForObject("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('a',64),'application/pdf',1,'CONFIDENTIAL',?,now()) returning id",Long.class,"cancel-fixture/"+UUID.randomUUID(),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());
        return db.queryForObject("insert into kpi_evidence(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,source_kind,asset_id,actor_id) select assignment_id,revision_no,employee_id,cycle_id,measurement_unit,scoring_method,'DOCUMENT',?,actor_id from kpi_assignment_revisions where assignment_id=? and revision_no=? returning id",Long.class,asset,id,revision);
    }
    void waitForOwnerLock()throws Exception {
        boolean waiting=false;for(int i=0;i<150;i++){
            if(Boolean.TRUE.equals(sql.queryForObject("select exists(select 1 from pg_stat_activity where wait_event_type='Lock' and query like '%account_type=%' and pid<>pg_backend_pid())",Boolean.class))){waiting=true;break;}Thread.sleep(30);
        }
        assertThat(waiting).as("Cancel reached the real Owner lock").isTrue();
    }

    @Test @Transactional void draftCancellationPreservesRevisionsAndWritesReasonActorBeforeAfter()throws Exception {
        long id=fixture(102,false,"40");long d=read("/"+id,owner()).get("revision").get("definition_id").asLong();
        assertThat(write("/"+id+"/revisions",revision(id,d,"45",LocalDate.now(ZONE)),owner())).isEqualTo(204);
        String digest=revisionsDigest(id),version=read("/"+id,owner()).get("version").asText();var body=cancel(id);body.put("reason","  Không còn giao mục tiêu này  ");
        assertThat(read("/"+id,owner()).get("canCancel").asBoolean()).isTrue();assertThat(cancel(id,body,owner())).isEqualTo(204);
        var h=read("/"+id,owner());assertThat(h.get("status").asText()).isEqualTo("CANCELLED");assertThat(h.get("current_revision_no").asInt()).isEqualTo(2);assertThat(h.get("version").asText()).isNotEqualTo(version);assertThat(h.get("canCancel").asBoolean()).isFalse();assertThat(revisionsDigest(id)).isEqualTo(digest);
        var audit=sql.queryForMap("select actor_username,reason,before_data::text as before_data,after_data::text as after_data from audit_logs where entity_type='KPIAssignment' and entity_id=? and action='CANCEL'",id);
        assertThat(audit.get("actor_username")).isEqualTo(ApiTestSupport.OWNER);assertThat(audit.get("reason")).isEqualTo("Không còn giao mục tiêu này");assertThat(json.readTree((String)audit.get("before_data")).get("status").asText()).isEqualTo("DRAFT");assertThat(json.readTree((String)audit.get("after_data")).get("current_revision_no").asInt()).isEqualTo(2);
        assertThat(cancelAudits(id)).isEqualTo(1);assertThat(read("/"+id+"/history",owner()).toString()).contains("CANCEL");
    }
    @Test @Transactional void activeCancellationReleasesWeightWithoutRebalancingOthers()throws Exception {
        long c=cycle(0),first=create(c,definition(),"40",LocalDate.now(ZONE)),second=create(c,definition(),"60",LocalDate.now(ZONE));activate(first);activate(second);String other=revisionsDigest(second);
        assertThat(cancelNow(first)).isEqualTo(204);assertThat(read("/"+second,owner()).get("activeWeightTotal").asText()).isEqualTo("60");assertThat(revisionsDigest(second)).isEqualTo(other);
        long d=definition();assertThat(write("",draft(c,d,"40.000000000001",LocalDate.now(ZONE)),owner())).isEqualTo(409);create(c,d,"40",LocalDate.now(ZONE));
        assertThat(read("/"+first,owner()).get("revision").get("weight_pct").asText()).isEqualTo("40");
    }
    @Test @Transactional void cancelledDraftAlsoStopsConsumingPlannedWeight()throws Exception {
        long c=cycle(0),first=create(c,definition(),"60",LocalDate.now(ZONE)),second=create(c,definition(),"40",LocalDate.now(ZONE));String other=revisionsDigest(second);
        assertThat(cancelNow(first)).isEqualTo(204);create(c,definition(),"60",LocalDate.now(ZONE));assertThat(revisionsDigest(second)).isEqualTo(other);
    }
    @Test @Transactional void cancellationDoesNotBorrowReadOrProgressPermission()throws Exception {
        long id=fixture(102,false,"20");grant(102,"kpi.view","kpi.progress_for_others");String token=member(103);
        var h=read("/"+id,token);assertThat(h.get("canCancel").asBoolean()).isFalse();assertThat(h.get("cancellationBlockers").size()).isZero();assertThat(cancel(id,cancel(id),token)).isEqualTo(403);
        assertThat(cancel(9223372036854775806L,cancel(id),token)).isEqualTo(403);assertThat(cancelAudits(id)).isZero();
    }
    @Test @Transactional void scopeAndProtectedWriteGuardRemainIndependentFromRead()throws Exception {
        long id=fixture(102,false,"20");grant(102,"kpi.assign");sql.update("update roles set default_scope='TEAM' where id=102");assertThat(cancel(id,cancel(id),member(103))).isEqualTo(403);
        sql.update("update roles set default_scope='ORGANIZATION' where id=102");long protectedId=fixture(105,false,"20");assertThat(cancel(protectedId,cancel(protectedId),member(103))).isEqualTo(403);
        grant(102,"kpi.update_protected");assertThat(cancel(protectedId,cancel(protectedId),member(103))).isEqualTo(204);
        assertThat(sql.queryForObject("select actor_id from audit_logs where entity_type='KPIAssignment' and entity_id=? and action='CANCEL'",Long.class,protectedId)).isEqualTo(103L);
    }
    @Test @Transactional void selfScopeCannotBeUsedForAssignmentCancellation()throws Exception {
        long id=fixture(103,false,"20");grant(102,"kpi.assign");sql.update("update roles set default_scope='SELF' where id=102");assertThat(cancel(id,cancel(id),member(103))).isEqualTo(403);
    }
    @Test @Transactional void cancellingDraftDoesNotPublishItToSelfButActiveHistoryStaysReadable()throws Exception {
        long draft=fixture(102,false,"20"),active=fixture(102,true,"20");
        sql.update("insert into roles(id,code,name,default_scope) values(105,'CANCEL_SELF_READER','Self reader','SELF')");grant(105,"kpi.view");sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,105,now()-interval '1 day',now()+interval '1 day',101,'Self read fixture')");
        String token=member(102);assertThat(read("/"+active,token).get("status").asText()).isEqualTo("ACTIVE");assertThat(cancelNow(draft)).isEqualTo(204);assertThat(cancelNow(active)).isEqualTo(204);
        assertThat(mvc.perform(get("/api/kpi-assignments/"+draft).header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(read("/"+active,token).get("status").asText()).isEqualTo("CANCELLED");assertThat(read("?cycleId="+cycle(0)+"&employeeId=102",token).get("total").asInt()).isEqualTo(1);
    }
    @Test @Transactional void cancellationUsesEffectiveScopeRatherThanOnlyCurrentTeam()throws Exception {
        LocalDate today=LocalDate.now(ZONE),day=today.minusDays(1);long c=cycle(day.getMonth()==today.getMonth()?0:-1),id=createFor(114,c,definition(),"20",day);
        sql.update("update employee_assignments set effective_to=? where employee_id=114",today);
        sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance) values(114,101,101,101,?,'Transfer fixture','EMPLOYEE','INITIAL')",today);
        grant(101,"kpi.assign");sql.update("update roles set default_scope='TEAM' where id=101");assertThat(cancel(id,cancel(id),member(101))).isEqualTo(403);
    }
    @Test @Transactional void reasonVersionAndUnknownFieldsAreValidatedWithoutMutation()throws Exception {
        long id=fixture(102,false,"20");String digest=revisionsDigest(id);var body=cancel(id);body.put("reason"," ");assertThat(cancel(id,body,owner())).isEqualTo(400);
        body=cancel(id);body.remove("version");assertThat(cancel(id,body,owner())).isEqualTo(400);body=cancel(id);body.put("version","stale");assertThat(cancel(id,body,owner())).isEqualTo(409);
        body=cancel(id);body.put("reason","x".repeat(2001));assertThat(cancel(id,body,owner())).isEqualTo(400);body=cancel(id);body.put("force",true);assertThat(cancel(id,body,owner())).isEqualTo(400);
        assertThat(revisionsDigest(id)).isEqualTo(digest);assertThat(cancelAudits(id)).isZero();assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo("DRAFT");
    }
    @Test @Transactional void cancelledIsTerminalAndExemptRemainsClosed()throws Exception {
        long id=fixture(102,false,"20"),d=read("/"+id,owner()).get("revision").get("definition_id").asLong();var first=cancel(id);assertThat(cancel(id,first,owner())).isEqualTo(204);assertThat(cancel(id,first,owner())).isEqualTo(409);assertThat(cancelNow(id)).isEqualTo(409);
        assertThat(write("/"+id+"/revisions",revision(id,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(409);assertThat(write("/"+id+"/progress",progress(id),owner())).isEqualTo(409);
        assertThat(write("/"+id+"/transitions",Map.of("status","ACTIVE","version",read("/"+id,owner()).get("version").asText(),"reason","Do not reactivate"),owner())).isEqualTo(409);assertThat(cancelAudits(id)).isEqualTo(1);
        long exempt=fixture(102,false,"20");assertThat(write("/"+exempt+"/transitions",Map.of("status","EXEMPT","version",read("/"+exempt,owner()).get("version").asText(),"reason","No exemption authority"),owner())).isEqualTo(409);
        sql.update("update employee_kpi_assignments set status='EXEMPT' where id=?",exempt);assertThat(cancelNow(exempt)).isEqualTo(409);assertThat(cancelAudits(exempt)).isZero();
    }
    @Test @Transactional void progressOnHistoricalRevisionBlocksCancellation()throws Exception {
        long id=fixture(102,true,"20"),d=read("/"+id,owner()).get("revision").get("definition_id").asLong();assertThat(write("/"+id+"/progress",progress(id),owner())).isEqualTo(204);
        assertThat(write("/"+id+"/revisions",revision(id,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(204);var h=read("/"+id,owner());assertThat(h.get("current_revision_no").asInt()).isEqualTo(2);assertThat(h.get("canCancel").asBoolean()).isFalse();assertThat(h.get("cancellationBlockers").toString()).contains("PROGRESS");
        assertThat(cancelNow(id)).isEqualTo(409);assertThat(sql.queryForObject("select count(*) from kpi_progress where assignment_id=?",Integer.class,id)).isEqualTo(1);assertThat(cancelAudits(id)).isZero();
    }
    @Test @Transactional void evidenceWithoutProgressOnHistoricalRevisionBlocksCancellation()throws Exception {
        long id=fixture(102,false,"20"),d=read("/"+id,owner()).get("revision").get("definition_id").asLong();long evidence=evidence(sql,id,1);
        assertThat(write("/"+id+"/revisions",revision(id,d,"20",LocalDate.now(ZONE)),owner())).isEqualTo(204);var h=read("/"+id,owner());assertThat(h.get("progress").size()).isZero();assertThat(h.get("cancellationBlockers").toString()).contains("EVIDENCE");assertThat(cancelNow(id)).isEqualTo(409);assertThat(sql.queryForObject("select count(*) from kpi_evidence where id=?",Integer.class,evidence)).isEqualTo(1);
    }
    @Test @Transactional void reviewHeaderAlreadyBlocksBeforeAnyVersionOrResultExists()throws Exception {
        long id=fixture(102,false,"20");sql.update("insert into performance_reviews(employee_id,cycle_id,created_by_id) values(102,?,?)",cycle(0),accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow().getId());
        assertThat(sql.queryForObject("select count(*) from performance_review_versions",Integer.class)).isZero();assertThat(read("/"+id,owner()).get("cancellationBlockers").toString()).contains("REVIEW");assertThat(cancelNow(id)).isEqualTo(409);assertThat(cancelAudits(id)).isZero();
    }
    @Test @Transactional void cancellationDoesNotAddActivationDeadlineOrEmploymentGates()throws Exception {
        long id=fixture(102,false,"20");sql.update("update performance_cycles set status='EVALUATING',assignment_deadline=now()-interval '1 day' where id=?",cycle(0));sql.update("update employees set status='PENDING_ONBOARDING',actual_join_date=null where id=102");
        assertThat(cancelNow(id)).isEqualTo(204);assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo("CANCELLED");
    }
    @Test @Transactional void legacyDraftWithoutRevisionCanBeCancelledWithoutCreatingOne()throws Exception {
        long c=cycle(0),d=definition();long id=sql.queryForObject("insert into employee_kpi_assignments(employee_id,cycle_id,kpi_code,created_by_id) select 102,?,code,created_by_id from kpi_definitions where id=? returning id",Long.class,c,d);
        assertThat(cancelNow(id)).isEqualTo(204);assertThat(read("/"+id,owner()).get("current_revision_no").isNull()).isTrue();assertThat(sql.queryForObject("select count(*) from kpi_assignment_revisions where assignment_id=?",Integer.class,id)).isZero();
    }
    @Test void twoCommittedCancellationsHaveOneWinnerAndOneAudit()throws Exception {
        long id=fixture(107,false,"20");var body=cancel(id);String token=owner();var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return cancel(id,body,token);});var b=pool.submit(()->{start.await();return cancel(id,body,token);});start.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);assertThat(cancelAudits(id)).isEqualTo(1);assertThat(read("/"+id,owner()).get("revisions").size()).isEqualTo(1);}
        finally{pool.shutdownNow();}
    }
    @Test void cancellationAndProgressCommitOnlyOneSide()throws Exception {
        long id=fixture(108,true,"20");var cancel=cancel(id);var progress=progress(id);String token=owner();var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return cancel(id,cancel,token);});var b=pool.submit(()->{start.await();return write("/"+id+"/progress",progress,token);});start.countDown();int cancelled=a.get(20,TimeUnit.SECONDS),reported=b.get(20,TimeUnit.SECONDS);assertThat(List.of(cancelled,reported)).containsExactlyInAnyOrder(204,409);
            assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo(cancelled==204?"CANCELLED":"ACTIVE");assertThat(sql.queryForObject("select count(*) from kpi_progress where assignment_id=?",Integer.class,id)).isEqualTo(reported==204?1:0);assertThat(cancelAudits(id)).isEqualTo(cancelled==204?1:0);
        }finally{pool.shutdownNow();}
    }
    @Test void cancellationAndRevisionCannotLoseVersionOrHistory()throws Exception {
        long id=fixture(109,false,"20"),d=read("/"+id,owner()).get("revision").get("definition_id").asLong();var cancel=cancel(id);var revise=revision(id,d,"25",LocalDate.now(ZONE));String token=owner();var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return cancel(id,cancel,token);});var b=pool.submit(()->{start.await();return write("/"+id+"/revisions",revise,token);});start.countDown();int cancelled=a.get(20,TimeUnit.SECONDS),revised=b.get(20,TimeUnit.SECONDS);assertThat(List.of(cancelled,revised)).containsExactlyInAnyOrder(204,409);
            var h=read("/"+id,owner());assertThat(h.get("status").asText()).isEqualTo(cancelled==204?"CANCELLED":"DRAFT");assertThat(h.get("current_revision_no").asInt()).isEqualTo(revised==204?2:1);assertThat(cancelAudits(id)).isEqualTo(cancelled==204?1:0);
        }finally{pool.shutdownNow();}
    }
    @Test void dependencyArrivingWhileWaitingIsRecheckedAfterTheLock()throws Exception {
        long id=fixture(110,true,"20");var body=cancel(id);String token=owner();var pool=Executors.newSingleThreadExecutor();
        try(var lock=dataSource.getConnection()){
            lock.setAutoCommit(false);var db=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(lock,true));db.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
            var future=pool.submit(()->cancel(id,body,token));waitForOwnerLock();db.queryForList("select id from employees where id=110 for update");db.queryForList("select id from performance_cycles where id=? for update",cycle(0));db.queryForList("select id from employee_kpi_assignments where id=? for update",id);long evidence=evidence(db,id,1);lock.commit();
            assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(409);assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo("ACTIVE");assertThat(sql.queryForObject("select count(*) from kpi_evidence where id=?",Integer.class,evidence)).isEqualTo(1);assertThat(cancelAudits(id)).isZero();
        }finally{pool.shutdownNow();}
    }
    @Test void auditFailureRollsBackCancellationAtActualCommitBoundary()throws Exception {
        long id=fixture(112,false,"20");var body=cancel(id);String digest=revisionsDigest(id),version=read("/"+id,owner()).get("version").asText();
        sql.execute("create function reject_cancel_audit() returns trigger language plpgsql as $$ begin if NEW.entity_type='KPIAssignment' and NEW.entity_id="+id+" and NEW.action='CANCEL' then raise exception using errcode='23514',message='test cancel rollback'; end if; return NEW; end $$");sql.execute("create trigger reject_cancel_audit before insert on audit_logs for each row execute function reject_cancel_audit()");
        try{assertThat(cancel(id,body,owner())).isEqualTo(409);var h=read("/"+id,owner());assertThat(h.get("status").asText()).isEqualTo("DRAFT");assertThat(h.get("version").asText()).isEqualTo(version);assertThat(h.get("canCancel").asBoolean()).isTrue();assertThat(revisionsDigest(id)).isEqualTo(digest);assertThat(cancelAudits(id)).isZero();}
        finally{sql.execute("drop trigger reject_cancel_audit on audit_logs");sql.execute("drop function reject_cancel_audit()");}
    }
    @Test void assignGrantRevokedWhileWaitingCannotCancel()throws Exception {
        long id=fixture(111,false,"20");sql.update("insert into roles(id,code,name,default_scope) values(104,'CANCEL_ACTOR','Cancel actor','ORGANIZATION')");grant(104,"kpi.assign");sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(113,104,now()-interval '1 day',now()+interval '1 day',101,'Cancel wait fixture')");var body=cancel(id);String token=member(113);var pool=Executors.newSingleThreadExecutor();
        try(var lock=dataSource.getConnection()){
            lock.setAutoCommit(false);var db=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(lock,true));db.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for update");var future=pool.submit(()->cancel(id,body,token));waitForOwnerLock();db.update("update account_roles set valid_to=now()-interval '1 second' where account_id=113");lock.commit();
            assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(403);assertThat(read("/"+id,owner()).get("status").asText()).isEqualTo("DRAFT");assertThat(cancelAudits(id)).isZero();
        }finally{pool.shutdownNow();}
    }
}

