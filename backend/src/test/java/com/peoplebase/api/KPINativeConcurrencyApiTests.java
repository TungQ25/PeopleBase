package com.peoplebase.api;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Production providers, real transactions and deterministic writer ordering, without test gateways. */
@Tag("api")
@Tag("concurrency")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@org.springframework.context.annotation.Import(KPINativeEvidenceApiTests.Time.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Sql(scripts="/kpi-native-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class KPINativeConcurrencyApiTests {
 @Autowired ApplicationContext application;
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
  String schema="kpi_native_race_"+UUID.randomUUID().toString().replace("-",""),url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
  r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
  r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
  r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
  String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
 }
 KPINativeEvidenceApiTests fixture(){var f=new KPINativeEvidenceApiTests();application.getAutowireCapableBeanFactory().autowireBean(f);f.setup();return f;}
 @FunctionalInterface interface Command<T>{T run()throws Exception;}
 record Ordered<T,U>(T first,U concurrent){}
 <T,U> Ordered<T,U> ordered(KPINativeEvidenceApiTests f,Command<T> first,Command<U> second,boolean noWait)throws Exception{
  try(var pool=Executors.newFixedThreadPool(2)){
   var holding=new CountDownLatch(1);var release=new CountDownLatch(1);var started=new CountDownLatch(1);
   var tx=new TransactionTemplate(f.transactions);if(noWait)tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE);
   var holder=pool.submit(()->tx.execute(status->{
    try{T result=first.run();holding.countDown();assertThat(release.await(60,TimeUnit.SECONDS)).isTrue();return result;}
    catch(Exception ex){throw new RuntimeException(ex);}
   }));
   assertThat(holding.await(90,TimeUnit.SECONDS)).as("First real command acquired locks before commit").isTrue();
   var waiter=pool.submit(()->{started.countDown();return second.run();});
   try{
    assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
    if(noWait){U rejected=waiter.get(20,TimeUnit.SECONDS);release.countDown();return new Ordered<>(holder.get(90,TimeUnit.SECONDS),rejected);}
    org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(20)).until(()->Boolean.TRUE.equals(f.sql.queryForObject("select exists(select from pg_stat_activity where datname=current_database() and cardinality(pg_blocking_pids(pid))>0)",Boolean.class)));
    release.countDown();return new Ordered<>(holder.get(90,TimeUnit.SECONDS),waiter.get(90,TimeUnit.SECONDS));
   }finally{release.countDown();}
  }
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void sourceSupersessionAndCaptureSerializeInBothOrders(boolean captureFirst)throws Exception{
  var f=fixture();var c=f.prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");long period=f.publish(c.date(),0);
  Command<Integer> capture=()->f.capture(c).getStatus();Command<Integer> reopen=()->{try{f.periods.reopen(period,new com.peoplebase.api.attendance.dto.AttendancePeriodDtos.ReopenRequest(2L,"Native supersession race"),ApiTestSupport.OWNER);return 204;}catch(com.peoplebase.api.common.exception.ConflictException referenced){return 409;}};
  var result=captureFirst?ordered(f,capture,reopen,false):ordered(f,reopen,capture,false);
  assertThat(result.first()).isEqualTo(captureFirst?200:204);assertThat(result.concurrent()).isEqualTo(captureFirst?409:503);
  assertThat(f.id("select count(*) from kpi_system_evidence_bundles where review_version_id=?",c.review())).isEqualTo(captureFirst?1:0);
  if(captureFirst)assertThat(f.sql.queryForObject("select kpi_native_bundle_valid(id) from kpi_system_evidence_bundles where review_version_id=?",Boolean.class,c.review())).isTrue();
  assertThat(f.k.review(c.review()).get("status").asText()).isEqualTo("UNDER_MANAGER_REVIEW");
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void correctionPublicationAndBonusCreationSerializeInBothOrders(boolean bonusFirst)throws Exception{
  var f=fixture();var c=f.prepare("ATTENDED_DAYS","DAYS","ATTENDANCE");f.publish(c.date(),0);f.lockReview(c);
  var b=f.bonuses();f.payrollPopulation("BONUS_TEST");f.bonusPolicy(c);b.grant(101,"kpi.bonus_view","kpi.bonus_create");
  assertThat(f.k.action(c.review(),"CORRECT",f.k.member(101))).isEqualTo(204);
  long next=f.id("select id from performance_review_versions where review_id=(select review_id from performance_review_versions where id=?) and version_no=2",c.review());
  var correction=new KPINativeEvidenceApiTests.Case(c.cycle(),c.assignment(),next,c.date());assertThat(f.k.action(next,"START",f.k.member(101))).isEqualTo(204);f.approveReview(correction);
  var body=b.draft(new KPIBonusTestSupport.Source(f.employee,c.cycle(),c.assignment(),c.review()),"BONUS-P0","101",null,101);
  var lock=f.k.actionBody(next,"LOCK");String hr=f.k.member(103);
  Command<Integer> create=()->b.response("POST","/api/kpi-bonus/proposals",body,101).getStatus();
  Command<Integer> publish=()->f.k.reviewWrite("/"+next+"/actions",lock,hr,false);
  var result=bonusFirst?ordered(f,create,publish,false):ordered(f,publish,create,false);
  assertThat(result.first()).isEqualTo(204);assertThat(result.concurrent()).isEqualTo(409);
  assertThat(f.id("select count(*) from kpi_bonus_awards where employee_id=?",f.employee)).isEqualTo(bonusFirst?1:0);
  assertThat(f.id("select current_version_no from performance_reviews where id=(select review_id from performance_review_versions where id=?)",c.review())).isEqualTo(bonusFirst?1:2);
  assertThat(f.k.review(next).get("status").asText()).isEqualTo(bonusFirst?"APPROVED":"LOCKED");
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void bonusApprovalAndPayrollInputLockRespectReservationInBothOrders(boolean bonusFirst)throws Exception{
  var f=fixture();var p=f.readyPayroll(false);var approval=p.support().action(p.proposal(),"APPROVE");
  Command<Integer> approve=()->p.support().response("POST","/api/kpi-bonus/proposals/"+p.proposal()+"/actions",approval,103).getStatus();
  Command<Integer> lock=()->{try{f.inputLocks.change(p.period(),com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(0,"Native approval/input-lock race"),ApiTestSupport.OWNER);return 204;}catch(com.peoplebase.api.common.exception.ConflictException busy){return 409;}};
  var result=bonusFirst?ordered(f,approve,lock,true):ordered(f,lock,approve,true);
  assertThat(result.first()).isEqualTo(204);assertThat(result.concurrent()).isEqualTo(409);
  if(bonusFirst){assertThat(lock.run()).isEqualTo(204);assertThat(f.id("select count(*) from payroll_source_references where employee_id=? and source_kind='KPI_BONUS'",f.employee)).isEqualTo(1);}
  else{assertThat(approve.run()).isEqualTo(409);assertThat(f.id("select count(*) from payroll_source_references where employee_id=? and source_kind='KPI_BONUS'",f.employee)).isZero();assertThat(f.id("select count(*) from kpi_bonus_decisions where proposal_id=? and action='APPROVE'",p.proposal())).isZero();}
  assertThat(f.id("select count(*) from payroll_source_snapshots where period_id=?",p.period())).isEqualTo(1);
  assertThat(f.sql.queryForObject("select first_input_locked_at is not null from payroll_periods where id=?",Boolean.class,p.period())).isTrue();
 }
}
