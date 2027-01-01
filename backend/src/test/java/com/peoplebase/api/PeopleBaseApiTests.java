package com.peoplebase.api;

import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("api")
@EnabledIfSystemProperty(named = "api.test", matches = "true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@org.springframework.context.annotation.Import(ContractDocumentTestAdapters.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Sql(scripts = "/api-fixture.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class PeopleBaseApiTests extends ApiTestSupport {
    @Autowired JwtProperties jwt;
    @Autowired UserAccountRepository accounts;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean java.time.Clock expirationClock;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.peoplebase.api.employee.service.EmployeeIdentityService expirationCalendar;
    @Autowired ContractDocumentTestAdapters.Store documentStore;
    @Autowired ContractDocumentTestAdapters.Scanner documentScanner;

    @org.junit.jupiter.api.BeforeEach
    void resetDocumentTestAdapters() { documentStore.reset(); documentScanner.reset(); }

    private static final byte[] DOCUMENT_PDF="%PDF-1.7\nTest-only content; structure inspection belongs to the shared adapter.\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static String document(long id) { return "/api/contracts/"+id+"/document"; }
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder uploadDocument(long id) {
        var request=multipart(org.springframework.http.HttpMethod.PUT,document(id));
        request.file(new org.springframework.mock.web.MockMultipartFile("file","contract.pdf","application/pdf",DOCUMENT_PDF));
        return request;
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentPermissionsAreIndependentEffectiveAndDoNotExposeSelfOrProtectedTargets() throws Exception {
        assertThat(jdbc.queryForObject("select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code in ('contract.download_file','contract.upload_file') and r.role_id not in (901,902,903)",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code in ('contract.download_file','contract.upload_file')",Long.class)).isZero();
        call(get(document(202)+"?metadata=true"),null,null,401);
        for (long denied:new long[]{101,103,105,109,110}) {
            call(get(document(202)+"?metadata=true"),accessToken(denied),null,403);
            call(uploadDocument(202),accessToken(denied),null,403);
        }
        String reader=accessToken(106);
        for (long hidden:new long[]{204,205,206,999999}) {
            call(get(document(hidden)+"?metadata=true"),reader,null,404);
            call(uploadDocument(hidden),reader,null,404);
        }
        call(get(document(202)+"?metadata=true"),accessToken(102),null,403);
        call(uploadDocument(202).param("revision","none"),accessToken(102),null,403);
        call(uploadDocument(202),accessToken(102),null,204); // upload-only, no metadata or binary permission
        call(get(document(202)),accessToken(102),null,403);
        call(get(document(202)+"?metadata=true"),reader,null,200);
        jdbc.update("update account_roles set valid_to=now()-interval '1 second' where account_id=106 and role_id=901");
        call(get(document(202)),reader,null,403);
        assertThat(call(get(MINE),accessToken(103),null,200).toString()).doesNotContain("document","asset","storage","revision");
        String owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        call(uploadDocument(204),owner,null,204);
        call(get(document(204)+"?metadata=true"),owner,null,200);
        jdbc.update("insert into management_level_permissions(management_level,permission_id,scope) select 'CEO',id,'ORGANIZATION' from permissions where code in ('contract.view','contract.download_file','contract.upload_file') on conflict do nothing");
        call(uploadDocument(203),accessToken(104),null,204); // management-level authority, no HR Head
        call(get(document(203)+"?metadata=true"),accessToken(104),null,200);
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentUploadReplaceKeepsContractAndOldBinaryImmutableWithOneV6AuditPerRevision() throws Exception {
        String token=accessToken(106);
        String before=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=202",String.class);
        call(uploadDocument(202).param("revision","none"),token,null,204);
        var first=call(get(document(202)+"?metadata=true"),token,null,200);
        String revision=first.required("current").required("revision").asString();
        assertThat(first.toString()).doesNotContain("asset","storage","sha256","actor","filename");
        call(uploadDocument(202).param("revision",revision),token,null,204);
        assertThat(jdbc.queryForObject("select count(*) from contract_documents where contract_id=202",Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=202 and action like '%FILE' order by id",String.class))
                .containsExactly("UPLOAD_FILE","REPLACE_FILE");
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=202",String.class)).isEqualTo(before);
        assertThat(documentStore.objects).hasSize(2);
        mvc.perform(get(document(202)).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(DOCUMENT_PDF))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Content-Type-Options","nosniff"));
        call(get(document(202)+"?revision="+revision),token,null,400);
        call(uploadDocument(202).param("revision",revision),token,null,409);
        call(uploadDocument(202).param("assetId","1"),token,null,400);
        assertThat(jdbc.queryForObject("select count(*) from contract_documents where contract_id=202",Long.class)).isEqualTo(2);
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentStatusMatrixAllowsThreeUploadStatesAndCurrentDownloadInTerminalStates() throws Exception {
        String token=accessToken(106);
        for(long id:new long[]{202,208,209}) call(uploadDocument(id),token,null,204);
        for(long id:new long[]{210,211,212}) call(uploadDocument(id),token,null,409);
        // Existing terminal document metadata uses the same immutable chain and runtime reader.
        for(long id:new long[]{210,211,212}) {
            jdbc.update("insert into contract_documents(contract_id,asset_id,created_by_id) select ?,asset_id,106 from contract_documents where contract_id=202",id);
            mvc.perform(get(document(id)).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        }
        assertThat(jdbc.queryForObject("select version from contracts where id=209",Long.class)).isZero();
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentRuntimeFailsClosedForMissingReadinessScannerRejectionAndInvalidAttestation() throws Exception {
        String token=accessToken(106);
        documentStore.available=false;
        assertThat(call(get(document(202)+"?metadata=true"),token,null,200).required("ready").asBoolean()).isFalse();
        call(uploadDocument(202),token,null,503);
        documentStore.available=true; documentScanner.available=false;
        call(uploadDocument(202),token,null,503);
        documentScanner.available=true; documentScanner.verdict=com.peoplebase.api.contract.document.ContractDocumentScanner.Verdict.REJECTED;
        call(uploadDocument(202),token,null,400);
        documentScanner.verdict=com.peoplebase.api.contract.document.ContractDocumentScanner.Verdict.UNAVAILABLE;
        call(uploadDocument(202),token,null,503);
        documentScanner.verdict=com.peoplebase.api.contract.document.ContractDocumentScanner.Verdict.CLEAN; documentScanner.wrongDigest=true;
        call(uploadDocument(202),token,null,503);
        assertThat(documentStore.objects).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from contract_documents",Long.class)).isZero();
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentRejectsEmptyWrongTypeTruncatedOversizedAndDuplicateMultipartFiles() throws Exception {
        String token=accessToken(106);
        for(var file:new org.springframework.mock.web.MockMultipartFile[]{
                new org.springframework.mock.web.MockMultipartFile("file","x.pdf","application/pdf",new byte[0]),
                new org.springframework.mock.web.MockMultipartFile("file","x.pdf","text/plain",DOCUMENT_PDF),
                new org.springframework.mock.web.MockMultipartFile("file","x.exe","application/pdf",DOCUMENT_PDF),
                new org.springframework.mock.web.MockMultipartFile("file","x.pdf","application/pdf","%PDF-1.7 no EOF".getBytes()),
                new org.springframework.mock.web.MockMultipartFile("file","x.pdf","application/pdf",new byte[1024*1024+1])}) {
            call(multipart(org.springframework.http.HttpMethod.PUT,document(202)).file(file),token,null,400);
        }
        call(uploadDocument(202).file(new org.springframework.mock.web.MockMultipartFile("file",DOCUMENT_PDF)),token,null,400);
        call(uploadDocument(202).param("revision","-1"),token,null,400);
        assertThat(documentStore.objects).isEmpty();
    }

    @Test @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void documentRechecksGrantAfterScannerAndRejectsCorruptStoredContent() throws Exception {
        String token=accessToken(106);
        documentScanner.afterInspect=()->jdbc.update("update account_roles set valid_to=now()-interval '1 second' where account_id=106 and role_id=902");
        call(uploadDocument(202),token,null,403);
        assertThat(documentStore.objects).isEmpty();
        documentScanner.afterInspect=()->{};
        jdbc.update("update account_roles set valid_to=now()+interval '1 day' where account_id=106 and role_id=902");
        documentScanner.afterInspect=()->jdbc.update("update account_roles set valid_to=now()-interval '1 second' where account_id=106 and role_id=901");
        call(uploadDocument(202).param("revision","none"),token,null,403);
        assertThat(documentStore.objects).isEmpty();
        documentScanner.afterInspect=()->{};
        jdbc.update("update account_roles set valid_to=now()+interval '1 day' where account_id=106 and role_id=901");
        call(uploadDocument(202),token,null,204);
        documentStore.corrupt=true;
        call(get(document(202)),token,null,503);
    }

    private static final String MINE = "/api/contracts/me";
    private static final String CONTRACTS = "/api/contracts";
    private static final String CANDIDATES = CONTRACTS + "/draft-employees";

    @Test
    @Transactional
    @Sql({"/api-contract-expiration.sql","/api-contract-documents.sql"})
    void documentRevisionsInterleaveWithExpiryAndRemainCurrentInTerminalState() throws Exception {
        String token=accessToken(106);
        String before=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=901",String.class);
        var protectedRows=expirationProtectedRows();
        call(uploadDocument(901).param("revision","none"),token,null,204);
        String first=call(get(document(901)+"?metadata=true"),token,null,200).required("current").required("revision").asString();
        call(uploadDocument(901).param("revision",first),token,null,204);
        var current=call(get(document(901)+"?metadata=true"),token,null,200).required("current");
        assertThat(current.required("revision").asString()).isNotEqualTo(first);
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=901",String.class)).isEqualTo(before);
        call(post(expire(901)),token,expiration(1),200);
        assertThat(call(get(document(901)+"?metadata=true"),token,null,200).required("current")).isEqualTo(current);
        mvc.perform(get(document(901)).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(DOCUMENT_PDF));
        call(uploadDocument(901),token,null,409);
        call(get(document(901)+"?revision="+first),token,null,400);
        var timeline=call(get(events(901)),token,null,200);
        assertThat(timeline.required("items").findValuesAsString("action"))
                .containsExactly("EXPIRE","REPLACE_FILE","UPLOAD_FILE","FINALIZE","CREATE");
        assertThat(timeline.required("items").get(0).required("reason").asString()).isEqualTo("Confirmed natural expiry");
        assertThat(timeline.required("items").get(0).required("warnings").size()).isZero();
        assertThat(timeline.toString()).doesNotContain("asset_id","document_id","storage_key","sha256","revision");
        assertThat(documentStore.objects).hasSize(2);
        assertThat(jdbc.queryForObject("select version from contracts where id=901",Long.class)).isEqualTo(2);
        assertThat(expirationProtectedRows()).isEqualTo(protectedRows);
    }

    @Test
    @Transactional
    @Sql({"/api-contract-expiration.sql","/api-contract-documents.sql"})
    void predecessorFileAndSuccessorFileSurviveActualActivationThenPredecessorExpiry() throws Exception {
        String token=accessToken(106);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 982,id from permissions where code='contract.activate'");
        call(uploadDocument(916),token,null,204);
        call(uploadDocument(915),token,null,204);
        call(post(activate(915)),token,activation(1),200);
        String successor=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class);
        var successorFile=call(get(document(915)+"?metadata=true"),token,null,200).required("current");
        call(post(expire(916)),token,expiration(1),200);
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class)).isEqualTo(successor);
        assertThat(call(get(document(915)+"?metadata=true"),token,null,200).required("current")).isEqualTo(successorFile);
        mvc.perform(get(document(916)).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from contract_documents where contract_id in (915,916)",Long.class)).isEqualTo(2);
    }

    @Test
    @Transactional
    @Sql({"/api-contract-expiration.sql","/api-contract-documents.sql"})
    void documentAndExpiryActionsStayIndependentAndSelfNeverGetsInternalMetadata() throws Exception {
        call(uploadDocument(901),accessToken(102),null,204);
        call(post(expire(901)),accessToken(102),expiration(1),403);
        call(get(document(901)+"?metadata=true"),accessToken(102),null,403);
        call(get(document(901)+"?metadata=true"),accessToken(105),null,403);
        call(uploadDocument(901),accessToken(105),null,403);
        call(post(expire(901)),accessToken(105),expiration(1),200);
        call(get(document(901)),accessToken(105),null,403);
        call(get(document(901)+"?metadata=true"),accessToken(108),null,403);
        assertThat(call(get(MINE+"/901"),accessToken(108),null,200).toString())
                .doesNotContain("document","asset","revision","expiration","reason","actor");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql","/api-contract-documents.sql"})
    void optionalDocumentSurvivesRealFinalizeReturnAndCancelWithoutExtraContractVersion() throws Exception {
        String owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
                select n,'DOC-CONVERGENCE-'||n,102,'FIXED_TERM',current_date+s,current_date+e,current_date,a.id
                from (values(9901,1,10),(9902,12,20)) t(n,s,e) cross join user_accounts a where a.username='apiowner'
                """);
        call(uploadDocument(9902),owner,null,204);
        var current=call(get(document(9902)+"?metadata=true"),owner,null,200).required("current");
        for(long id:new long[]{9901,9902}) {
            var finalized=call(post(finish(id)),owner,Map.of("version",0),200);
            assertThat(finalized.required("status").asString()).isEqualTo("PENDING_EFFECTIVE");
            assertThat(finalized.required("version").asLong()).isOne();
        }
        call(post(CONTRACTS+"/9902/return-to-draft"),owner,decide(1),200);
        call(post(CONTRACTS+"/9902/cancel"),owner,decide(2),200);
        assertThat(jdbc.queryForObject("select version from contracts where id=9902",Long.class)).isEqualTo(3);
        assertThat(call(get(document(9902)+"?metadata=true"),owner,null,200).required("current")).isEqualTo(current);
        mvc.perform(get(document(9902)).header("Authorization","Bearer "+owner)).andExpect(status().isOk());
        call(uploadDocument(9902),owner,null,409);
    }

    private static String expire(long id) { return CONTRACTS+"/"+id+"/expire"; }
    private static Map<String,Object> expiration(long version) {
        return Map.of("version",version,"reason","  Confirmed natural expiry  ","confirmed",true);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expirePreservesOriginalTermsAndRecordsOneActualEventAndReason() throws Exception {
        String actor=accessToken(106);
        var preview=call(get(CONTRACTS+"/901"),actor,null,200).required("expiration");
        assertThat(preview.hasNonNull("version")).isTrue();
        assertThat(preview.required("effectiveFrom").asString()).isEqualTo(draftDay().toString());
        assertThat(preview.required("overdueDays").asLong()).isZero();
        var before=expirationProtectedRows();
        var result=call(post(expire(901)),actor,expiration(1),200);
        assertThat(result.required("status").asString()).isEqualTo("EXPIRED");
        assertThat(result.required("version").asLong()).isEqualTo(2);
        assertThat(expirationProtectedRows()).isEqualTo(before);
        assertThat(jdbc.queryForObject("""
                select status='EXPIRED' and version=2 and end_date=current_date-1 and start_date=current_date-8
                  and signed_date=current_date-9 and termination_date is null and termination_reason is null
                  and terminated_at is null and terminated_by_id is null and termination_asset_id is null
                  and finalized_by_id=106 and finalized_at<now()-interval '5 days'
                  and effective_period=daterange(start_date,end_date,'[]') from contracts where id=901
                """,Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=901 order by id",String.class))
                .containsExactly("CREATE","FINALIZE","EXPIRE");
        var event=call(get(events(901)),actor,null,200).required("items").get(0);
        assertThat(event.required("action").asString()).isEqualTo("EXPIRE");
        assertThat(event.required("actor").asString()).isEqualTo("member106");
        assertThat(event.required("reason").asString()).isEqualTo("Confirmed natural expiry");
        assertThat(event.required("warnings").size()).isZero();
        assertThat(event.required("occurredAt").asString()).endsWith("Z");
        assertThat(event.required("before").required("endDate")).isEqualTo(event.required("after").required("endDate"));
        call(post(expire(901)),actor,expiration(1),409);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=901 and action='EXPIRE'",Long.class)).isOne();
        assertThat(call(get(MINE+"/901"),accessToken(108),null,200).toString()).doesNotContain("expiration","reason","actor");
    }

    private java.util.List<String> expirationProtectedRows() {
        return java.util.stream.Stream.of("employees","user_accounts","employee_assignments","employee_status_periods",
                "manager_assignments","account_roles","compensation_assignments","payroll_periods","payroll_source_snapshots",
                "payroll_source_references","payroll_runs","workflow_requests","workflow_applications")
            .map(t->jdbc.queryForObject("select md5(coalesce(jsonb_agg(to_jsonb(x) order by to_jsonb(x)::text)::text,'')) from "+t+" x",String.class)).toList();
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireRequiresIndependentEffectiveOrganizationPermissionAndH03Targets() throws Exception {
        call(post(expire(901)),null,expiration(1),401);
        for(long denied:new long[]{101,102,108,109,110}) call(post(expire(901)),accessToken(denied),expiration(1),403);
        String reader=accessToken(106);
        for(long hidden:new long[]{906,907,908,999999}) call(post(expire(hidden)),reader,expiration(1),404);
        jdbc.update("update roles set default_scope='SELF' where id=982");
        call(post(expire(901)),reader,expiration(1),403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=982");
        jdbc.update("update account_roles set valid_to=now(),revoked_by_id=granted_by_id where account_id=106 and role_id=981");
        call(post(expire(901)),reader,expiration(1),403);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireAcceptsLevelPermissionWithoutHrHeadAndKeepsProtectedOwnerAuthority() throws Exception {
        jdbc.update("""
                insert into management_level_permissions(management_level,permission_id,scope,mandatory)
                select 'CEO',id,'ORGANIZATION',false from permissions where code in ('contract.view','contract.expire') on conflict do nothing
                """);
        call(post(expire(901)),accessToken(104),expiration(1),200);
        call(post(expire(907)),accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId()),expiration(1),200);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireRejectsWrongVersionPayloadBoundaryIndefiniteAndUnprovenCommencement() throws Exception {
        String actor=accessToken(106);
        jdbc.execute("create trigger expiration_signed_clock before insert on audit_logs for each row when (NEW.entity_type='Contract' and NEW.entity_id=921) execute function pg_temp.expiration_fixture_time()");
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id)
                values(921,'EXP-BAD-SIGNED-CHRONOLOGY',107,'FIXED_TERM',current_date-8,current_date-1,current_date-2,now()-interval '8 days',106)
                """);
        jdbc.update("update contracts set status='ACTIVE',finalized_at=now()-interval '6 days',finalized_by_id=106 where id=921");
        jdbc.execute("drop trigger expiration_signed_clock on audit_logs");
        for(long id:new long[]{902,903,904,905,921}) {
            var preview=call(get(CONTRACTS+"/"+id),actor,null,200).required("expiration");
            assertThat(preview.required("version").isNull()).isTrue();
            call(post(expire(id)),actor,expiration(1),409);
        }
        call(post(expire(901)),actor,expiration(2),409);
        call(post(expire(901)),actor,Map.of("version",0,"reason","  ","confirmed",true),400);
        call(post(expire(901)),actor,Map.of("version",0,"reason","Basis","confirmed",false),400);
        for(String field:new String[]{"endDate","status","actorId","effectiveExpirationDate","terminationDate"}) {
            var body=new java.util.HashMap<String,Object>(expiration(1));body.put(field,"forbidden");
            call(post(expire(901)),actor,body,400);
        }
        assertThat(call(get(CONTRACTS+"/910"),actor,null,200).required("expiration").required("overdueDays").asLong()).isOne();
        call(post(expire(910)),actor,expiration(1),200);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireKeepsAlreadyActivatedSuccessor() throws Exception {
        var actor=accessToken(106);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 982,id from permissions where code='contract.activate'");
        call(post(activate(915)),actor,activation(1),200);
        String successor=jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class);
        call(post(expire(916)),actor,expiration(1),200);
        assertThat(jdbc.queryForObject("select to_jsonb(c)::text from contracts c where id=915",String.class)).isEqualTo(successor);
        assertThat(jdbc.queryForObject("select previous_contract_id from contracts where id=915",Long.class)).isEqualTo(916);
        assertThat(call(get(CONTRACTS+"/915"),actor,null,200).required("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireBlocksAmbiguousSuccessorWithoutMutatingEitherRow() throws Exception {
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,updated_by_id,previous_contract_id)
                values(917,'EXP-COMPETING',116,'FIXED_TERM',current_date+9,current_date+12,106,916)
                """);
        call(post(expire(916)),accessToken(106),expiration(1),409);
        assertThat(jdbc.queryForObject("select version from contracts where id=916",Long.class)).isEqualTo(1);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireFailsClosedOnEmploymentGapAndUnprovenApprovedLwd() throws Exception {
        jdbc.update("update employee_status_periods set effective_to=current_date-3 where employee_id=110");
        call(post(expire(911)),accessToken(106),expiration(1),409);
        jdbc.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                values(951,'EXP-LWD','RESIGNATION',103,103,'Unproven approval')
                """);
        jdbc.update("insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date) values(951,103,current_date-1,current_date-1)");
        jdbc.update("update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),effective_date=current_date where id=951");
        call(post(expire(909)),accessToken(106),expiration(1),409);
    }

    @Test
    @Transactional
    @Sql({"/api-contract-expiration.sql","/api-contract-payroll.sql"})
    void expireBlocksFrozenAndReopenedPayroll() throws Exception {
        String actor=accessToken(106);
        var frozen=expirationProtectedRows();
        call(post(expire(901)),actor,expiration(1),409);
        assertThat(expirationProtectedRows()).isEqualTo(frozen);
        jdbc.update("update payroll_periods set status='OPEN',input_snapshot_id=null where id=601");
        call(post(expire(901)),actor,expiration(1),409);
        assertThat(jdbc.queryForObject("select first_input_locked_at is not null from payroll_periods where id=601",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contract-expiration.sql","/api-contract-payroll.sql"})
    void expireLeavesOpenPayrollCoverageUnchangedUsingTheRealResolver() throws Exception {
        jdbc.update("""
                insert into payroll_periods(id,code,plan_code,start_date,end_date,payout_target_date,policy_id)
                values(603,'OPEN-EXPIRED-RANGE','CONTRACT_TEST',current_date-9,current_date-5,current_date,601)
                """);
        jdbc.execute("create trigger expiration_resolver_clock before insert on audit_logs for each row when (NEW.entity_type='Contract' and NEW.entity_id=920) execute function pg_temp.expiration_fixture_time()");
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id)
                values(920,'EXP-OPEN',107,'FIXED_TERM',current_date-9,current_date-5,current_date-9,now()-interval '8 days',106)
                """);
        jdbc.update("update contracts set status='ACTIVE',finalized_at=now()-interval '6 days',finalized_by_id=106 where id=920");
        jdbc.execute("drop trigger expiration_resolver_clock on audit_logs");
        var before=payrollContracts.resolve(603,107);
        assertThat(before).allSatisfy(day->assertThat(day.result().name()).isEqualTo("COVERED"));
        var protectedRows=expirationProtectedRows();
        call(post(expire(920)),accessToken(106),expiration(1),200);
        var after=payrollContracts.resolve(603,107);
        assertThat(after.stream().map(day->day.result()).toList()).isEqualTo(before.stream().map(day->day.result()).toList());
        assertThat(after).allSatisfy(day->{
            assertThat(day.contract().status()).isEqualTo("EXPIRED");
            assertThat(day.contract().version()).isEqualTo(2);
        });
        assertThat(expirationProtectedRows()).isEqualTo(protectedRows);
    }

    @Test
    @Transactional
    @Sql("/api-contract-expiration.sql")
    void expireAllowsRealApprovedAndAppliedResignationWithoutApplyingOrReconcilingAgain() throws Exception {
        var owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        var now=expirationClock.instant();
        try {
            org.mockito.Mockito.doReturn(now.minus(Duration.ofDays(1))).when(expirationClock).instant();
            org.mockito.Mockito.doReturn(draftDay().minusDays(1)).when(expirationCalendar).authorizationDate(org.mockito.ArgumentMatchers.any(Instant.class));
            jdbc.update("insert into role_permissions(role_id,permission_id) select 981,id from permissions where code in ('employee.view','lifecycle.view','resignation.decide_hr') on conflict do nothing");
            jdbc.update("""
                    insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
                    select 105,r.id,now()-interval '2 days',a.id,'Expiration approval' from roles r cross join user_accounts a
                    where r.code='HR_SPECIALIST' and a.username='apiowner'
                    """);
            var draft=call(post("/api/resignation-requests"),owner,Map.of("employeeId",103,"proposedLwd",draftDay().minusDays(1),"reason","Real end of employment"),201);
            String path="/api/resignation-requests/"+draft.required("id").asLong();
            var submitted=call(post(path+"/submit"),owner,Map.of("version",draft.required("version").asLong(),"confirmed",true,"reason","Submit","confirmHrManagerEnd",false),200);
            var head=accessToken(105);
            var actions=call(get(path+"/actions?version="+submitted.required("version").asLong()),head,null,200);
            var approved=call(post(path+"/approve"),head,Map.of("version",submitted.required("version").asLong(),"taskId",actions.required("taskId").asLong(),"taskVersion",actions.required("taskVersion").asLong(),"confirmed",true,"reason","HR approval","confirmHrManagerEnd",false),200);
            org.mockito.Mockito.reset(expirationClock,expirationCalendar);
            var applied=call(post(path+"/apply"),owner,Map.of("version",approved.required("version").asLong(),"confirmed",true,"reason","Actual departure","confirmHrManagerEnd",false),200);
            assertThat(jdbc.queryForObject("select status from employees where id=103",String.class)).isEqualTo("RESIGNED");
            var before=expirationProtectedRows();
            call(post(expire(909)),accessToken(106),expiration(1),200);
            assertThat(expirationProtectedRows()).isEqualTo(before);
            assertThat(jdbc.queryForObject("select status from user_accounts where id=103",String.class)).isEqualTo("DISABLED");
            assertThat(applied.required("status").asString()).isEqualTo("APPROVED");
        } finally { org.mockito.Mockito.reset(expirationClock,expirationCalendar); }
    }

    private static String events(long id) { return CONTRACTS + "/" + id + "/history"; }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void eventHistoryUsesEffectiveOrganizationGrantsAndH03TargetProtection() throws Exception {
        call(get(events(202)), null, null, 401);
        for (long denied : new long[]{101,103,105,109,110}) call(get(events(202)),accessToken(denied),null,403);
        String reader=accessToken(106);
        call(get(events(202)),reader,null,200);
        for (long hidden : new long[]{204,205,206,999999}) call(get(events(hidden)),reader,null,404);
        var owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        call(get(events(204)),owner,null,200);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 201,id from permissions where code='employee.view_protected'");
        call(get(events(205)),reader,null,404);
        jdbc.update("update account_roles set valid_to=now(),revoked_by_id=granted_by_id where account_id=106 and role_id=201");
        call(get(events(202)),reader,null,403);
        jdbc.update("""
                insert into management_level_permissions(management_level,permission_id,scope,mandatory)
                select 'CEO',id,'ORGANIZATION',false from permissions where code='contract.view'
                on conflict do nothing
                """);
        call(get(events(202)),accessToken(104),null,200);
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void eventHistoryProjectsBusinessFieldsWithoutChangingE04OrWritingAudit() throws Exception {
        String reader=accessToken(106);
        long audits=jdbc.queryForObject("select count(*) from audit_logs",Long.class);
        long versions=jdbc.queryForObject("select sum(version) from contracts",Long.class);
        var page=call(get(events(210)),reader,null,200);
        var event=page.required("items").get(0);
        assertThat(event.required("action").asString()).isEqualTo("TERMINATE");
        assertThat(event.required("reason").asString()).isEqualTo("restricted reason");
        assertThat(event.required("before").required("status").asString()).isEqualTo("ACTIVE");
        assertThat(event.required("after").required("status").asString()).isEqualTo("TERMINATED");
        assertThat(event.required("occurredAt").asString()).endsWith("Z");
        assertThat(event.required("after").propertyNames()).containsOnly("code","type","status","signedDate","startDate","endDate","terminationDate");
        assertThat(page.toString()).doesNotContain("employeeId","employee_id","actorId","finalized_by","asset","version","salary");
        var personal=call(get(MINE+"/202"),accessToken(103),null,200);
        assertThat(personal.toString()).doesNotContain("history","actor","reason");
        call(get(events(202)),accessToken(103),null,403);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(audits);
        assertThat(jdbc.queryForObject("select sum(version) from contracts",Long.class)).isEqualTo(versions);
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void eventHistoryKeysetPagingSurvivesEqualTimesAndNewEventsAndRejectsInvalidFilters() throws Exception {
        String token=accessToken(106);
        var first=call(get(events(202)+"?size=1"),token,null,200);
        String cursor=first.required("nextCursor").asString();
        assertThat(first.required("items").get(0).required("id").asString()).isEqualTo(cursor);
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,before_data,after_data)
                select entity_type,entity_id,action,actor_id,actor_username,occurred_at,before_data,after_data
                from audit_logs where id=?
                """,Long.parseLong(cursor));
        var second=call(get(events(202)+"?size=1&before="+cursor),token,null,200);
        assertThat(second.required("items").get(0).required("action").asString()).isEqualTo("CREATE");
        assertThat(second.required("nextCursor").isNull()).isTrue();
        var empty=call(get(events(202)+"?before=1"),token,null,200);
        assertThat(empty.required("items").size()).isZero();
        for(String invalid:new String[]{"before=0","before=-1","before=9223372036854775808","size=0","size=101","page=0","employeeId=101"}) {
            call(get(events(202)+"?"+invalid),token,null,400);
        }
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql","/api-contract-drafts.sql","/api-contract-renewals.sql","/api-contract-finalize.sql","/api-contract-decisions.sql"})
    void eventHistoryFoldsReturnReasonsAcrossFinalizeCyclesAndDifferentSessionOffsets() throws Exception {
        String token=accessToken(105), path=CONTRACTS+"/307";
        call(post(finish(307)),token,INITIAL,200);
        call(post(path+BACK),token,decide(1),200);
        jdbc.execute("set local time zone 'Pacific/Honolulu'");
        call(post(finish(307)),token,Map.of("version",2),200);
        call(post(path+BACK),token,decide(3),200);
        var page=call(get(events(307)),accessToken(106),null,200);
        assertThat(page.required("items").findValuesAsString("action")).containsExactly("RETURN_TO_DRAFT","FINALIZE","RETURN_TO_DRAFT","FINALIZE","CREATE");
        assertThat(page.toString()).doesNotContain("RECORD_REASON","ContractReturnReason","SNAPSHOT_GAP");
        assertThat(page.required("items").get(0).required("reason").asString()).isEqualTo("Sai thời hạn");
        assertThat(page.required("items").get(2).required("reason").asString()).isEqualTo("Sai thời hạn");
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void eventHistoryKeepsActivationReasonAfterVersionAndActorAccountChange() throws Exception {
        call(post(activate(801)),accessToken(106),activation(1),200);
        jdbc.update("update contracts set updated_by_id=106,version=version+1 where id=801");
        jdbc.update("update user_accounts set username='renamed106',status='LOCKED' where id=106");
        var owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        var event=call(get(events(801)),owner,null,200).required("items").get(0);
        assertThat(event.required("action").asString()).isEqualTo("ACTIVATE");
        assertThat(event.required("reason").asString()).isEqualTo("Verified eligibility");
        assertThat(event.required("actor").asString()).isEqualTo("member106");
        assertThat(event.required("warnings").size()).isZero();
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void eventHistoryRejectsDuplicateAndWronglyBoundSidecarReasons() throws Exception {
        call(post(activate(801)),accessToken(106),activation(1),200);
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason,after_data)
                select entity_type,entity_id,action,actor_id,actor_username,occurred_at,'Do not expose duplicate',after_data
                from audit_logs where entity_type='ContractActivationReason'
                """);
        var event=call(get(events(801)),accessToken(106),null,200).required("items").get(0);
        assertThat(event.required("reason").isNull()).isTrue();
        assertThat(event.required("warnings").toString()).contains("INVALID_REASON");
        assertThat(event.toString()).doesNotContain("Do not expose duplicate","Verified eligibility");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql","/api-contract-history.sql"})
    void eventHistoryLegacyMissingOrMalformedEvidenceIsObservedWithoutFabrication() throws Exception {
        String reader=accessToken(106);
        var empty=call(get(events(900)),reader,null,200);
        assertThat(empty.required("items").size()).isZero();
        assertThat(empty.required("warnings").toString()).contains("MISSING_ORIGIN");
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_username,occurred_at,after_data)
                values('Contract',900,'ACTIVATE','legacy-actor',timestamp '2020-01-01','{"start_date":"bad-date","employee_id":104}'::jsonb)
                """);
        var page=call(get(events(900)),reader,null,200);
        var event=page.required("items").get(0);
        assertThat(event.required("before").isNull() && event.required("after").isNull()).isTrue();
        assertThat(event.required("reason").isNull()).isTrue();
        assertThat(event.required("warnings").toString()).contains("ACTOR_UNAVAILABLE","MISSING_REASON","SNAPSHOT_UNAVAILABLE");
        assertThat(page.toString()).doesNotContain("bad-date","employee_id");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql","/api-contract-history.sql"})
    void eventHistoryBindsReasonsToAuditIdAndRejectsMismatchedActorEvidence() throws Exception {
        long event=jdbc.queryForObject("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,before_data,after_data)
                select 'Contract',900,'RETURN_TO_DRAFT',106,'member106',now(),
                    to_jsonb(c)||'{"status":"PENDING_EFFECTIVE"}'::jsonb,to_jsonb(c) from contracts c where id=900 returning id
                """,Long.class);
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason)
                select 'ContractReturnReason',id+1000000,'RECORD_REASON',actor_id,actor_username,occurred_at,'Wrong parent'
                from audit_logs where id=?
                """,event);
        var page=call(get(events(900)),accessToken(106),null,200);
        assertThat(page.required("items").get(0).required("reason").isNull()).isTrue();
        assertThat(page.toString()).contains("MISSING_REASON").doesNotContain("Wrong parent");
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason)
                select 'ContractReturnReason',id,'RECORD_REASON',105,actor_username,occurred_at,'Wrong actor'
                from audit_logs where id=?
                """,event);
        page=call(get(events(900)),accessToken(106),null,200);
        assertThat(page.required("items").get(0).required("reason").isNull()).isTrue();
        assertThat(page.toString()).contains("INVALID_REASON").doesNotContain("Wrong actor");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql","/api-contract-history.sql"})
    void eventHistoryDoesNotWrapLegacyJsonIdentifiersOrActivationVersions() throws Exception {
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,after_data)
                select 'Contract',900,'CREATE',106,'member106',now(),to_jsonb(c)||
                    '{"employee_id":18446744073709551719,"contract_code":"DO_NOT_EXPOSE"}'::jsonb
                from contracts c where id=900
                """);
        var page=call(get(events(900)),accessToken(106),null,200);
        assertThat(page.required("items").get(0).required("after").isNull()).isTrue();
        assertThat(page.toString()).contains("SNAPSHOT_UNAVAILABLE").doesNotContain("DO_NOT_EXPOSE");
        long event=jdbc.queryForObject("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,before_data,after_data)
                select 'Contract',900,'ACTIVATE',106,'member106',now(),
                    to_jsonb(c)||'{"status":"PENDING_EFFECTIVE"}'::jsonb,to_jsonb(c)||'{"status":"ACTIVE"}'::jsonb
                from contracts c where id=900 returning id
                """,Long.class);
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason,after_data)
                select 'ContractActivationReason',id,'RECORD_REASON',actor_id,actor_username,occurred_at,'WRAPPED_VERSION',
                    jsonb_build_object('version',18446744073709551617::numeric,'effectiveFrom',after_data->>'start_date')
                from audit_logs where id=?
                """,event);
        page=call(get(events(900)),accessToken(106),null,200);
        assertThat(page.required("items").get(0).required("reason").isNull()).isTrue();
        assertThat(page.toString()).contains("INVALID_REASON").doesNotContain("WRAPPED_VERSION");
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void eventHistoryFlagsClockAndSnapshotGapsAndWithholdsDocumentDetails() throws Exception {
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,before_data,after_data)
                select 'Contract',202,'UPDATE_DRAFT',106,'recorded-name',timestamp '2020-01-01','{}',to_jsonb(c)
                from contracts c where id=202
                """);
        var event=call(get(events(202)),accessToken(106),null,200).required("items").get(0);
        assertThat(event.required("warnings").toString()).contains("CLOCK_ORDER","SNAPSHOT_GAP","INVALID_TRANSITION");
        jdbc.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,after_data)
                values('Contract',202,'UPLOAD_FILE',106,'recorded-name',now(),' {"asset_id":999,"document_id":123}')
                """);
        event=call(get(events(202)),accessToken(106),null,200).required("items").get(0);
        assertThat(event.required("action").asString()).isEqualTo("UPLOAD_FILE");
        assertThat(event.required("before").isNull() && event.required("after").isNull()).isTrue();
        assertThat(event.toString()).doesNotContain("asset_id","document_id");
    }

    private LocalDate draftDay() {
        return jdbc.queryForObject("select current_date", LocalDate.class);
    }

    private static String activate(long id) { return CONTRACTS+"/"+id+"/activate"; }
    private static Map<String,Object> activation(int version) {
        return Map.of("version",version,"reason","  Verified eligibility  ","confirmed",true);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateUsesIndependentPermissionWithoutHeadAndPreservesTermsAndAudit() throws Exception {
        var actor=accessToken(106);
        var preview=call(get(CONTRACTS+"/802"),actor,null,200).required("activation");
        assertThat(preview.hasNonNull("version")).isTrue();
        assertThat(preview.required("version").asLong()).isEqualTo(1);
        assertThat(preview.required("overdueDays").asLong()).isZero();
        var result=call(post(activate(802)),actor,activation(1),200);
        assertThat(result.required("version").asLong()).isEqualTo(2);
        assertThat(result.required("status").asString()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("""
                select status='ACTIVE' and version=2 and contract_code='ACT-802' and employee_id=111
                  and start_date=current_date and end_date=current_date+4 and signed_date=current_date-9
                  and finalized_by_id=106 and finalized_at<now()-interval '5 days'
                  and termination_date is null and effective_period=daterange(current_date,current_date+4,'[]')
                from contracts where id=802
                """,Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=802 order by id",String.class))
                .containsExactly("CREATE","FINALIZE","ACTIVATE");
        assertThat(jdbc.queryForObject("""
                select count(*)=1 and bool_and(a.actor_id=106 and a.actor_username='member106'
                  and a.before_data->>'status'='PENDING_EFFECTIVE' and a.after_data->>'status'='ACTIVE'
                  and a.occurred_at>=current_date and r.reason='Verified eligibility'
                  and r.after_data->>'version'='2')
                from audit_logs a join audit_logs r on r.entity_type='ContractActivationReason' and r.entity_id=a.id
                where a.entity_type='Contract' and a.entity_id=802 and a.action='ACTIVATE'
                """,Boolean.class)).isTrue();
        call(post(activate(802)),actor,activation(1),409);
        assertThat(call(get(CONTRACTS+"/802"),actor,null,200).has("activation")).isFalse();
        call(post(activate(810)),actor,activation(1),200);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateLateRequiresContinuousStatusAndAssignmentHistory() throws Exception {
        var actor=accessToken(106);
        assertThat(call(get(CONTRACTS+"/801"),actor,null,200).required("activation").required("overdueDays").asLong()).isEqualTo(3);
        jdbc.update("update employee_status_periods set effective_to=current_date-1 where employee_id=108");
        assertThat(call(get(CONTRACTS+"/801"),actor,null,200).required("activation").hasNonNull("version")).isFalse();
        call(post(activate(801)),actor,activation(1),409);
        jdbc.update("update employee_status_periods set effective_to=null where employee_id=108");
        jdbc.update("update employee_assignments set effective_to=current_date-1 where employee_id=108");
        call(post(activate(801)),actor,activation(1),409);
        jdbc.update("update employee_assignments set effective_to=null where employee_id=108");
        call(post(activate(801)),actor,activation(1),200);
        assertThat(jdbc.queryForObject("select start_date=current_date-3 and version=2 from contracts where id=801",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateRejectsFutureFullyElapsedAndMissingOrMismatchedEmploymentEvidence() throws Exception {
        var actor=accessToken(106);
        for (int id:new int[]{803,804}) call(post(activate(id)),actor,activation(1),409);
        jdbc.update("delete from employee_status_periods where employee_id=111");
        call(post(activate(802)),actor,activation(1),409);
        jdbc.update("update employees set status='PENDING_ONBOARDING',actual_join_date=null where id=109");
        call(post(activate(810)),actor,activation(1),409);
        jdbc.update("update employees set status='TEMPORARILY_INACTIVE' where id=110");
        call(post(activate(811)),actor,activation(1),409);
        jdbc.update("update employees set status='RESIGNED',termination_date=current_date-1 where id=102");
        call(post(activate(813)),actor,activation(1),409);
        call(post(activate(805)),actor,activation(1),200);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateEnforcesOwnOrganizationGrantsSelfAndProtectionAtBothDates() throws Exception {
        var actor=accessToken(106);
        call(post(activate(802)),null,activation(1),401);
        call(post(activate(802)),accessToken(102),activation(1),403);
        for (int id:new int[]{806,807,808}) call(post(activate(id)),actor,activation(1),404);
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(post(activate(808)),actor,activation(1),404);
        var owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        call(post(activate(807)),owner,activation(1),200);
        jdbc.update("update roles set default_scope='SELF' where id=802");entityManager.clear();
        call(post(activate(802)),actor,activation(1),403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=802");
        jdbc.update("update account_roles set valid_to=now()-interval '1 hour' where account_id=106 and role_id=802");entityManager.clear();
        call(post(activate(802)),actor,activation(1),403);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateAcceptsLevelGrantAndNeverNeedsFinalizeOrHrRole() throws Exception {
        jdbc.update("insert into management_level_permissions(management_level,permission_id,scope) select 'CEO',id,'ORGANIZATION' from permissions where code in ('contract.activate','contract.view') on conflict do nothing");
        entityManager.clear();
        call(post(activate(802)),accessToken(104),activation(1),200);
        assertThat(jdbc.queryForObject("select count(*) from account_roles a join roles r on r.id=a.role_id where a.account_id=104 and r.code='HR_MANAGER'",Long.class)).isZero();
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateRejectsForgedDatesFieldsConfirmationReasonAndVersion() throws Exception {
        var actor=accessToken(106);
        for (String key:new String[]{"version","reason","confirmed"}) {
            var body=new java.util.HashMap<>(activation(1));body.remove(key);
            call(post(activate(802)),actor,body,400);
        }
        for (var entry:Map.<String,Object>of("status","ACTIVE","actor",106,"effectiveDate",draftDay(),"confirmed",false,"reason","  ").entrySet()) {
            var body=new java.util.HashMap<>(activation(1));body.put(entry.getKey(),entry.getValue());
            call(post(activate(802)),actor,body,400);
        }
        call(post(activate(802)),actor,activation(2),409);
        assertThat(jdbc.queryForObject("select version from contracts where id=802",Long.class)).isEqualTo(1);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateDoesNotAlterPersonalEvidenceEmployeeOrAccount() throws Exception {
        var actor=accessToken(106);var self=accessToken(108);
        var before=call(get(MINE+"/801"),self,null,200);
        call(post(activate(801)),actor,activation(1),200);
        var after=call(get(MINE+"/801"),self,null,200);
        assertThat(after.required("status").asString()).isEqualTo("ACTIVE");
        assertThat(after.required("startDate")).isEqualTo(before.required("startDate"));
        assertThat(after.propertyNames()).doesNotContain("activation","reason","actor","version");
        assertThat(jdbc.queryForObject("select e.status='ACTIVE' and u.status='ACTIVE' and e.actual_join_date=current_date-10 from employees e join user_accounts u on u.employee_id=e.id where e.id=108",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contract-activation.sql","/api-contract-payroll.sql"})
    void activateBlocksFrozenPayrollAndPreservesTheRealOpenDayResolver() throws Exception {
        var actor=accessToken(106);
        var before=payrollContracts.resolve(602,108);
        assertThat(before.getFirst().result().name()).isEqualTo("PENDING_EFFECTIVE");
        // Locked period 601 intersects the original range of the late contract.
        call(post(activate(801)),actor,activation(1),409);
        assertThat(payrollContracts.resolve(602,108)).isEqualTo(before);
        var openBefore=payrollContracts.resolve(602,111);
        call(post(activate(802)),actor,activation(1),200);
        assertThat(payrollContracts.resolve(602,111).getFirst().result().name()).isEqualTo("COVERED");
        assertThat(openBefore.getFirst().result().name()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(jdbc.queryForObject("select status='INPUT_LOCKED' and input_snapshot_id=601 from payroll_periods where id=601",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminateConfirmsActualLastDayWithoutApplyingOrReconcilingResignation() throws Exception {
        var head = accessToken(105);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        jdbc.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                values (504,'TERM-LWD','RESIGNATION',103,103,'Test LWD')
                """);
        jdbc.update("""
                insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
                values (504,103,current_date,current_date)
                """);
        jdbc.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),
                    effective_date=current_date+1 where id=504
                """);
        var path = "/api/resignation-requests/504/exceptions";
        assertThat(call(get(path),owner,null,200).required("contractResolved").asBoolean()).isFalse();
        assertThat(call(get(CONTRACTS+"/202"),head,null,200).required("termination")
                .required("approvedLastDay").asBoolean()).isTrue();
        call(post(terminate(202)),head,termination(1,draftDay()),200);
        assertThat(call(get(path),owner,null,200).required("contractResolved").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("""
                select w.status='APPROVED' and r.approved_last_working_date=current_date
                    and r.reconciliation_completed_at is null and r.contract_basis_confirmed_by_id is null
                    and not exists(select from workflow_applications where request_id=w.id)
                    and e.status='ACTIVE' and u.status='ACTIVE'
                from workflow_requests w join resignation_requests r on r.request_id=w.id
                join employees e on e.id=w.target_employee_id join user_accounts u on u.employee_id=e.id
                where w.id=504
                """,Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activatePreservesPredecessorAndRejectsCompetingSuccessors() throws Exception {
        var actor=accessToken(106);
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,updated_by_id,previous_contract_id)
                values(817,'COMPETING',116,'FIXED_TERM',current_date+10,current_date+12,106,816)
                """);
        call(post(activate(815)),actor,activation(1),409);
        jdbc.update("delete from contracts where id=817");
        call(post(activate(815)),actor,activation(1),200);
        assertThat(jdbc.queryForObject("select status='ACTIVE' and version=1 and end_date=current_date-1 from contracts where id=816",Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select previous_contract_id=816 and start_date=current_date from contracts where id=815",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contract-activation.sql","/api-contract-payroll.sql"})
    void activateBlocksReopenedPayrollWithoutClearingItsLockHistory() throws Exception {
        var actor=accessToken(106);
        jdbc.update("update payroll_periods set status='OPEN',input_snapshot_id=null where id=601");
        call(post(activate(801)),actor,activation(1),409);
        assertThat(jdbc.queryForObject("select version from contracts where id=801",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status='OPEN' and first_input_locked_at is not null from payroll_periods where id=601",Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateRequiresItsOwnViewGrantAndConfirmedResignationEvidence() throws Exception {
        var actor=accessToken(106);
        jdbc.update("update roles set default_scope='SELF' where id=801");entityManager.clear();
        call(post(activate(802)),actor,activation(1),403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=801");entityManager.clear();
        jdbc.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                values(804,'ACT-LWD','RESIGNATION',111,111,'Unproven approval')
                """);
        jdbc.update("""
                insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
                values(804,111,current_date+4,current_date+4)
                """);
        jdbc.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),
                    effective_date=current_date+5 where id=804
                """);
        call(post(activate(802)),actor,activation(1),409);
    }

    @Test
    @Transactional
    @Sql("/api-contract-activation.sql")
    void activateAcceptsProvenTemporarilyInactiveWithoutChangingItsStatus() throws Exception {
        var owner=accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        jdbc.update("""
                insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
                select 105,r.id,now()-interval '1 day',a.id,'HR fixture' from roles r cross join user_accounts a
                where r.code='HR_SPECIALIST' and a.username='apiowner'
                """);
        jdbc.update("""
                insert into role_permissions(role_id,permission_id) select 802,id from permissions
                where code in ('employee.view','lifecycle.view','temporary_inactive.decide_hr') on conflict do nothing
                """);
        var day=draftDay();
        var draft=call(post("/api/temporary-inactive-requests"),owner,
                Map.of("employeeId",111,"startDate",day,"endDate",day.plusDays(2),"reason","Verified leave"),201);
        var path="/api/temporary-inactive-requests/"+draft.required("id").asLong();
        var submitted=call(post(path+"/submit"),owner,
                Map.of("version",draft.required("version").asLong(),"reason","Submit","confirmed",true),200);
        var head=accessToken(105);
        var actions=call(get(path+"/actions").param("version",submitted.required("version").asString()),head,null,200);
        var approved=call(post(path+"/approve"),head,Map.of("version",submitted.required("version").asLong(),
                "taskId",actions.required("taskId").asLong(),"taskVersion",actions.required("taskVersion").asLong(),
                "reason","HR approved","confirmed",true),200);
        call(post(path+"/apply"),owner,Map.of("version",approved.required("version").asLong(),"reason","Apply today","confirmed",true),200);
        call(post(activate(802)),accessToken(106),activation(1),200);
        assertThat(jdbc.queryForObject("select status from employees where id=111",String.class)).isEqualTo("TEMPORARILY_INACTIVE");
        assertThat(jdbc.queryForObject("select count(*) from employee_status_periods where employee_id=111 and status='TEMPORARILY_INACTIVE'",Long.class)).isOne();
    }

    private static String terminate(long id) {
        return CONTRACTS + "/" + id + "/terminate";
    }

    private Map<String,Object> termination(int version, LocalDate day) {
        return Map.of("version",version, "terminationDate",day, "confirmed",true, "reason","  Thỏa thuận riêng  ");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminatePreservesOriginalTermsAndPrivateEvidenceAndAllowsRenewalFromActualEnd() throws Exception {
        var head = accessToken(105);
        var self = accessToken(103);
        var day = draftDay();
        var preview = call(get(CONTRACTS + "/202"), head, null, 200).required("termination");
        assertThat(preview.required("businessDate").asString()).isEqualTo(day.toString());
        assertThat(preview.required("version").asLong()).isEqualTo(1);
        call(post(terminate(202)), head, termination(1,day), 200);
        call(post(terminate(202)), head, termination(1,day), 409);
        var detail = call(get(CONTRACTS + "/202"), head, null, 200);
        assertThat(detail.has("termination")).isFalse();
        var personal = call(get(MINE + "/202"),self,null,200);
        assertThat(personal.required("status").asString()).isEqualTo("TERMINATED");
        assertThat(personal.required("terminationDate").asString()).isEqualTo(day.toString());
        assertThat(personal.required("endDate").asString()).isEqualTo(day.plusDays(30).toString());
        assertThat(personal.propertyNames()).doesNotContain("terminationReason","reason","terminatedBy","terminatedAt","termination");
        assertThat(jdbc.queryForObject("""
                select count(*) from contracts c join audit_logs a on a.entity_type='Contract' and a.entity_id=c.id
                where c.id=202 and c.version=2 and c.terminated_by_id=105 and c.terminated_at is not null
                  and c.contract_code='DAY-30' and c.start_date=current_date-5 and c.signed_date=current_date-6
                  and c.end_date=current_date+30 and c.termination_date=current_date
                  and c.effective_period=daterange(current_date-5,current_date,'[]')
                  and a.actor_id=105 and a.action='TERMINATE' and a.reason='Thỏa thuận riêng'
                  and a.before_data->>'status'='ACTIVE' and a.after_data->>'status'='TERMINATED'
                """,Long.class)).isOne();
        var author = accessToken(106);
        assertThat(call(get(CONTRACTS + "/202"),author,null,200).required("renewal")
                .required("suggestedStart").asString()).isEqualTo(day.plusDays(1).toString());
        call(post(renewals(202)),author,renewal("AFTER-END",1,2),201);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminateRequiresExplicitDateBasisConfirmationVersionAndActiveHistory() throws Exception {
        var head = accessToken(105);
        var day = draftDay();
        for (String key : new String[]{"confirmed","terminationDate","version","reason"}) {
            var missing = new java.util.HashMap<>(termination(1,day));
            missing.remove(key);
            call(post(terminate(202)),head,missing,400);
        }
        for (var field : Map.<String,Object>of("reason","  ","confirmed",false,"status","TERMINATED",
                "actor",105,"effectivePeriod","[]","terminationDate","invalid").entrySet()) {
            var bad = new java.util.HashMap<>(termination(1,day));
            bad.put(field.getKey(),field.getValue());
            call(post(terminate(202)),head,bad,400);
        }
        for (int offset : new int[]{-1,1}) call(post(terminate(202)),head,termination(1,day.plusDays(offset)),400);
        call(post(terminate(202)),head,termination(2,day),409);
        for (int id : new int[]{208,209,210,211,212,701,702}) {
            assertThat(call(get(CONTRACTS+"/"+id),head,null,200).has("termination")).isFalse();
            call(post(terminate(id)),head,termination(1,day),409);
        }
        assertThat(jdbc.queryForObject("select version from contracts where id=202",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=202 and action='TERMINATE'",Long.class)).isZero();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminateChecksSeparateGrantBoundAppointmentAndProtectedDates() throws Exception {
        var head = accessToken(105);
        var body = termination(1,draftDay());
        for (int id : new int[]{102,106}) call(post(terminate(202)),accessToken(id),body,403);
        for (int id : new int[]{204,205}) call(post(terminate(id)),head,body,404);
        jdbc.update("update employee_assignments set effective_to=current_date where employee_id=104");
        entityManager.clear();
        call(post(terminate(204)),head,body,404);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        call(post(terminate(204)),owner,body,200);
        jdbc.update("update roles set default_scope='SELF' where id=213");
        entityManager.clear();
        call(post(terminate(202)),head,body,403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=213");
        jdbc.update("update account_roles set valid_to=now()-interval '1 hour' where account_id=105 and role_id=213");
        entityManager.clear();
        call(post(terminate(202)),head,body,403);
        jdbc.update("update account_roles set valid_to=now()+interval '1 hour' where account_id=105 and role_id=213");
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(post(terminate(202)),head,body,403);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminateOnLastDayRequiresSeparateBasisAndDoesNotInferResignation() throws Exception {
        var head = accessToken(105);
        var body = termination(1,draftDay());
        call(post(terminate(203)),head,body,409);
        call(post(terminate(201)),head,body,200);
        call(post(terminate(207)),head,body,200);
        assertThat(jdbc.queryForObject("""
                select count(*) from contracts where id in (201,207) and termination_date=current_date
                and (end_date=current_date or end_date is null) and status='TERMINATED'
                """,Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=501",String.class)).isEqualTo("APPROVED");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql"})
    void terminateKeepsSuccessorDatesAndRejectsCompetingBranches() throws Exception {
        var head = accessToken(105);
        var body = termination(1,draftDay());
        var author = accessToken(106);
        var child = call(post(renewals(202)),author,renewal("PRESERVE",31,1),201).required("id").asLong();
        assertThat(call(get(CONTRACTS+"/202"),head,null,200).required("termination")
                .required("gapDays").asLong()).isEqualTo(30);
        call(post(terminate(202)),head,body,200);
        assertThat(jdbc.queryForObject("""
                select previous_contract_id=202 and start_date=current_date+31 and status='DRAFT' and version=0
                from contracts where id=?
                """,Boolean.class,child)).isTrue();
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values('A1',101,'INDEFINITE_TERM',current_date+12,201,106),
                      ('A2',101,'INDEFINITE_TERM',current_date+15,201,106)
                """);
        call(post(terminate(201)),head,body,409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql", "/api-contract-payroll.sql"})
    void terminateResolvesInclusiveLastDayAndGuardsFrozenPayrollAndCompensation() throws Exception {
        var head = accessToken(105);
        var locked = payrollContracts.resolve(601,108);
        var body = termination(1,draftDay());
        call(post(terminate(202)),head,body,409);
        call(post(finish(301)),head,INITIAL,200);
        var covered = payrollContracts.resolve(602,108);
        assertThat(covered.get(1).result().name()).isEqualTo("COVERED");
        jdbc.update("""
                insert into compensation_assignments(employee_id,component_code,contract_id,rate,effective_from,
                    effective_to,decision_asset_id,decided_by_id,decided_at)
                values(108,'BASE_SALARY',301,123000,current_date,current_date+2,601,106,now())
                """);
        call(post(terminate(301)),head,termination(1,draftDay()),409);
        assertThat(payrollContracts.resolve(602,108)).isEqualTo(covered);
        assertThat(jdbc.queryForObject("select effective_to=current_date+2 from compensation_assignments where contract_id=301",Boolean.class)).isTrue();
        assertThat(payrollContracts.resolve(601,108)).isEqualTo(locked);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-termination.sql", "/api-contract-payroll.sql"})
    void terminateOnStartDayPreservesRetainedPayAndRemovesLaterCoverage() throws Exception {
        var head = accessToken(105);
        call(post(finish(301)),head,INITIAL,200);
        jdbc.update("""
                insert into compensation_assignments(employee_id,component_code,contract_id,rate,effective_from,
                    effective_to,decision_asset_id,decided_by_id,decided_at)
                values(108,'BASE_SALARY',301,123000,current_date,current_date+1,601,106,now())
                """);
        var locked = payrollContracts.resolve(601,108);
        assertThat(payrollContracts.resolve(602,108).get(1).result().name()).isEqualTo("COVERED");
        call(post(terminate(301)),head,termination(1,draftDay()),200);
        var after = payrollContracts.resolve(602,108);
        assertThat(after.getFirst().result().name()).isEqualTo("COVERED");
        assertThat(after.getFirst().contract().terminationDate()).isEqualTo(draftDay());
        assertThat(after.get(1).result().name()).isEqualTo("MISSING_PRIMARY_CONTRACT");
        assertThat(payrollContracts.resolve(601,108)).isEqualTo(locked);
        assertThat(jdbc.queryForObject("select count(*) from compensation_assignments where contract_id=301",Long.class)).isOne();
    }

    private static final String BACK = "/return-to-draft";
    private static final String CANCEL = "/cancel";

    private Map<String,Object> decide(long version) {
        return Map.of("version", version, "reason", "  Sai thời hạn  ", "confirmed", true);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void cancelRequiresExplicitDecisionAndDoesNotReuseCodeOrRequireEmployment() throws Exception {
        var specialist = accessToken(106);
        var path = CONTRACTS + "/310";
        var detail = call(get(path), specialist, null, 200);
        assertThat(detail.required("actions").required("cancelVersion").asLong()).isZero();
        for (var body : new Object[]{INITIAL, Map.of("version",0,"confirmed",true),
                Map.of("reason","ok","confirmed",true), Map.of("version",0,"reason"," ","confirmed",true),
                Map.of("version",0,"reason","x".repeat(2001),"confirmed",true),
                Map.of("version",0,"reason","ok","confirmed",false),
                Map.of("version",0,"reason","ok","confirmed",true,"status","ACTIVE")}) {
            call(post(path + CANCEL), specialist, body, 400);
        }
        call(post(path + CANCEL), specialist, decide(1), 409);
        call(post(path + CANCEL), specialist, decide(0), 200);
        call(post(path + CANCEL), specialist, decide(1), 409);
        call(post(CONTRACTS + "/311" + CANCEL), specialist, decide(0), 200);
        call(patch(path), specialist, Map.of("version",1,"code","NEW"), 409);
        call(post(finish(310)), accessToken(105), Map.of("version",1), 409);
        assertThat(jdbc.queryForObject("""
                select status='CANCELLED' and cancelled_at is not null and cancelled_by_id=106 and version=1
                and cancellation_reason='Sai thời hạn' and finalized_at is null and effective_period is null
                from contracts where id=310
                """, Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select status from employees where id=114", String.class)).isEqualTo("RESIGNED");
        call(post(renewals(210)), specialist, renewal("FIN-310", 2,2), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void restrictDecisionsByScopeAppointmentCurrentAndHistoricalProtection() throws Exception {
        var head = accessToken(105);
        var author = accessToken(106);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        for (var op : new String[]{BACK,CANCEL}) {
            var path = CONTRACTS + "/208" + op;
            call(post(path), accessToken(102), decide(0), 403);
            call(post(path), author, decide(0), 403);
            for (int id : new int[]{319,320}) call(post(CONTRACTS + "/" + id + op), head, decide(0), 404);
        }
        call(post(CONTRACTS + "/319" + CANCEL), owner, decide(0), 200);
        jdbc.update("update employee_assignments set effective_to=current_date where employee_id=104");
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,updated_by_id)
                values(390,'PAST-CEO',104,'INDEFINITE_TERM',current_date-5,106)
                """);
        entityManager.clear();
        call(post(CONTRACTS + "/390" + CANCEL), head, decide(0), 404);
        jdbc.update("update roles set default_scope='SELF' where id=211");
        entityManager.clear();
        call(post(CONTRACTS + "/208" + BACK), head, decide(0), 403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=211");
        jdbc.update("update account_roles set valid_to=now()-interval '1 hour' where account_id=105 and role_id=212");
        entityManager.clear();
        call(post(CONTRACTS + "/208" + CANCEL), head, decide(0), 403);
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(post(CONTRACTS + "/208" + BACK), head, decide(0), 403);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void rejectEffectiveClosedMissingOrContradictoryHistoryAndDependentSuccessors() throws Exception {
        var head = accessToken(105);
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id)
                values (380,'DUE',108,'INDEFINITE_TERM',current_date,current_date,106)
                """);
        jdbc.update("""
                update contracts set status='PENDING_EFFECTIVE',finalized_at=now(),finalized_by_id=105 where id=380
                """);
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id)
                values(381,'OVERDUE',102,'INDEFINITE_TERM',current_date-1,current_date-2,106)
                """);
        jdbc.update("update contracts set status='PENDING_EFFECTIVE',finalized_at=now(),finalized_by_id=105 where id=381");
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values ('DEPENDENT',101,'INDEFINITE_TERM',current_date+12,208,106)
                """);
        for (int id : new int[]{201,208,210,211,212,380,381}) {
            for (String op : new String[]{BACK,CANCEL}) call(post(CONTRACTS + "/" + id + op), head, decide(0), 409);
        }
        call(post(CONTRACTS + "/301" + BACK), head, decide(0), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void cancelPendingHidesSelfWithoutDiscardingEvidenceOrReconcilingResignation() throws Exception {
        var head = accessToken(105);
        var path = CONTRACTS + "/307";
        call(post(finish(307)), head, INITIAL, 200);
        call(get(MINE + "/307"), accessToken(103), null, 200);
        call(post(path + CANCEL), accessToken(106), decide(1), 403);
        call(post(path + CANCEL), head, decide(1), 200);
        assertThat(call(get(path),head,null,200).required("status").asString()).isEqualTo("CANCELLED");
        call(get(MINE + "/307"), accessToken(103), null, 404);
        assertThat(jdbc.queryForObject("""
                select finalized_at is not null and finalized_by_id=105 and cancelled_by_id=105
                and effective_period is null and version=2 from contracts where id=307
                """,Boolean.class)).isTrue();
        call(post(CONTRACTS + "/313" + CANCEL), accessToken(106), decide(0), 200);
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=501",String.class)).isEqualTo("APPROVED");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void replaceOnlyTerminalVerifiedCancelledSuccessors() throws Exception {
        var author = accessToken(106);
        var first = call(post(renewals(210)),author,renewal("FIRST-CANCEL",1,2),201).required("id").asLong();
        call(post(CONTRACTS + "/" + first + CANCEL),author,decide(0),200);
        call(post(renewals(first)),author,renewal("VOID-SOURCE",3,1),409);
        var next = call(post(renewals(210)),author,renewal("SECOND-CANCEL",2,2),201).required("id").asLong();
        call(post(CONTRACTS + "/" + next + CANCEL),author,decide(0),200);
        assertThat(call(get(CONTRACTS + "/210"),author,null,200).has("renewal")).isTrue();
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values ('DEPENDENT',109,'INDEFINITE_TERM',current_date+12,?,106)
                """,first);
        call(post(renewals(210)),author,renewal("UNSAFE",1,2),409);
        assertThat(jdbc.queryForObject("""
                select count(*) from contracts where previous_contract_id=210 and status='CANCELLED'
                """, Long.class)).isEqualTo(2);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void returnEditAndFinalizeAgainKeepsIdentityAndEveryEvent() throws Exception {
        var head = accessToken(105);
        var author = accessToken(106);
        var self = accessToken(103);
        var path = CONTRACTS + "/307";
        var originalZone = jdbc.queryForObject("show time zone", String.class);
        jdbc.execute("set local time zone 'Pacific/Honolulu'");
        assertThat(jdbc.queryForObject("""
                select a.after_data->>'created_at' <> to_jsonb(c)->>'created_at'
                  and (a.after_data->>'created_at')::timestamptz=c.created_at
                from contracts c join audit_logs a on a.entity_id=c.id and a.entity_type='Contract'
                where c.id=307 and a.action='CREATE'
                """, Boolean.class)).isTrue();
        call(post(finish(307)), head, INITIAL, 200);
        jdbc.queryForObject("select set_config('TimeZone', ?, true)", String.class, originalZone);
        call(get(MINE + "/307"), self, null, 200);
        call(post(path + BACK), head, INITIAL, 400);
        call(post(path + BACK), head, decide(0), 409);
        call(post(path + BACK), head, decide(1), 200);
        call(get(MINE + "/307"), self, null, 404);
        var returned = call(get(path),author,null,200);
        assertThat(returned.required("actions").required("codeLocked").asBoolean()).isTrue();
        assertThat(returned.required("draftVersion").asLong()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select status='DRAFT' and finalized_at is null and finalized_by_id is null
                and effective_period is null from contracts where id=307
                """, Boolean.class)).isTrue();
        call(post(path + CANCEL),author,decide(2),403);
        call(patch(path),author,Map.of("version",2,"code","NO"),409);
        for (var key : new String[]{"previousContractId","employeeId","finalizedAt","status"}) {
            call(patch(path),author,Map.of("version",2,key,201),400);
        }
        call(patch(path),author,Map.of("version",2,"startDate",draftDay().plusDays(30)),200);
        call(post(finish(307)),head,Map.of("version",3),409);
        call(patch(path),author,Map.of("version",3,"startDate",draftDay().plusDays(32),
                "endDate",draftDay().plusDays(44),"type","PROBATION","signedDate",draftDay()),200);
        call(post(finish(307)),head,Map.of("version",4),200);
        call(get(MINE + "/307"),self,null,200);
        call(post(path + BACK),head,decide(5),200);
        call(post(path + CANCEL),head,decide(6),200);
        assertThat(jdbc.queryForList("""
                select action from audit_logs where entity_type='Contract' and entity_id=307 order by id
                """,String.class)).containsExactly("CREATE","FINALIZE","RETURN_TO_DRAFT","UPDATE_DRAFT",
                "UPDATE_DRAFT","FINALIZE","RETURN_TO_DRAFT","CANCEL");
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_logs a join audit_logs r on r.entity_type='ContractReturnReason' and r.entity_id=a.id
                where a.entity_type='Contract' and a.action='RETURN_TO_DRAFT' and a.entity_id=307 and a.actor_id=105
                  and a.before_data->>'status'='PENDING_EFFECTIVE' and a.after_data->>'status'='DRAFT'
                  and r.actor_id=a.actor_id and r.reason='Sai thời hạn' and r.action='RECORD_REASON'
                """,Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select contract_code='FIN-307' and employee_id=103 and version=7 and status='CANCELLED'
                from contracts where id=307
                """,Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void returnedRenewalReservesTheSlotUntilCancelledEvenForOwner() throws Exception {
        var author = accessToken(106);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        var terms = renewal("KEPT", 1,2);
        terms.put("signedDate",draftDay());
        long id = call(post(renewals(210)),author,terms,201).required("id").asLong();
        call(post(finish(id)),owner,INITIAL,200);
        call(post(CONTRACTS + "/" + id + BACK),owner,decide(1),200);
        call(post(renewals(210)),author,renewal("COMPETING",2,2),409);
        call(patch(CONTRACTS + "/" + id),author,Map.of("version",2,"startDate",draftDay().minusDays(1)),400);
        call(post(CONTRACTS + "/" + id + CANCEL),owner,decide(2),200);
        call(post(renewals(210)),author,renewal("REPLACEMENT",2,2),201);
        assertThat(jdbc.queryForObject("select previous_contract_id from contracts where id=?",Long.class,id)).isEqualTo(210);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql"})
    void refinalizationChecksNewLastDayAndKeepsApprovedRequest() throws Exception {
        var head = accessToken(105);
        call(post(finish(307)),head,INITIAL,200);
        call(post(CONTRACTS + "/307" + BACK),head,decide(1),200);
        jdbc.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                values (503,'RETURN-LWD','RESIGNATION',103,103,'API fixture')
                """);
        jdbc.update("""
                insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
                values (503,103,current_date+40,current_date+40)
                """);
        jdbc.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),
                    effective_date=current_date+41 where id=503
                """);
        call(post(finish(307)),head,Map.of("version",2),409);
        call(post(CONTRACTS + "/307" + CANCEL),head,decide(2),200);
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=503",String.class)).isEqualTo("APPROVED");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql",
            "/api-contract-finalize.sql", "/api-contract-decisions.sql","/api-contract-payroll.sql"})
    void payrollResolverDropsPendingOnReturnAndCancelAndRechecksSnapshots() throws Exception {
        var head = accessToken(105);
        var locked = payrollContracts.resolve(601,108);
        var empty = payrollContracts.resolve(602,108);
        call(post(finish(302)),head,INITIAL,200);
        assertThat(payrollContracts.resolve(602,108).get(1).result().name()).isEqualTo("PENDING_EFFECTIVE");
        call(post(CONTRACTS + "/302" + BACK),head,decide(1),200);
        assertThat(payrollContracts.resolve(602,108)).isEqualTo(empty);
        call(post(finish(302)),head,Map.of("version",2),200);
        call(post(CONTRACTS + "/302" + CANCEL),head,decide(3),200);
        assertThat(payrollContracts.resolve(602,108)).isEqualTo(empty);
        call(post(finish(304)),head,INITIAL,200);
        call(post(CONTRACTS + "/304" + BACK),head,decide(1),200);
        call(post(finish(322)),head,INITIAL,200);
        jdbc.update("""
                insert into payroll_source_snapshots(id,period_id,version_no,policy_id,work_credit_policy_id,
                    overtime_basis_policy_id,prepared_by_id) values (602,602,1,601,601,601,106)
                """);
        for (var op : new String[]{BACK,CANCEL}) call(post(CONTRACTS + "/322" + op),head,decide(1),409);
        call(post(finish(304)),head,Map.of("version",2),409);
        call(post(CONTRACTS + "/304" + CANCEL),head,decide(2),409);
        call(patch(CONTRACTS + "/304"),accessToken(106),Map.of("version",2,"type","PROBATION"),409);
        assertThat(payrollContracts.resolve(601,108)).isEqualTo(locked);
    }

    private String finish(long id) {
        return CONTRACTS + "/" + id + "/finalize";
    }

    private static final Map<String, Integer> INITIAL = Map.of("version", 0);

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeChecksSignatureAgainstBusinessDateIndependentlyOfStart() throws Exception {
        var head = accessToken(105);
        jdbc.update("update contracts set signed_date=current_date+1 where id=307");
        var preview = call(get(CONTRACTS + "/307"), head, null, 200).required("finalization");
        assertThat(preview.hasNonNull("version")).isFalse();
        assertThat(preview.required("blocker").asString()).contains("Ngày ký");
        String audit = "select count(*) from audit_logs where entity_type='Contract' and entity_id=307";
        var count = jdbc.queryForObject(audit, Long.class);
        var rejected = call(post(finish(307)), head, Map.of("version",1), 400);
        assertThat(jdbc.queryForObject(audit, Long.class)).isEqualTo(count);
        assertThat(rejected.required("message").asString()).isEqualTo(preview.required("blocker").asString());
        assertThat(jdbc.queryForObject("""
                select signed_date=current_date+1 and status='DRAFT' and version=1 and finalized_at is null
                  and effective_period is null and not exists(select from audit_logs
                  where entity_type='Contract' and entity_id=307 and action='FINALIZE')
                from contracts where id=307
                """, Boolean.class)).isTrue();
        jdbc.update("update contracts set signed_date=current_date where id=303");
        for (int id : new int[]{303,304}) {
            var ready = call(get(CONTRACTS + "/" + id), head, null, 200).required("finalization");
            long expectedVersion=id==303?1:0;
            assertThat(ready.required("version").asLong()).isEqualTo(expectedVersion);
            assertThat(call(post(finish(id)), head, Map.of("version",expectedVersion), 200).required("status"))
                    .isEqualTo(ready.required("expectedStatus"));
        }
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeChecksBoundHeadAndCreatesOneImmutableEventWithoutChangingSelfProjection() throws Exception {
        var head = accessToken(105);
        var self = accessToken(103);
        call(get(MINE + "/307"), self, null, 404);
        var preview = call(get(CONTRACTS + "/301"), head, null, 200).required("finalization");
        assertThat(preview.required("expectedStatus").asString()).isEqualTo("ACTIVE");
        assertThat(preview.required("version").asLong()).isZero();
        var result = call(post(finish(301)), head, INITIAL, 200);
        assertThat(result.required("version").asLong()).isOne();
        assertThat(result.required("status").asString()).isEqualTo("ACTIVE");
        call(post(finish(301)), head, INITIAL, 409);
        call(patch(CONTRACTS + "/301"), accessToken(106), Map.of("version",1,"code","REWRITE"), 409);
        var detail = call(get(CONTRACTS + "/301"), head, null, 200);
        assertThat(detail.has("finalization") || detail.has("draftVersion")).isFalse();
        assertThat(detail.required("code").asString()).isEqualTo("FIN-301");
        call(post(finish(307)), head, INITIAL, 200);
        var personal = call(get(MINE + "/307"), self, null, 200);
        assertThat(personal.required("status").asString()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(personal.propertyNames()).containsOnly("code","type","status","startDate","endDate","signedDate",
                "terminationDate","expiringSoon");
        assertThat(jdbc.queryForObject("""
                select finalized_at is not null and finalized_by_id=105 and updated_by_id=105 and version=1
                  and signed_date=current_date-5 and effective_period=daterange(current_date,current_date+5,'[)')
                from contracts where id=301
                """,Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=301 order by id",
                String.class)).containsExactly("CREATE","FINALIZE");
        assertThat(jdbc.queryForObject("""
                select actor_id=105 and actor_username='member105' and occurred_at is not null
                  and before_data->>'status'='DRAFT' and after_data->>'status'='ACTIVE'
                  and after_data->>'finalized_by_id'='105' and after_data->>'finalized_at' is not null
                from audit_logs where entity_type='Contract' and entity_id=301 and action='FINALIZE'
                """,Boolean.class)).isTrue();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeRejectsMissingWrongScopedExpiredAndRevokedAuthority() throws Exception {
        call(post(finish(301)), null, INITIAL, 401);
        call(post(finish(301)), accessToken(102), INITIAL, 403);
        var specialist = accessToken(106);
        assertThat(call(get(CONTRACTS + "/301"), specialist, null, 200).has("finalization")).isFalse();
        call(post(finish(301)), specialist, INITIAL, 403);
        var head = accessToken(105);
        jdbc.update("update roles set default_scope='SELF' where id=210");
        entityManager.clear();
        call(post(finish(301)), head, INITIAL, 403);
        jdbc.update("update roles set default_scope='ORGANIZATION' where id=210");
        jdbc.update("update account_roles set valid_to=now()-interval '1 minute' where account_id=105 and role_id=210");
        entityManager.clear();
        call(post(finish(301)), head, INITIAL, 403);
        jdbc.update("update account_roles set valid_to=now()+interval '1 day' where account_id=105 and role_id=210");
        jdbc.update("update account_roles set valid_to=now()-interval '1 minute' where account_id=105 and role_id=201");
        entityManager.clear();
        call(post(finish(301)), head, INITIAL, 403);
        jdbc.update("update account_roles set valid_to=now()+interval '1 day' where account_id=105 and role_id=201");
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(post(finish(301)), head, INITIAL, 403);
        assertThat(jdbc.queryForObject("select version from contracts where id=301",Long.class)).isZero();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeRespectsCurrentAndHistoricProtectionAndSystemOwner() throws Exception {
        var head = accessToken(105);
        for (int id : new int[]{319,320,9999}) call(post(finish(id)), head, INITIAL, 404);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        call(post(finish(319)), owner, INITIAL, 200);
        jdbc.update("update employee_assignments set effective_to=current_date+12 where employee_id=104");
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,signed_date,updated_by_id)
                values (350,'AFTER-CEO',104,'INDEFINITE_TERM',current_date+13,current_date,106)
                """);
        entityManager.clear();
        call(post(finish(350)), head, INITIAL, 404);
        jdbc.update("update employee_assignments set effective_to=current_date where employee_id=104");
        jdbc.update("""
                insert into contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
                values (351,'FORMER-CEO',104,'FIXED_TERM',current_date-9,current_date-7,current_date-10,106)
                """);
        entityManager.clear();
        call(post(finish(351)), head, INITIAL, 404);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeValidatesStoredTermsAndRejectsClientEvidenceStaleOrPreviouslyFinalized() throws Exception {
        var head = accessToken(105);
        for (var key : new String[]{"finalizedAt","finalizedBy","employeeId","status","effectivePeriod","signedDate",
                "type","endDate","previousContractId","reason","code"}) {
            call(post(finish(301)), head, Map.of("version",0,key,"fake"), 400);
        }
        for (var body : new Object[]{Map.of(), Map.of("version",-1), Map.of("version","0")}) {
            call(post(finish(301)), head, body, 400);
        }
        call(post(finish(301)), head, Map.of("version",1), 409);
        call(post(finish(308)), head, INITIAL, 400);
        call(patch(CONTRACTS + "/308"), accessToken(106), Map.of("version",0,"signedDate",draftDay()), 200);
        call(post(finish(308)), head, INITIAL, 409);
        call(post(finish(308)), head, Map.of("version",1), 200);
        for (int id : new int[]{201,208,210,211,212}) call(post(finish(id)), head, INITIAL, 409);
        jdbc.update("update contracts set status='DRAFT',finalized_at=null,finalized_by_id=null where id=208");
        entityManager.clear();
        call(post(finish(208)), head, INITIAL, 409);
        jdbc.update("update contracts set contract_code=chr(9) where id=325");
        entityManager.clear();
        call(post(finish(325)), head, INITIAL, 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeChecksActualJoinStatusAndApprovedLastDayWithoutApplyingLifecycle() throws Exception {
        var head = accessToken(105);
        for (int id : new int[]{309,310,311,313,314}) call(post(finish(id)), head, INITIAL, 409);
        call(post(finish(312)), head, INITIAL, 200);
        assertThat(jdbc.queryForObject("select status from employees where id=111", String.class)).isEqualTo("TEMPORARILY_INACTIVE");
        assertThat(jdbc.queryForObject("select actual_join_date is null from employees where id=115",Boolean.class)).isTrue();
        jdbc.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                values (502,'FINAL-LWD','RESIGNATION',109,109,'API fixture')
                """);
        jdbc.update("""
                insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
                values (502,109,current_date+5,current_date+5)
                """);
        jdbc.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),
                    effective_date=current_date+6 where id=502
                """);
        call(post(finish(328)), head, INITIAL, 409);
        call(post(finish(315)), head, INITIAL, 200);
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=502",String.class)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("select status from employees where id=109",String.class)).isEqualTo("ACTIVE");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeUsesInclusiveBoundariesAndAllEffectiveRanges() throws Exception {
        var head = accessToken(105);
        for (int id : new int[]{316,317,318,321}) call(post(finish(id)), head, INITIAL, 409);
        assertThat(call(post(finish(305)), head, INITIAL, 200).required("status").asString()).isEqualTo("EXPIRED");
        assertThat(call(post(finish(325)), head, INITIAL, 200).required("status").asString()).isEqualTo("ACTIVE");
        assertThat(call(post(finish(304)), head, INITIAL, 200).required("status").asString()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(call(post(finish(306)), head, INITIAL, 200).required("status").asString()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select upper_inf(effective_period) from contracts where id=306",Boolean.class)).isTrue();
        call(post(finish(302)), head, INITIAL, 409);
        call(post(finish(303)), head, INITIAL, 409);
        call(post(finish(324)), head, INITIAL, 200);
        call(post(finish(307)), head, INITIAL, 200);
        assertThat(call(get(MINE + "/307"), accessToken(103), null, 200).required("status").asString())
                .isEqualTo("PENDING_EFFECTIVE");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql"})
    void finalizeRenewalRevalidatesTerminationGapAndSuccessorChainWithoutEditGrant() throws Exception {
        var head = accessToken(105);
        var terms = renewal("RENEW-FINAL", 2,2);
        terms.put("signedDate", draftDay());
        var id = call(post(renewals(210)), accessToken(106), terms, 201).required("id").asLong();
        var detail = call(get(CONTRACTS + "/" + id), head, null, 200);
        assertThat(detail.has("draftVersion")).isFalse();
        assertThat(detail.required("renewal").required("effectiveEnd").asString()).isEqualTo(draftDay().minusDays(1).toString());
        call(post(finish(id)), head, INITIAL, 200);
        assertThat(jdbc.queryForObject("""
                select end_date=current_date+10 and termination_date=current_date-1 and status='TERMINATED' and version=2
                from contracts where id=210
                """,Boolean.class)).isTrue();
        terms.put("code","BRANCHED");
        terms.put("sourceVersion",1); // The separate finalized-expired fixture211 is v1, unlike terminated210 v2.
        long invalid = call(post(renewals(211)), accessToken(106), terms, 201).required("id").asLong();
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values ('OTHER-SUCCESSOR',110,'INDEFINITE_TERM',current_date+5,211,106)
                """);
        call(post(finish(invalid)), head, INITIAL, 409);
    }

    @Autowired com.peoplebase.api.payroll.service.PayrollContractResolver payrollContracts;

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql", "/api-contract-finalize.sql",
            "/api-contract-payroll.sql"})
    void finalizePreservesLockedPayrollAndRechecksTheRealDayResolver() throws Exception {
        var head = accessToken(105);
        var locked = payrollContracts.resolve(601,108);
        assertThat(locked).allSatisfy(day -> assertThat(day.result().name()).isEqualTo("MISSING_PRIMARY_CONTRACT"));
        call(post(finish(305)), head, INITIAL, 409);
        call(post(finish(303)), head, INITIAL, 409);
        assertThat(payrollContracts.resolve(602,108).getFirst().result().name()).isEqualTo("MISSING_PRIMARY_CONTRACT");
        call(post(finish(301)), head, INITIAL, 200);
        call(post(finish(304)), head, INITIAL, 200);
        var days = payrollContracts.resolve(602,108);
        assertThat(days.getFirst().result().name()).isEqualTo("COVERED");
        assertThat(days.get(4).contract().id()).isEqualTo(301);
        assertThat(days.get(5).result().name()).isEqualTo("PENDING_EFFECTIVE");
        assertThat(payrollContracts.resolve(601,108)).isEqualTo(locked);
        assertThat(jdbc.queryForObject("select status from payroll_periods where id=601",String.class)).isEqualTo("INPUT_LOCKED");
        assertThat(jdbc.queryForObject("select count(*) from compensation_assignments",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_runs",Long.class)).isZero();
    }

    private Map<String, Object> renewal(String code, int offset, long version) {
        return new java.util.HashMap<>(Map.of("code", code, "type", "INDEFINITE_TERM",
                "startDate", draftDay().plusDays(offset), "sourceVersion", version));
    }

    private String renewals(long id) {
        return CONTRACTS + "/" + id + "/renewals";
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalCreatesAndEditsOnlyTheSuccessorWithOneAuditPerChange() throws Exception {
        var writer = accessToken(106);
        var source = call(get(CONTRACTS + "/202"), writer, null, 200).required("renewal");
        assertThat(source.required("suggestedStart").asString()).isEqualTo(draftDay().plusDays(31).toString());
        assertThat(source.required("sourceVersion").asLong()).isEqualTo(1);
        var created = call(post(renewals(202)), writer, renewal("  HĐ/gia-01  ", 31, 1), 201);
        long id = created.required("id").asLong();
        String path = CONTRACTS + "/" + id;
        var detail = call(get(path), writer, null, 200);
        assertThat(detail.required("draftVersion").asLong()).isZero();
        assertThat(detail.required("renewal").required("sourceCode").asString()).isEqualTo("DAY-30");
        assertThat(detail.required("renewal").has("sourceVersion")).isFalse();
        assertThat(call(get(CONTRACTS + "/202"), writer, null, 200).has("renewal")).isFalse();
        call(get(MINE + "/" + id), accessToken(103), null, 404);
        assertThat(call(get(MINE), accessToken(103), null, 200).toString()).doesNotContain("HĐ/gia-01");
        call(patch(path), writer, Map.of("version", 0, "startDate", draftDay().plusDays(30)), 400);
        call(patch(path), writer, Map.of("version", 0, "startDate", draftDay().plusDays(35), "code", "EDIT"), 200);
        call(patch(path), writer, Map.of("version", 0, "code", "STALE"), 409);
        assertThat(jdbc.queryForObject("""
                select contract_code='EDIT' and status='DRAFT' and version=1 and employee_id=103
                  and previous_contract_id=202 and contract_type='INDEFINITE_TERM' and start_date=current_date+35
                  and signed_date is null and end_date is null and effective_period is null and finalized_at is null
                  and finalized_by_id is null and termination_date is null and updated_by_id=106
                from contracts where id=?
                """, Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForList("""
                select action from audit_logs where entity_type='Contract' and entity_id=? and actor_id=106
                  and actor_username='member106' and occurred_at is not null and after_data->>'previous_contract_id'='202'
                  and ((action='RENEW' and before_data is null and after_data->>'contract_code'='HĐ/gia-01')
                    or (action='UPDATE_DRAFT' and before_data->>'contract_code'='HĐ/gia-01'
                      and before_data->>'previous_contract_id'='202' and after_data->>'contract_code'='EDIT'))
                order by id
                """, String.class, id)).containsExactly("RENEW", "UPDATE_DRAFT");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=?",
                Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForList("select action from audit_logs where entity_type='Contract' and entity_id=202 order by id",
                String.class)).containsExactly("CREATE", "FINALIZE");
        call(post(renewals(202)), writer, renewal("SECOND", 33, 1), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalUsesConfirmedTerminationAndAcceptsExpiredSourcesAndGaps() throws Exception {
        var writer = accessToken(106);
        var source = call(get(CONTRACTS + "/210"), writer, null, 200);
        assertThat(source.required("endDate").asString()).isEqualTo(draftDay().plusDays(10).toString());
        assertThat(source.required("renewal").required("effectiveEnd").asString()).isEqualTo(draftDay().minusDays(1).toString());
        call(post(renewals(210)), writer, renewal("OVERLAP", -1,2), 400);
        var terms = renewal("EARLY-END", 0,2);
        terms.put("type", "PROBATION");
        call(post(renewals(210)), writer, terms, 400);
        terms.put("endDate", draftDay().plusDays(3));
        call(post(renewals(210)), writer, terms, 201);
        call(post(renewals(211)), writer, renewal("GAP", 7, 1), 201);
        assertThat(jdbc.queryForObject("select start_date=current_date+7 from contracts where previous_contract_id=211",
                Boolean.class)).isTrue();
        call(post(renewals(201)), writer, renewal("BOUNDARY", 0, 1), 400);
        call(post(renewals(201)), writer, renewal("NEXT-DAY", 1, 1), 201);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalRejectsClosedOpenEndedStaleAndForgedSourceRequests() throws Exception {
        var writer = accessToken(106);
        for (int id : new int[]{207, 208, 209, 212, 221, 222}) {
            assertThat(call(get(CONTRACTS + "/" + id), writer, null, 200).has("renewal")).isFalse();
            call(post(renewals(id)), writer, renewal("INVALID", 35, 1), 409);
        }
        var terms = renewal("INJECT", 1, 1);
        for (String field : new String[]{"previousContractId", "employeeId", "version", "status", "finalizedAt",
                "compensation", "effectivePeriod", "signedBy", "updatedById"}) {
            terms.put(field, 103);
            call(post(renewals(201)), writer, terms, 400);
            terms.remove(field);
        }
        terms.remove("sourceVersion");
        call(post(renewals(201)), writer, terms, 400);
        call(post(renewals(224)), writer, renewal("STALE", 1, 1), 409);
        var saved = call(post(renewals(224)), writer, renewal("NEW", 1, 3), 201);
        assertThat(saved.required("version").asLong()).isZero();
        String path = CONTRACTS + "/" + saved.required("id").asLong();
        for (String field : new String[]{"employeeId", "previousContractId", "sourceVersion"}) {
            call(patch(path), writer, Map.of("version", 0, field, 105), 400);
        }
        var ordinary = draft(101, "BYPASS");
        ordinary.put("previousContractId", 201);
        call(post(CONTRACTS), writer, ordinary, 400);
        call(patch(CONTRACTS + "/209"), writer, Map.of("version", 0, "previousContractId", 201), 400);
        call(post(renewals(201)), writer, renewal("VOID", 1, 2), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalRequiresIndependentOrganizationGrantsAndRechecksOnEdit() throws Exception {
        var terms = renewal("AUTH", 1, 1);
        for (int id : new int[]{102, 103, 112}) call(post(renewals(201)), accessToken(id), terms, 403);
        var writer = accessToken(106);
        jdbc.update("delete from role_permissions where role_id=205 and permission_id=(select id from permissions where code='contract.update_draft')");
        String path = CONTRACTS + "/" + call(post(renewals(201)), writer, terms, 201).required("id").asLong();
        assertThat(call(get(path), writer, null, 200).has("draftVersion")).isFalse();
        call(patch(path), writer, Map.of("version", 0, "code", "NO"), 403);
        jdbc.update("update role_permissions set permission_id=(select id from permissions where code='contract.update_draft') where role_id=205");
        entityManager.clear();
        call(post(renewals(211)), writer, terms, 403);
        jdbc.update("update account_roles set valid_to=now()-interval '1 minute' where account_id=106 and role_id=208");
        jdbc.update("insert into role_permissions(role_id,permission_id) select 205,id from permissions where code='contract.create'");
        entityManager.clear();
        assertThat(call(get(CONTRACTS + "/211"), writer, null, 200).has("renewal")).isFalse();
        call(post(renewals(211)), writer, terms, 403);
        call(patch(path), writer, Map.of("version", 0, "code", "UPDATE-OK"), 200);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalChecksOwnerSelfAndProtectionAtSourceOldAndNewDates() throws Exception {
        var writer = accessToken(106);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        for (int id : new int[]{204, 205, 206, 99999}) call(post(renewals(id)), writer, renewal("NO", 11, 1), 404);
        call(post(renewals(204)), owner, renewal("OWNER", 11, 1), 201);
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(post(renewals(205)), writer, renewal("FORMER", 11, 1), 404);
        var id = call(post(renewals(223)), owner, renewal("HISTORIC", 1, 3), 201).required("id").asLong();
        assertThat(call(get(CONTRACTS + "/" + id), writer, null, 200).has("draftVersion")).isFalse();
        call(patch(CONTRACTS + "/" + id), writer, Map.of("version", 0, "code", "NO"), 409);
        jdbc.update("update manager_assignments set effective_from=current_date+14, effective_to=null where manager_id=105");
        entityManager.clear();
        call(post(renewals(205)), writer, renewal("FUTURE", 14, 1), 404);
        var next = call(post(renewals(205)), writer, renewal("VALID", 11, 1), 201).required("id").asLong();
        call(patch(CONTRACTS + "/" + next), writer, Map.of("version", 0, "startDate", draftDay().plusDays(15)), 404);
        jdbc.update("update manager_assignments set effective_from=current_date+11 where manager_id=105");
        entityManager.clear();
        call(patch(CONTRACTS + "/" + next), writer, Map.of("version", 0, "startDate", draftDay().plusDays(12)), 404);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalEnforcesLwdWithoutChangingWorkflowOrOpeningCoverage() throws Exception {
        var writer = accessToken(106);
        call(post(renewals(203)), writer, renewal("AFTER", 32, 1), 409);
        var terms = renewal("LWD", 1, 3);
        call(post(renewals(220)), writer, terms, 404);
        terms.put("type", "FIXED_TERM");
        terms.put("endDate", draftDay().plusDays(6));
        call(post(renewals(220)), writer, terms, 404);
        terms.put("endDate", draftDay().plusDays(5));
        long id = call(post(renewals(220)), writer, terms, 201).required("id").asLong();
        call(patch(CONTRACTS + "/" + id), writer, Map.of("version", 0, "endDate", draftDay().plusDays(6)), 404);
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=501", String.class)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("select status from employees where id=107", String.class)).isEqualTo("ACTIVE");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalRejectsFinalizedSuccessorsInvalidChainsAndPreviouslyFinalizedDrafts() throws Exception {
        var writer = accessToken(106);
        var id = call(post(renewals(211)), writer, renewal("PENDING", 2, 1), 201).required("id").asLong();
        jdbc.update("""
                update contracts set status='PENDING_EFFECTIVE', signed_date=current_date, finalized_at=now(),
                    finalized_by_id=updated_by_id where id=?
                """, id);
        call(post(renewals(211)), writer, renewal("BRANCH", 3, 1), 409);
        jdbc.update("update contracts set status='DRAFT', finalized_at=null, finalized_by_id=null where id=?", id);
        call(patch(CONTRACTS + "/" + id), writer, Map.of("version", 0, "code", "REPLACED"), 409);
        var other = call(post(renewals(202)), writer, renewal("FIRST", 31, 1), 201).required("id").asLong();
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values ('LEGACY-BRANCH',103,'INDEFINITE_TERM',current_date+32,202,106)
                """);
        call(patch(CONTRACTS + "/" + other), writer, Map.of("version", 0, "code", "NO"), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalAllowsLinearHistoryAndBlocksLegacyDescendantsOfAnUnfinalizedDraft() throws Exception {
        var writer = accessToken(106);
        var terms = renewal("GEN-2", 0, 1);
        terms.put("type", "FIXED_TERM");
        terms.put("endDate", draftDay().plusDays(7));
        long second = call(post(renewals(211)), writer, terms, 201).required("id").asLong();
        jdbc.update("""
                update contracts set status='ACTIVE', signed_date=current_date, finalized_at=now(),
                    finalized_by_id=updated_by_id, version=1 where id=?
                """, second);
        entityManager.clear();
        call(post(renewals(second)), writer, renewal("STALE", 8, 0), 409);
        long third = call(post(renewals(second)), writer, renewal("GEN-3", 8, 1), 201).required("id").asLong();
        String path = CONTRACTS + "/" + third;
        call(patch(path), writer, Map.of("version", 0, "code", "EDIT-GEN-3"), 200);
        assertThat(jdbc.queryForObject("select previous_contract_id from contracts where id=?", Long.class, third))
                .isEqualTo(second);
        call(post(renewals(211)), writer, renewal("BRANCH-ROOT", 10, 1), 409);
        jdbc.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,previous_contract_id,updated_by_id)
                values ('BAD-TAIL',110,'INDEFINITE_TERM',current_date+20,?,106)
                """, third);
        assertThat(call(get(path), writer, null, 200).has("draftVersion")).isFalse();
        call(patch(path), writer, Map.of("version", 1, "code", "NO"), 409);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql", "/api-contract-renewals.sql"})
    void renewalCannotInferEmployeeFromMaskedSourceOrUseSelfScopeForCreation() throws Exception {
        var writer = accessToken(106);
        jdbc.update("update account_roles set valid_to=now()-interval '1 minute' where account_id=106 and role_id=102");
        entityManager.clear();
        var source = call(get(CONTRACTS + "/202"), writer, null, 200);
        assertThat(source.path("employeeId").isNull()).isTrue();
        assertThat(source.has("renewal")).isFalse();
        call(post(renewals(202)), writer, renewal("MASKED", 31, 1), 403);
    }

    private Map<String, Object> draft(long employee, String code) {
        return new java.util.HashMap<>(Map.of("employeeId", employee, "code", code, "type", "FIXED_TERM",
                "startDate", draftDay(), "endDate", draftDay().plusDays(5)));
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftCreationAndPartialEditAuditExactActorAndDoNotConferCoverage() throws Exception {
        String writer = accessToken(106);
        var created = call(post(CONTRACTS), writer, draft(103, "  HĐ/Thử-01  "), 201);
        long id = created.required("id").asLong();
        String path = CONTRACTS + "/" + id;
        var detail = call(get(path), writer, null, 200);
        assertThat(detail.required("code").asString()).isEqualTo("HĐ/Thử-01");
        assertThat(detail.required("status").asString()).isEqualTo("DRAFT");
        assertThat(detail.required("draftVersion").asLong()).isZero();
        assertThat(detail.path("signedDate").isNull()).isTrue();
        assertThat(call(get(path), accessToken(102), null, 200).has("draftVersion")).isFalse();
        call(get(MINE + "/" + id), accessToken(103), null, 404);
        var edit = call(patch(path), writer, Map.of("version", 0, "code", "HĐ/sửa-02", "signedDate", draftDay()), 200);
        assertThat(edit.required("version").asLong()).isOne();
        call(patch(path), writer, Map.of("version", 0, "code", "STALE"), 409);
        assertThat(jdbc.queryForObject("""
                select status='DRAFT' and effective_period is null and version=1 and employee_id=103 and updated_by_id=106
                    and contract_code='HĐ/sửa-02' and signed_date=current_date and finalized_at is null
                from contracts where id=?
                """, Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForList("""
                select action from audit_logs where entity_type='Contract' and entity_id=? order by id
                """, String.class, id)).containsExactly("CREATE", "UPDATE_DRAFT");
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_logs where entity_type='Contract' and entity_id=? and actor_id=106
                and actor_username='member106' and occurred_at is not null and (
                    (action='CREATE' and before_data is null and after_data->>'contract_code'='HĐ/Thử-01') or
                    (action='UPDATE_DRAFT' and before_data->>'contract_code'='HĐ/Thử-01'
                        and after_data->>'contract_code'='HĐ/sửa-02'))
                """, Integer.class, id)).isEqualTo(2);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftGuardDeniesMixedExpiredMissingAndRevokedGrants() throws Exception {
        call(post(CONTRACTS), null, draft(101,"NO"), 401);
        for (long account : new long[]{101, 102, 103, 112}) {
            String token = accessToken(account);
            call(get(CANDIDATES).param("startDate", draftDay().toString()), token, null, 403);
            call(post(CONTRACTS), token, draft(101,"NO"), 403);
            call(patch(CONTRACTS + "/209"), token, Map.of("version", 0, "code", "NO"), 403);
        }
        var token = accessToken(106);
        assertThat(call(get(CONTRACTS), token, null, 200).required("canCreate").asBoolean()).isTrue();
        jdbc.update("update account_roles set valid_to=now()-interval '1 minute' where account_id=106 and role_id=205");
        assertThat(call(get(CONTRACTS), token, null, 200).required("canCreate").asBoolean()).isFalse();
        call(post(CONTRACTS), token, draft(101,"NO"), 403);
        call(patch(CONTRACTS + "/209"), token, Map.of("version", 0, "code", "NO"), 403);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftSeparatesActionsAndRejectsEditingOwnDraft() throws Exception {
        var writer = accessToken(106);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        long own = call(post(CONTRACTS), owner, draft(106, "SELF"), 201).required("id").asLong();
        call(patch(CONTRACTS + "/" + own), writer, Map.of("version", 0, "code", "NOT-ALLOWED"), 404);
        call(patch(CONTRACTS + "/" + own), owner, Map.of("version", 0, "code", "OWNER-EDIT"), 200);

        jdbc.update("delete from role_permissions where role_id=205 and permission_id=(select id from permissions where code='contract.update_draft')");
        entityManager.clear();
        long id = call(post(CONTRACTS), writer, draft(103, "CREATE-ONLY"), 201).required("id").asLong();
        String path = CONTRACTS + "/" + id;
        assertThat(call(get(path), writer, null, 200).has("draftVersion")).isFalse();
        call(patch(path), writer, Map.of("version", 0, "code", "NO"), 403);

        jdbc.update("update role_permissions set permission_id=(select id from permissions where code='contract.update_draft') where role_id=205");
        entityManager.clear();
        assertThat(call(get(CONTRACTS), writer, null, 200).required("canCreate").asBoolean()).isFalse();
        call(post(CONTRACTS), writer, draft(103, "NO"), 403);
        call(patch(path), writer, Map.of("version", 0, "code", "UPDATE-ONLY"), 200);
        call(patch(path), writer, Map.of("version", 1, "code", "UPDATE-ONLY"), 200);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='Contract' and entity_id=?",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftSelectorAndWritesFilterBeforePagingAndRespectApprovedLwd() throws Exception {
        var writer = accessToken(106);
        var today = draftDay();
        var eligible = call(get(CANDIDATES).param("startDate", today.toString())
                .param("endDate", today.plusDays(5).toString()).param("size","50"), writer, null, 200);
        assertThat(eligible.required("items").findValuesAsString("code"))
                .contains("LAB107", "LAB115", "LAB116").doesNotContain("LAB104","LAB105","LAB106","LAB113","LAB114");
        assertThat(eligible.required("total").asInt()).isEqualTo(eligible.required("items").size());
        for (int id : new int[]{104,105,106,113,114,9999}) {
            var hidden = call(get(CANDIDATES).param("startDate", today.toString()).param("search","LAB"+id)
                    .param("size","1"), writer, null, 200);
            assertThat(hidden.required("total").asInt()).isZero();
            call(post(CONTRACTS), writer, draft(id,"OUTSIDE"), 404);
        }
        var beyond = draft(107,"LATE");
        beyond.put("endDate",today.plusDays(6));
        call(post(CONTRACTS), writer, beyond, 404);
        var onTime = call(post(CONTRACTS), writer, draft(107,"LWD"), 201);
        call(patch(CONTRACTS + "/" + onTime.required("id").asLong()), writer,
                Map.of("version", 0, "endDate", today.plusDays(6)), 404);
        var early = draft(103,"EARLY");
        early.put("startDate",today.minusDays(11));
        call(post(CONTRACTS), writer, early, 404);
        call(post(CONTRACTS), writer, draft(115,"PREPARE"), 201);
        call(post(CONTRACTS), writer, draft(116,"PAUSED"), 201);
        assertThat(jdbc.queryForObject("select actual_join_date is null and status='PENDING_ONBOARDING' from employees where id=115", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select status from workflow_requests where id=501", String.class)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("select count(*) from compensation_assignments", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_periods", Integer.class)).isZero();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftProtectsOldAndNewStartEvenForFormerHrHead() throws Exception {
        var writer = accessToken(106);
        var owner = accessToken(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId());
        var original = draft(105,"HR-OLD");
        original.put("startDate",draftDay().minusDays(2));
        long oldId = call(post(CONTRACTS),owner,original,201).required("id").asLong();
        jdbc.update("update manager_assignments set effective_to=current_date where manager_id=105");
        entityManager.clear();
        call(patch(CONTRACTS + "/" + oldId),writer,Map.of("version",0,"startDate",draftDay()),404);
        call(post(CONTRACTS),writer,original,404);
        long nextId = call(post(CONTRACTS),writer,draft(105,"HR-NEXT"),201).required("id").asLong();
        call(patch(CONTRACTS + "/" + nextId),writer,Map.of("version",0,"startDate",draftDay().minusDays(1)),404);
        call(post(CONTRACTS),owner,draft(104,"CEO-OWNER"),201);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftRejectsSystemFieldsClosedAndPreviouslyFinalizedTerms() throws Exception {
        var writer = accessToken(106);
        for (var key : new String[]{"status","finalizedAt","finalizedBy","terminationDate","updatedById",
                "previousContractId","effectivePeriod","compensation","audit","version"}) {
            var body = draft(101,"NO");
            body.put(key,1);
            call(post(CONTRACTS),writer,body,400);
        }
        for (var key : new String[]{"employeeId","status","updatedAt","previousContractId","finalizedAt"}) {
            call(patch(CONTRACTS + "/209"),writer,Map.of("version",0,key,1),400);
        }
        for (int id : new int[]{201,208,210,211,212}) {
            call(patch(CONTRACTS + "/" + id),writer,Map.of("version",0,"code","NO"),409);
        }
        jdbc.update("update contracts set status='DRAFT',finalized_at=null,finalized_by_id=null where id=208");
        assertThat(call(get(CONTRACTS + "/208"),writer,null,200).has("draftVersion")).isFalse();
        call(patch(CONTRACTS + "/208"),writer,Map.of("version",0,"code","CHANGED"),409);
        assertThat(jdbc.queryForObject("select contract_code from contracts where id=208",String.class)).isEqualTo("NEXT");
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-contract-drafts.sql"})
    void contractDraftValidatesTermsAllowsOverlapAndReservesCancelledCode() throws Exception {
        String writer = accessToken(106);
        for (String code : new String[]{"   ", "x".repeat(51)}) call(post(CONTRACTS),writer,draft(101,code),400);
        var data = draft(101,"DRAFT-1");
        data.put("type","INDEFINITE_TERM");
        call(post(CONTRACTS),writer,data,400);
        data.remove("endDate");
        call(post(CONTRACTS),writer,data,201);
        data.put("type","PROBATION");
        data.put("code","DRAFT-2");
        call(post(CONTRACTS),writer,data,400);
        data.put("endDate",draftDay().minusDays(1));
        call(post(CONTRACTS),writer,data,400);
        data.put("endDate",draftDay());
        call(post(CONTRACTS),writer,data,201);
        call(post(CONTRACTS),writer,draft(101,"VOID"),409);
    }


    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalContractsRequireLinkedSelfAndRecheckGrantPeriodOnEveryRequest() throws Exception {
        var owner = accounts.findByUsernameIgnoreCase(OWNER).orElseThrow();
        for (var path : new String[]{MINE, MINE + "/201"}) {
            call(get(path), null, null, 401);
            // No Employee, ORGANIZATION only, no permission, expired, future.
            for (long id : new long[]{owner.getId(), 102, 111, 109, 110}) {
                call(get(path), accessToken(id), null, 403);
            }
        }
        var token = accessToken(101);
        call(get(MINE), token, null, 200);
        jdbc.update("update account_roles set valid_to=now() - interval '1 minute' where account_id=101 and role_id=202");
        call(get(MINE), token, null, 403);
        call(get(MINE + "/201"), token, null, 403);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalContractsCannotExtendInactiveResignedOrDisabledSessions() throws Exception {
        String token = accessToken(107);
        call(get(MINE + "/203"), token, null, 200);
        jdbc.update("update employees set status='TEMPORARILY_INACTIVE' where id=107");
        entityManager.clear();
        for (var path : new String[]{MINE, MINE + "/203"}) {
            mvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
        jdbc.update("update employees set status='RESIGNED', termination_date=current_date-1 where id=107");
        entityManager.clear();
        call(get(MINE), token, null, 401);
        call(get(MINE + "/203"), token, null, 401);
        String disabled = accessToken(116);
        jdbc.update("update user_accounts set status='DISABLED' where id=116");
        entityManager.clear();
        call(get(MINE), disabled, null, 401);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalAndOrganizationReadsRemainIndependentIncludingCeoAndHrHead() throws Exception {
        for (long id : new long[]{104, 105, 106}) {
            String token = accessToken(id);
            var own = call(get(MINE + "/" + (id + 100)), token, null, 200);
            var list = call(get(MINE), token, null, 200);
            assertThat(list.required("items").size()).isOne();
            assertThat(list.required("current")).isEqualTo(own);
            assertThat(list.required("items").get(0)).isEqualTo(own);
        }
        String both = accessToken(106);
        call(get("/api/contracts/201"), both, null, 200);
        call(get("/api/contracts/206"), both, null, 404);
        call(get(MINE + "/201"), both, null, 404);
        call(get(MINE + "/201?employeeId=101"), both, null, 400);
        call(get(MINE + "?employeeId=101"), both, null, 400);
        assertThat(call(get(MINE + "?search=DAY"), both, null, 200).required("total").asInt()).isZero();
    }

    private String contractSnapshot() {
        return jdbc.queryForObject("""
                select jsonb_build_array((select jsonb_agg(c order by id) from contracts c),
                    (select jsonb_agg(a order by id) from audit_logs a where entity_type='Contract'))::text
                """, String.class);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalListSummaryAndDetailUseTheSameAllowlistWithoutWrites() throws Exception {
        String token = accessToken(101);
        String before = contractSnapshot();
        var page = call(get(MINE), token, null, 200);
        assertThat(page.propertyNames()).containsOnly("items", "current", "page", "size", "total", "summary");
        assertThat(page.required("total").asInt()).isEqualTo(4);
        var summary = page.required("summary");
        assertThat(summary.propertyNames()).containsOnly("total", "active", "pending", "expiringSoon");
        assertThat(summary.required("total").asInt()).isEqualTo(4);
        for (String key : new String[]{"active", "pending", "expiringSoon"}) assertThat(summary.required(key).asInt()).isOne();
        assertThat(page.required("current").required("code").asString()).isEqualTo("DAY-0");
        var items = page.required("items");
        assertThat(items.findValuesAsString("status")).containsExactly("PENDING_EFFECTIVE", "ACTIVE", "TERMINATED", "EXPIRED");
        int index = 0;
        for (int id : new int[]{208, 201, 214, 213}) {
            var item = call(get(MINE + "/" + id), token, null, 200);
            assertThat(item).isEqualTo(items.get(index++));
            assertThat(item.propertyNames()).containsOnly("code", "type", "status", "signedDate", "startDate",
                    "endDate", "terminationDate", "expiringSoon");
        }
        var closed = items.get(2);
        var today = LocalDate.parse(items.get(1).required("endDate").asString());
        assertThat(closed.required("endDate").asString()).isEqualTo(today.minusDays(6).toString());
        assertThat(closed.required("terminationDate").asString()).isEqualTo(today.minusDays(7).toString());
        String code = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("HĐ/214".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(call(get(MINE + "/~" + code), token, null, 200)).isEqualTo(closed);
        call(get(MINE + "/~" + code), accessToken(103), null, 404);
        String expected = call(get(MINE + "/99999"), token, null, 404).required("message").asString();
        for (String id : new String[]{"209", "215", "202", "0", "~!", "~AA", "bad"}) {
            assertThat(call(get(MINE + "/" + id), token, null, 404).required("message").asString()).isEqualTo(expected);
        }
        assertThat(contractSnapshot()).isEqualTo(before);
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalWarningUsesInclusiveBusinessDatesAndNeverChangesStatus() throws Exception {
        for (int id : new int[]{101, 103, 107, 116}) {
            var token = accessToken(id);
            var page = call(get(MINE), token, null, 200);
            var current = page.required("current");
            // 0, 30, 31 days and an indefinite term, respectively.
            boolean soon = id == 101 || id == 103;
            assertThat(current.required("expiringSoon").asBoolean()).isEqualTo(soon);
            assertThat(page.required("summary").required("expiringSoon").asInt()).isEqualTo(soon ? 1 : 0);
            assertThat(current.required("status").asString()).isEqualTo("ACTIVE");
            assertThat(current.path("endDate").isNull()).isEqualTo(id == 116);
        }
        assertThat(jdbc.queryForObject("select status from contracts where id=201",String.class)).isEqualTo("ACTIVE");
        // A pre-existing finalized-expired row demonstrates persisted status without inventing an early EXPIRE.
        var stored = call(get(MINE + "/213"), accessToken(101), null, 200);
        assertThat(stored.required("status").asString()).isEqualTo("EXPIRED");
        assertThat(stored.required("expiringSoon").asBoolean()).isFalse();
    }

    @Test
    @Transactional
    @Sql({"/api-contracts.sql", "/api-my-contracts.sql"})
    void personalFiltersDoNotRevealHiddenRowsAndPaginationKeepsSummaryStable() throws Exception {
        String token = accessToken(101);
        var page = call(get(MINE + "?page=1&size=2"), token, null, 200);
        assertThat(page.required("items").findValuesAsString("code")).containsExactly("HĐ/214", "OLD_%");
        var filtered = call(get(MINE + "?type=FIXED_TERM&status=EXPIRED").param("search", "_%"), token, null, 200);
        assertThat(filtered.required("items").findValuesAsString("code")).containsExactly("OLD_%");
        assertThat(filtered.required("summary")).isEqualTo(page.required("summary"));
        assertThat(filtered.required("current")).isEqualTo(page.required("current"));
        for (String query : new String[]{"DRAFT", "HIDDEN", "DAY-30"}) {
            assertThat(call(get(MINE + "?search=" + query), token, null, 200).required("total").asInt()).isZero();
        }
        for (String query : new String[]{"status=DRAFT", "status=CANCELLED", "status=INVALID", "size=0", "size=101",
                "page=-1", "search=" + "x".repeat(51)}) call(get(MINE + "?" + query), token, null, 400);
        var empty = call(get(MINE), accessToken(112), null, 200);
        assertThat(empty.required("items").size()).isZero();
        assertThat(empty.required("summary").required("total").asInt()).isZero();
        assertThat(empty.path("current").isNull()).isTrue();
    }


    private String accessToken(long accountId) {
        return new JwtTokenService(jwt).issue(accounts.findById(accountId).orElseThrow()).value();
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void contractReadRequiresCurrentNonSelfGrantAndDoesNotCombineSeparateScopes() throws Exception {
        call(get("/api/contracts"), null, null, 401);
        // Unconfirmed unit scopes, SELF + unrelated ORGANIZATION, absent, expired and future grants.
        for (long id : new long[]{101, 103, 105, 107, 109, 110}) {
            String token = accessToken(id);
            call(get("/api/contracts"), token, null, 403);
            call(get("/api/contracts/201"), token, null, 403);
            call(get("/api/employees/101/contracts"), token, null, 403);
        }
        String current = accessToken(102);
        call(get("/api/contracts/201"), current, null, 200);
        jdbc.update("update account_roles set valid_to=now() - interval '1 minute' where account_id=102 and role_id=201");
        call(get("/api/contracts/201"), current, null, 403);
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void contractSearchCountsAndDirectReadsShareVisibilityAndMaskIdentity() throws Exception {
        String token = accessToken(106);
        var result = call(get("/api/contracts"), token, null, 200);
        assertThat(result.required("total").asInt()).isEqualTo(9);
        assertThat(result.required("summary").required("expiringSoon").asInt()).isEqualTo(2);
        assertThat(result.required("items").findValuesAsString("code")).doesNotContain("CEO", "HR", "OWN");
        assertThat(result.required("departments").findValuesAsString("name")).containsExactly("Lab");
        for (int id : new int[]{104, 105, 106, 999}) {
            call(get("/api/contracts/" + (id + 100)), token, null, 404);
            call(get("/api/employees/" + id + "/contracts"), token, null, 404);
        }
        assertThat(call(get("/api/contracts?search=Lab103"), token, null, 200).required("total").asInt()).isOne();
        var masked = accessToken(102);
        call(get("/api/contracts?employeeId=103"), masked, null, 404);
        call(get("/api/employees/103/contracts"), masked, null, 404);
        var item = call(get("/api/contracts/202"), masked, null, 200);
        for (String key : new String[]{"employeeId", "employeeCode", "employeeName", "department"}) {
            assertThat(item.path(key).isNull() || item.path(key).isMissingNode()).isTrue();
        }
        for (String filter : new String[]{"search=Lab103", "departmentId=101", "search=Member103"}) {
            var page = call(get("/api/contracts?" + filter), masked, null, 200);
            assertThat(page.required("total").asInt()).isZero();
            assertThat(page.required("departments").size()).isZero();
        }
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void contractDatesAreInclusiveAndReadPreservesAuditAndOriginalTerms() throws Exception {
        String token = accessToken(106);
        String audit = "select count(*) from audit_logs where entity_type='Contract'";
        long before = jdbc.queryForObject(audit, Long.class);
        var page = call(get("/api/contracts?expiringSoon=true"), token, null, 200);
        assertThat(page.required("items").findValuesAsString("code")).containsExactly("DAY-30", "DAY-0");
        assertThat(page.required("items").findValuesAsString("status")).containsOnly("ACTIVE");
        assertThat(page.required("summary").required("active").asInt()).isEqualTo(4);
        assertThat(page.required("summary").required("pending").asInt()).isOne();
        assertThat(page.required("summary").required("drafts").asInt()).isOne();
        var today = LocalDate.parse(page.required("today").asString());
        var item = call(get("/api/contracts/210"), token, null, 200);
        assertThat(item.required("endDate").asString()).isEqualTo(today.plusDays(10).toString());
        assertThat(item.required("terminationDate").asString()).isEqualTo(today.minusDays(1).toString());
        assertThat(item.propertyNames()).containsOnly("id", "code", "type", "status", "signedDate", "startDate",
                "endDate", "terminationDate", "expiringSoon", "employeeId", "employeeCode", "employeeName", "department");
        assertThat(page.toString()).doesNotContain("restricted reason", "salary", "document", "Asset", "finalizedBy");
        assertThat(jdbc.queryForObject(audit, Long.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select sum(version) from contracts", Long.class)).isEqualTo(12);
    }

    @Test
    @Transactional
    @Sql("/api-contracts.sql")
    void contractHistoryHasStablePagingLiteralSearchAndValidatedFilters() throws Exception {
        String token = accessToken(106);
        var history = call(get("/api/employees/101/contracts?size=1&page=1"), token, null, 200);
        assertThat(history.required("items").findValuesAsString("code")).containsExactly("NEXT");
        assertThat(history.required("total").asInt()).isEqualTo(3);
        assertThat(history.required("summary").required("total").asInt()).isEqualTo(3);
        var literal = call(get("/api/contracts").param("search", "_%"), token, null, 200);
        assertThat(literal.required("items").findValuesAsString("code")).containsExactly("DRAFT_%");
        var owner = accounts.findByUsernameIgnoreCase(OWNER).orElseThrow();
        call(get("/api/contracts/204"), accessToken(owner.getId()), null, 200);
        var year = LocalDate.parse(history.required("today").asString()).plusDays(1).getYear();
        var match = call(get("/api/contracts?type=FIXED_TERM&status=PENDING_EFFECTIVE&departmentId=101&startYear=" + year),
                token, null, 200);
        assertThat(match.required("items").findValuesAsString("code")).containsExactly("NEXT");
        for (String invalid : new String[]{"size=0", "size=101", "page=-1", "startYear=0", "type=INVALID",
                "employeeId=-3", "status=EXPIRING_SOON", "search=" + "x".repeat(121)}) {
            call(get("/api/contracts?" + invalid), token, null, 400);
        }
        call(get("/api/employees/101/contracts?employeeId=103"), token, null, 400);
    }

    @Test
    void logoutInvalidatesAnIssuedSession() throws Exception {
        String token = login("member111");
        var profile = call(get("/api/auth/me"), token, null, 200);
        assertThat(profile.required("accountId").asLong()).isEqualTo(111);
        assertThat(profile.required("accountType").asString()).isEqualTo("MEMBER");
        call(post("/api/auth/logout"), token, null, 204);
        call(get("/api/auth/me"), token, null, 401);
    }

    @Test
    void invalidAndExpiredCredentialsCannotReadProfiles() throws Exception {
        var member = accounts.findById(102L).orElseThrow();
        var expired = new JwtTokenService(new JwtProperties(jwt.secret(), Duration.ofMinutes(-1)));
        call(get("/api/auth/me"), null, null, 401);
        call(get("/api/auth/me"), "invalid", null, 401);
        call(get("/api/auth/me"), expired.issue(member).value(), null, 401);
    }

    @Test
    void loginValidatesInputAndAuditsFailureWithoutCreatingASession() throws Exception {
        var invalid = call(post("/api/auth/login"), null, Map.of("username", "x".repeat(101)), 400);
        assertThat(invalid.required("fieldErrors").propertyNames()).contains("username", "password");
        var denied = call(post("/api/auth/login"), null, Map.of("username", "member112", "password", "invalid"), 401);
        var missing = call(post("/api/auth/login"), null, Map.of("username", "absent", "password", "invalid"), 401);
        assertThat(denied.required("message")).isEqualTo(missing.required("message"));
        assertThat(jdbc.queryForObject("select last_login_at is null from user_accounts where id = 112", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'LOGIN_DENIED' and entity_id = 112",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void rejectsWrongMethodMediaTypeAndMalformedJson() throws Exception {
        mvc.perform(get("/api/auth/login").header("Authorization", "Bearer " + login(OWNER)))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/api/auth/login").contentType(TEXT_PLAIN).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void passwordBoundariesAndSessionRevocation() throws Exception {
        String token = login("member113");
        String path = "/api/auth/change-password";
        call(post(path), token, Map.of("currentPassword", PASSWORD, "password", "x".repeat(5)), 400);
        call(post(path), token, Map.of("currentPassword", PASSWORD, "password", "é".repeat(37)), 400);
        String next = key();
        call(post(path), token, Map.of("currentPassword", PASSWORD, "password", next), 204);
        call(get("/api/auth/me"), token, null, 401);
        call(post("/api/auth/login"), null, Map.of("username", "member113", "password", PASSWORD), 401);
        login("member113", next);
    }

    @Test
    void resetRequestDoesNotDiscloseAccountOrLeaveUsableTokenWhenMailIsOff() throws Exception {
        for (String username : new String[]{"member114", "absent"}) {
            call(post("/api/auth/password/reset/request"), null, Map.of("username", username), 202);
        }
        // The dispatcher returns 202 before the mail worker commits its result.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("""
                        select count(*) from account_action_tokens
                        where account_id = 114 and purpose = 'PASSWORD_RESET' and revoked_at is not null
                        """, Integer.class)).isEqualTo(1));
        var invalid = Map.of("token", "x".repeat(43), "password", PASSWORD);
        call(post("/api/auth/password/reset"), null, invalid, 400);
        call(post("/api/auth/activate"), null, invalid, 400);
        login("member114");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVATION", "PASSWORD_RESET"})
    void oneTimeLinkIsBoundToItsPurposeAndCannotBeReplayed(String purpose) throws Exception {
        boolean activation = purpose.equals("ACTIVATION");
        int id = activation ? 115 : 116;
        String username = "member" + id;
        String original = activation ? null : login(username);
        String path = activation ? "/api/auth/activate" : "/api/auth/password/reset";
        String other = activation ? "/api/auth/password/reset" : "/api/auth/activate";
        String secret = key().replace('+', '-').replace('/', '_').replace("=", "");
        String password = key();
        jdbc.update("""
                insert into account_action_tokens(account_id, purpose, digest, email_snapshot, issued_at, expires_at)
                select id, ?, encode(sha256(convert_to(?, 'UTF8')), 'hex'), personal_email,
                       now() - interval '1 minute', now() + interval '10 minutes'
                from employees where id = ?
                """, purpose, secret, id);
        var body = Map.of("token", secret, "password", password);
        call(post(other), null, body, 400);
        call(post(path), null, body, 204);
        call(post(path), null, body, 400);
        if (!activation) call(get("/api/auth/me"), original, null, 401);
        login(username, password);
        assertThat(jdbc.queryForObject("""
                select count(*) from account_action_tokens where account_id = ? and consumed_at is not null
                """, Integer.class, id)).isEqualTo(1);
    }

    @Test
    void lockBlocksLoginAndAnExistingSession() throws Exception {
        String owner = login(OWNER);
        String member = login("member108");
        String path = "/api/accounts/108/lifecycle/LOCK";
        var reason = Map.of("reason", "API check");
        call(get("/api/accounts"), member, null, 403);
        call(post(path), member, reason, 403);
        call(get("/api/auth/me"), member, null, 200);
        assertThat(call(get("/api/accounts"), owner, null, 200).findValuesAsString("username")).contains("member108");
        assertThat(call(post(path), owner, reason, 200).required("status").asString()).isEqualTo("LOCKED");
        call(get("/api/auth/me"), member, null, 401);
        call(post("/api/auth/login"), null, Map.of("username", "member108", "password", PASSWORD), 401);
        call(post(path), owner, reason, 400);
    }

    @Test
    void teamViewCannotBorrowOrganizationScopeFromAnotherPermission() throws Exception {
        String manager = login("member101");
        call(get("/api/departments"), manager, null, 200);
        var page = call(get("/api/employees?size=100"), manager, null, 200);
        assertThat(page.required("items").values()).extracting(item -> item.required("employeeCode").asString())
                .containsExactlyInAnyOrder("LAB101", "LAB102");
        assertThat(page.required("total").asInt()).isEqualTo(2);
        assertThat(call(get("/api/employees/102"), manager, null, 200).required("employeeCode").asString()).isEqualTo("LAB102");
        call(get("/api/employees/103"), manager, null, 403);
        String head = login("member105");
        call(get("/api/employees/102"), head, null, 403);
        call(get("/api/employees/106"), head, null, 200);
    }

    @ParameterizedTest
    @ValueSource(ints = {104, 105})
    void ceoAndHrHeadNeedProtectedViewEvenWithOrganizationScope(int target) throws Exception {
        String reader = login("member103");
        call(get("/api/employees/102"), reader, null, 200);
        call(get("/api/employees/" + target), reader, null, 403);
        var page = call(get("/api/employees?search=LAB" + target), reader, null, 200);
        assertThat(page.required("items").size()).isZero();
        assertThat(page.required("total").asLong()).isZero();
        var allowed = call(get("/api/employees/" + target), login("member106"), null, 200);
        assertThat(allowed.required("id").asInt()).isEqualTo(target);
    }

    @ParameterizedTest
    @ValueSource(strings = {"member109", "member110"})
    void expiredAndFutureRolesAreNotEffective(String username) throws Exception {
        String member = login(username);
        assertThat(call(get("/api/auth/me"), member, null, 200).required("roles").size()).isZero();
        call(get("/api/employees/102"), member, null, 403);
    }

    @Test
    void mandatorySelfPermissionCannotBeRemoved() throws Exception {
        String member = login("member102");
        call(get("/api/access/catalog"), member, null, 403);
        String owner = login(OWNER);
        var catalog = call(get("/api/access/catalog"), owner, null, 200);
        assertThat(catalog.required("permissions").findValuesAsString("code")).contains("employee.view_self");
        String path = "/api/access/levels/EMPLOYEE/permissions/employee.view_self";
        call(put(path), member, Map.of("reason", "API"), 403);
        call(put(path), owner, Map.of("reason", "API"), 400);
        call(get("/api/employees/me"), member, null, 200);
    }

    @Test
    void grantAndRevocationChangeAuthorityAndInvalidateOldSessions() throws Exception {
        String owner = login(OWNER);
        String member = login("member107");
        String path = "/api/access/accounts/107/grants";
        var role = Map.of("code", "API_AUDITOR", "name", "Auditor", "scope", "ORGANIZATION",
                "active", true, "permissions", java.util.List.of("role.view"), "reason", "API");
        call(post("/api/access/roles"), member, role, 403);
        var created = call(post("/api/access/roles"), owner, role, 201);
        long id = created.required("id").asLong();
        var update = new java.util.HashMap<String, Object>(role);
        update.put("version", created.required("version").asLong());
        update.put("name", "Updated");
        var updated = call(put("/api/access/roles/" + id), owner, update, 200);
        assertThat(updated.required("name").asString()).isEqualTo("Updated");
        call(put("/api/access/roles/" + id), owner, update, 409);
        var options = call(get("/api/access/accounts/107/grant-options"), owner, null, 200);
        assertThat(options.required("canAssign").asBoolean()).isTrue();
        var grant = Map.of("roleId", id, "reason", "API");
        call(post(path), member, grant, 403);
        String boundary = Instant.now().plusSeconds(3600).toString();
        call(post(path), owner, Map.of("roleId", id, "reason", "API",
                "effectiveFrom", boundary, "effectiveTo", boundary), 400);
        assertThat(call(get(path), owner, null, 200).size()).isZero();
        call(get("/api/access/catalog"), member, null, 403);
        long grantId = call(post(path), owner, grant, 201).required("id").asLong();
        call(post(path), owner, grant, 409);
        assertThat(call(get(path), owner, null, 200).findValuesAsString("role")).containsExactly("API_AUDITOR");
        call(get("/api/auth/me"), member, null, 401);
        String active = login("member107");
        call(get("/api/access/catalog"), active, null, 200);
        call(post(path + "/" + grantId + "/revoke"), owner, Map.of("reason", "API"), 204);
        call(get("/api/auth/me"), active, null, 401);
        call(get("/api/access/catalog"), login("member107"), null, 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"departments", "positions"})
    void catalogCrudChecksLimitsConflictAndCommittedState(String resource) throws Exception {
        String owner = login(OWNER);
        String path = "/api/" + resource;
        String code = "X".repeat(30);
        var payload = Map.of("code", code, "name", "Example");
        call(post(path), login("member102"), payload, 403);
        var fields = call(post(path), owner, Map.of("code", code + "X", "name", " "), 400);
        assertThat(fields.required("fieldErrors").propertyNames()).contains("code", "name");
        var created = call(post(path), owner, payload, 201);
        assertThat(created.required("code").asString()).isEqualTo(code);
        String item = path + "/" + created.required("id").asLong();
        call(post(path), owner, payload, 409);
        call(get(path + "/999999"), owner, null, 404);
        assertThat(call(get(path + "?active=true"), owner, null, 200).findValuesAsString("code")).containsOnlyOnce(code);
        call(put(item), owner, Map.of("code", code, "name", "Revised"), 200);
        String lifecycle = "/api/organization/" + resource + "/" + created.required("id").asLong();
        var check = call(get(lifecycle + "/deactivation-check"), owner, null, 200);
        call(post(lifecycle + "/deactivate").header("If-Match", "\"" + check.required("revision").asString() + "\""),
                owner, Map.of("reason", "End of catalog API test", "confirmed", true), 200);
        var saved = call(get(item), owner, null, 200);
        assertThat(saved.required("name").asString()).isEqualTo("Revised");
        assertThat(saved.required("active").asBoolean()).isFalse();
        assertThat(call(get(path + "?active=true"), owner, null, 200).findValuesAsString("code")).doesNotContain(code);
    }

    @Test
    void selfServiceRejectsStaleAndRestrictedUpdates() throws Exception {
        String member = login("member102");
        String path = "/api/employees/me";
        var me = call(get(path), member, null, 200);
        assertThat(me.required("id").asInt()).isEqualTo(102);
        long version = me.required("version").asLong();
        call(get("/api/employees/102"), member, null, 403);
        var changes = Map.of("phone", "0000011111", "address", "Lab 2", "version", version);
        var restricted = new java.util.HashMap<String, Object>(changes);
        restricted.put("personalEmail", "other@example.test");
        mvc.perform(put(path).header("Authorization", "Bearer " + member).contentType("application/json")
                .content(mapper.writeValueAsBytes(restricted))).andExpect(status().isBadRequest());
        var saved = call(put(path), member, changes, 200);
        assertThat(saved.required("version").asLong()).isGreaterThan(version);
        call(put(path), member, Map.of("phone", "0000022222", "address", "Stale", "version", version), 409);
        var current = call(get(path), member, null, 200);
        assertThat(current.required("address").asString()).isEqualTo("Lab 2");
        assertThat(current.required("personalEmail")).isEqualTo(me.required("personalEmail"));
    }

    @Test
    void onboardingValidatesTeamThenCommitsProfileAccountAndJoin() throws Exception {
        String owner = login(OWNER);
        String root = "/api/employees";
        assertThat(call(get(root + "/types"), owner, null, 200).findValuesAsString("code")).contains("INTERN");
        assertThat(call(get(root + "/teams?departmentId=101"), owner, null, 200)
                .findValuesAsString("name")).containsExactlyInAnyOrder("Alpha", "Beta");
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        var profile = new java.util.HashMap<String, Object>(Map.of("firstName", "New", "lastName", "Lab",
                "dateOfBirth", "1990-01-01", "gender", "OTHER", "phone", "0000033333",
                "personalEmail", "new@private.test", "address", "Lab"));
        var request = new java.util.HashMap<>(profile);
        request.putAll(Map.of("hireDate", today, "departmentId", 101, "teamId", 103,
                "positionId", 101, "employeeTypeCode", "INTERN", "cccdNumber", "synthetic-api"));
        call(post(root), owner, request, 400);
        assertThat(jdbc.queryForObject("select count(*) from employees where personal_email = 'new@private.test'",
                Integer.class)).isZero();
        request.put("teamId", 102);
        var employee = call(post(root), owner, request, 201).required("employee");
        assertThat(employee.required("status").asString()).isEqualTo("PENDING_ONBOARDING");
        assertThat(employee.path("accountId").isNull() || employee.path("accountId").isMissingNode()).isTrue();
        String path = root + "/" + employee.required("id").asLong();
        profile.put("version", employee.required("version").asLong());
        profile.put("address", "Revised");
        assertThat(call(put(path), owner, profile, 200).required("address").asString()).isEqualTo("Revised");
        var provisioned = call(post(path + "/account"), owner, null, 200).required("employee");
        assertThat(provisioned.required("accountStatus").asString()).isEqualTo("PENDING_ACTIVATION");
        long accountId = provisioned.required("accountId").asLong();
        var delivery = call(post("/api/accounts/" + accountId + "/resend-activation"), owner, null, 200);
        assertThat(delivery.required("delivery").asString()).isEqualTo("UNSENT");
        var join = Map.of("actualJoinDate", today, "version", provisioned.required("version").asLong());
        call(post(path + "/confirm-join"), owner, join, 200);
        call(post(path + "/confirm-join"), owner, join, 409);
        call(post(path + "/cancel-onboarding"), owner, Map.of("reason", "Closed", "evidenceAssetId", 1), 409);
        assertThat(call(get(path), owner, null, 200).required("status").asString()).isEqualTo("ACTIVE");
    }
}
