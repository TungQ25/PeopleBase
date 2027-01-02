package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** A deliberately untrusted V77 legacy scorecard, not evidence of native A/B verification. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@org.springframework.context.annotation.Import(KPINativeEvidenceApiTests.Time.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts="/kpi-native-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPINativeLegacyBonusUpgradeApiTests {
 @Autowired ApplicationContext application;
 @Autowired com.peoplebase.api.payroll.service.PayrollCalculationService calculations;
 static final String SCHEMA="kpi_native_legacy",URL=ApiTestSupport.DATABASE+"?currentSchema="+SCHEMA+",public";
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
  r.add("spring.datasource.url",()->URL);r.add("spring.flyway.url",()->URL);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
  r.add("spring.flyway.schemas",()->SCHEMA);r.add("spring.flyway.default-schema",()->SCHEMA);r.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);r.add("spring.flyway.target",()->"77");
  r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
  String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
 }
 long decision(KPINativeEvidenceApiTests f,long proposal,long actor,String action,String permission,long role){
  return f.id("insert into kpi_bonus_decisions(proposal_id,employee_id,proposer_id,action,actor_id,permission_id,authority_source,authority_scope,role_grant_id,role_id,authorization_snapshot,decided_at,reason,idempotency_key) select ?,?,101,?,?,p.id,'ROLE','ORGANIZATION',g.id,g.role_id,'{\"legacyUnproven\":true}'::jsonb,clock_timestamp(),'Historical legacy decision',? from permissions p join account_roles g on g.account_id=? and g.role_id=? where p.code=? returning id",proposal,f.employee,action,actor,UUID.randomUUID().toString(),actor,role,permission);
 }
 @Test void v78PreservesSealedLegacyCalculationButRejectsEveryNewLegacyCapture()throws Exception{
  var f=new KPINativeEvidenceApiTests();application.getAutowireCapableBeanFactory().autowireBean(f);f.setup();
  LocalDate from=LocalDate.now(KPIReviewApiTests.ZONE).withDayOfMonth(1).minusMonths(1);f.publish(from,0);String plan=f.code();f.payrollPopulation(plan);long period=f.payrollPeriod(plan,from);f.deductions(period);
  String periodCode=f.sql.queryForObject("select code from payroll_periods where id=?",String.class,period);var b=f.bonuses();b.reset();var legacy=b.source(f.employee,"100");b.policy("101",false);
  long proposal=new TransactionTemplate(f.transactions).execute(status->{
   long award=f.id("insert into kpi_bonus_awards(employee_id,cycle_id) values(?,?) returning id",f.employee,legacy.cycle());
   long p=f.id("insert into kpi_bonus_proposals(award_id,version_no,employee_id,cycle_id,review_version_id,rating_policy_id,rating,final_kpi_score,cycle_end,bonus_policy_id,tier_id,currency,calculated_amount,proposed_amount,payout_period_code,eligibility_note,created_by_id,idempotency_key) select ?,1,v.employee_id,v.cycle_id,v.id,v.rating_policy_id,v.rating,v.final_kpi_score,v.cycle_end,b.id,t.id,'VND',101,101,?,'Historical legacy fixture',101,? from performance_review_versions v join kpi_bonus_policies b on b.rating_policy_id=v.rating_policy_id and b.effective_period @> v.cycle_end join kpi_bonus_tiers t on t.policy_id=b.id and t.rating=v.rating and t.score_span @> v.final_kpi_score where v.id=? returning id",award,periodCode,UUID.randomUUID().toString(),legacy.review());
   long submit=decision(f,p,101,"SUBMIT","kpi.bonus_create",101);f.sql.update("update kpi_bonus_proposals set status='PENDING_APPROVAL',submit_decision_id=? where id=?",submit,p);
   long approve=decision(f,p,103,"APPROVE","kpi.bonus_approve",102);f.sql.update("update kpi_bonus_proposals set status='APPROVED',approved_amount=proposed_amount,approval_decision_id=? where id=?",approve,p);f.sql.update("update kpi_bonus_awards set current_approved_version_no=1 where id=?",award);
   // A legacy writer's self-declared prefix is not trusted provenance or V78 adoption.
   f.sql.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) values('KPIBonusProposal',?,'APPROVE',103,'member103',jsonb_build_object('source',jsonb_build_object('verification',jsonb_build_object('reviewProof',jsonb_build_object('lineageVersion',?::text)))),'Deliberately untrusted legacy prefix',clock_timestamp() at time zone 'UTC')",p,"native-review:1:"+legacy.review()+":999999999");return p;
  });
  f.clock.now=Instant.now();var locked=f.inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(0,"V77 historical legacy seal"),ApiTestSupport.OWNER);
  assertThat(f.id("select count(*) from payroll_source_references where snapshot_id=? and source_kind='KPI_BONUS'",locked.snapshotId())).isEqualTo(1);
  var beforeCalculation=calculations.preview(period,1,ApiTestSupport.OWNER);String frozen=f.frozen(locked.snapshotId());
  String checksums=f.sql.queryForObject("select string_agg(version||':'||checksum,',' order by installed_rank) from flyway_schema_history where type='SQL'",String.class);
  var tables=List.of("kpi_bonus_awards","kpi_bonus_proposals","kpi_bonus_decisions","performance_review_versions","kpi_evidence","kpi_assessments","permissions","role_permissions");var before=new LinkedHashMap<String,String>();
  for(String table:tables)before.put(table,f.sql.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'[]') from "+table+" t",String.class));
  var migration=Flyway.configure().dataSource(URL,"er01_test","").schemas(SCHEMA).defaultSchema(SCHEMA).target("78").load();assertThat(migration.migrate().migrationsExecuted).isEqualTo(1);migration.validate();
  assertThat(f.sql.queryForObject("select string_agg(version||':'||checksum,',' order by installed_rank) from flyway_schema_history where type='SQL' and version<>'78'",String.class)).isEqualTo(checksums);
  for(String table:tables)assertThat(f.sql.queryForObject("select coalesce(jsonb_agg("+(table.equals("kpi_evidence")?"to_jsonb(t)-'system_bundle_id'":"to_jsonb(t)")+" order by to_jsonb(t)::text)::text,'[]') from "+table+" t",String.class)).as(table).isEqualTo(before.get(table));
  for(String table:List.of("kpi_system_metric_bindings","kpi_system_evidence_bundles","kpi_system_evidence_members"))assertThat(f.id("select count(*) from "+table)).isZero();
  assertThat(f.sql.queryForObject("select kpi_bonus_has_native_evidence(?)",Boolean.class,proposal)).isFalse();assertThat(f.sql.queryForObject("select kpi_native_bonus_source_valid(?) IS FALSE",Boolean.class,proposal)).isTrue();assertThat(f.id("select count(*) from kpi_approved_bonus_sources where proposal_id=?",proposal)).isEqualTo(1);
  assertThat(f.frozen(locked.snapshotId())).isEqualTo(frozen);assertThat(calculations.preview(period,1,ApiTestSupport.OWNER)).isEqualTo(beforeCalculation);
  f.inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.UNLOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(1,"Historical reopen without provenance repair"),ApiTestSupport.OWNER);
  assertThatThrownBy(()->f.inputLocks.change(period,com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action.LOCK,new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(1,"Legacy must not enter new capture"),ApiTestSupport.OWNER)).hasStackTraceContaining("trusted exact producer provenance");
  assertThat(f.id("select count(*) from payroll_source_snapshots where period_id=?",period)).isEqualTo(1);assertThat(f.frozen(locked.snapshotId())).isEqualTo(frozen);
  assertThat(f.sql.queryForObject("select first_input_locked_at from payroll_periods where id=?",java.sql.Timestamp.class,period).toInstant()).isEqualTo(locked.firstLockedAt());
 }
}
