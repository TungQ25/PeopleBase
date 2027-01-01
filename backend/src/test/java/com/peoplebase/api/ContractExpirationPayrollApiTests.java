package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Both lock acquisition orders at real commit boundaries, with test-only binary ports. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Sql(scripts={"/api-fixture.sql","/api-contract-expiration.sql","/api-contract-payroll-integration.sql"},
        executionPhase=Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractExpirationPayrollApiTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @DynamicPropertySource
    static void isolatedSchema(DynamicPropertyRegistry r) {
        String schema="contract_convergence_"+java.util.UUID.randomUUID().toString().replace("-","");
        String url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
        r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);
        r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");
        r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);
        r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String jwt=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();
        r.add("app.security.jwt.secret",()->jwt);r.add("APP_EMPLOYEE_PII_KEY",()->pii);
        r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }
    String token() { return new JwtTokenService(jwt).issue(accounts.findById(106L).orElseThrow()).value(); }
    int expire(long id)throws Exception {
        return mvc.perform(post("/api/contracts/"+id+"/expire").header("Authorization","Bearer "+token())
            .contentType("application/json").content(json.writeValueAsBytes(Map.of("version",jdbc.queryForObject("select version from contracts where id=?",Long.class,id),
                "reason","Natural expiry verified","confirmed",true)))).andReturn().getResponse().getStatus();
    }
    @Test void nativePermissionGuardsProofAndInjectedFailureShareOneTransaction()throws Exception {
        assertThat(expire(906)).isEqualTo(404); // Actor's own Contract.
        assertThat(expire(907)).isEqualTo(404); // Protected CEO target.
        long previous=jdbc.queryForObject("select version from contracts where id=901",Long.class);
        assertThat(expire(901)).isEqualTo(200);
        assertThat(jdbc.queryForObject("select previous_version from contract_expiration_evidence where contract_id=901",Long.class)).isEqualTo(previous);
        assertThat(jdbc.queryForObject("select resulting_version from contract_expiration_evidence where contract_id=901",Long.class)).isEqualTo(previous+1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=901 and action='EXPIRE'",Long.class)).isEqualTo(1);
        var before=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=914",String.class);
        jdbc.execute("create function int04_injected_failure() returns trigger language plpgsql as $$ begin raise exception using errcode='23514',message='INT04 injected proof write failure'; end $$");
        jdbc.execute("create trigger zz_int04_failure before insert on contract_expiration_evidence for each row execute function int04_injected_failure()");
        try { assertThat(expire(914)).isEqualTo(409); }
        finally { jdbc.execute("drop trigger zz_int04_failure on contract_expiration_evidence"); }
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=914",String.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from contract_expiration_evidence where contract_id=914",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=914 and action='EXPIRE'",Long.class)).isZero();
    }
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired com.peoplebase.api.payroll.service.PayrollContractEquivalence equivalence;
    com.peoplebase.api.payroll.repository.PayrollContractStore.Contract contract() {
        return jdbc.queryForObject("select id,version,contract_type,status,start_date,end_date,termination_date from contracts where id=901",
            (r,n)->new com.peoplebase.api.payroll.repository.PayrollContractStore.Contract(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),
                r.getObject(5,java.time.LocalDate.class),r.getObject(6,java.time.LocalDate.class),r.getObject(7,java.time.LocalDate.class)));
    }
    boolean sqlEquivalent(long snapshot,java.time.LocalDate day,String frozen) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select payroll_contract_source_equivalent(?,108,?,cast(? as jsonb))",Boolean.class,snapshot,day,frozen));
    }
    @Test void historicalSnapshotNativeDetectionAndJavaSqlComparatorsAgreeWithoutRewritingSources() throws Exception {
        var fixture=new ContractPayrollSnapshotFixture(jdbc,transactions);fixture.prepare();
        long snapshot=fixture.snapshot(),period=fixture.period();
        var day=jdbc.queryForObject("select work_date from payroll_snapshot_attendance_days where snapshot_id=?",java.time.LocalDate.class,snapshot);
        var frozen=contract();String bytes=jdbc.queryForObject("select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id=?",String.class,snapshot);
        String record=json.writeValueAsString(frozen),key=jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period);
        assertThat(sqlEquivalent(snapshot,day,record)).isTrue();
        assertThat(equivalence.equivalent(snapshot,108,day,frozen,contract())).isTrue();
        assertThat(expire(901)).isEqualTo(200);
        assertThat(sqlEquivalent(snapshot,day,record)).isTrue();
        assertThat(equivalence.equivalent(snapshot,108,day,frozen,contract())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from payroll_source_changes(?) where kind='CONTRACT'",Long.class,snapshot)).isZero();
        assertThat(jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period)).isEqualTo(key);
        assertThat(jdbc.queryForObject("select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id=?",String.class,snapshot)).isEqualTo(bytes);
        assertThat(jdbc.queryForObject("select amount from payroll_manual_inputs where period_id=?",java.math.BigDecimal.class,period)).isEqualByComparingTo("100");
        assertThat(sqlEquivalent(snapshot,day.plusDays(1),record)).isFalse();
        assertThat(sqlEquivalent(snapshot+99999,day,record)).isFalse();
        assertThat(sqlEquivalent(snapshot,day,record.replace("FIXED_TERM","PROBATION"))).isFalse();
        assertThat(jdbc.queryForObject("select payroll_contract_source_equivalent(?,999999,?,cast(? as jsonb))",Boolean.class,snapshot,day,record)).isFalse();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->jdbc.update("insert into contract_expiration_evidence select * from contract_expiration_evidence where contract_id=901"))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);

        jdbc.update("update contracts set updated_by_id=106 where id=901");
        assertThat(sqlEquivalent(snapshot,day,record)).isFalse();
        assertThat(equivalence.equivalent(snapshot,108,day,frozen,contract())).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from payroll_source_changes(?) where kind='CONTRACT'",Long.class,snapshot)).isEqualTo(1);
        String stale=jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period);assertThat(stale).isNotEqualTo(key);
        jdbc.update("update contracts set updated_by_id=106 where id=901");
        assertThat(jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period)).isNotEqualTo(stale);
    }

    void waitForLock(String fragment) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(()->assertThat(jdbc.queryForObject(
            "select count(*) from pg_stat_activity where pid<>pg_backend_pid() and wait_event_type='Lock' and query ilike ?",Long.class,"%"+fragment+"%")).isGreaterThan(0));
    }
    @Test void expireHoldingOwnerShareRejectsFirstLockReservationThenRetryCapturesExpiredSource() throws Exception {
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
            hold.setAutoCommit(false);
            try(var st=hold.createStatement()) { st.execute("select id from contracts where id=901 for update"); }
            var expiry=pool.submit(()->expire(901));
            try {
                waitForLock("contracts where employee_id");
                var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
                tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE);
                org.assertj.core.api.Assertions.assertThatThrownBy(()->tx.executeWithoutResult(status->
                    new com.peoplebase.api.payroll.repository.PayrollInputLockStore(jdbc).reserveWriter(true)))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
                assertThat(jdbc.queryForObject("select count(*) from payroll_source_snapshots",Long.class)).isZero();
            } finally { hold.commit(); }
            assertThat(expiry.get(25,TimeUnit.SECONDS)).isEqualTo(200);
        }
        var fixture=new ContractPayrollSnapshotFixture(jdbc,transactions);fixture.prepare();
        assertThat(jdbc.queryForObject("select convert_from(source_bytes,'UTF8')::jsonb->'employees'->0->'contract'->>'status' from payroll_snapshot_manifests where snapshot_id=?",String.class,fixture.snapshot())).isEqualTo("EXPIRED");
    }
    @Test void firstInputLockCommitsBeforeWaitingExpireAndItsFrozenActiveSourceRemainsEquivalent() throws Exception {
        var fixture=new ContractPayrollSnapshotFixture(jdbc,transactions);
        var reserved=new CountDownLatch(1);var proceed=new CountDownLatch(1);
        fixture.afterReserve=()->{reserved.countDown();try {if(!proceed.await(20,TimeUnit.SECONDS))throw new IllegalStateException("latch timeout");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}};
        try(var pool=Executors.newFixedThreadPool(2)) {
            var capture=pool.submit(fixture::prepare);
            assertThat(reserved.await(15,TimeUnit.SECONDS)).isTrue();
            var expiry=pool.submit(()->expire(901));
            try { waitForLock("account_type='SYSTEM_OWNER' for share"); }
            finally { proceed.countDown(); }
            capture.get(25,TimeUnit.SECONDS);assertThat(expiry.get(25,TimeUnit.SECONDS)).isEqualTo(200);
        } finally { proceed.countDown(); }
        long snapshot=fixture.snapshot();
        assertThat(jdbc.queryForObject("""
            select payroll_contract_source_equivalent(m.snapshot_id,108,(d->>'date')::date,d->'contract')
            from payroll_snapshot_manifests m,lateral jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
            where m.snapshot_id=?
            """,Boolean.class,snapshot)).isTrue();
    }
    @Test void concurrentUnrelatedVersionMutationMakesWaitingExpiryStaleWithoutPartialProof() throws Exception {
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
            hold.setAutoCommit(false);
            try(var st=hold.createStatement()){st.execute("update contracts set updated_by_id=106 where id=901");}
            var expiry=pool.submit(()->expire(901));
            try {waitForLock("contracts where employee_id");}finally{hold.commit();}
            assertThat(expiry.get(25,TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select status from contracts where id=901",String.class)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select count(*) from contract_expiration_evidence",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=901 and action='EXPIRE'",Long.class)).isZero();
    }

    @Test void missingContractPayloadCannotMintTrustedAttestationOrCommitPartialCapture() {
        var fixture=new ContractPayrollSnapshotFixture(jdbc,transactions);fixture.omitContractRows=true;
        org.assertj.core.api.Assertions.assertThatThrownBy(fixture::prepare).isInstanceOf(org.springframework.dao.DataAccessException.class)
            .rootCause().hasMessageContaining("Payroll Contract reference requires captured Contract lineage");
        assertThat(jdbc.queryForObject("select count(*) from payroll_source_snapshots",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_contract_lineage_attestations",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_periods",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select status from contracts where id=901",String.class)).isEqualTo("ACTIVE");
    }

}
