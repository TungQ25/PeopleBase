package com.peoplebase.api;

import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import(FinanceTestAdapters.class)
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts={"/api-fixture.sql","/finance-api-policy.sql"},executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class PayrollFinanceApiTests extends ApiTestSupport {
    @Autowired JwtProperties jwt;
    @Autowired UserAccountRepository accounts;
    @Autowired FinanceTestAdapters adapters;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    long period,slip,protectedSlip;
    @DynamicPropertySource static void financeSchema(DynamicPropertyRegistry properties){
        properties.add("spring.flyway.schemas",()->"finance_command_api");
        properties.add("spring.flyway.default-schema",()->"finance_command_api");
        properties.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to finance_command_api,public");
        properties.add("spring.jpa.properties.hibernate.default_schema",()->"finance_command_api");
    }
    String token(long id){return new JwtTokenService(jwt).issue(accounts.findById(id).orElseThrow()).value();}
    String path(){return "/api/payroll-finance/payslips/"+slip;}
    JsonNode detail(long actor)throws Exception{return call(get(path()),token(actor),null,200);}
    Map<String,Object> request(String version,String key){var r=new LinkedHashMap<String,Object>();r.put("version",version);r.put("idempotencyKey",key);r.put("reason","isolated Finance command");return r;}
    String version()throws Exception{return detail(101).required("version").asString();}
    long adjustmentHandover(long employee){
        slip=jdbc.queryForObject("select s.id from payroll_payslips s join payroll_periods p on p.id=s.period_id where p.code='FINANCE_ADJ_ORIGIN' and s.employee_id=?",Long.class,employee);
        return jdbc.queryForObject("select id from payroll_finance_handovers where (packet->>'payslipId')::bigint=?",Long.class,slip);
    }
    Map<String,Object> adjustmentDraft(long handover,String key)throws Exception{
        var quote=call(get("/api/payroll-finance/handovers/"+handover+"/quote"),token(101),null,200);
        var r=request(quote.required("version").asString(),key);r.put("handoverId",Long.toString(handover));r.put("quoteVersion",quote.required("quoteVersion").asString());r.put("evidenceAssetId","601");return r;
    }
    @Test void adjustmentDraftEditSubmitApprovalKeepsOriginalNativePayrollAndExactSource()throws Exception{
        long handover=adjustmentHandover(107);String before=jdbc.queryForObject("select row_to_json(s)::text from payroll_payslips s where id=?",String.class,slip);
        var draft=adjustmentDraft(handover,UUID.randomUUID().toString());
        var created=call(post("/api/payroll-finance/adjustments"),token(101),draft,200);long id=created.required("recordIds").get(0).asLong();
        assertThat(call(post("/api/payroll-finance/adjustments"),token(101),draft,200)).isEqualTo(created);
        var edit=adjustmentDraft(handover,UUID.randomUUID().toString());edit.put("reason","Updated draft evidence with unchanged immutable handover");
        call(put("/api/payroll-finance/adjustments/"+id),token(106),edit,200);
        var submit=request(version(),UUID.randomUUID().toString());submit.put("action","SUBMIT");
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(101),submit,200);
        var approval=request(version(),UUID.randomUUID().toString());approval.put("action","APPROVE");
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(101),approval,403);
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(106),approval,403);
        adapters.available=false;call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),approval,503);adapters.available=true;
        adapters.calculationVersion="TEST_ONLY_CALCULATION:2";
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),approval,409);
        adapters.calculationVersion="TEST_ONLY_CALCULATION:1";
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),approval,200);
        assertThat(jdbc.queryForMap("select status,signed_amount,approval_role_id from payroll_adjustments where id=?",id)).containsEntry("status","APPROVED").containsEntry("approval_role_id",970L);
        assertThat(jdbc.queryForObject("select row_to_json(s)::text from payroll_payslips s where id=?",String.class,slip)).isEqualTo(before);
        assertThat(detail(101).required("outstanding").required("outstanding_amount").asString()).isEqualTo("100");
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_adjustment_links where handover_id=?",Long.class,handover)).isEqualTo(1);
    }
    @Test void staleDraftRejectNeedsIndependentAuthorityVersionAndAuditButNoFreshProof()throws Exception{
        long handover=adjustmentHandover(109);var draft=adjustmentDraft(handover,UUID.randomUUID().toString());
        long id=call(post("/api/payroll-finance/adjustments"),token(101),draft,200).required("recordIds").get(0).asLong();
        String unchanged=jdbc.queryForObject("select (to_jsonb(a)-'status')::text from payroll_adjustments a where id=?",String.class,id);
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            long prior=jdbc.queryForObject("select reconciliation_id from payroll_finance_handovers where id=?",Long.class,handover);
            long newer=jdbc.queryForObject("""
                insert into payroll_source_reconciliations(request_key,period_id,origin_run_id,origin_snapshot_id,employee_id,target_period_id,revision_no,actor_id,evidence_asset_id,payload,result,source_fingerprint,candidate_bytes,original_net,corrected_net,reason)
                select ?,period_id,origin_run_id,origin_snapshot_id,employee_id,target_period_id,revision_no+1,actor_id,evidence_asset_id,payload,result,repeat('b',64),candidate_bytes,original_net,corrected_net,'Actual superseding source fixture'
                from payroll_source_reconciliations where id=? returning id
                """,Long.class,UUID.randomUUID(),prior);
            jdbc.update("insert into payroll_source_reconciliation_items(reconciliation_id,line_no,component,direction,original_amount,corrected_amount) select ?,line_no,component,direction,original_amount,corrected_amount from payroll_source_reconciliation_items where reconciliation_id=?",newer,prior);
            jdbc.update("insert into payroll_source_reconciliation_origins(reconciliation_id,line_no,item_id) select ?,line_no,item_id from payroll_source_reconciliation_origins where reconciliation_id=?",newer,prior);
        });
        adapters.available=false;
        var reject=request(version(),UUID.randomUUID().toString());reject.put("action","REJECT");
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(101),reject,403);
        var stale=new LinkedHashMap<>(reject);stale.put("version","0".repeat(64));
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),stale,409);
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),reject,200);
        assertThat(jdbc.queryForObject("select status from payroll_adjustments where id=?",String.class,id)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("select (to_jsonb(a)-'status')::text from payroll_adjustments a where id=?",String.class,id)).isEqualTo(unchanged);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='PayrollFinance' and entity_id=? and action='PAYROLL_FINANCE_ADJUSTMENT_REJECT' and btrim(reason)<>''",Long.class,slip)).isEqualTo(1);
        assertThat(detail(101).required("outstanding").required("outstanding_amount").asString()).isEqualTo("100");
    }
    @Test void adjustmentReceiptAndDeferredAuditFailureRollBackDraftLinksReceiptAndAllowExactRetry()throws Exception{
        long handover=adjustmentHandover(110);var draft=adjustmentDraft(handover,UUID.randomUUID().toString());
        adapters.receiptAvailable=false;call(post("/api/payroll-finance/adjustments"),token(101),draft,503);
        assertThat(jdbc.queryForObject("select count(*) from payroll_adjustments where employee_id=110",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_receipts where handover_id=?",Long.class,handover)).isZero();
        adapters.receiptAvailable=true;
        jdbc.execute("create function finance_fail_adjustment_audit() returns trigger language plpgsql as $$ begin if NEW.action='PAYROLL_FINANCE_ADJUSTMENT_DRAFT' then raise exception using errcode='23514',message='FINANCE_DEFERRED_AUDIT'; end if; return null; end $$");
        jdbc.execute("create constraint trigger finance_fail_adjustment_audit after insert on audit_logs deferrable initially deferred for each row execute function finance_fail_adjustment_audit()");
        try{call(post("/api/payroll-finance/adjustments"),token(101),draft,409);}
        finally{jdbc.execute("drop trigger finance_fail_adjustment_audit on audit_logs");jdbc.execute("drop function finance_fail_adjustment_audit()");}
        assertThat(jdbc.queryForObject("select count(*) from payroll_adjustments where employee_id=110",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_adjustment_links where handover_id=?",Long.class,handover)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_receipts where handover_id=?",Long.class,handover)).isZero();
        call(post("/api/payroll-finance/adjustments"),token(101),draft,200);
    }
    @Test void concurrentAdjustmentCreateReservesOneNativeDraftAndOneImmutableReceipt()throws Exception{
        long handover=adjustmentHandover(102);var draft=adjustmentDraft(handover,UUID.randomUUID().toString());String actor=token(101);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var barrier=new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Integer> work=()->{barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);return mvc.perform(post("/api/payroll-finance/adjustments").header("Authorization","Bearer "+actor).contentType("application/json").content(mapper.writeValueAsString(draft))).andReturn().getResponse().getStatus();};
            var one=pool.submit(work);var two=pool.submit(work);var statuses=List.of(one.get(45,java.util.concurrent.TimeUnit.SECONDS),two.get(45,java.util.concurrent.TimeUnit.SECONDS));
            assertThat(statuses).contains(200);assertThat(statuses).allMatch(s->s==200||s==409);
        }
        call(post("/api/payroll-finance/adjustments"),actor,draft,200);
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_receipts where handover_id=?",Long.class,handover)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payroll_finance_adjustment_links where handover_id=?",Long.class,handover)).isEqualTo(1);
    }
    void reportGrants(){jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code in ('payroll.view_report','payroll.view') on conflict do nothing");}
    String reportPath(){return "/api/reports/finance/payments?periodId="+period;}
    @Test void financeReportRequiresEveryReadGrantAndNeverBorrowsSelfScope()throws Exception{
        call(get(reportPath()),token(101),null,403);reportGrants();
        for(String permission:List.of("payroll.view_payment","payroll.view_report","payroll.view","payroll.view_payslip")){
            jdbc.update("delete from role_permissions where role_id=970 and permission_id=(select id from permissions where code=?)",permission);
            try{call(get(reportPath()),token(101),null,403);}
            finally{jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code=? on conflict do nothing",permission);}
        }
        jdbc.update("update roles set default_scope='SELF' where id=970");
        call(get(reportPath()),token(101),null,403);
    }
    @Test void financeReportFiltersProtectedRowsBeforeCountMoneyAndPagination()throws Exception{
        reportGrants();var report=call(get(reportPath()+"&size=1"),token(101),null,200);
        assertThat(report.required("total").asLong()).isEqualTo(1);
        assertThat(report.required("items")).hasSize(1);
        var row=report.required("items").get(0);
        assertThat(row.required("payslipId").asString()).isEqualTo(Long.toString(slip));
        assertThat(report.required("totals").required("outstanding").required("amount").asString()).isEqualTo("100");
        assertThat(row.required("runId").asString()).isNotBlank();
        assertThat(row.required("snapshotVersion").asString()).isEqualTo("1");
        assertThat(row.toString()).doesNotContain("destination_asset_id","recipientLabel","evidence_asset_id","reference");
        var empty=call(get(reportPath()+"&page=1&size=1"),token(101),null,200);
        assertThat(empty.required("items")).isEmpty();assertThat(empty.required("total").asLong()).isEqualTo(1);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code='payroll.view_protected'");
        assertThat(call(get(reportPath()),token(101),null,200).required("total").asLong()).isEqualTo(2);
    }
    @Test void financeReportSeparatesAttemptsFromReconciledEffectAndLinkedReversal()throws Exception{
        reportGrants();long instruction=cash();
        long payment=call(post(path()+"/payments"),token(101),payment(instruction,"SUCCESS",60,"report-success-"+slip),200).required("recordIds").get(0).asLong();
        var facts=call(get(reportPath()),token(101),null,200).required("totals");
        assertThat(facts.required("attempts").required("SUCCESS").asLong()).isEqualTo(1);
        assertThat(facts.required("unreconciledSuccesses").asLong()).isEqualTo(1);
        assertThat(facts.required("reconciledIncoming").asString()).isEqualTo("0");
        assertThat(facts.required("outstanding").required("amount").asString()).isEqualTo("100");
        var reconcile=request(version(),"report-reconcile-"+slip);reconcile.put("evidenceAssetId","601");
        call(post("/api/payroll-finance/payments/"+payment+"/reconciliations"),token(103),reconcile,200);
        var reverse=request(version(),"report-reverse-"+slip);reverse.put("paymentDate",LocalDate.now(ZoneOffset.UTC).toString());reverse.put("reference","report-reversal");reverse.put("evidenceAssetId","601");
        long reversal=call(post("/api/payroll-finance/payments/"+payment+"/reversals"),token(103),reverse,200).required("recordIds").get(0).asLong();
        reconcile=request(version(),"report-reconcile-reversal-"+slip);reconcile.put("evidenceAssetId","601");
        call(post("/api/payroll-finance/payments/"+reversal+"/reconciliations"),token(103),reconcile,200);
        facts=call(get(reportPath()),token(101),null,200).required("totals");
        assertThat(facts.required("reconciledIncoming").asString()).isEqualTo("60");
        assertThat(facts.required("reconciledReversals").asString()).isEqualTo("60");
        assertThat(facts.required("reconciliations").required("SUCCESS").asLong()).isEqualTo(1);
        assertThat(facts.required("reconciliations").required("REVERSED").asLong()).isEqualTo(1);
        assertThat(facts.required("instructionRevisions").asLong()).isEqualTo(1);
        assertThat(facts.required("outstanding").required("amount").asString()).isEqualTo("100");
    }
    @Test void financeReportUnavailableSourceAndInvalidFiltersCannotChangeNativeFacts()throws Exception{
        reportGrants();long logs=jdbc.queryForObject("select count(*) from audit_logs",Long.class);
        adapters.available=false;call(get(reportPath()),token(101),null,503);adapters.available=true;
        call(get(reportPath()+"&size=0"),token(101),null,400);
        call(get(reportPath()+"&size=101"),token(101),null,400);
        call(get(reportPath()+"&page=-1"),token(101),null,400);
        var empty=call(get("/api/reports/finance/payments?periodId=9223372036854775807"),token(101),null,200);
        assertThat(empty.required("items")).isEmpty();assertThat(empty.required("total").asLong()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs",Long.class)).isEqualTo(logs);
    }
    @Test void financeReportRechecksGrantRevokedWhileCanonicalReadIsPaused()throws Exception{
        reportGrants();adapters.selectedRead=new java.util.concurrent.CountDownLatch(1);adapters.selectedContinue=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();String token=token(101);
        var request=pool.submit(()->mvc.perform(get(reportPath()).header("Authorization","Bearer "+token)).andReturn().getResponse());
        try{
            assertThat(adapters.selectedRead.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->jdbc.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for update nowait"))
                .satisfies(failure->{
                    Throwable cause=failure;while(cause.getCause()!=null)cause=cause.getCause();
                    assertThat(cause).isInstanceOf(java.sql.SQLException.class);
                    assertThat(((java.sql.SQLException)cause).getSQLState()).isEqualTo("55P03");
                });
            jdbc.update("delete from role_permissions where role_id=970 and permission_id=(select id from permissions where code='payroll.view_report')");
            adapters.selectedContinue.countDown();
            var denied=request.get(10,java.util.concurrent.TimeUnit.SECONDS);assertThat(denied.getStatus()).isEqualTo(403);
            assertThat(denied.getContentAsString()).doesNotContain("employeeName","outstanding","payslipId");
        }finally{adapters.selectedContinue.countDown();pool.shutdownNow();reportGrants();}
    }
    @Test void adjustmentReportPreservesNativeStatusAndLineageWithoutFreshCalculationOrPosting()throws Exception{
        reportGrants();long handover=adjustmentHandover(111);
        long id=call(post("/api/payroll-finance/adjustments"),token(101),adjustmentDraft(handover,UUID.randomUUID().toString()),200).required("recordIds").get(0).asLong();
        var nativeRow=jdbc.queryForMap("select origin_period_id,target_period_id from payroll_adjustments where id=?",id);
        String report="/api/reports/finance/adjustments?periodId="+nativeRow.get("origin_period_id")+"&basis=ORIGIN";
        adapters.available=false;
        var read=call(get(report),token(101),null,200);var row=read.required("items").valueStream().filter(v->v.required("id").asString().equals(Long.toString(id))).findFirst().orElseThrow();
        assertThat(row.required("status").asString()).isEqualTo("DRAFT");assertThat(row.required("signedAmount").asString()).isEqualTo("20");
        assertThat(row.required("handoverId").asString()).isEqualTo(Long.toString(handover));assertThat(row.required("sourceFingerprint").asString()).hasSize(64);
        adapters.available=true;var submit=request(version(),UUID.randomUUID().toString());submit.put("action","SUBMIT");
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(101),submit,200);
        var approve=request(version(),UUID.randomUUID().toString());approve.put("action","APPROVE");
        call(post("/api/payroll-finance/adjustments/"+id+"/decision"),token(103),approve,200);
        String before=jdbc.queryForObject("select to_jsonb(a)::text from payroll_adjustments a where id=?",String.class,id);
        read=call(get(report),token(101),null,200);
        row=read.required("items").valueStream().filter(v->v.required("id").asString().equals(Long.toString(id))).findFirst().orElseThrow();
        assertThat(row.required("status").asString()).isEqualTo("APPROVED");assertThat(row.has("postedAmount")).isFalse();
        assertThat(jdbc.queryForObject("select to_jsonb(a)::text from payroll_adjustments a where id=?",String.class,id)).isEqualTo(before);
        var target=call(get("/api/reports/finance/adjustments?periodId="+nativeRow.get("target_period_id")+"&basis=TARGET"),token(101),null,200);
        assertThat(target.required("items").valueStream().filter(v->v.required("id").asString().equals(Long.toString(id))).count()).isEqualTo(1);
    }
    @Test void adjustmentReportChecksBothPeriodScopesBeforeCountsAndRejectsMissingAction()throws Exception{
        reportGrants();long handover=adjustmentHandover(112);
        long id=call(post("/api/payroll-finance/adjustments"),token(101),adjustmentDraft(handover,UUID.randomUUID().toString()),200).required("recordIds").get(0).asLong();
        long origin=jdbc.queryForObject("select origin_period_id from payroll_adjustments where id=?",Long.class,id);
        String path="/api/reports/finance/adjustments?periodId="+origin+"&basis=ORIGIN";
        jdbc.update("delete from role_permissions where role_id=970 and permission_id=(select id from permissions where code='payroll.view_adjustment')");
        call(get(path),token(101),null,403);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code='payroll.view_adjustment'");
        jdbc.update("update roles set default_scope='TEAM' where id=970");
        var scoped=call(get(path),token(101),null,200);
        assertThat(scoped.required("items").valueStream().noneMatch(v->v.required("id").asString().equals(Long.toString(id)))).isTrue();
        assertThat(scoped.required("items").valueStream().allMatch(v->v.required("employeeId").asString().equals("102"))).isTrue();
        call(get("/api/reports/finance/adjustments?periodId="+origin+"&basis=BOTH"),token(101),null,400);
    }
    @BeforeEach void fixture(){
        adapters.reset();
        new FinanceAdjustmentFixture(jdbc,transactions).prepare();
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            jdbc.update("insert into roles(id,code,name,default_scope) values(970,'FINANCE_TEST_ORG','Isolated Finance test','ORGANIZATION') on conflict(id) do nothing");
            jdbc.update("delete from role_permissions where role_id=970 and permission_id in(select id from permissions where code in ('payroll.view_report','payroll.view'))");
            jdbc.update("update roles set default_scope='ORGANIZATION' where id=970");
            jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code in ('payroll.view_payment','payroll.pay','payroll.reconcile_payment','payroll.reverse_payment','payroll.create_close_exception','payroll.approve_close_exception','payroll.view_adjustment','payroll.adjust','payroll.approve_adjustment','payroll.deliver_payslip','payroll.close_period','payroll.view_payslip') on conflict do nothing");
            jdbc.update("delete from role_permissions where role_id=970 and permission_id in(select id from permissions where code in ('payroll.view_protected','payroll.update_protected'))");
            for(long account:List.of(101L,103L,106L))jdbc.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) select ?,970,now()-interval '1 day',now()+interval '1 day',id,'isolated Finance grant' from user_accounts where username='apiowner' and not exists(select 1 from account_roles where account_id=? and role_id=970 and valid_to>now())",account,account);
            String code="FNC_"+UUID.randomUUID().toString().replace("-","").substring(0,16);
            long policy=jdbc.queryForObject("insert into payroll_policies(plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values(?,1,daterange(current_date-90,null,'[)'),601,601,601,106,now()) returning id",Long.class,code);
            period=jdbc.queryForObject("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values(?,?,date_trunc('month',current_date)::date,(date_trunc('month',current_date)+interval '1 month'-interval '1 day')::date,(date_trunc('month',current_date)+interval '1 month')::date,?) returning id",Long.class,code,code,policy);
            long snapshot=jdbc.queryForObject("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,?,601,601,106) returning id",Long.class,period,policy);
            jdbc.update("update payroll_source_snapshots set sealed_by_id=106,sealed_at=now() where id=?",snapshot);
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot,period);
            long run=jdbc.queryForObject("insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,calculation_version,gross_amount,deduction_amount,net_amount) values(?,?,1,101,clock_timestamp(),'TEST_ONLY_LEGACY',150,0,150) returning id",Long.class,period,snapshot);
            slip=jdbc.queryForObject("insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date) select ?,?,?,102,100,0,100,payout_target_date from payroll_periods where id=? returning id",Long.class,run,period,snapshot,period);
            protectedSlip=jdbc.queryForObject("insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date) select ?,?,?,105,50,0,50,payout_target_date from payroll_periods where id=? returning id",Long.class,run,period,snapshot,period);
            jdbc.update("update payroll_runs set status='IN_REVIEW',reviewed_by_id=101,reviewed_at=clock_timestamp() where id=?",run);
            jdbc.update("update payroll_runs set status='APPROVED',approved_by_id=103,approved_at=clock_timestamp(),approval_role_grant_id=(select id from account_roles where account_id=103 and role_id=102),approval_role_id=102,approval_permission_id=(select id from permissions where code='payroll.approve'),approval_scope='ORGANIZATION',approval_evidence_asset_id=601 where id=?",run);
            jdbc.update("update payroll_periods set status='APPROVED',selected_run_id=? where id=?",run,period);
        });
    }
    long cash()throws Exception{var r=request(version(),UUID.randomUUID().toString());r.put("method","CASH");return call(post(path()+"/instructions"),token(101),r,200).required("recordIds").get(0).asLong();}
    Map<String,Object> payment(long instruction,String status,int amount,String key)throws Exception{
        var r=request(version(),key);r.put("instructionId",Long.toString(instruction));r.put("status",status);r.put("amount",Integer.toString(amount));
        r.put("paymentDate",LocalDate.now(ZoneOffset.UTC).toString());r.put("reference",key);r.put("partialReason","isolated partial");r.put("evidenceAssetId","601");return r;
    }
    @Test void permissionsAreExplicitAndProtectedTargetsRequireIndependentProtectedGrant()throws Exception{
        assertThat(jdbc.queryForObject("select count(*) from role_permissions rp join permissions p on p.id=rp.permission_id where p.code in ('payroll.view_payment','payroll.reconcile_payment','payroll.reverse_payment','payroll.view_adjustment','payroll.approve_adjustment','payroll.create_close_exception','payroll.approve_close_exception','payroll.deliver_payslip','payroll.close_period') and rp.role_id<>970",Long.class)).isZero();
        call(get(path()),null,null,401);call(get(path()),token(108),null,403);detail(101);
        call(get("/api/payroll-finance/payslips/"+protectedSlip),token(101),null,403);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code='payroll.view_protected'");
        call(get("/api/payroll-finance/payslips/"+protectedSlip),token(101),null,200);
    }
    @Test void instructionAndPaymentReplayBindVersionRouteActorAndContent()throws Exception{
        long instruction=cash();var r=payment(instruction,"SUCCESS",60,"payment-"+slip);
        var first=call(post(path()+"/payments"),token(101),r,200);var replay=call(post(path()+"/payments"),token(101),r,200);
        assertThat(replay).isEqualTo(first);assertThat(version()).isEqualTo(first.required("version").asString());
        assertThat(detail(101).required("outstanding").required("outstanding_amount").asString()).isEqualTo("100");
        r.put("amount","61");call(post(path()+"/payments"),token(101),r,409);
        assertThat(jdbc.queryForObject("select count(*) from payroll_payment_records where payslip_id=?",Long.class,slip)).isEqualTo(1);
    }
    @Test void onlyIndependentReconciliationReducesDebtAndReversalRequiresOriginalRecorderIndependence()throws Exception{
        long instruction=cash();long payment=call(post(path()+"/payments"),token(101),payment(instruction,"SUCCESS",100,"success-"+slip),200).required("recordIds").get(0).asLong();
        var r=request(version(),"reconcile-"+slip);r.put("evidenceAssetId","601");
        call(post("/api/payroll-finance/payments/"+payment+"/reconciliations"),token(101),r,403);
        call(post("/api/payroll-finance/payments/"+payment+"/reconciliations"),token(103),r,200);
        assertThat(detail(101).required("outstanding").required("outstanding_amount").asString()).isEqualTo("0");
        var reverse=request(version(),"reverse-"+slip);reverse.put("paymentDate",LocalDate.now(ZoneOffset.UTC).toString());reverse.put("reference","reversal-"+slip);reverse.put("evidenceAssetId","601");
        call(post("/api/payroll-finance/payments/"+payment+"/reversals"),token(101),reverse,403);
        long reversed=call(post("/api/payroll-finance/payments/"+payment+"/reversals"),token(103),reverse,200).required("recordIds").get(0).asLong();
        r=request(version(),"reverse-reconcile-"+slip);r.put("evidenceAssetId","601");
        call(post("/api/payroll-finance/payments/"+reversed+"/reconciliations"),token(103),r,200);
        assertThat(detail(101).required("outstanding").required("outstanding_amount").asString()).isEqualTo("100");
    }
    @Test void sourceUnavailableFailsClosedAndPostEffectGrantRecheckRollsBackNativeRows()throws Exception{
        long instruction=cash();var r=payment(instruction,"SUCCESS",100,"rollback-"+slip);
        adapters.available=false;call(post(path()+"/payments"),token(101),r,503);adapters.available=true;
        adapters.expireGrant=true;
        var denied=mvc.perform(post(path()+"/payments").header("Authorization","Bearer "+token(101)).contentType("application/json").content(mapper.writeValueAsBytes(r))).andReturn().getResponse();
        assertThat(denied.getStatus()).as(denied.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(403);
        assertThat(jdbc.queryForObject("select count(*) from payroll_payment_records where payslip_id=?",Long.class,slip)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='PayrollFinance' and entity_id=? and action='PAYROLL_FINANCE_PAYMENT'",Long.class,slip)).isZero();
        call(post(path()+"/payments"),token(101),r,200);
    }
    @Test void selfAndOwnerCannotOperateAndClientCannotSupplyFinancialOrActorFields()throws Exception{
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) select 102,970,now()-interval '1 day',now()+interval '1 day',id,'self SoD test' from user_accounts where username='apiowner'");
        var r=request(version(),"self-"+slip);r.put("method","CASH");call(post(path()+"/instructions"),token(102),r,403);
        long owner=accounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId();call(post(path()+"/instructions"),token(owner),r,403);
        r.put("netAmount","100");call(post(path()+"/instructions"),token(101),r,400);
    }
    @Test void managementLevelAndUnrelatedOrganizationGrantCannotSupplyFinanceScope()throws Exception{
        jdbc.update("insert into management_level_permissions(management_level,permission_id,scope) select 'TEAM_MANAGER',id,'TEAM' from permissions where code='payroll.view_payment' on conflict do nothing");
        jdbc.update("delete from role_permissions where role_id=970 and permission_id=(select id from permissions where code='payroll.view_payment')");
        call(get(path()),token(101),null,403);
        jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code='payroll.view_payment'");
        jdbc.update("update roles set default_scope='TEAM' where id=970");
        jdbc.update("insert into roles(id,code,name,default_scope) values(971,'UNRELATED_ORG','Unrelated organization scope','ORGANIZATION') on conflict do nothing");
        jdbc.update("insert into role_permissions(role_id,permission_id) select 971,id from permissions where code in ('organization.view','payroll.view_protected') on conflict do nothing");
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) select 101,971,now()-interval '1 day',now()+interval '1 day',id,'test split grants' from user_accounts where username='apiowner'");
        String target="/api/payroll-finance/payslips/"+protectedSlip;
        call(get(target),token(101),null,403);
        try{
            jdbc.update("insert into role_permissions(role_id,permission_id) select 971,id from permissions where code='payroll.view_payment'");
            call(get(target),token(101),null,200);
        }finally{jdbc.update("delete from role_permissions where role_id=971 and permission_id=(select id from permissions where code='payroll.view_payment')");}
    }
    @Test void sessionRevocationPreventsFinancialReadAndDoesNotAffectOtherActor()throws Exception{
        String old=token(101);jdbc.update("update user_accounts set token_version=token_version+1 where id=101");
        call(get(path()),old,null,401);detail(103);
    }
    long proposeException(long target,String key)throws Exception{
        var detail=call(get("/api/payroll-finance/payslips/"+target),token(101),null,200);
        var request=request(detail.required("version").asString(),key);
        request.put("supplementaryExpectedDate",LocalDate.parse(detail.required("original_due_date").asString()).plusDays(5).toString());
        request.put("responsibleAccountId","103");request.put("evidenceAssetId","601");
        return call(post("/api/payroll-finance/payslips/"+target+"/close-exceptions"),token(101),request,200).required("recordIds").get(0).asLong();
    }
    void approveException(long target,long proposal,String key)throws Exception{
        String version=call(get("/api/payroll-finance/payslips/"+target),token(103),null,200).required("version").asString();
        var request=request(version,key);request.put("action","APPROVE");
        call(post("/api/payroll-finance/close-exceptions/"+proposal+"/decision"),token(103),request,200);
    }
    @Test void closeExceptionApprovalAppendsAndRejectedProposalDoesNotHideApprovedException()throws Exception{
        long proposed=proposeException(slip,"ce-"+slip);
        var self=request(version(),"ce-self-"+slip);self.put("action","APPROVE");
        call(post("/api/payroll-finance/close-exceptions/"+proposed+"/decision"),token(101),self,403);
        approveException(slip,proposed,"ce-approve-"+slip);
        String approved=detail(101).required("outstanding").required("close_exception_id").asString();
        long revised=proposeException(slip,"ce-next-"+slip);
        var reject=request(version(),"ce-reject-"+slip);reject.put("action","REJECT");adapters.available=false;
        call(post("/api/payroll-finance/close-exceptions/"+revised+"/decision"),token(103),reject,200);
        assertThat(detail(101).required("outstanding").required("close_exception_id").asString()).isEqualTo(approved);
        assertThat(jdbc.queryForObject("select approved_at from payroll_close_exceptions where id=?",java.sql.Timestamp.class,proposed)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from payroll_close_exceptions where payslip_id=?",Long.class,slip)).isEqualTo(3);
    }
    @Test void closeReadinessUsesFullRosterAndNeverLiftsOperationalHold()throws Exception{
        jdbc.update("insert into role_permissions(role_id,permission_id) select 970,id from permissions where code in ('payroll.view_protected','payroll.update_protected') on conflict do nothing");
        long first=proposeException(slip,"close-first-"+slip);approveException(slip,first,"close-first-approval-"+slip);
        long second=proposeException(protectedSlip,"close-second-"+slip);approveException(protectedSlip,second,"close-second-approval-"+slip);
        String route="/api/payroll-finance/periods/"+period+"/close-readiness";
        var ready=call(get(route),token(101),null,200);
        assertThat(ready.required("readiness").required("businessReady").asBoolean()).isTrue();
        assertThat(ready.required("readiness").required("operationalReady").asBoolean()).isFalse();
        var request=request(ready.required("version").asString(),"held-close-"+slip);
        call(post("/api/payroll-finance/periods/"+period+"/close"),token(101),request,503);
        assertThat(jdbc.queryForObject("select status from payroll_periods where id=?",String.class,period)).isEqualTo("APPROVED");
        jdbc.update("update roles set default_scope='DEPARTMENT' where id=970");call(get(route),token(101),null,403);
    }
    void publishFixture(){new TransactionTemplate(transactions).executeWithoutResult(tx->{
        long asset=jdbc.queryForObject("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('A',64),'text/html; charset=utf-8',1,'PAYSLIP',101,clock_timestamp()) returning id",Long.class,"test-only-artifact-"+UUID.randomUUID());
        jdbc.update("insert into payroll_payslip_publications(payslip_id,run_id,period_id,employee_id,published_by_id,published_at,artifact_asset_id) select id,run_id,period_id,employee_id,101,clock_timestamp(),? from payroll_payslips where id=?",asset,slip);
        jdbc.update("insert into payroll_payslip_document_events(payslip_id,run_id,period_id,employee_id,revision_no,operation,artifact_asset_id,template_version,actor_id,reason) select id,run_id,period_id,employee_id,1,'PUBLISH',?,'M03/1',101,'isolated artifact metadata' from payroll_payslips where id=?",asset,slip);
        jdbc.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) values('PayrollPayslip',?,'PAYSLIP_PUBLISH',101,'member101','{\"values\":{\"documentRevision\":\"1\"}}'::jsonb,'isolated publication',clock_timestamp() at time zone 'UTC')",slip);
    });}
    @Test void secureDeliveryBindsRecipientArtifactExpiryAndAuditWithoutChangingAccountOrDebt()throws Exception{
        publishFixture();String accountBefore=jdbc.queryForObject("select to_jsonb(a)::text from user_accounts a where id=102",String.class);
        var recipients=call(get(path()+"/delivery-recipients"),token(101),null,200);
        var request=request(recipients.required("version").asString(),"delivery-"+slip);request.put("documentRevision",1);
        request.put("recipientReference",recipients.required("recipients").get(0).required("reference").asString());
        var prepared=call(post(path()+"/deliveries"),token(101),request,200);
        assertThat(call(post(path()+"/deliveries"),token(101),request,200)).isEqualTo(prepared);assertThat(adapters.deliveries).hasSize(1);
        String reference=prepared.required("recordIds").get(0).asString();
        var receipt=request(version(),"receipt-"+slip);receipt.put("receiptReference","verified-receipt-"+slip);
        call(post("/api/payroll-finance/deliveries/"+reference+"/receipts"),token(103),receipt,200);
        var history=call(get(path()+"/deliveries"),token(101),null,200);assertThat(history.size()).isEqualTo(2);
        assertThat(history.toString()).doesNotContain("storage","identityProof","artifactDigest","recipientReference");
        assertThat(jdbc.queryForObject("select to_jsonb(a)::text from user_accounts a where id=102",String.class)).isEqualTo(accountBefore);
        assertThat(jdbc.queryForObject("select count(*) from payroll_payment_records where payslip_id=?",Long.class,slip)).isZero();
    }
    @Test void evidencePickerIsScopedAndDeliveryRejectsUnverifiedRecipientOrStaleDocument()throws Exception{
        call(get(path()+"/evidence").param("purpose","PAYMENT_ATTEMPT"),token(108),null,403);
        assertThat(call(get(path()+"/evidence").param("purpose","PAYMENT_ATTEMPT"),token(101),null,200).get(0).required("assetId").asString()).isEqualTo("601");
        publishFixture();var r=request(version(),"bad-recipient-"+slip);r.put("documentRevision",1);r.put("recipientReference","unverified");
        call(post(path()+"/deliveries"),token(101),r,403);assertThat(adapters.deliveries).isEmpty();
        r.put("recipientReference","person-102");r.put("documentRevision",2);r.put("idempotencyKey","stale-doc-"+slip);
        call(post(path()+"/deliveries"),token(101),r,409);assertThat(adapters.deliveries).isEmpty();
    }
}
