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
@Tag("concurrency")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@org.springframework.context.annotation.Import(KPIReviewConcurrencyApiTests.Evidence.class)
class KPIReviewConcurrencyApiTests {
    @Autowired MockMvc mvc; @org.springframework.test.context.bean.override.mockito.MockitoSpyBean JdbcTemplate sql; @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts; @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_review_races",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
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

    static record Fixture(long assignment,int revision,java.math.BigDecimal actual,Boolean achieved){}
    static final Map<Long,Fixture> FIXTURES=new ConcurrentHashMap<>();
    static volatile boolean evidenceReady=true,wrongProof=false;
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class Evidence {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary com.peoplebase.api.performance.service.KPIReviewEvidenceGateway gateway(){return new com.peoplebase.api.performance.service.KPIReviewEvidenceGateway(){
            Fixture fixture(long id){if(!evidenceReady)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Isolated evidence dependency unavailable");var f=FIXTURES.get(id);if(f==null)throw new com.peoplebase.api.common.exception.ConflictException("No verified fixture source");return f;}
            public ActualProof verifyActual(Context context,VerificationInput input,long actor){var f=fixture(input.evidenceId());if(f.assignment()!=input.assignmentId() || f.revision()!=input.assignmentRevision() || input.proposedActual()!=null && input.proposedActual().compareTo(f.actual())!=0 || !Objects.equals(input.proposedAchieved(),f.achieved()))throw new com.peoplebase.api.common.exception.ConflictException("Proposed actual is not canonical fixture evidence");return new ActualProof(input.evidenceId(),f.actual(),f.achieved(),"isolated-fixture:v1","a".repeat(64));}
            public Proof verify(Context context,List<Source> sources){return new Proof(sources.stream().map(s->{var f=fixture(s.verifiedEvidenceId()==null?s.overrideEvidenceId():s.verifiedEvidenceId());if(f.assignment()!=s.assignmentId() || f.revision()!=s.assignmentRevision() || !Objects.equals(f.actual(),s.verifiedActual()))throw new com.peoplebase.api.common.exception.ConflictException("Canonical evidence lineage changed");return new MetricProof(s.assessmentId(),s.assignmentId(),wrongProof?s.assignmentRevision()+1:s.assignmentRevision(),f.achieved(),"isolated-fixture:v1","a".repeat(64));}).toList());}
        };}
    }
    @org.junit.jupiter.api.BeforeEach void permissions(){
        FIXTURES.clear();evidenceReady=true;wrongProof=false;sql.update("update roles set default_scope='ORGANIZATION' where id in (101,102)");
        sql.update("update employee_assignments a set team_id=101 where employee_id in (108,109,110,111,112,113,114,115,116) and not exists(select 1 from employee_kpi_assignments k where k.employee_id=a.employee_id)");
        grant(101,"kpi.view","kpi.review","kpi.verify","kpi.override_score","kpi.correct_review","kpi.cancel_review");
        grant(102,"kpi.view","kpi.approve","kpi.lock_review","kpi.review","kpi.assign","kpi.reroute_review","kpi.correct_review","kpi.cancel_review");
    }
    org.springframework.mock.web.MockHttpServletResponse reviewResponse(long id,String token)throws Exception{return mvc.perform(get("/api/kpi-reviews/"+id).header("Authorization","Bearer "+token)).andReturn().getResponse();}
    JsonNode review(long id)throws Exception {var r=reviewResponse(id,owner());assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    int reviewWrite(String suffix,Object body,String token,boolean put)throws Exception{return mvc.perform((put?put("/api/kpi-reviews"+suffix):post("/api/kpi-reviews"+suffix)).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();}
    void evaluating(long c){sql.update("update performance_cycles set assignment_deadline=now()-interval '2 minutes',progress_cutoff=now()-interval '1 minute',review_deadline=now()+interval '1 day',status='EVALUATING' where id=?",c);}
    record Case(long cycle,long assignment,long review){}
    Case prepare(String weight)throws Exception {return prepareFor(102,weight);}
    Case prepareFor(long employee,String weight)throws Exception {long c=cycle(0);sql.update("update performance_cycles set status='OPEN',assignment_deadline=now()+interval '5 years',progress_cutoff=now()+interval '6 years',review_deadline=now()+interval '7 years' where id=?",c);long id=createFor(employee,c,definition(),weight,LocalDate.now(ZONE));activate(id);evaluating(c);assertThat(reviewWrite("",Map.of("employeeId",employee,"cycleId",c,"reason","Prepare review"),member(101),false)).isEqualTo(204);long v=sql.queryForObject("select max(v.id) from performance_review_versions v where employee_id=? and cycle_id=?",Long.class,employee,c);return new Case(c,id,v);}
    Map<String,Object> actionBody(long id,String action)throws Exception{return new LinkedHashMap<>(Map.of("version",review(id).get("version").asText(),"action",action,"reason","Verified review action","idempotencyKey",UUID.randomUUID().toString()));}
    int action(long id,String action,String token)throws Exception{return reviewWrite("/"+id+"/actions",actionBody(id,action),token,false);}
    void start(Case c)throws Exception {assertThat(action(c.review(),"START",member(101))).isEqualTo(204);}
    void comment(long id)throws Exception {assertThat(reviewWrite("/"+id+"/narrative",Map.of("version",review(id).get("version").asText(),"reviewerComment","Evidence based qualitative assessment","reason","Manager commentary"),member(101),true)).isEqualTo(204);}
    long fixture(long assignment,java.math.BigDecimal actual,Boolean achieved){
        var r=sql.queryForMap("select r.* from kpi_assignment_revisions r join employee_kpi_assignments a on a.id=r.assignment_id and a.current_revision_no=r.revision_no where a.id=?",assignment);
        long asset=sql.queryForObject("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,?,'application/pdf',16,'INTERNAL',101,clock_timestamp()) returning id",Long.class,"test-only/"+UUID.randomUUID(),"a".repeat(64));
        long id=sql.queryForObject("insert into kpi_evidence(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,source_kind,asset_id,actor_id,note) values(?,?,?,?,?,?,'DOCUMENT',?,101,'Isolated test evidence') returning id",Long.class,assignment,r.get("revision_no"),r.get("employee_id"),r.get("cycle_id"),r.get("measurement_unit"),r.get("scoring_method"),asset);
        FIXTURES.put(id,new Fixture(assignment,((Number)r.get("revision_no")).intValue(),actual,achieved));return id;
    }
    Map<String,Object> assessment(Case c,String actual)throws Exception {var number=new java.math.BigDecimal(actual);long evidence=fixture(c.assignment(),number,null);return new LinkedHashMap<>(Map.of("version",review(c.review()).get("version").asText(),"assignmentId",c.assignment(),"assignmentRevision",1,"evidenceId",evidence,"verifiedActual",actual,"reason","Independent verification","idempotencyKey",UUID.randomUUID().toString()));}
    void assess(Case c)throws Exception {assertThat(reviewWrite("/"+c.review()+"/assessments",assessment(c,"100.1234567890123456789"),member(101),false)).isEqualTo(204);}
    void submit(Case c)throws Exception {start(c);assess(c);comment(c.review());assertThat(action(c.review(),"SUBMIT",member(101))).isEqualTo(204);}
    void lock(Case c)throws Exception {submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);assertThat(action(c.review(),"LOCK",member(103))).isEqualTo(204);}

    List<String> frozen(Case c){
        var out=new ArrayList<String>();
        out.add(sql.queryForObject("select (to_jsonb(v)-'status'-'cancellation_reason')::text from performance_review_versions v where id=?",String.class,c.review()));
        for(String table:List.of("performance_review_decisions","performance_review_results","performance_review_evidence"))
            out.add(sql.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'[]') from "+table+" t where review_version_id=?",String.class,c.review()));
        for(String table:List.of("kpi_assessments","kpi_evidence"))
            out.add(sql.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'[]') from "+table+" t where assignment_id=?",String.class,c.assignment()));
        out.add(sql.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by t.id)::text,'[]') from document_assets t where id in (select asset_id from kpi_evidence where assignment_id=?)",String.class,c.assignment()));
        return out;
    }
    @Test void approvedCancellationCommitsWithExactApprovalEvidenceHistoryAndIdempotentRetry()throws Exception {
        var c=prepareFor(116,"100");submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);
        var before=frozen(c);long approval=review(c.review()).get("approval_decision_id").asLong();
        var body=actionBody(c.review(),"CANCEL");body.put("reason","Withdraw approved review, preserve every source");
        assertThat(json.readTree(reviewResponse(c.review(),member(103)).getContentAsByteArray()).get("actions").toString()).contains("CANCEL");
        evidenceReady=false; // Cancellation preserves committed evidence without requiring an available verifier.
        assertThat(reviewWrite("/"+c.review()+"/actions",body,member(103),false)).isEqualTo(204);
        sql.update("delete from role_permissions where role_id=102 and permission_id=(select id from permissions where code='kpi.approve')");
        assertThat(reviewWrite("/"+c.review()+"/actions",body,member(103),false)).isEqualTo(403);grant(102,"kpi.approve");
        assertThat(reviewWrite("/"+c.review()+"/actions",body,member(103),false)).isEqualTo(204);
        assertThat(frozen(c)).isEqualTo(before);assertThat(review(c.review()).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(review(c.review()).get("approval_decision_id").asLong()).isEqualTo(approval);
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='CANCEL' and reason=? and before_data->>'status'='APPROVED' and after_data->'review'->>'status'='CANCELLED' and after_data->'grant' is not null and after_data->'additionalGrant' is not null",Integer.class,c.review(),body.get("reason"))).isEqualTo(1);
        assertThat(action(c.review(),"LOCK",member(103))).isEqualTo(409);assertThat(action(c.review(),"START",member(101))).isEqualTo(409);
    }
    @Test void approvedCancelAndLockHaveOneCommittedWinnerAndNeverLoseApproval()throws Exception {
        var c=prepareFor(111,"100");submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);
        long approval=review(c.review()).get("approval_decision_id").asLong();var cancel=actionBody(c.review(),"CANCEL");var locked=actionBody(c.review(),"LOCK");String hr=member(103);
        assertThat(race(()->reviewWrite("/"+c.review()+"/actions",cancel,hr,false),()->reviewWrite("/"+c.review()+"/actions",locked,hr,false))).containsExactlyInAnyOrder(204,409);
        var after=review(c.review());assertThat(after.get("status").asText()).isIn("LOCKED","CANCELLED");assertThat(after.get("approval_decision_id").asLong()).isEqualTo(approval);
        assertThat(after.get("results").size()).isEqualTo(1);assertThat(sql.queryForObject("select count(*) from performance_review_decisions where review_version_id=? and action='APPROVE'",Integer.class,c.review())).isEqualTo(1);
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action in ('LOCK','CANCEL')",Integer.class,c.review())).isEqualTo(1);
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,after.get("review_id").asLong())).isEqualTo(1);
        if(after.get("status").asText().equals("LOCKED"))assertThat(action(c.review(),"CANCEL",hr)).isEqualTo(409);
    }
    @Test void failedCancellationAuditRollsBackStatusReasonAndAllFrozenSources()throws Exception {
        var c=prepareFor(110,"100");submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);var before=frozen(c);var version=review(c.review()).get("version").asText();
        sql.execute("create function test_reject_cancel_audit() returns trigger language plpgsql as $$ begin if NEW.entity_type='PerformanceReview' and NEW.entity_id="+c.review()+" and NEW.action='CANCEL' then raise exception using errcode='23514',message='Isolated audit failure'; end if; return NEW; end $$");
        sql.execute("create trigger test_reject_cancel_audit before insert on audit_logs for each row execute function test_reject_cancel_audit()");
        try{assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(409);}finally{sql.execute("drop trigger test_reject_cancel_audit on audit_logs");sql.execute("drop function test_reject_cancel_audit()");}
        assertThat(frozen(c)).isEqualTo(before);var after=review(c.review());assertThat(after.get("status").asText()).isEqualTo("APPROVED");assertThat(after.get("cancellation_reason").isNull()).isTrue();assertThat(after.get("version").asText()).isEqualTo(version);
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='CANCEL'",Integer.class,c.review())).isZero();
        assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(204);
    }
    @Test void cancelledApprovedCorrectionPreservesOldLockedPointerUntilNextCorrectionLocks()throws Exception {
        var c=prepareFor(109,"100");lock(c);long header=review(c.review()).get("review_id").asLong();assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);
        long second=sql.queryForObject("select id from performance_review_versions where review_id=? and version_no=2",Long.class,header);var correction=new Case(c.cycle(),c.assignment(),second);submit(correction);assertThat(action(second,"APPROVE",member(103))).isEqualTo(204);
        long approval=review(second).get("approval_decision_id").asLong();assertThat(action(second,"CANCEL",member(103))).isEqualTo(204);
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,header)).isEqualTo(1);
        String immutable=sql.queryForObject("select to_jsonb(v)::text from performance_review_versions v where id=?",String.class,second);
        assertThat(action(second,"CORRECT",member(101))).isEqualTo(204);long third=sql.queryForObject("select id from performance_review_versions where review_id=? and version_no=3",Long.class,header);
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,header)).isEqualTo(1);lock(new Case(c.cycle(),c.assignment(),third));
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,header)).isEqualTo(3);
        assertThat(sql.queryForObject("select to_jsonb(v)::text from performance_review_versions v where id=?",String.class,second)).isEqualTo(immutable);
        assertThat(review(second).get("approval_decision_id").asLong()).isEqualTo(approval);assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");
    }

    @Test void v70NeverSkipsAnUnfinishedCorrectionAndRollsBackLock()throws Exception {
        var c=prepareFor(108,"100");lock(c);assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);long h=review(c.review()).get("review_id").asLong();
        long third=sql.queryForObject("insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,created_by_id,revision_reason) select review_id,3,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,101,'Native unfinished predecessor fixture' from performance_review_versions where review_id=? and version_no=2 returning id",Long.class,h);
        // The synthetic native version carries the same known immutable source scope as v2.
        sql.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) select 'PerformanceReview',?,'CREATE_VERSION',101,'member101',after_data,'Known native fixture scope',current_timestamp at time zone 'UTC' from audit_logs where entity_type='PerformanceReview' and action='CREATE_VERSION' and entity_id=(select id from performance_review_versions where review_id=? and version_no=2) order by id limit 1",third,h);
        var v3=new Case(c.cycle(),c.assignment(),third);submit(v3);assertThat(action(third,"APPROVE",member(103))).isEqualTo(204);assertThat(action(third,"LOCK",member(103))).isEqualTo(409);
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,h)).isEqualTo(1);assertThat(review(third).get("status").asText()).isEqualTo("APPROVED");assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='LOCK'",Integer.class,third)).isZero();
    }
    @Test void invalidLineageRollsBackAssessmentMembershipAndAuditAcrossRealRequestTransaction()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"100");wrongProof=true;assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(409);
        assertThat(sql.queryForObject("select count(*) from kpi_assessments where assignment_id=?",Integer.class,c.assignment())).isZero();assertThat(review(c.review()).get("results").size()).isZero();assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='VERIFY'",Integer.class,c.review())).isZero();
    }
    List<Integer> race(Callable<Integer> first,Callable<Integer> second)throws Exception {
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->{gate.await();return first.call();});var b=pool.submit(()->{gate.await();return second.call();});gate.countDown();return List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));}finally{pool.shutdownNow();}
    }
    @Test void assessmentAndApprovalRacesHaveOneWinnerWithoutDuplicateProofs()throws Exception {
        var c=prepareFor(112,"100");start(c);var a=assessment(c,"100");var b=assessment(c,"100");String manager=member(101);assertThat(race(()->reviewWrite("/"+c.review()+"/assessments",a,manager,false),()->reviewWrite("/"+c.review()+"/assessments",b,manager,false))).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from kpi_assessments where assignment_id=?",Integer.class,c.assignment())).isEqualTo(1);comment(c.review());assertThat(action(c.review(),"SUBMIT",manager)).isEqualTo(204);
        var approve=actionBody(c.review(),"APPROVE");var returned=actionBody(c.review(),"RETURN_FOR_REVISION");String hr=member(103);
        assertThat(race(()->reviewWrite("/"+c.review()+"/actions",approve,hr,false),()->reviewWrite("/"+c.review()+"/actions",returned,hr,false))).containsExactlyInAnyOrder(204,409);
        assertThat(sql.queryForObject("select count(*) from performance_review_decisions where review_version_id=? and action in ('APPROVE','RETURN_FOR_REVISION')",Integer.class,c.review())).isEqualTo(1);
    }
    @Test void lockAndCorrectionNeverBothPublishFromSameSourceToken()throws Exception {
        var c=prepareFor(113,"100");submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);var lock=actionBody(c.review(),"LOCK");var correct=actionBody(c.review(),"CORRECT");String hr=member(103),manager=member(101);
        assertThat(race(()->reviewWrite("/"+c.review()+"/actions",lock,hr,false),()->reviewWrite("/"+c.review()+"/actions",correct,manager,false))).containsExactlyInAnyOrder(204,409);
        String status=review(c.review()).get("status").asText();assertThat(status).isIn("APPROVED","LOCKED");assertThat(sql.queryForObject("select count(*) from performance_review_versions where review_id=(select review_id from performance_review_versions where id=?)",Integer.class,c.review())).isEqualTo(status.equals("LOCKED")?1:2);
    }
    @Test void cancelAndSubmitSerializeAndPreserveEvidence()throws Exception {
        var c=prepareFor(114,"100");start(c);assess(c);comment(c.review());var submit=actionBody(c.review(),"SUBMIT");var cancel=actionBody(c.review(),"CANCEL");String manager=member(101);
        assertThat(race(()->reviewWrite("/"+c.review()+"/actions",submit,manager,false),()->reviewWrite("/"+c.review()+"/actions",cancel,manager,false))).containsExactlyInAnyOrder(204,409);assertThat(review(c.review()).get("results").size()).isEqualTo(1);assertThat(review(c.review()).get("status").asText()).isIn("CANCELLED","PENDING_APPROVAL");
    }
    @Test void readSnapshotCannotLeakNewTeamTermsAfterAuthorization()throws Exception {
        LocalDate today=LocalDate.now(ZONE);
        // Preserve both source revisions inside one monthly cycle on the first two month days.
        LocalDate transfer=today.getDayOfMonth()<=2?today.withDayOfMonth(1).minusDays(1):today;
        int offset=java.time.YearMonth.from(transfer).equals(java.time.YearMonth.from(today))?0:-1;
        long c=cycle(offset);sql.update("update performance_cycles set status='OPEN',assignment_deadline=now()+interval '5 years',progress_cutoff=now()+interval '6 years',review_deadline=now()+interval '7 years' where id=?",c);
        long d=definition(),assignment=createFor(115,c,d,"100",transfer.minusDays(1));assertThat(reviewWrite("",Map.of("employeeId",115,"cycleId",c,"reason","Read consistency fixture"),member(101),false)).isEqualTo(204);long v=sql.queryForObject("select id from performance_review_versions where employee_id=115 and cycle_id=?",Long.class,c);sql.update("update roles set default_scope='TEAM' where id=101");
        var reached=new CountDownLatch(1);var release=new CountDownLatch(1);var once=new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doAnswer(inv->{Object result=inv.callRealMethod();if(once.compareAndSet(false,true)){reached.countDown();if(!release.await(20,TimeUnit.SECONDS))throw new AssertionError("Read race barrier timed out");}return result;}).when(sql).queryForObject(org.mockito.ArgumentMatchers.eq("select coalesce(max(id),0) from audit_logs where entity_type='PerformanceReview' and entity_id=?"),org.mockito.ArgumentMatchers.eq(Long.class),org.mockito.ArgumentMatchers.anyLong());
        var pool=Executors.newSingleThreadExecutor();String reader=member(101);try{var response=pool.submit(()->reviewResponse(v,reader));assertThat(reached.await(20,TimeUnit.SECONDS)).isTrue();
            sql.update("update employee_assignments set effective_to=? where employee_id=115",transfer);sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance) values(115,101,102,101,?,'Read race transfer','EMPLOYEE','INITIAL')",transfer);
            assertThat(write("/"+assignment+"/revisions",revision(assignment,d,"100",transfer),owner())).isEqualTo(204);release.countDown();var old=response.get(20,TimeUnit.SECONDS);assertThat(old.getStatus()).as(old.getContentAsString()).isEqualTo(200);assertThat(json.readTree(old.getContentAsByteArray()).get("assignments").get(0).get("target_value").asText()).isEqualTo("100.1234567890123456789");
            assertThat(reviewResponse(v,reader).getStatus()).isEqualTo(404);
        }finally{release.countDown();pool.shutdownNow();}
    }
}
