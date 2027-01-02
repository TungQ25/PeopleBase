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
@org.springframework.context.annotation.Import(KPIReviewApiTests.Evidence.class)
class KPIReviewApiTests {
    @Autowired MockMvc mvc; @Autowired JdbcTemplate sql; @Autowired ObjectMapper json;
    @Autowired UserAccountRepository accounts; @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r){
        String schema="kpi_reviews",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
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
        FIXTURES.clear();evidenceReady=true;wrongProof=false;
        grant(101,"kpi.view","kpi.review","kpi.verify","kpi.override_score","kpi.correct_review","kpi.cancel_review");
        grant(102,"kpi.view","kpi.approve","kpi.lock_review","kpi.review","kpi.assign","kpi.reroute_review","kpi.correct_review","kpi.cancel_review");
    }
    org.springframework.mock.web.MockHttpServletResponse reviewResponse(long id,String token)throws Exception{return mvc.perform(get("/api/kpi-reviews/"+id).header("Authorization","Bearer "+token)).andReturn().getResponse();}
    JsonNode review(long id)throws Exception {var r=reviewResponse(id,owner());assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    int reviewWrite(String suffix,Object body,String token,boolean put)throws Exception{return mvc.perform((put?put("/api/kpi-reviews"+suffix):post("/api/kpi-reviews"+suffix)).header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus();}
    void evaluating(long c){sql.update("update performance_cycles set assignment_deadline=now()-interval '2 minutes',progress_cutoff=now()-interval '1 minute',review_deadline=now()+interval '1 day',status='EVALUATING' where id=?",c);}
    record Case(long cycle,long assignment,long review){}
    Case prepare(String weight)throws Exception {return prepareFor(102,weight);}
    Case prepareFor(long employee,String weight)throws Exception {long c=cycle(0),id=createFor(employee,c,definition(),weight,LocalDate.now(ZONE));activate(id);evaluating(c);assertThat(reviewWrite("",Map.of("employeeId",employee,"cycleId",c,"reason","Prepare review"),member(101),false)).isEqualTo(204);long v=sql.queryForObject("select max(v.id) from performance_review_versions v where employee_id=? and cycle_id=?",Long.class,employee,c);return new Case(c,id,v);}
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

    @Test @Transactional void bulkAssessmentValidationKeepsExactMembershipWithReversedInputAndRejectsDuplicates()throws Exception {
        long c=cycle(0),first=create(c,definition(),"50",LocalDate.now(ZONE)),second=create(c,definition(),"50",LocalDate.now(ZONE));activate(first);activate(second);evaluating(c);
        assertThat(reviewWrite("",Map.of("employeeId",102,"cycleId",c,"reason","Two independent assessment sources"),member(101),false)).isEqualTo(204);
        long v=sql.queryForObject("select id from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c);var a=new Case(c,first,v);start(a);assess(a);assess(new Case(c,second,v));
        var ids=sql.queryForList("select assessment_id from performance_review_results where review_version_id=? order by assignment_id desc",Long.class,v);
        var beforeDuplicate=review(v);
        assertThat(reviewWrite("/"+v+"/results",Map.of("version",beforeDuplicate.get("version").asText(),"assessmentIds",List.of(ids.getFirst(),ids.getFirst()),"reason","Duplicate must roll back"),member(101),true)).as("Existing Results contract rejects duplicate IDs as a business rule before writes").isEqualTo(400);
        assertThat(review(v)).as("Rejected duplicate membership must preserve the exact Review and results").isEqualTo(beforeDuplicate);
        assertThat(reviewWrite("/"+v+"/results",Map.of("version",review(v).get("version").asText(),"assessmentIds",ids,"reason","Exact reversed input"),member(101),true)).isEqualTo(204);
        assertThat(new java.math.BigDecimal(review(v).get("final_kpi_score").asText())).isEqualByComparingTo("100");comment(v);assertThat(action(v,"SUBMIT",member(101))).isEqualTo(204);assertThat(action(v,"APPROVE",member(103))).isEqualTo(204);assertThat(action(v,"LOCK",member(103))).isEqualTo(204);
    }
    @Test @Transactional void v69AddsExactlySixActivePermissionsWithNoDefaultGrant(){
        var codes=List.of("kpi.verify","kpi.override_score","kpi.lock_review","kpi.correct_review","kpi.reroute_review","kpi.cancel_review");
        for(String code:codes)assertThat(sql.queryForObject("select count(*) from permissions where active and code=?",Integer.class,code)).isEqualTo(1);
        // The explicit grants in this fixture are never mistaken for migration defaults.
        assertThat(sql.queryForObject("select count(*) from management_level_permissions m join permissions p on p.id=m.permission_id where p.code in ('kpi.verify','kpi.override_score','kpi.lock_review','kpi.correct_review','kpi.reroute_review','kpi.cancel_review')",Integer.class)).isZero();
    }
    @Test @Transactional void underweightMayPrepareButCannotEnterReview()throws Exception {var c=prepare("99.999999999999999999");assertThat(action(c.review(),"START",member(101))).isEqualTo(409);assertThat(review(c.review()).get("status").asText()).isEqualTo("DRAFT");}
    @Test @Transactional void reportedProgressNeverBecomesVerifiedActual()throws Exception {var c=prepare("100");start(c);comment(c.review());assertThat(action(c.review(),"SUBMIT",member(101))).isEqualTo(409);assertThat(review(c.review()).get("final_kpi_score").isNull()).isTrue();assertThat(sql.queryForObject("select count(*) from kpi_assessments where assignment_id=?",Integer.class,c.assignment())).isZero();}
    @Test @Transactional void exactAssessmentSubmitIndependentApprovalAndSeparateLock()throws Exception {
        var c=prepare("100");submit(c);assertThat(review(c.review()).get("final_kpi_score").asText()).isEqualTo("100.00");assertThat(review(c.review()).get("rating").asText()).isEqualTo("B");
        grant(101,"kpi.approve","kpi.lock_review");assertThat(action(c.review(),"APPROVE",member(101))).isEqualTo(403);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);
        assertThat(review(c.review()).get("status").asText()).isEqualTo("APPROVED");assertThat(action(c.review(),"LOCK",member(103))).isEqualTo(204);assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");
        assertThat(sql.queryForObject("select count(*) from kpi_bonus_awards",Integer.class)).isZero();assertThat(sql.queryForObject("select count(*) from performance_review_decisions where review_version_id=?",Integer.class,c.review())).isEqualTo(2);
    }
    @Test @Transactional void approvalNeedsVerifiedEvidenceAndCommentWithoutInventingMandatoryExtraReason()throws Exception {
        var c=prepare("100");start(c);assess(c);comment(c.review());
        for(String step:List.of("SUBMIT","APPROVE","LOCK")){var body=actionBody(c.review(),step);body.remove("reason");assertThat(reviewWrite("/"+c.review()+"/actions",body,member(step.equals("SUBMIT")?101:103),false)).isEqualTo(204);}
        assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");
    }
    @Test @Transactional void verificationAndOverrideNeedTheirOwnNonSelfGrants()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"100.1234567890123456789");sql.update("delete from role_permissions where role_id=101 and permission_id=(select id from permissions where code='kpi.verify')");
        assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(403);grant(101,"kpi.verify");body.put("overrideScore","120");sql.update("delete from role_permissions where role_id=101 and permission_id=(select id from permissions where code='kpi.override_score')");
        assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(403);grant(101,"kpi.override_score");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(204);
        var r=review(c.review());assertThat(r.get("results").get(0).get("computed_score").asText()).isEqualTo("100");assertThat(r.get("final_kpi_score").asText()).isEqualTo("120.00");assertThat(r.get("rating").asText()).isEqualTo("S");
    }
    @Test @Transactional void canonicalEvidenceMismatchRollsBackAssessmentMembershipAndAudit()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"100");body.put("verifiedActual","101");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(409);
        assertThat(sql.queryForObject("select count(*) from kpi_assessments where assignment_id=?",Integer.class,c.assignment())).isZero();assertThat(review(c.review()).get("results").size()).isZero();
    }
    @Test @Transactional void binaryRequiresExplicitOutcomeAndManualUsesEvidenceWithoutPrematureAggregate()throws Exception {
        long c=cycle(0);var ids=new ArrayList<Long>();for(String method:List.of("BINARY","MANUAL")){long d=sql.queryForObject("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) values(?,1,?,'COUNT',?,'MANUAL','NONE',101) returning id",Long.class,"METHOD_"+UUID.randomUUID(),method,method);long a=create(c,d,"50",LocalDate.now(ZONE));activate(a);ids.add(a);}evaluating(c);
        assertThat(reviewWrite("",Map.of("employeeId",102,"cycleId",c,"reason","Method evidence"),member(101),false)).isEqualTo(204);long v=sql.queryForObject("select id from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c);assertThat(action(v,"START",member(101))).isEqualTo(204);
        var binary=new LinkedHashMap<String,Object>(Map.of("version",review(v).get("version").asText(),"assignmentId",ids.get(0),"assignmentRevision",1,"evidenceId",fixture(ids.get(0),java.math.BigDecimal.ZERO,false),"verifiedActual","0","reason","Explicit binary evidence","idempotencyKey",UUID.randomUUID().toString()));
        assertThat(reviewWrite("/"+v+"/assessments",binary,member(101),false)).isEqualTo(409);binary.put("achieved",false);assertThat(reviewWrite("/"+v+"/assessments",binary,member(101),false)).isEqualTo(204);assertThat(review(v).get("final_kpi_score").isNull()).isTrue();
        var manual=new LinkedHashMap<String,Object>(Map.of("version",review(v).get("version").asText(),"assignmentId",ids.get(1),"assignmentRevision",1,"evidenceId",fixture(ids.get(1),null,null),"manualScore","140.123456789","reason","Evidence based manual score","idempotencyKey",UUID.randomUUID().toString()));
        assertThat(reviewWrite("/"+v+"/assessments",manual,member(101),false)).isEqualTo(204);assertThat(review(v).get("final_kpi_score").asText()).isEqualTo("70.06");
        binary.put("version",review(v).get("version").asText());binary.put("overrideScore","120");binary.put("idempotencyKey",UUID.randomUUID().toString());assertThat(reviewWrite("/"+v+"/assessments",binary,member(101),false)).isEqualTo(204);assertThat(review(v).get("final_kpi_score").asText()).isEqualTo("130.06");assertThat(sql.queryForObject("select count(*) from kpi_assessments where cycle_id=?",Integer.class,c)).isEqualTo(3);
    }
    @Test @Transactional void unavailableEvidenceFailsClosedBeforeWriter()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"100");evidenceReady=false;
        var response=mvc.perform(post("/api/kpi-reviews/"+c.review()+"/assessments").header("Authorization","Bearer "+member(101)).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(503);var error=json.readTree(response.getContentAsByteArray());assertThat(error.get("status").asInt()).isEqualTo(503);assertThat(error.get("path").asText()).isEqualTo("/api/kpi-reviews/"+c.review()+"/assessments");
        assertThat(review(c.review()).get("results").size()).isZero();
    }
    @Test @Transactional void managerCommentIsMandatoryAndAssessmentRetriesAreIdempotent()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"100");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(204);assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(204);
        assertThat(action(c.review(),"SUBMIT",member(101))).isEqualTo(409);body.put("verifiedActual","1");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(409);comment(c.review());assertThat(action(c.review(),"SUBMIT",member(101))).isEqualTo(204);
    }
    @Test @Transactional void idempotencyComparisonPreservesEveryDecimalDigit()throws Exception {
        var c=prepare("100");start(c);var body=assessment(c,"9007199254740993.123456789");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(204);
        assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(204);body.put("verifiedActual","9007199254740993.123456788");assertThat(reviewWrite("/"+c.review()+"/assessments",body,member(101),false)).isEqualTo(409);
        assertThat(sql.queryForObject("select verified_actual::text from kpi_assessments where assignment_id=?",String.class,c.assignment())).isEqualTo("9007199254740993.123456789");
    }
    @Test @Transactional void decisionsRetryWithoutDuplicatingAndRejectKeyReuse()throws Exception {
        var c=prepare("100");var started=actionBody(c.review(),"START");assertThat(reviewWrite("/"+c.review()+"/actions",started,member(101),false)).isEqualTo(204);assertThat(reviewWrite("/"+c.review()+"/actions",started,member(101),false)).isEqualTo(204);assess(c);comment(c.review());var body=actionBody(c.review(),"SUBMIT");assertThat(reviewWrite("/"+c.review()+"/actions",body,member(101),false)).isEqualTo(204);assertThat(reviewWrite("/"+c.review()+"/actions",body,member(101),false)).isEqualTo(204);
        body.put("reason","Changed payload");assertThat(reviewWrite("/"+c.review()+"/actions",body,member(101),false)).isEqualTo(409);assertThat(sql.queryForObject("select count(*) from performance_review_decisions where review_version_id=?",Integer.class,c.review())).isEqualTo(1);
    }
    @Test @Transactional void historicalScopeAndExactSourcesDoNotFollowTheEmployeesNewTeam()throws Exception {
        LocalDate now=LocalDate.now(ZONE),today=now.getDayOfMonth()==1?now.minusDays(1):now;
        long c=cycle(today.getMonth()==now.getMonth()?0:-1),d=definition(),assignment=create(c,d,"100",today.minusDays(1));
        assertThat(reviewWrite("",Map.of("employeeId",102,"cycleId",c,"reason","Original team scope"),member(101),false)).isEqualTo(204);long first=sql.queryForObject("select id from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c);comment(first);assertThat(action(first,"CANCEL",member(101))).isEqualTo(204);
        sql.update("update employee_assignments set effective_to=? where employee_id=102",today);sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance) values(102,101,102,101,?,'Explicit transfer fixture','EMPLOYEE','INITIAL')",today);
        assertThat(write("/"+assignment+"/revisions",revision(assignment,d,"100",today),owner())).isEqualTo(204);evaluating(c);var corrected=actionBody(first,"CORRECT");corrected.put("reviewerId",103);assertThat(reviewWrite("/"+first+"/actions",corrected,member(103),false)).isEqualTo(204);
        long second=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c);
        // Appointment is already live in both the fixture organization's UTC date and KPI's Vietnam date.
        sql.update("update employee_assignments set management_level='TEAM_MANAGER' where employee_id=103");sql.update("insert into manager_assignments(manager_id,team_id,management_level,effective_from) values(103,102,'TEAM_MANAGER',?)",today.minusDays(1));
        sql.update("update roles set default_scope='TEAM' where id in (101,102)");
        assertThat(reviewResponse(first,member(103)).getStatus()).isEqualTo(404);var visible=json.readTree(reviewResponse(second,member(103)).getContentAsByteArray());assertThat(visible.get("history").size()).isEqualTo(1);assertThat(visible.get("history").get(0).get("id").asLong()).isEqualTo(second);
        var old=reviewResponse(first,member(101));assertThat(old.getStatus()).as(old.getContentAsString()).isEqualTo(200);var historical=json.readTree(old.getContentAsByteArray());assertThat(historical.get("assignments").get(0).get("target_value").asText()).isEqualTo("100.1234567890123456789");assertThat(historical.get("history").size()).isEqualTo(1);
        var forbidden=actionBody(first,"CORRECT");assertThat(reviewWrite("/"+first+"/actions",forbidden,member(101),false)).isEqualTo(403);
    }
    @Test @Transactional void approvedCancellationRequiresBothLiveScopedPermissionsAndIndependentEmployee()throws Exception {
        var c=prepare("100");submit(c);assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);
        assertThat(action(c.review(),"CANCEL",member(101))).isEqualTo(403);
        grant(101,"kpi.approve");assertThat(action(c.review(),"CANCEL",member(101))).isEqualTo(403);
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,102,now()-interval '1 day',now()+interval '1 day',101,'Anti-self fixture')");
        assertThat(action(c.review(),"CANCEL",member(102))).isEqualTo(403);assertThat(action(c.review(),"CANCEL",owner())).isEqualTo(403);
        sql.update("delete from role_permissions where role_id=102 and permission_id=(select id from permissions where code='kpi.approve')");
        assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(403);grant(102,"kpi.approve");
        sql.update("delete from role_permissions where role_id=102 and permission_id=(select id from permissions where code='kpi.cancel_review')");
        assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(403);
        sql.update("insert into roles(id,code,name,default_scope) values(104,'NARROW_CANCEL','Narrow cancel','TEAM')");grant(104,"kpi.cancel_review");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(103,104,now()-interval '1 day',now()+interval '1 day',101,'No mixing scope fixture')");
        assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(403);grant(102,"kpi.cancel_review");
        sql.update("update roles set default_scope='TEAM' where id=102");assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(403);
        sql.update("update roles set default_scope='ORGANIZATION' where id=102");
        var blank=actionBody(c.review(),"CANCEL");blank.put("reason"," ");assertThat(reviewWrite("/"+c.review()+"/actions",blank,member(103),false)).isEqualTo(400);
        sql.update("update account_roles set valid_to=now()-interval '1 second' where account_id=103 and role_id=102");
        assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(403);
        assertThat(review(c.review()).get("status").asText()).isEqualTo("APPROVED");
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='CANCEL'",Integer.class,c.review())).isZero();
    }
    @Test @Transactional void approvedCancellationCapabilitiesAndWriterRequireProtectedOverride()throws Exception {
        grant(103,"kpi.review","kpi.view","kpi.verify","kpi.update_protected","kpi.view_protected");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(104,103,now()-interval '1 day',now()+interval '1 day',101,'Protected reviewer fixture')");
        grant(102,"kpi.view_protected","kpi.update_protected");
        long cycle=cycle(0),assignment=createFor(105,cycle,definition(),"100",LocalDate.now(ZONE));activate(assignment);evaluating(cycle);
        assertThat(reviewWrite("",Map.of("employeeId",105,"cycleId",cycle,"reason","Protected review"),member(104),false)).isEqualTo(204);
        long id=sql.queryForObject("select id from performance_review_versions where employee_id=105 and cycle_id=?",Long.class,cycle);var c=new Case(cycle,assignment,id);
        assertThat(action(id,"START",member(104))).isEqualTo(204);assertThat(reviewWrite("/"+id+"/assessments",assessment(c,"100"),member(104),false)).isEqualTo(204);
        assertThat(reviewWrite("/"+id+"/narrative",Map.of("version",review(id).get("version").asText(),"reviewerComment","Protected qualitative assessment","reason","Protected assessment commentary"),member(104),true)).isEqualTo(204);
        assertThat(action(id,"SUBMIT",member(104))).isEqualTo(204);assertThat(action(id,"APPROVE",member(103))).isEqualTo(204);
        sql.update("delete from role_permissions where role_id=102 and permission_id=(select id from permissions where code='kpi.update_protected')");
        var denied=json.readTree(reviewResponse(id,member(103)).getContentAsByteArray());assertThat(denied.get("actions").toString()).doesNotContain("CANCEL");
        assertThat(action(id,"CANCEL",member(103))).isEqualTo(403);grant(102,"kpi.update_protected");
        var allowed=json.readTree(reviewResponse(id,member(103)).getContentAsByteArray());assertThat(allowed.get("actions").toString()).contains("CANCEL");
        assertThat(action(id,"CANCEL",member(103))).isEqualTo(204);assertThat(review(id).get("approval_decision_id").isNull()).isFalse();
    }
    @Test @Transactional void approvedCancellationRejectsStaleTokenAndKeepsLockedVersionClosed()throws Exception {
        var c=prepare("100");submit(c);var stale=actionBody(c.review(),"CANCEL");assertThat(action(c.review(),"APPROVE",member(103))).isEqualTo(204);
        assertThat(reviewWrite("/"+c.review()+"/actions",stale,member(103),false)).isEqualTo(409);
        assertThat(action(c.review(),"LOCK",member(103))).isEqualTo(204);assertThat(action(c.review(),"CANCEL",member(103))).isEqualTo(409);
        assertThat(json.readTree(reviewResponse(c.review(),member(103)).getContentAsByteArray()).get("actions").toString()).doesNotContain("CANCEL");
    }
    @Test @Transactional void returnPreservesVersionAndRequiresNewRevision()throws Exception {
        var c=prepare("100");submit(c);assertThat(action(c.review(),"RETURN_FOR_REVISION",member(103))).isEqualTo(204);assertThat(action(c.review(),"START",member(101))).isEqualTo(409);
        assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);assertThat(review(c.review()).get("status").asText()).isEqualTo("RETURNED_FOR_REVISION");assertThat(sql.queryForObject("select max(version_no) from performance_review_versions where review_id=(select review_id from performance_review_versions where id=?)",Integer.class,c.review())).isEqualTo(2);
    }
    @Test @Transactional void lockedCorrectionKeepsPublishedPointerUntilReapprovalAndRelock()throws Exception {
        var c=prepare("100");lock(c);long review=review(c.review()).get("review_id").asLong();assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);
        long next=sql.queryForObject("select id from performance_review_versions where review_id=? and version_no=2",Long.class,review);assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,review)).isEqualTo(1);
        var correction=new Case(c.cycle(),c.assignment(),next);lock(correction);assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,review)).isEqualTo(2);assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");
    }
    @Test @Transactional void correctionCanExplicitlyRerouteAnUnavailablePreviousReviewer()throws Exception {
        var c=prepare("100");lock(c);sql.update("update employees set status='TEMPORARILY_INACTIVE' where id=101");var body=actionBody(c.review(),"CORRECT");body.put("reviewerId",103);assertThat(reviewWrite("/"+c.review()+"/actions",body,member(103),false)).isEqualTo(204);
        long next=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c.cycle());assertThat(review(next).get("reviewer_id").asLong()).isEqualTo(103);assertThat(review(next).get("reroute_decision_id").isNull()).isFalse();assertThat(action(next,"START",member(103))).isEqualTo(204);
    }
    @Test @Transactional void unresolvedReviewIssueBlocksFormalReviewWithoutAutoResolution()throws Exception {
        var c=prepare("100");long issue=sql.queryForObject("insert into performance_issues(cycle_id,employee_id,review_version_id,code,blocking,detail,created_by_id) values(?,102,?,'SOURCE_VERSION_CONFLICT',true,'Unresolved canonical source',101) returning id",Long.class,c.cycle(),c.review());
        assertThat(action(c.review(),"START",member(101))).isEqualTo(409);assertThat(sql.queryForObject("select resolved_at is null from performance_issues where id=?",Boolean.class,issue)).isTrue();
        sql.update("update performance_issues set resolved_by_id=103,resolved_at=clock_timestamp(),resolution_reason='Canonical fixture source reconciled' where id=?",issue);assertThat(action(c.review(),"START",member(101))).isEqualTo(204);
    }
    @Test @Transactional void returnedCorrectionCanRetryWithoutSkippingAnActiveVersion()throws Exception {
        var c=prepare("100");lock(c);assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);long h=review(c.review()).get("review_id").asLong();long second=sql.queryForObject("select id from performance_review_versions where review_id=? and version_no=2",Long.class,h);
        var v2=new Case(c.cycle(),c.assignment(),second);submit(v2);assertThat(action(second,"RETURN_FOR_REVISION",member(103))).isEqualTo(204);assertThat(action(second,"CORRECT",member(101))).isEqualTo(204);long third=sql.queryForObject("select id from performance_review_versions where review_id=? and version_no=3",Long.class,h);
        assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,h)).isEqualTo(1);lock(new Case(c.cycle(),c.assignment(),third));assertThat(sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,h)).isEqualTo(3);
    }
    @Test @Transactional void cancelPreservesEvidenceAndPreventsDirectReopen()throws Exception {
        var c=prepare("100");start(c);assess(c);assertThat(action(c.review(),"CANCEL",member(101))).isEqualTo(204);assertThat(review(c.review()).get("results").size()).isEqualTo(1);assertThat(action(c.review(),"START",member(101))).isEqualTo(409);
    }
    @Test @Transactional void lockedCannotCancelOrMutateNarrative()throws Exception {var c=prepare("100");lock(c);assertThat(action(c.review(),"CANCEL",member(101))).isEqualTo(409);assertThat(reviewWrite("/"+c.review()+"/narrative",Map.of("version",review(c.review()).get("version").asText(),"reviewerComment","Changed","reason","Forbidden"),member(101),true)).isEqualTo(409);}
    @Test @Transactional void rerouteCreatesVersionAndPinsIndependentAlternateWithoutChangingReportingLines()throws Exception {
        var c=prepare("100");var body=actionBody(c.review(),"REROUTE");body.put("reviewerId",103);assertThat(reviewWrite("/"+c.review()+"/actions",body,member(103),false)).isEqualTo(204);
        long next=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c.cycle());assertThat(review(next).get("reviewer_id").asLong()).isEqualTo(103);assertThat(review(next).get("reroute_decision_id").isNull()).isFalse();assertThat(review(c.review()).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(sql.queryForObject("select count(*) from manager_assignments where manager_id=101 and team_id=101",Integer.class)).isEqualTo(1);assertThat(action(next,"START",member(101))).isEqualTo(403);assertThat(action(next,"START",member(103))).isEqualTo(204);
    }
    @Test @Transactional void missingManagerCanBeExplicitlyDesignatedBeforeAssignmentActivation()throws Exception {
        sql.update("update employee_assignments set team_id=101 where employee_id=108");sql.update("update manager_assignments set effective_to=? where manager_id=101",LocalDate.now(ZONE));
        long c=cycle(0),d=definition(),assignment=createFor(108,c,d,"100",LocalDate.now(ZONE));assertThat(read("/"+assignment,owner()).get("revision").get("reviewer_id").isNull()).isTrue();
        assertThat(reviewWrite("",Map.of("employeeId",108,"cycleId",c,"reason","Prepare explicit routing"),member(103),false)).isEqualTo(204);long v=sql.queryForObject("select id from performance_review_versions where employee_id=108 and cycle_id=?",Long.class,c);
        var route=actionBody(v,"REROUTE");route.put("reviewerId",103);assertThat(reviewWrite("/"+v+"/actions",route,member(103),false)).isEqualTo(204);
        assertThat(write("/"+assignment+"/revisions",revision(assignment,d,"100",LocalDate.now(ZONE)),owner())).isEqualTo(204);assertThat(read("/"+assignment,owner()).get("revision").get("reviewer_id").asLong()).isEqualTo(103);activate(assignment);evaluating(c);
        long next=sql.queryForObject("select max(id) from performance_review_versions where employee_id=108 and cycle_id=?",Long.class,c);assertThat(action(next,"START",member(103))).isEqualTo(204);
        assertThat(sql.queryForObject("select count(*) from manager_assignments where manager_id=103",Integer.class)).isZero();
    }
    @Test @Transactional void rootOwnerAndSubjectCannotOperateReviewAndSelfIsNotManagementRead()throws Exception {var c=prepare("100");grant(102,"kpi.review");assertThat(action(c.review(),"START",owner())).isEqualTo(403);assertThat(action(c.review(),"START",member(102))).isEqualTo(403);assertThat(reviewResponse(c.review(),member(102)).getStatus()).isEqualTo(403);}
    @Test @Transactional void staleSourceTokenUnknownFieldsAndPrematureCycleAreBlocked()throws Exception {
        var c=prepare("100");var body=actionBody(c.review(),"START");comment(c.review());assertThat(reviewWrite("/"+c.review()+"/actions",body,member(101),false)).isEqualTo(409);
        body=actionBody(c.review(),"START");body.put("rating","S");assertThat(reviewWrite("/"+c.review()+"/actions",body,member(101),false)).isEqualTo(400);
        sql.update("update performance_cycles set status='OPEN' where id=?",c.cycle());assertThat(action(c.review(),"START",member(101))).isEqualTo(409);
        sql.update("update performance_cycles set status='EVALUATING',assignment_deadline=now()-interval '3 minutes',progress_cutoff=now()-interval '2 minutes',review_deadline=now()-interval '1 minute' where id=?",c.cycle());assertThat(action(c.review(),"START",member(101))).isEqualTo(409);
    }
    @Test @Transactional void reviewerRevocationAndPrimaryScopeAreRechecked()throws Exception {
        var c=prepare("100");sql.update("update roles set default_scope='SELF' where id=101");assertThat(action(c.review(),"START",member(101))).isEqualTo(403);
        sql.update("update roles set default_scope='ORGANIZATION' where id=101");sql.update("update account_roles set valid_to=now()-interval '1 second' where account_id=101 and role_id=101");assertThat(action(c.review(),"START",member(101))).isEqualTo(403);
    }
    @Test @Transactional void resignedSubjectWithoutAccountCanReviewValidHistoricalActivePeriod()throws Exception {
        var c=prepare("100");sql.update("delete from user_accounts where id=102");sql.update("update employees set status='RESIGNED',termination_date=? where id=102",LocalDate.now(ZONE));
        sql.update("insert into employee_status_periods(employee_id,status,effective_from,effective_to,actor_username) values(102,'ACTIVE',?,?,'Historical HR evidence')",LocalDate.now(ZONE).minusDays(10),LocalDate.now(ZONE).plusDays(1));
        start(c);assess(c);assertThat(review(c.review()).get("final_kpi_score").asText()).isEqualTo("100.00");
    }
    @Test @Transactional void inactiveWithoutHistoricalResolutionIsNotAutoExempt()throws Exception {
        var c=prepare("100");sql.update("update employees set status='TEMPORARILY_INACTIVE' where id=102");assertThat(action(c.review(),"START",member(101))).isEqualTo(409);assertThat(review(c.review()).get("outcome").asText()).isEqualTo("SCORED");assertThat(review(c.review()).get("final_kpi_score").isNull()).isTrue();
    }
    @Test @Transactional void protectedReviewNeedsIndependentReadAndWriteOverrides()throws Exception {
        grant(103,"kpi.review","kpi.view","kpi.verify","kpi.update_protected");sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(104,103,now()-interval '1 day',now()+interval '1 day',101,'Explicit reviewer for HR head')");
        long c=cycle(0),id=createFor(105,c,definition(),"100",LocalDate.now(ZONE));activate(id);evaluating(c);assertThat(reviewWrite("",Map.of("employeeId",105,"cycleId",c,"reason","Protected reviewer"),member(104),false)).isEqualTo(204);long v=sql.queryForObject("select id from performance_review_versions where employee_id=105 and cycle_id=?",Long.class,c);
        assertThat(reviewResponse(v,member(103)).getStatus()).isEqualTo(404);grant(102,"kpi.view_protected");assertThat(reviewResponse(v,member(103)).getStatus()).isEqualTo(200);
        sql.update("delete from role_permissions where role_id=103 and permission_id=(select id from permissions where code='kpi.update_protected')");assertThat(action(v,"START",member(104))).isEqualTo(403);grant(103,"kpi.update_protected");assertThat(action(v,"START",member(104))).isEqualTo(204);
    }
    @Test @Transactional void finalizationUsesRequiredRosterRatherThanOnlyExistingReviews()throws Exception {
        var c=prepare("100");lock(c);var cycle=mvc.perform(get("/api/kpi-cycles/"+c.cycle()).header("Authorization","Bearer "+owner())).andReturn().getResponse();var body=Map.of("status","FINALIZED","version",json.readTree(cycle.getContentAsByteArray()).get("version").asText(),"reason","Missing required employees");
        assertThat(mvc.perform(post("/api/kpi-cycles/"+c.cycle()+"/transitions").header("Authorization","Bearer "+owner()).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus()).isEqualTo(409);
    }
    @Test @Transactional void finalizationRequiresAllLockedProofsAndRecordsActorAtomically()throws Exception {
        var c=prepare("100");lock(c);sql.update("update employees set employee_type_id=(select id from employee_types where code='PROBATION') where id<>102");
        var cycle=mvc.perform(get("/api/kpi-cycles/"+c.cycle()).header("Authorization","Bearer "+owner())).andReturn().getResponse();var body=Map.of("status","FINALIZED","version",json.readTree(cycle.getContentAsByteArray()).get("version").asText(),"reason","Complete required roster");
        assertThat(mvc.perform(post("/api/kpi-cycles/"+c.cycle()+"/transitions").header("Authorization","Bearer "+owner()).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(sql.queryForObject("select status from performance_cycles where id=?",String.class,c.cycle())).isEqualTo("FINALIZED");assertThat(sql.queryForObject("select finalized_at is not null and finalized_by_id is not null from performance_cycles where id=?",Boolean.class,c.cycle())).isTrue();assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);
        long next=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c.cycle());assertThat(action(next,"CANCEL",member(101))).isEqualTo(204);assertThat(action(next,"CORRECT",member(101))).isEqualTo(204);
        long retry=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c.cycle());lock(new Case(c.cycle(),c.assignment(),retry));assertThat(sql.queryForObject("select status from performance_cycles where id=?",String.class,c.cycle())).isEqualTo("FINALIZED");assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");
    }
    @Test @Transactional void postLockCorrectionKeepsOriginalDeadlineWithoutOpeningOrdinaryLateReview()throws Exception {
        var c=prepare("100");lock(c);sql.update("update performance_cycles set assignment_deadline=now()-interval '3 minutes',progress_cutoff=now()-interval '2 minutes',review_deadline=now()-interval '1 minute' where id=?",c.cycle());
        var deadline=sql.queryForObject("select review_deadline from performance_cycles where id=?",java.sql.Timestamp.class,c.cycle());assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);long next=sql.queryForObject("select max(id) from performance_review_versions where employee_id=102 and cycle_id=?",Long.class,c.cycle());lock(new Case(c.cycle(),c.assignment(),next));
        assertThat(sql.queryForObject("select review_deadline from performance_cycles where id=?",java.sql.Timestamp.class,c.cycle())).isEqualTo(deadline);assertThat(review(c.review()).get("status").asText()).isEqualTo("LOCKED");assertThat(sql.queryForObject("select count(*) from kpi_bonus_awards",Integer.class)).isZero();
    }
    @Test @Transactional void selfReadsOnlyEverLockedSafeSummaryAndKeepsOldDuringCorrection()throws Exception {
        var c=prepare("100");sql.update("insert into roles(id,code,name,default_scope) values(104,'MY_KPI','My KPI','SELF')");grant(104,"kpi.view");sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) values(102,104,now()-interval '1 day',now()+interval '1 day',101,'SELF read fixture')");
        String token=member(102);var get=get("/api/my-performance/reviews").header("Authorization","Bearer "+token);assertThat(json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsByteArray()).get("items").size()).isZero();
        lock(c);assertThat(action(c.review(),"CORRECT",member(101))).isEqualTo(204);var data=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsByteArray());assertThat(data.get("items").size()).isEqualTo(1);assertThat(data.toString()).contains("100.00","LOCKED").doesNotContain("comment","evidence","actor","reviewer","audit","bonus","idempotency");
        assertThat(data.get("items").get(0).size()).isEqualTo(8);
    }
}

