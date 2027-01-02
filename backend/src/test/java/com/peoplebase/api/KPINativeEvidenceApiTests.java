package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.attendance.service.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.dto.ManualAttendanceDtos.*;
import com.peoplebase.api.attendance.enums.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Real modern publications -> factory capture -> native verification. No evidence gateway test bean. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts="/kpi-native-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPINativeEvidenceApiTests {
 static class NativeClock extends Clock {
  Instant now=Instant.now();public Instant instant(){return now;}public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(now,z);}
 }
 @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false) static class Time {
  @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary NativeClock nativeClock(){return new NativeClock();}
 }
 @Autowired MockMvc mvc;@Autowired JdbcTemplate sql;@Autowired ObjectMapper json;@Autowired UserAccountRepository accounts;@Autowired JwtProperties jwt;
 @Autowired ScheduleCatalogService catalogs;@Autowired AttendanceCycleService cycles;@Autowired ScheduleAssignmentService assignments;
 @Autowired ScheduleGenerationService generation;@Autowired AttendancePolicyService policies;@Autowired ManualAttendanceService manual;
 @Autowired AttendancePeriodService periods;
 @Autowired NativeClock clock;
 @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
 @Autowired com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore bonusSources;
 @Autowired com.peoplebase.api.payroll.service.PayrollInputService payrollInputs;
 @Autowired com.peoplebase.api.payroll.service.PayrollInputConfirmationService inputConfirmations;
 @Autowired com.peoplebase.api.payroll.service.PayrollInputLockService inputLocks;
 @Autowired com.peoplebase.api.payroll.service.PayrollReadinessService payrollReadiness;
 @Autowired com.peoplebase.api.payroll.service.PayrollRunService payrollRuns;
 @Autowired com.peoplebase.api.employee.service.EmployeeService employees;
 @Autowired com.peoplebase.api.leave.service.LeaveRequestService leaveRequests;
 @Autowired com.peoplebase.api.leave.service.LeaveWorkflowService leaveWorkflow;
 @Autowired com.peoplebase.api.leave.service.LeaveQueryService leaveQueries;
 @Autowired com.peoplebase.api.overtime.service.OvertimePolicyService otPolicies;
 @Autowired com.peoplebase.api.overtime.service.OvertimeRequestService otRequests;
 @Autowired com.peoplebase.api.overtime.service.OvertimeWorkflowService otWorkflow;
 @Autowired com.peoplebase.api.overtime.service.OvertimeCalculationService otCalculation;
 @Autowired com.peoplebase.api.overtime.service.OvertimeConfirmationService otConfirmation;
 KPIReviewApiTests k;
 long employee;
 java.util.function.BiConsumer<Long,LocalDate> beforeLogs=(schedule,date)->{};
 Runnable afterLogs=()->{};
 Set<LocalDate> skipLogs=new HashSet<>();
 boolean skipFinalize;
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
  String schema="kpi_native_evidence",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
  r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
  r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
  r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
  String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
 }
 @BeforeEach void setup(){
  clock.now=Instant.now();k=new KPIReviewApiTests();k.mvc=mvc;k.sql=sql;k.json=json;k.accounts=accounts;k.jwt=jwt;k.permissions();
  beforeLogs=(schedule,date)->{};afterLogs=()->{};skipLogs.clear();skipFinalize=false;
  LocalDate joined=LocalDate.now(KPIReviewApiTests.ZONE).withDayOfMonth(1).minusMonths(1).minusDays(10);String unique=code();
  employee=id("insert into employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,status) values(?,?,'Native','Source',DATE '1990-01-01','OTHER','native@private.test','000','Test',decode(repeat('00',32),'hex'),?,(select id from employee_types where code='REGULAR'),?,'PENDING_ONBOARDING') returning id",unique,unique.toLowerCase(Locale.ROOT)+"@example.test",UUID.randomUUID().toString().replace("-","").repeat(2),joined);
  sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance) values(?,101,101,101,'EMPLOYEE',?,'Native source fixture','INITIAL_ONBOARDING')",employee,joined);
  employees.confirmJoin(employee,joined,"Native fixture actual join",null,org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(ApiTestSupport.OWNER,"",List.of()));
 }
 long id(String q,Object...args){return sql.queryForObject(q,Long.class,args);}
 String code(){return "N"+UUID.randomUUID().toString().replace("-","").substring(0,20).toUpperCase(Locale.ROOT);}
 record Case(long cycle,long assignment,long review,LocalDate date){}
 Case prepare(String metric,String unit,String source)throws Exception{return prepare(metric,unit,source,false);}
 Case prepare(String metric,String unit,String source,boolean fullCycle)throws Exception{return prepare(metric,unit,source,fullCycle,-1);}
 Case prepare(String metric,String unit,String source,boolean fullCycle,int offset)throws Exception{
  return prepare(metric,unit,source,fullCycle,offset,"HIGHER_IS_BETTER");
 }
 Case prepare(String metric,String unit,String source,boolean fullCycle,int offset,String method)throws Exception{
  LocalDate end=LocalDate.now(KPIReviewApiTests.ZONE).withDayOfMonth(1).plusMonths(offset+1).minusDays(1),day=fullCycle?end.withDayOfMonth(1):end.minusDays(6);
  // A complete seven-day observation includes six scheduled weekdays and an explicitly published Sunday.
  long c=k.cycle(offset);sql.update("update performance_cycles set status='OPEN',assignment_deadline=now()+interval '1 day',progress_cutoff=now()+interval '2 days',review_deadline=now()+interval '3 days' where id=?",c);var body=new LinkedHashMap<String,Object>(Map.of("code",code(),"name","Native metric","measurementUnit",unit,"scoringMethod",method,"aggregationMethod","SUM_VERIFIED_EVENTS","systemSource",source,"status","ACTIVE","expectedRevision",0,"reason","Explicit binding"));
  body.put("systemMetric",metric);body.put("observationRule",metric==null?null:"ASSIGNMENT_REVISION_WITHIN_CYCLE");
  var response=mvc.perform(post("/api/kpi-definitions").header("Authorization","Bearer "+k.owner()).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse();
  assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(204);
  long d=id("select id from kpi_definitions where code=?",body.get("code"));var assignment=k.draft(c,d,"100",day);assignment.put("employeeId",employee);assignment.put("targetValue",fullCycle?Long.toString(day.datesUntil(end.plusDays(1)).filter(date->date.getDayOfWeek()!=DayOfWeek.SUNDAY).count()):"6");assertThat(k.write("",assignment,k.owner())).isEqualTo(204);long a=id("select id from employee_kpi_assignments where employee_id=? and cycle_id=?",employee,c);k.activate(a);k.evaluating(c);
  assertThat(k.reviewWrite("",Map.of("employeeId",employee,"cycleId",c,"reason","Native review"),k.member(101),false)).isEqualTo(204);
  long v=id("select id from performance_review_versions where employee_id=? and cycle_id=?",employee,c);assertThat(k.action(v,"START",k.member(101))).isEqualTo(204);return new Case(c,a,v,day);
 }
 long publish(LocalDate day,int lateSeconds){
  String actor=ApiTestSupport.OWNER;
  LocalDate end=YearMonth.from(day).atEndOfMonth();
  clock.now=day.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
  long shift=catalogs.createShift(new ShiftCreateRequest(code(),"Native morning",AttendanceSlot.MORNING_SHIFT,day,null,LocalTime.of(8,0),LocalTime.NOON,LocalTime.of(7,30),LocalTime.of(8,30),LocalTime.of(11,30),LocalTime.of(12,30),(short)0,(short)0,"Native source fixture"),actor).id();
  var days=new ArrayList<WorkScheduleDayRequest>();for(short i=1;i<=6;i++)days.add(new WorkScheduleDayRequest(i,AttendanceSlot.MORNING_SHIFT,shift));
  long schedule=catalogs.createSchedule(new WorkScheduleCreateRequest(code(),"Native schedule",days,"Native source fixture"),actor).id();
  long ac=cycles.create(new CycleCreateRequest(code(),(short)1,null,(short)0,day,null,List.of(new InclusionCreateRequest(schedule,day,null)),"Native source fixture"),actor).id();
  assignments.create(employee,new AssignmentCreateRequest(schedule,day,"Native source fixture"),actor);
  if(id("select count(*) from attendance_policy_versions")==0)policies.create(new PolicyWriteRequest((short)3,LocalDate.of(2020,1,1),null,"Native source fixture"),actor);
  generation.generate(employee,new GenerateRequest(day,end.plusDays(1),"Native source fixture"),actor);
  long p=id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) select ?,?,?,id from user_accounts where username=? returning id",ac,day,end,actor);
  beforeLogs.accept(schedule,day);
  clock.now=Instant.now();
  for(LocalDate date:day.datesUntil(end.plusDays(1)).toList())if(date.getDayOfWeek()!=DayOfWeek.SUNDAY&&!skipLogs.contains(date)){
   manual.create(employee,new CreateManualLogRequest(date,AttendanceEventType.CHECK_IN,date.atTime(8,0).plusSeconds(lateSeconds).toInstant(ZoneOffset.UTC),"Native source fixture",code(),null),actor);
   manual.create(employee,new CreateManualLogRequest(date,AttendanceEventType.CHECK_OUT,date.atTime(12,0).toInstant(ZoneOffset.UTC),"Native source fixture",code(),null),actor);
  }
  afterLogs.run();
  if(skipFinalize)return p;
  periods.review(p,new StartReview(0L,"Native source fixture"),actor);periods.finalizePeriod(p,new FinalizeRequest(1L,"Native source fixture"),actor);return p;
 }
 org.springframework.mock.web.MockHttpServletResponse capture(Case c)throws Exception{return mvc.perform(post("/api/kpi-reviews/"+c.review+"/system-evidence").header("Authorization","Bearer "+k.member(101)).contentType("application/json").content(json.writeValueAsBytes(Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"reason","Capture official native publication","idempotencyKey",code())))).andReturn().getResponse();}
 @ParameterizedTest @CsvSource({"ATTENDED_DAYS,DAYS,6","LATE_COUNT,COUNT,6","LATE_MINUTES,MINUTES,9","EARLY_LEAVE_COUNT,COUNT,0","EARLY_LEAVE_MINUTES,MINUTES,0","WORKED_MINUTES,MINUTES,1431"})
 void modernAttendanceCapturesExactCanonicalMetricAndVerifies(String metric,String unit,String actual)throws Exception{
  var c=prepare(metric,unit,"ATTENDANCE");publish(c.date,90);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  assertThat(new java.math.BigDecimal(proof.get("verifiedActual").asText())).isEqualByComparingTo(actual);assertThat(proof.get("authoritativeZero").asBoolean()).isEqualTo(new java.math.BigDecimal(actual).signum()==0);
  assertThat(k.reviewWrite("/"+c.review+"/assessments",Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"evidenceId",proof.get("evidenceId").asLong(),"reason","Verify canonical quantity","idempotencyKey",code()),k.member(101),false)).isEqualTo(204);
  assertThat(id("select count(*) from kpi_system_evidence_members m join kpi_system_evidence_bundles b on b.id=m.bundle_id where b.review_version_id=?",c.review)).isEqualTo(6);
  assertThat(sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,proof.get("bundleId").asLong())).isTrue();
 }
 @Test void missingPublicationIsUnavailableAndNeverCreatesZeroOrPartialBundle()throws Exception{var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");var response=capture(c);assertThat(response.getStatus()).isEqualTo(503);assertThat(json.readTree(response.getContentAsByteArray()).get("code").asText()).isEqualTo("KPI_SOURCE_UNAVAILABLE");assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isZero();}
 @ParameterizedTest @CsvSource({"UNBOUND,,HIGHER_IS_BETTER","UNSUPPORTED,ATTENDED_DAYS,BINARY"})
 void captureAvailabilityHasTypedCodeAndNeverDefaultsAnOldDefinition(String status,String metric,String method)throws Exception{
  var c=prepare(metric,"DAYS","ATTENDANCE",false,-1,method);var response=capture(c);
  assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(503);assertThat(json.readTree(response.getContentAsByteArray()).get("code").asText()).isEqualTo("KPI_"+status);
  assertThat(k.review(c.review).get("assignments").get(0).get("bindingStatus").asText()).isEqualTo(status);
  assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isZero();
 }
 @ParameterizedTest @CsvSource({"APPROVED_LEAVE_DAYS,DAYS,LEAVE","CONFIRMED_OT_MINUTES,MINUTES,OVERTIME"})
 void noLeaveOrOtEventIsUnavailableRatherThanInventedZero(String metric,String unit,String source)throws Exception{
  var c=prepare(metric,unit,source);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(503);
  assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isZero();
 }
 @Test void nativeSecondsThatNeedRoundingCannotBeCaptured()throws Exception{
  var c=prepare("LATE_MINUTES","MINUTES","ATTENDANCE");publish(c.date,1);assertThat(capture(c).getStatus()).isEqualTo(503);
  assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isZero();
 }
 @Test void bundleAndMembersCannotBeUpdatedDeletedTruncatedOrInsertedDirectly()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
  for(String table:List.of("kpi_system_metric_bindings","kpi_system_evidence_bundles","kpi_system_evidence_members")){
   assertThatThrownBy(()->sql.execute("update "+table+" set schema_version=schema_version")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
   assertThatThrownBy(()->sql.execute("delete from "+table)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
   assertThatThrownBy(()->sql.execute("truncate "+table+" cascade")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }
  long bundle=json.readTree(response.getContentAsByteArray()).get("bundleId").asLong();
  assertThatThrownBy(()->sql.update("insert into kpi_system_evidence_bundles(binding_definition_id,review_version_id,assignment_id,assignment_revision_no,employee_id,cycle_id,observation_from,observation_through,calendar_lineage,source_manifest,verified_actual,source_digest,captured_by_id,idempotency_key,capture_audit_id) select binding_definition_id,review_version_id,assignment_id,assignment_revision_no,employee_id,cycle_id,observation_from,observation_through,calendar_lineage,source_manifest,verified_actual,source_digest,captured_by_id,?,capture_audit_id from kpi_system_evidence_bundles where id=?",code(),bundle)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessageContaining("factory owned");
  assertThatThrownBy(()->sql.update("insert into kpi_system_evidence_members(bundle_id,member_no,source_key,source_kind,employee_id,work_date,slot,attendance_period_version_id,attendance_base_result_id,canonical_snapshot,canonical_quantity) select bundle_id,member_no+100,source_key||':fake',source_kind,employee_id,work_date,slot,attendance_period_version_id,attendance_base_result_id,canonical_snapshot,canonical_quantity from kpi_system_evidence_members where bundle_id=?",bundle)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessageContaining("factory owned");
  assertThat(sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,bundle)).isTrue();
  assertThatThrownBy(()->sql.update("insert into kpi_evidence(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,source_kind,system_bundle_id,actor_id,note) select assignment_id,assignment_revision_no+1,employee_id,cycle_id,measurement_unit,scoring_method,source_kind,system_bundle_id,actor_id,'Cross revision bypass' from kpi_evidence where system_bundle_id=?",bundle)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessageContaining("Exact native KPI evidence bundle required");
 }
 @Test void assessmentWithoutExactVerifyAuditFailsAtCommitAndRollsBack()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);long evidence=json.readTree(response.getContentAsByteArray()).get("evidenceId").asLong();
  assertThatThrownBy(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
   sql.update("insert into kpi_assessments(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,verified_actual,verified_evidence_id,computed_score,reviewer_id) values(?,1,?,?,'DAYS','HIGHER_IS_BETTER',6,?,100,101)",c.assignment,employee,c.cycle,evidence);return null;
  })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasStackTraceContaining("atomic VERIFY audit");
  assertThat(id("select count(*) from kpi_assessments where assignment_id=?",c.assignment)).isZero();
 }
 @Test void referencedPublicationCannotReopenOrMutateCapturedKpiHistory()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");long period=publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());long bundle=proof.get("bundleId").asLong();
  String bytes=sql.queryForObject("select to_jsonb(b)::text from kpi_system_evidence_bundles b where id=?",String.class,bundle);
  assertThatThrownBy(()->periods.reopen(period,new ReopenRequest(2L,"Referenced native source must retain the original reconciliation gate"),ApiTestSupport.OWNER)).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
  assertThat(sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,bundle)).isTrue();
  assertThat(sql.queryForObject("select to_jsonb(b)::text from kpi_system_evidence_bundles b where id=?",String.class,bundle)).isEqualTo(bytes);
  assertThat(k.review(c.review).get("status").asText()).isEqualTo("UNDER_MANAGER_REVIEW");assertThat(id("select count(*) from kpi_assessments where assignment_id=?",c.assignment)).isZero();
 }
 @Test void captureRequiresLiveVerifyPermissionBeforeVersionAndNeverAcceptsClientActual()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  assertThat(k.reviewWrite("/"+c.review+"/assessments",Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"evidenceId",proof.get("evidenceId").asLong(),"verifiedActual","6","reason","Client input must be rejected even when numerically equal","idempotencyKey",code()),k.member(101),false)).isEqualTo(409);
  sql.update("delete from role_permissions where role_id=101 and permission_id=(select id from permissions where code='kpi.verify')");
  var denied=mvc.perform(post("/api/kpi-reviews/"+c.review+"/system-evidence").header("Authorization","Bearer "+k.member(101)).contentType("application/json").content(json.writeValueAsBytes(Map.of("version","stale","assignmentId",c.assignment,"assignmentRevision",1,"reason","Must authorize first","idempotencyKey",code())))).andReturn().getResponse();
  assertThat(denied.getStatus()).as(denied.getContentAsString()).isEqualTo(403);assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isEqualTo(1);
 }
 KPIBonusTestSupport bonuses(){return new KPIBonusTestSupport(mvc,sql,json,accounts,jwt,transactions);}
 void payrollPopulation(){payrollPopulation("BONUS_TEST");}
 void payrollPopulation(String plan){
  bonuses().payroll(true);LocalDate start=sql.queryForObject("select actual_join_date from employees where id=?",java.sql.Date.class,employee).toLocalDate();
  if(id("select count(*) from payroll_policies where plan_code=?",plan)==0)sql.update("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values(?,1,daterange(current_date-90,null,'[)'),801,801,801,101,clock_timestamp())",plan);
  long contract=id("insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id) values(?,?,'INDEFINITE_TERM',?,?,106) returning id",code(),employee,start,start);
  sql.update("update contracts set status='ACTIVE',finalized_at=clock_timestamp(),finalized_by_id=106 where id=?",contract);
  sql.update("insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,effective_from,created_by_id) values(?,?,1,?,106)",employee,plan,start);
  long asset=id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('c',64),'application/pdf',12,'PAYROLL_DECISION',106,clock_timestamp()-interval '1 second') returning id","test-only/int05/salary/"+code());
  sql.update("insert into compensation_assignments(employee_id,component_code,rate,effective_from,decision_asset_id,decided_by_id,decided_at) values(?,'BASE_SALARY',12345678,?,?,106,clock_timestamp())",employee,start,asset);
 }
 void bonusPolicy(Case c)throws Exception{
  if(id("select count(*) from kpi_bonus_policies")>0)return;var b=bonuses();var body=b.policyBody(code(),"101",false);body.put("effectiveFrom",c.date.withDayOfMonth(1).toString());
  b.ok("POST","/api/kpi-bonus/policy-drafts",body,0);long p=id("select max(id) from kpi_bonus_policy_drafts");b.ok("POST","/api/kpi-bonus/policy-drafts/"+p+"/actions",b.policyAction(p),0);
 }
 void approveReview(Case c)throws Exception{
  var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  assertThat(k.reviewWrite("/"+c.review+"/assessments",Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"evidenceId",proof.get("evidenceId").asLong(),"reason","Native canonical verification","idempotencyKey",code()),k.member(101),false)).isEqualTo(204);
  k.comment(c.review);assertThat(k.action(c.review,"SUBMIT",k.member(101))).isEqualTo(204);assertThat(k.action(c.review,"APPROVE",k.member(103))).isEqualTo(204);
 }
 void lockReview(Case c)throws Exception{approveReview(c);assertThat(k.action(c.review,"LOCK",k.member(103))).isEqualTo(204);}
 @Test void realNativeReviewBonusApprovalAndPayrollSourcePreserveExactTrustedLineage()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);lockReview(c);payrollPopulation();bonusPolicy(c);
  var b=bonuses();b.grant(101,"kpi.bonus_view","kpi.bonus_create");b.grant(102,"kpi.bonus_view","kpi.bonus_approve");
  var source=new KPIBonusTestSupport.Source(employee,c.cycle,c.assignment,c.review);var quote=b.preview(source,"BONUS-P0",101);assertThat(quote.get("calculatedAmount").asText()).isEqualTo("101");
  long proposal=b.create(source,"99999999999999999999999","Explicit native exact VND adjustment",101);assertThat(bonusSources.approved(employee,"BONUS-P0")).isEmpty();b.act(proposal,"SUBMIT",101);b.act(proposal,"APPROVE",103);
  assertThat(sql.queryForObject("select kpi_native_bonus_source_valid(?)",Boolean.class,proposal)).isTrue();var rows=bonusSources.approved(employee,"BONUS-P0");assertThat(rows).hasSize(1);
  var amount=bonusSources.amount(employee,"BONUS-P0",rows.getFirst()).orElseThrow();assertThat(amount.traceValid()).isTrue();assertThat(amount.componentValid()).isTrue();assertThat(rows.getFirst().policyValid()).isTrue();assertThat(rows.getFirst().tierValid()).isTrue();assertThat(amount.approved()).isEqualByComparingTo("99999999999999999999999");
  assertThat(id("select count(*) from payroll_source_references where employee_id=?",employee)).isZero();assertThat(id("select count(*) from payroll_earning_claims where employee_id=?",employee)).isZero();
  assertThat(k.action(c.review,"CORRECT",k.member(103))).isEqualTo(409);
 }
 @Test void completeCalendarCycleCapturesEveryCanonicalOccurrenceAndRecordsQueryPlan()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE",true);publish(c.date,0);long started=System.nanoTime();var response=capture(c);long elapsed=(System.nanoTime()-started)/1_000_000;
  assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  LocalDate through=LocalDate.parse(proof.get("observationThrough").asText());long expected=c.date.datesUntil(through.plusDays(1)).filter(d->d.getDayOfWeek()!=DayOfWeek.SUNDAY).count();
  assertThat(new java.math.BigDecimal(proof.get("verifiedActual").asText())).isEqualByComparingTo(Long.toString(expected));
  assertThat(id("select count(*) from kpi_system_evidence_members where bundle_id=?",proof.get("bundleId").asLong())).isEqualTo(expected);
  String plan=sql.queryForObject("explain (analyze,buffers,format json) select * from kpi_native_attendance_rows where employee_id=? and work_date between ? and ?",String.class,employee,c.date,through);
  var directory=java.nio.file.Path.of("../.tmp/int05-2027-01-02/query-plans");java.nio.file.Files.createDirectories(directory);
  java.nio.file.Files.writeString(directory.resolve("attendance-cycle.json"),json.writeValueAsString(Map.of("captureMillis",elapsed,"observedDays",through.toEpochDay()-c.date.toEpochDay()+1,"canonicalOccurrences",expected,"plan",json.readTree(plan))));
 }
 @Test void nativeEffectiveApprovedLeaveRetainsFractionalQuantityAndTypedProvenance()throws Exception{
  var c=prepare("APPROVED_LEAVE_DAYS","DAYS","LEAVE");
  skipFinalize=true;
  beforeLogs=(schedule,start)->{
   var day=start.getDayOfWeek()==DayOfWeek.SUNDAY?start.plusDays(1):start;clock.now=day.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);skipLogs.add(day);
   k.grant(101,"leave.approve_manager","leave.reroute");k.grant(102,"leave.approve_hr");
   var draft=leaveRequests.save(employee,null,new com.peoplebase.api.leave.dto.LeaveRequestDtos.Draft(UUID.randomUUID(),null,com.peoplebase.api.leave.dto.LeaveRequestDtos.Type.UNPAID_LEAVE,"Native half-day evidence",List.of(new com.peoplebase.api.leave.dto.LeaveRequestDtos.Detail(day,com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit.MORNING_SHIFT))),ApiTestSupport.OWNER);
   var sent=leaveRequests.submit(employee,draft.id(),new com.peoplebase.api.leave.dto.LeaveRequestDtos.Submit(UUID.randomUUID(),draft.version()),ApiTestSupport.OWNER);
   clock.now=Instant.now();
   var managed=leaveWorkflow.act(employee,sent.id(),new com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Command(UUID.randomUUID(),sent.version(),com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Operation.APPROVE,null,"Native line manager approval"),"member101");
   var routed=leaveWorkflow.act(employee,sent.id(),new com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Command(UUID.randomUUID(),managed.version(),com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Operation.REROUTE,103L,"Independent native dispatch"),"member101");
   var approved=leaveWorkflow.act(employee,sent.id(),new com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Command(UUID.randomUUID(),routed.version(),com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Operation.APPROVE,null,"Native approval"),"member103");assertThat(approved.status()).isEqualTo("APPROVED");
  };
  publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  assertThat(new java.math.BigDecimal(proof.get("verifiedActual").asText())).isEqualByComparingTo("0.5");
  assertThat(id("select count(*) from kpi_system_evidence_members where bundle_id=? and leave_request_id is not null and leave_original_shift_id=leave_effective_shift_id and leave_correction_revision is null",proof.get("bundleId").asLong())).isEqualTo(1);
  assertThat(k.reviewWrite("/"+c.review+"/assessments",Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"evidenceId",proof.get("evidenceId").asLong(),"reason","Verify effective native fractional Leave","idempotencyKey",code()),k.member(101),false)).isEqualTo(204);
  long leave=id("select leave_request_id from kpi_system_evidence_members where bundle_id=?",proof.get("bundleId").asLong());
  assertThat(sql.queryForObject("select kpi_leave_source_referenced(?)",Boolean.class,leave)).isTrue();assertThat(leaveQueries.reconciliation(employee,leave,ApiTestSupport.OWNER).slots()).anySatisfy(slot->assertThat(slot.blockers()).contains("DOWNSTREAM_CORRECTION_REQUIRED"));
 }
 @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
 void nativeConfirmedOtUsesActualSecondsAndExactTypedConfirmation(boolean zero)throws Exception{
  var c=prepare("CONFIRMED_OT_MINUTES","MINUTES","OVERTIME");
  // Native confirmed actual is independent of paid-OT posting; its period remains OPEN.
  skipFinalize=true;
  beforeLogs=(schedule,start)->{
   var day=start.getDayOfWeek()==DayOfWeek.SUNDAY?start.plusDays(1):start;clock.now=day.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
   var joined=sql.queryForObject("select actual_join_date from employees where id=?",java.sql.Date.class,employee).toLocalDate();
   long contract=id("insert into contracts(contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id) values(?,?,'INDEFINITE_TERM',?,?,106) returning id",code(),employee,joined,joined);
   sql.update("update contracts set status='ACTIVE',finalized_at=?,finalized_by_id=106 where id=?",java.sql.Timestamp.from(clock.instant().minusSeconds(1)),contract);
   var window=new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Window(schedule,com.peoplebase.api.overtime.enums.OvertimeDayContext.NORMAL_WORKING_DAY,com.peoplebase.api.overtime.enums.OvertimeCompensationType.PAID,LocalTime.of(18,0),LocalTime.of(19,0),new java.math.BigDecimal("2"));
   otPolicies.publish(new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Publish(UUID.randomUUID(),null,code(),"Native OT",day.minusDays(1),null,2,90,3,15,new com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Limits(240,480,480,600,1200,null,null,null),List.of(window),List.of(),"Native OT fixture"),ApiTestSupport.OWNER);
   var draft=otRequests.save(employee,null,new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Draft(UUID.randomUUID(),null,com.peoplebase.api.overtime.enums.OvertimeCompensationType.PAID,"Native OT",List.of(new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Detail(day,LocalTime.of(18,0),LocalTime.of(19,0)))),ApiTestSupport.OWNER);
   var sent=otRequests.submit(employee,draft.id(),new com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Submit(UUID.randomUUID(),draft.version()),ApiTestSupport.OWNER);k.grant(102,"overtime.approve","overtime.confirm");
   otWorkflow.act(employee,sent.id(),new com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Command(UUID.randomUUID(),sent.version(),com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation.APPROVE,"Native independent approval"),"member103");
   afterLogs=()->{
    if(!zero)for(var event:List.of(AttendanceEventType.CHECK_IN,AttendanceEventType.CHECK_OUT))manual.create(employee,new CreateManualLogRequest(day,event,day.atTime(event==AttendanceEventType.CHECK_IN?18:19,0).toInstant(ZoneOffset.UTC),"Native actual OT",code(),null),ApiTestSupport.OWNER);
    long detail=id("select id from overtime_request_details where request_id=?",sent.id());long calculation=otCalculation.calculate(employee,sent.id(),detail,ApiTestSupport.OWNER).calculationId();
    otConfirmation.act(employee,sent.id(),detail,new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),zero?com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM_NO_OVERTIME:com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.CONFIRM,0,calculation,null,null,null,"Confirm native actual OT"),"member103");
   };
  };
  publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  assertThat(new java.math.BigDecimal(proof.get("verifiedActual").asText())).isEqualByComparingTo(zero?"0":"60");assertThat(proof.get("authoritativeZero").asBoolean()).isEqualTo(zero);
  assertThat(id("select count(*) from kpi_system_evidence_members where bundle_id=? and overtime_confirmation_id is not null and overtime_detail_id is not null and overtime_version_no=1",proof.get("bundleId").asLong())).isEqualTo(1);
  assertThat(id("select count(*) from overtime_postings p join overtime_confirmation_versions v on v.id=p.confirmation_id where v.employee_id=?",employee)).isZero();
  assertThat(k.reviewWrite("/"+c.review+"/assessments",Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"evidenceId",proof.get("evidenceId").asLong(),"reason","Verify native confirmed OT quantity","idempotencyKey",code()),k.member(101),false)).isEqualTo(204);
  var confirmation=sql.queryForMap("select d.request_id,v.detail_id,v.calculation_id,v.id from kpi_system_evidence_members m join overtime_confirmation_versions v on v.id=m.overtime_confirmation_id join overtime_request_details d on d.id=v.detail_id where m.bundle_id=?",proof.get("bundleId").asLong());
  assertThat(sql.queryForObject("select kpi_overtime_source_referenced(?)",Boolean.class,confirmation.get("id"))).isTrue();k.grant(102,"overtime.unconfirm");clock.now=Instant.now();
  assertThatThrownBy(()->otConfirmation.act(employee,((Number)confirmation.get("request_id")).longValue(),((Number)confirmation.get("detail_id")).longValue(),new com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Command(UUID.randomUUID(),com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.UNCONFIRM,1,((Number)confirmation.get("calculation_id")).longValue(),null,null,null,"Referenced KPI source must retain its unconfirm gate"),"member103")).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
  assertThat(id("select count(*) from overtime_unconfirmation_events where detail_id=?",confirmation.get("detail_id"))).isZero();assertThat(sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,proof.get("bundleId").asLong())).isTrue();
 }
 long payrollPeriod(String plan,LocalDate from){
  sql.update("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values('NATIVE_OTHER',1,daterange(current_date-90,null,'[)'),801,801,801,101,clock_timestamp())");
  sql.update("insert into payroll_plan_assignments(employee_id,plan_code,source_policy_version,effective_from,created_by_id) select e.id,'NATIVE_OTHER',1,current_date-90,101 from employees e where e.id<>? and not exists(select from payroll_plan_assignments p where p.employee_id=e.id)",employee);
  LocalDate end=YearMonth.from(from).atEndOfMonth();return id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values(?,?,?,?,?,(select id from payroll_policies where plan_code=?)) returning id",code(),plan,from,end,end.plusDays(5),plan);
 }
 void deductions(long period){
  clock.now=Instant.now();var zero=java.math.BigDecimal.ZERO;payrollInputs.enterDeductions(period,new com.peoplebase.api.payroll.dto.PayrollInputDtos.EnterDeductions(employee,0,zero,zero,zero,zero,"Native confirmed statement"),ApiTestSupport.OWNER);
  clock.now=Instant.now();inputConfirmations.deductions(period,1,new com.peoplebase.api.payroll.dto.PayrollInputDtos.ConfirmInput(employee,true,true),ApiTestSupport.OWNER);
 }
 record PayrollCase(Case review,long period,long proposal,String periodCode,KPIBonusTestSupport support){}
 PayrollCase readyPayroll(boolean approveBonus)throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE",true);publish(c.date,0);lockReview(c);String plan=code();payrollPopulation(plan);bonusPolicy(c);
  long period=payrollPeriod(plan,c.date);String periodCode=sql.queryForObject("select code from payroll_periods where id=?",String.class,period);
  var b=bonuses();b.grant(101,"kpi.bonus_view","kpi.bonus_create");b.grant(102,"kpi.bonus_view","kpi.bonus_approve");var source=new KPIBonusTestSupport.Source(employee,c.cycle,c.assignment,c.review);
  b.ok("POST","/api/kpi-bonus/proposals",b.draft(source,periodCode,"101",null,101),101);long proposal=id("select id from kpi_bonus_proposals where employee_id=? and cycle_id=?",employee,c.cycle);b.act(proposal,"SUBMIT",101);if(approveBonus)b.act(proposal,"APPROVE",103);deductions(period);
  return new PayrollCase(c,period,proposal,periodCode,b);
 }
 String frozen(long snapshot){return sql.queryForObject("select jsonb_build_object('header',to_jsonb(s),'manifest',to_jsonb(m),'references',(select jsonb_agg(to_jsonb(r) order by r.id) from payroll_source_references r where r.snapshot_id=s.id))::text from payroll_source_snapshots s join payroll_snapshot_manifests m on m.snapshot_id=s.id where s.id=?",String.class,snapshot);}
 void nativePayrollInputLockCapturesTrustedBonusAndPreservesFirstCutoffOnReopen()throws Exception{
  var prepared=readyPayroll(true);long period=prepared.period,proposal=prepared.proposal;
  var ready=payrollReadiness.read(period,ApiTestSupport.OWNER);assertThat(ready.inputLockReady()).as("%s",ready).isTrue();
  sql.execute("create function int05_fail_lock() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_LOCK_INPUT' then raise exception using errcode='23514',message='INT05 capture rollback witness'; end if; return null; end $$");
  sql.execute("create constraint trigger int05_fail_lock after insert on audit_logs deferrable initially deferred for each row execute function int05_fail_lock()");
  try{assertThatThrownBy(()->inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(0,"Capture rollback proof"),ApiTestSupport.OWNER)).hasStackTraceContaining("INT05 capture rollback witness");}
  finally{sql.execute("drop trigger int05_fail_lock on audit_logs");sql.execute("drop function int05_fail_lock()");}
  assertThat(id("select count(*) from payroll_source_snapshots where period_id=?",period)).isZero();assertThat(sql.queryForObject("select first_input_locked_at is null from payroll_periods where id=?",Boolean.class,period)).isTrue();
  var locked=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(0,"Native KPI source capture"),ApiTestSupport.OWNER);
  assertThat(id("select count(*) from payroll_source_references where snapshot_id=? and source_kind='KPI_BONUS' and bonus_proposal_id=?",locked.snapshotId(),proposal)).isEqualTo(1);
  String frozen=frozen(locked.snapshotId());
  assertThatThrownBy(()->inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(0,"Duplicate capture must not mint a second snapshot"),ApiTestSupport.OWNER)).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
  assertThat(id("select count(*) from payroll_source_snapshots where period_id=?",period)).isEqualTo(1);
  var opened=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.UNLOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(1,"Native reopen preserves cutoff"),ApiTestSupport.OWNER);
  assertThat(opened.firstLockedAt()).isEqualTo(locked.firstLockedAt());assertThat(frozen(locked.snapshotId())).isEqualTo(frozen);
  assertThat(prepared.support.response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",prepared.review.review,"payoutPeriodCode",prepared.periodCode),101).getStatus()).isEqualTo(409);
  var relocked=inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(1,"Relock exact native source"),ApiTestSupport.OWNER);
  assertThat(relocked.firstLockedAt()).isEqualTo(locked.firstLockedAt());assertThat(frozen(locked.snapshotId())).isEqualTo(frozen);
  assertThat(sql.queryForObject("select source_bytes from payroll_snapshot_manifests where snapshot_id=?",byte[].class,relocked.snapshotId())).isEqualTo(sql.queryForObject("select source_bytes from payroll_snapshot_manifests where snapshot_id=?",byte[].class,locked.snapshotId()));
  assertThat(id("select count(*) from payroll_earning_claims where employee_id=?",employee)).isZero();
  bonuses().grant(102,"payroll.view","payroll.approve","payroll.view_plan_assignment","payroll.view_compensation","payroll.view_input");
  clock.now=Instant.now();var executed=payrollRuns.execute(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Execute(UUID.randomUUID(),0L,2,"Execute exact captured native source"),ApiTestSupport.OWNER);assertThat(executed.accepted()).as("%s",executed).isTrue();
  clock.now=Instant.now();var reviewed=payrollRuns.review(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),1L,2,1,"Review native captured source",null),ApiTestSupport.OWNER);assertThat(reviewed.accepted()).as("%s",reviewed).isTrue();
  long decision=id("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('d',64),'application/pdf',100,'PAYROLL_DECISION',103,clock_timestamp()) returning id","test-only/int05/decision/"+code());
  var approval=new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(UUID.randomUUID(),2L,2,1,"Approve native earning claim",decision);clock.now=Instant.now();
  sql.execute("create function int05_fail_claim() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_RUN_APPROVE' then raise exception using errcode='23514',message='INT05 claim rollback witness'; end if; return null; end $$");
  sql.execute("create constraint trigger int05_fail_claim after insert on audit_logs deferrable initially deferred for each row execute function int05_fail_claim()");
  try{assertThatThrownBy(()->payrollRuns.approve(period,approval,"member103")).hasStackTraceContaining("INT05 claim rollback witness");}
  finally{sql.execute("drop trigger int05_fail_claim on audit_logs");sql.execute("drop function int05_fail_claim()");}
  assertThat(id("select count(*) from payroll_earning_claims where employee_id=?",employee)).isZero();
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
   var gate=new java.util.concurrent.CyclicBarrier(2);
   java.util.concurrent.Callable<com.peoplebase.api.payroll.dto.PayrollRunDtos.Receipt> submit=()->{gate.await(10,java.util.concurrent.TimeUnit.SECONDS);try{return payrollRuns.approve(period,approval,"member103");}catch(com.peoplebase.api.common.exception.ConflictException busy){return null;}};
   var a=pool.submit(submit);var b=pool.submit(submit);var results=java.util.stream.Stream.of(a.get(90,java.util.concurrent.TimeUnit.SECONDS),b.get(90,java.util.concurrent.TimeUnit.SECONDS)).filter(Objects::nonNull).toList();assertThat(results).isNotEmpty().allMatch(com.peoplebase.api.payroll.dto.PayrollRunDtos.Receipt::accepted);
  }
  var replay=payrollRuns.approve(period,approval,"member103");assertThat(replay.accepted()).isTrue();
  assertThat(id("select count(*) from payroll_earning_claims c join kpi_bonus_awards a on a.id=c.bonus_award_id where a.employee_id=?",employee)).isEqualTo(1);
  assertThat(id("select count(*) from audit_logs where entity_type='PayrollRun' and entity_id=? and action='PAYROLL_RUN_APPROVE'",replay.runId())).isEqualTo(1);
  assertThat(frozen(locked.snapshotId())).isEqualTo(frozen);assertThat(sql.queryForObject("select first_input_locked_at from payroll_periods where id=?",java.sql.Timestamp.class,period).toInstant()).isEqualTo(locked.firstLockedAt());
  // An internal earning claim is not evidence of transfer, settlement or payment.
 }
 @Test void nativeEvidenceRejectsOtherEmployeeCycleAndRevisionBeforeSourceLocks()throws Exception{
  var first=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(first.date,0);var captured=capture(first);assertThat(captured.getStatus()).as(captured.getContentAsString()).isEqualTo(200);long evidence=json.readTree(captured.getContentAsByteArray()).get("evidenceId").asLong();
  var second=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE",false,-2);
  for(var target:List.of(first,second))assertThat(k.reviewWrite("/"+target.review+"/assessments",Map.of("version",k.review(target.review).get("version").asText(),"assignmentId",target.assignment,"assignmentRevision",target==first?2:1,"evidenceId",evidence,"reason","Reject cross context","idempotencyKey",code()),k.member(101),false)).isEqualTo(409);
  setup();var other=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");assertThat(k.reviewWrite("/"+other.review+"/assessments",Map.of("version",k.review(other.review).get("version").asText(),"assignmentId",other.assignment,"assignmentRevision",1,"evidenceId",evidence,"reason","Reject cross employee","idempotencyKey",code()),k.member(101),false)).isEqualTo(409);
  assertThat(id("select count(*) from kpi_assessments where verified_evidence_id=?",evidence)).isZero();
 }
 @Test void financialScopeIsCheckedBeforeNativeEligibilityOrCutoff()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);lockReview(c);bonuses().payroll();bonusPolicy(c);k.grant(101,"kpi.bonus_view","kpi.bonus_create");
  LocalDate transferred=LocalDate.now(KPIReviewApiTests.ZONE).withDayOfMonth(1);sql.update("update employee_assignments set effective_to=? where employee_id=? and effective_to is null",transferred,employee);
  sql.update("insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,effective_from,reason,provenance) values(?,101,102,101,'EMPLOYEE',?,'Native financial scope fixture','INITIAL')",employee,transferred);
  sql.update("update roles set default_scope='TEAM' where id=101");
  var response=bonuses().response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",c.review,"payoutPeriodCode","BONUS-P0"),101);
  assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(403);
 }
 @Test void captureReplayIsExactAndDeferredAuditFailureRollsBackTheEntireFactory()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);String key=code();
  var body=new LinkedHashMap<String,Object>(Map.of("version",k.review(c.review).get("version").asText(),"assignmentId",c.assignment,"assignmentRevision",1,"reason","Exact native capture replay","idempotencyKey",key));
  sql.execute("create function int05_fail_capture() returns trigger language plpgsql as $$ begin if NEW.entity_type='KPISystemEvidence' then raise exception using errcode='23514',message='INT05 deferred capture rollback'; end if; return null; end $$");
  sql.execute("create constraint trigger int05_fail_capture after insert on audit_logs deferrable initially deferred for each row execute function int05_fail_capture()");
  try{assertThat(k.reviewWrite("/"+c.review+"/system-evidence",body,k.member(101),false)).isEqualTo(409);}
  finally{sql.execute("drop trigger int05_fail_capture on audit_logs");sql.execute("drop function int05_fail_capture()");}
  for(String table:List.of("kpi_system_evidence_bundles","kpi_evidence"))assertThat(id("select count(*) from "+table+" where employee_id=?",employee)).isZero();
  assertThat(id("select count(*) from audit_logs where entity_type='KPISystemEvidence' and after_data->'request'->>'idempotencyKey'=?",key)).isZero();
  var request=post("/api/kpi-reviews/"+c.review+"/system-evidence").header("Authorization","Bearer "+k.member(101)).contentType("application/json").content(json.writeValueAsBytes(body));
  var first=mvc.perform(request).andReturn().getResponse();assertThat(first.getStatus()).as(first.getContentAsString()).isEqualTo(200);
  var replay=mvc.perform(post("/api/kpi-reviews/"+c.review+"/system-evidence").header("Authorization","Bearer "+k.member(101)).contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse();assertThat(replay.getStatus()).isEqualTo(200);assertThat(json.readTree(replay.getContentAsByteArray())).isEqualTo(json.readTree(first.getContentAsByteArray()));
  body.put("reason","Changed request must not reuse key");assertThat(k.reviewWrite("/"+c.review+"/system-evidence",body,k.member(101),false)).isEqualTo(409);
  assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isEqualTo(1);
 }
 @Test void factoryRejectsWrongAuditIdentityBeforeWritingAnyBundle()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);
  String payload=json.writeValueAsString(Map.of("request",Map.of("assignmentId",c.assignment,"assignmentRevision",1,"idempotencyKey",code()),"grant",Map.of(),"additionalGrant",Map.of()));
  for(var actor:List.of(Map.entry(101,"spoofed-reviewer"),Map.entry(103,"member103")))assertThatThrownBy(()->sql.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) values('KPISystemEvidence',?,'CAPTURE',?,?,?::jsonb,'Invalid factory identity',clock_timestamp() at time zone 'UTC')",c.review,actor.getKey(),actor.getValue(),payload)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  assertThat(id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review)).isZero();assertThat(capture(c).getStatus()).isEqualTo(200);
 }
 @Test void historicalCalendarAndDigestStayExactAcrossSessionDayBoundaries()throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");publish(c.date,0);var response=capture(c);assertThat(response.getStatus()).isEqualTo(200);var proof=json.readTree(response.getContentAsByteArray());
  new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->{
   for(String timezone:List.of("Pacific/Auckland","America/Los_Angeles","Asia/Bangkok")){
    sql.execute("set local timezone='"+timezone+"'");assertThat(sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,proof.get("bundleId").asLong())).isTrue();
    assertThat(sql.queryForObject("select encode(sha256(convert_to(kpi_native_capture_payload(?,?,?)::text,'UTF8')),'hex')",String.class,c.review,c.assignment,1)).isEqualTo(proof.get("sourceDigest").asText());
   }
  });
  assertThat(proof.get("observationFrom").asText()).isEqualTo(c.date.toString());assertThat(proof.get("observationThrough").asText()).isEqualTo(YearMonth.from(c.date).atEndOfMonth().toString());
 }
 @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
 void referencedSourcePreservesLockedAndApprovedBonusHistoryUntilOwnedReconciliation(boolean approved)throws Exception{
  var c=prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");long period=publish(c.date,0);lockReview(c);payrollPopulation();bonusPolicy(c);var b=bonuses();b.grant(101,"kpi.bonus_view","kpi.bonus_create");b.grant(102,"kpi.bonus_view","kpi.bonus_approve");
  long proposal=b.create(new KPIBonusTestSupport.Source(employee,c.cycle,c.assignment,c.review),"101",null,101);b.act(proposal,"SUBMIT",101);if(approved)b.act(proposal,"APPROVE",103);
  String before=sql.queryForObject("select jsonb_build_object('review',to_jsonb(v),'proposal',to_jsonb(p),'award',to_jsonb(a),'bundles',(select jsonb_agg(to_jsonb(b)) from kpi_system_evidence_bundles b where b.review_version_id=v.id))::text from performance_review_versions v join kpi_bonus_proposals p on p.review_version_id=v.id join kpi_bonus_awards a on a.id=p.award_id where p.id=?",String.class,proposal);
  assertThatThrownBy(()->periods.reopen(period,new ReopenRequest(2L,"No source supersession through an unrecognized typed reference"),ApiTestSupport.OWNER)).isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
  assertThat(bonusSources.approved(employee,"BONUS-P0")).hasSize(approved?1:0);assertThat(sql.queryForObject("select kpi_native_bonus_source_valid(?)",Boolean.class,proposal)).isEqualTo(approved);
  assertThat(sql.queryForObject("select jsonb_build_object('review',to_jsonb(v),'proposal',to_jsonb(p),'award',to_jsonb(a),'bundles',(select jsonb_agg(to_jsonb(b)) from kpi_system_evidence_bundles b where b.review_version_id=v.id))::text from performance_review_versions v join kpi_bonus_proposals p on p.review_version_id=v.id join kpi_bonus_awards a on a.id=p.award_id where p.id=?",String.class,proposal)).isEqualTo(before);
 }
}
