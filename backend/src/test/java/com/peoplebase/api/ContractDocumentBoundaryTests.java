package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Real service/transaction/trigger boundaries; test-only ports and a separate disposable CI schema. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Import(ContractDocumentTestAdapters.class)
@Sql(scripts={"/api-fixture.sql","/api-contracts.sql","/api-contract-documents.sql"},executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class ContractDocumentBoundaryTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @Autowired ContractDocumentTestAdapters.Store store;
    @Autowired ContractDocumentTestAdapters.Scanner scanner;
    static final byte[] PDF="%PDF-1.7\nBusiness fixture only\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    @DynamicPropertySource
    static void isolatedSchema(DynamicPropertyRegistry r) {
        String url=ApiTestSupport.DATABASE+"?currentSchema=contract_document_boundary,public";
        r.add("spring.datasource.url",()->url); r.add("spring.flyway.url",()->url);
        r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");
        r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
        r.add("spring.flyway.schemas",()->"contract_document_boundary");
        r.add("spring.flyway.default-schema",()->"contract_document_boundary");
        r.add("spring.jpa.properties.hibernate.default_schema",()->"contract_document_boundary");
        r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);
        r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
        String jwt=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();
        r.add("app.security.jwt.secret",()->jwt);r.add("APP_EMPLOYEE_PII_KEY",()->pii);
        r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
    }

    String token(long id) { return new JwtTokenService(jwt).issue(accounts.findById(id).orElseThrow()).value(); }
    int upload(long id,String token,String revision) throws Exception {
        var request=multipart(org.springframework.http.HttpMethod.PUT,"/api/contracts/"+id+"/document")
                .file(new org.springframework.mock.web.MockMultipartFile("file","test.pdf","application/pdf",PDF))
                .header("Authorization","Bearer "+token);
        if(revision!=null) request.param("revision",revision);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
    String snapshot(String table) {
        return jdbc.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'[]') from "+table+" t",String.class);
    }
    long count(String table) { return jdbc.queryForObject("select count(*) from "+table,Long.class); }

    @Test
    void commitsSerializeReplacementsAndRollBackMissingAuditConstraintFailureAndRevokedAuthority() throws Exception {
        String actor=token(106), uploader=token(102);
        var protectedTables=List.of("contracts","employees","user_accounts","compensation_assignments","payroll_periods","payroll_runs");
        var original=protectedTables.stream().map(this::snapshot).toList();
        assertThat(upload(202,actor,"none")).isEqualTo(204);
        String revision=jdbc.queryForObject("select id::text from contract_documents where contract_id=202",String.class);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var barrier=new CyclicBarrier(2);
            scanner.afterInspect=()-> { try { barrier.await(10,TimeUnit.SECONDS); } catch(Exception e) {throw new IllegalStateException(e);} };
            var a=pool.submit(()->upload(202,actor,revision));var b=pool.submit(()->upload(202,actor,revision));
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);
            var c=pool.submit(()->upload(203,uploader,null));var d=pool.submit(()->upload(203,uploader,null));
            assertThat(List.of(c.get(20,TimeUnit.SECONDS),d.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(204,409);
        } finally { scanner.afterInspect=()->{}; }
        assertThat(count("contract_documents")).isEqualTo(3);
        assertThat(store.objects).hasSize(3);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action in ('UPLOAD_FILE','REPLACE_FILE')",Long.class)).isEqualTo(3);

        long assets=count("document_assets"),documents=count("contract_documents"),audit=count("audit_logs");
        int discarded=store.discarded;
        jdbc.execute("alter table contract_documents disable trigger contract_document_audit");
        try { assertThat(upload(209,actor,"none")).isEqualTo(409); }
        finally { jdbc.execute("alter table contract_documents enable trigger contract_document_audit"); }
        assertThat(count("document_assets")).isEqualTo(assets);
        assertThat(count("contract_documents")).isEqualTo(documents);
        assertThat(count("audit_logs")).isEqualTo(audit);
        assertThat(store.discarded).isEqualTo(discarded+1);
        assertThat(store.objects).hasSize(3);

        jdbc.execute("alter table contract_documents add constraint boundary_reject check(contract_id<>208) not valid");
        try { assertThat(upload(208,actor,"none")).isEqualTo(409); }
        finally { jdbc.execute("alter table contract_documents drop constraint boundary_reject"); }
        assertThat(count("document_assets")).isEqualTo(assets);
        assertThat(count("contract_documents")).isEqualTo(documents);
        assertThat(count("audit_logs")).isEqualTo(audit);
        assertThat(store.objects).hasSize(3);

        // The exact personnel-change lock used by LIFE and M04, not a simulated application mutex.
        try(var hold=jdbc.getDataSource().getConnection();var pool=Executors.newSingleThreadExecutor()) {
            hold.setAutoCommit(false);
            try(var stmt=hold.createStatement()) {
                stmt.execute("select pg_advisory_xact_lock(hashtextextended('personnel-change:101',0))");
                var pending=pool.submit(()->upload(209,actor,"none"));
                await().atMost(Duration.ofSeconds(10)).untilAsserted(()->assertThat(jdbc.queryForObject(
                        "select count(*) from pg_locks where locktype='advisory' and not granted",Long.class)).isPositive());
                jdbc.update("update account_roles set valid_to=now()-interval '1 second' where account_id=106 and role_id=902");
                hold.commit();
                assertThat(pending.get(20,TimeUnit.SECONDS)).isEqualTo(403);
            } finally { hold.rollback(); }
        }
        assertThat(count("contract_documents")).isEqualTo(documents);
        assertThat(count("audit_logs")).isEqualTo(audit);
        assertThat(store.objects).hasSize(3);
        assertThat(protectedTables.stream().map(this::snapshot).toList()).isEqualTo(original);

        // Binary read also fails closed after an adapter loses readiness or integrity.
        store.available=false;
        assertThat(mvc.perform(get("/api/contracts/202/document").header("Authorization","Bearer "+actor))
                .andReturn().getResponse().getStatus()).isEqualTo(503);
        store.available=true;store.corrupt=true;
        assertThat(mvc.perform(get("/api/contracts/202/document").header("Authorization","Bearer "+actor))
                .andReturn().getResponse().getStatus()).isEqualTo(503);
    }
}
