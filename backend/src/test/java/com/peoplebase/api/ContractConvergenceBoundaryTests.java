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
@Import(ContractDocumentTestAdapters.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Sql(scripts={"/api-fixture.sql","/api-contract-expiration.sql","/api-contract-documents.sql"},
        executionPhase=Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractConvergenceBoundaryTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired ContractDocumentTestAdapters.Store store;
    @Autowired ContractDocumentTestAdapters.Scanner scanner;
    static final byte[] PDF="%PDF-1.7\nConvergence test fixture only\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    @BeforeEach
    void resetPorts() { store.reset();scanner.reset(); }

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
    int upload(long id,String token) throws Exception {
        String revision=jdbc.queryForObject("select coalesce(max(id)::text,'none') from contract_documents where contract_id=?",String.class,id);
        return mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,"/api/contracts/"+id+"/document")
                .file(new org.springframework.mock.web.MockMultipartFile("file","test.pdf","application/pdf",PDF))
                .param("revision",revision).header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus();
    }
    int transition(long id,String token,String command) throws Exception {
        return mvc.perform(post("/api/contracts/"+id+"/"+command).header("Authorization","Bearer "+token)
                .contentType("application/json").content(json.writeValueAsBytes(Map.of("version",jdbc.queryForObject("select version from contracts where id=?",Long.class,id),"reason","Convergence confirmed basis","confirmed",true))))
                .andReturn().getResponse().getStatus();
    }
    String snapshot(String table) {
        return jdbc.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'[]') from "+table+" t",String.class);
    }
    List<String> protectedRows() {
        return List.of("employees","user_accounts","employee_status_periods","compensation_assignments","payroll_periods",
                "payroll_source_snapshots","payroll_source_references","payroll_runs").stream().map(this::snapshot).toList();
    }

    @Test
    void committedExpiryWinsWhileUploadIsStillScanningAndLeavesNoNewObject() throws Exception {
        expiryWins(false);
    }

    @Test
    void committedExpiryWinsWhileReplacementIsScanningAndRetainsOldRevision() throws Exception {
        expiryWins(true);
    }

    private void expiryWins(boolean replace) throws Exception {
        String token=token();
        if(replace) assertThat(upload(901,token)).isEqualTo(204);
        String revisions=snapshot("contract_documents");
        var before=protectedRows();int objects=store.objects.size();
        long assets=jdbc.queryForObject("select count(*) from document_assets",Long.class);
        var scanned=new CountDownLatch(1);var proceed=new CountDownLatch(1);
        scanner.afterInspect=()->{
            scanned.countDown();
            try { if(!proceed.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("Scan latch timed out"); }
            catch(InterruptedException e) { Thread.currentThread().interrupt();throw new IllegalStateException(e); }
        };
        try(var pool=Executors.newSingleThreadExecutor()) {
            var upload=pool.submit(()->upload(901,token));
            try {
                assertThat(scanned.await(10,TimeUnit.SECONDS)).isTrue();
                assertThat(transition(901,token,"expire")).isEqualTo(200);
            } finally { proceed.countDown(); }
            assertThat(upload.get(20,TimeUnit.SECONDS)).isEqualTo(409);
        } finally { scanner.afterInspect=()->{}; }
        assertThat(jdbc.queryForObject("select status||':'||version from contracts where id=901",String.class)).isEqualTo("EXPIRED:2");
        assertThat(snapshot("contract_documents")).isEqualTo(revisions);
        assertThat(jdbc.queryForObject("select count(*) from document_assets",Long.class)).isEqualTo(assets);
        assertThat(store.objects).hasSize(objects);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=901 and action='REPLACE_FILE'",Long.class)).isZero();
        if(replace) {
            var download=mvc.perform(get("/api/contracts/901/document").header("Authorization","Bearer "+token)).andReturn().getResponse();
            assertThat(download.getStatus()).isEqualTo(200);assertThat(download.getContentAsByteArray()).isEqualTo(PDF);
        }
        assertThat(protectedRows()).isEqualTo(before);
    }

    @Test
    void queuedUploadCommitsBeforeExpiryAndPreservesAlreadyActivatedSuccessor() throws Exception {
        documentWins(false);
    }

    @Test
    void queuedReplacementCommitsBeforeExpiryAndRetainsBothRevisionsAndSuccessor() throws Exception {
        documentWins(true);
    }

    private void documentWins(boolean replace) throws Exception {
        String token=token();
        jdbc.update("insert into role_permissions(role_id,permission_id) select 982,id from permissions where code='contract.activate'");
        assertThat(transition(915,token,"activate")).isEqualTo(200);
        if(replace) assertThat(upload(916,token)).isEqualTo(204);
        String oldRevisions=snapshot("contract_documents");
        var oldObjects=new java.util.HashSet<>(store.objects.keySet());
        String successor=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class);
        var before=protectedRows();
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newFixedThreadPool(2)) {
            hold.setAutoCommit(false);
            try(var stmt=hold.createStatement()) {
                stmt.execute("select pg_advisory_xact_lock(hashtextextended('personnel-change:116',0))");
                var upload=pool.submit(()->upload(916,token));
                awaitWaiters(1);
                var expire=pool.submit(()->transition(916,token,"expire"));
                awaitWaiters(2);
                hold.commit();
                assertThat(upload.get(20,TimeUnit.SECONDS)).isEqualTo(204);
                assertThat(expire.get(20,TimeUnit.SECONDS)).isEqualTo(200);
            } finally { hold.rollback(); }
        }
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class)).isEqualTo(successor);
        assertThat(jdbc.queryForObject("select status||':'||version from contracts where id=916",String.class)).isEqualTo("EXPIRED:2");
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=916 order by id",String.class))
                .containsExactlyElementsOf(replace ? List.of("CREATE","FINALIZE","UPLOAD_FILE","REPLACE_FILE","EXPIRE")
                        : List.of("CREATE","FINALIZE","UPLOAD_FILE","EXPIRE"));
        assertThat(jdbc.queryForObject("select count(*) from contract_documents where contract_id=916",Long.class)).isEqualTo(replace ? 2L : 1L);
        assertThat(store.objects.keySet()).containsAll(oldObjects);
        if(replace) {
            String retained=jdbc.queryForObject("select jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text from contract_documents t where id<(select max(id) from contract_documents where contract_id=916)",String.class);
            assertThat(retained).isEqualTo(oldRevisions);
        }
        var download=mvc.perform(get("/api/contracts/916/document").header("Authorization","Bearer "+token)).andReturn().getResponse();
        assertThat(download.getStatus()).isEqualTo(200);assertThat(download.getContentAsByteArray()).isEqualTo(PDF);
        assertThat(protectedRows()).isEqualTo(before);
    }
    void awaitWaiters(int n) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(jdbc.queryForObject(
                "select count(*) from pg_locks where locktype='advisory' and not granted",Long.class)).isGreaterThanOrEqualTo((long)n));
    }
}
