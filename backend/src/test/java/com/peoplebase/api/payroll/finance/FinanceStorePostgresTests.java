package com.peoplebase.api.payroll.finance;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.json.JsonMapper;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Synthetic legacy bookkeeping only. Explicitly verifies it is not a complete modern approved source.
 * No operational permit, modern calculation proof, Finance action permission or HOLD release is implied. */
@Tag("integration")
@Tag("postgres")
@Tag("concurrency")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class FinanceStorePostgresTests {
    static Connection connection;static FinanceStore store;static FinanceSettlementStore settlement;
    static FinanceAuditStore audit;
    static FinanceExceptionStore exceptions;
    static long slip,positiveSlip;
    @BeforeAll static void prepare()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url"),schema="finance_native_reader";
        Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).load().migrate();
        connection=DriverManager.getConnection(url,"entity_test","");
        try(var statement=connection.createStatement()){
            statement.execute("set search_path to "+schema+",public");
            statement.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','isolated-native-fixture','ACTIVE',now(),now())");
        }
        ScriptUtils.executeSqlScript(connection,new ClassPathResource("api-fixture.sql"));
        ScriptUtils.executeSqlScript(connection,new ClassPathResource("api-contract-payroll.sql"));
        var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
        store=new FinanceStore(jdbc,JsonMapper.builder().findAndAddModules().build());
        settlement=new FinanceSettlementStore(store,new PayrollRunStore(jdbc));
        audit=new FinanceAuditStore(store,new PayrollRunStore(jdbc));
        exceptions=new FinanceExceptionStore(store,settlement);
        connection.setAutoCommit(false);
        try{
            long run=jdbc.queryForObject("insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,calculation_version,gross_amount,deduction_amount,net_amount) values(601,601,1,101,clock_timestamp(),'TEST-ONLY-LEGACY',100,0,100) returning id",Long.class);
            slip=jdbc.queryForObject("insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date) values(?,601,601,102,0,0,0,current_date) returning id",Long.class,run);
            positiveSlip=jdbc.queryForObject("insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date) values(?,601,601,104,100,0,100,current_date) returning id",Long.class,run);
            jdbc.update("update payroll_runs set status='IN_REVIEW',reviewed_by_id=101,reviewed_at=clock_timestamp() where id=?",run);
            jdbc.update("update payroll_runs set status='APPROVED',approved_by_id=103,approved_at=clock_timestamp(),approval_role_grant_id=(select id from account_roles where account_id=103 and role_id=102),approval_role_id=102,approval_permission_id=(select id from permissions where code='payroll.approve'),approval_scope='ORGANIZATION',approval_evidence_asset_id=601 where id=?",run);
            jdbc.update("update payroll_periods set status='APPROVED',selected_run_id=? where id=601",run);
            connection.commit();
        }catch(Throwable error){connection.rollback();throw error;}finally{connection.setAutoCommit(true);}
    }
    @BeforeEach void begin()throws Exception {connection.setAutoCommit(false);}
    @AfterEach void rollback()throws Exception {connection.rollback();connection.setAutoCommit(true);}
    @AfterAll static void close()throws Exception {if(connection!=null)connection.close();}
    @Test void readsExactSelectedTupleButNeverTreatsLegacyAsModernCompleteProof(){
        var row=store.slip(slip,false);assertThat(store.number(row,"period_id")).isEqualTo(601);
        assertThat(row.get("run_status")).isEqualTo("APPROVED");assertThat(store.number(row,"workflow_version")).isZero();
        assertThat(row.get("complete")).isEqualTo(false);assertThat(store.money(row,"net_amount")).isZero();
        assertThat(store.selected(601L)).hasSize(2);assertThat(store.selected(602L)).isEmpty();assertThat(store.periods()).hasSize(2);
    }
    @Test void zeroNetBookkeepingHasNoFakePaymentOrLedgerAndNoInventedDocument(){
        var balance=store.outstanding(slip);assertThat(store.money(balance,"outstanding_amount")).isZero();
        assertThat(balance.get("settlement_status")).isEqualTo("ZERO_BALANCE_SETTLED");
        assertThat(store.instructions(slip)).isEmpty();assertThat(store.payments(slip)).isEmpty();assertThat(store.ledger(slip)).isEmpty();
        assertThat(store.currentDocument(slip)).isNull();assertThat(store.exceptions(slip)).isEmpty();assertThat(store.adjustments(102,null)).isEmpty();assertThat(store.handovers(slip)).isEmpty();
    }
    @Test void serializesBigintLineageAndMoneyWithoutJavascriptRounding(){
        var row=store.one("select 9223372036854775807::bigint as id,9007199254740993::numeric as amount");
        assertThat(row.get("id")).isEqualTo("9223372036854775807");assertThat(store.number(row,"id")).isEqualTo(Long.MAX_VALUE);
        assertThat(row.get("amount")).isEqualTo("9007199254740993");assertThat(store.json.writeValueAsString(row)).contains("\"id\":\"9223372036854775807\"","\"amount\":\"9007199254740993\"");
    }
    private long cash(){return settlement.instruction(positiveSlip,0,"CASH",null,101,Instant.now());}
    private FinanceSettlementStore.Attempt attempt(long instruction,String status,int amount,Long previous,String key){
        return new FinanceSettlementStore.Attempt(positiveSlip,instruction,status,BigDecimal.valueOf(amount),LocalDate.now(ZoneOffset.UTC),
            "isolated-evidence-"+key,601L,"synthetic partial payment",previous,key,101,Instant.now());
    }
    private FinanceAuditStore.Command command(String key,Object request){
        return new FinanceAuditStore.Command("PAYROLL_FINANCE_PAYMENT",positiveSlip,101,key,audit.requestDigest(request));
    }
    private FinanceAuditStore.Trail trail(long recordId){
        return new FinanceAuditStore.Trail("before","after",List.of(Long.toString(recordId)),List.of(),"TEST_ONLY",
            null,null,null,List.of(),null,null,null);
    }
    private long proposal(int expected,int days){return exceptions.propose(positiveSlip,expected,
        store.day(store.slip(positiveSlip,false),"original_due_date").plusDays(days),106,601,"isolated exception proposal",101,Instant.now());}
    private FinanceExceptionStore.ApprovalTuple approval(long account){
        return new FinanceExceptionStore.ApprovalTuple(account,
            store.jdbc.queryForObject("select id from account_roles where account_id=103 and role_id=102",Long.class),102,
            store.jdbc.queryForObject("select id from permissions where code='payroll.approve'",Long.class),Instant.now());
    }
    @Test void instructionRevisionsAppendAndStaleRevisionCannotOverwriteHistory(){
        long first=cash();long second=settlement.instruction(positiveSlip,1,"BANK_TRANSFER",601L,101,Instant.now());
        assertThat(second).isNotEqualTo(first);assertThat(store.instructions(positiveSlip)).hasSize(2);
        assertThat(store.instruction(first).get("method")).isEqualTo("CASH");
        assertThatThrownBy(()->settlement.instruction(positiveSlip,1,"CASH",null,101,Instant.now())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->settlement.instruction(positiveSlip,2,"CASH",601L,101,Instant.now())).isInstanceOf(BusinessRuleException.class);
        assertThat(store.instructions(positiveSlip)).hasSize(2);
    }
    @Test void pendingResolvesOnceAndFailedRetryUsesNewAttemptInsteadOfReopeningHistory(){
        long instruction=cash();long pending=settlement.attempt(attempt(instruction,"PENDING",60,null,"pending"));
        long failed=settlement.attempt(attempt(instruction,"FAILED",60,pending,"failed"));
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"SUCCESS",60,pending,"resolve-twice"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"SUCCESS",60,failed,"reopen-failed"))).isInstanceOf(ConflictException.class);
        long success=settlement.attempt(attempt(instruction,"SUCCESS",60,null,"new-retry"));
        assertThat(store.payment(success).get("preceding_attempt_id")).isNull();
        assertThat(store.payment(failed).get("status")).isEqualTo("FAILED");assertThat(store.payment(pending).get("status")).isEqualTo("PENDING");
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
        assertThat(store.ledger(positiveSlip)).isEmpty();
    }
    @Test void pendingReservationIsReleasedOnlyForItsOwnResolution(){
        long instruction=cash();long pending=settlement.attempt(attempt(instruction,"PENDING",60,null,"reserve"));
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"SUCCESS",50,null,"over-reserve"))).isInstanceOf(ConflictException.class);
        settlement.attempt(attempt(instruction,"SUCCESS",60,pending,"resolve"));
        settlement.attempt(attempt(instruction,"PENDING",40,null,"remaining"));
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"PENDING",1,null,"over-again"))).isInstanceOf(ConflictException.class);
        assertThat(store.ledger(positiveSlip)).isEmpty();
    }
    @Test void successDoesNotReduceDebtUntilReconciledAndPartialPaymentsNeverOverpay(){
        long instruction=cash();long first=settlement.attempt(attempt(instruction,"SUCCESS",60,null,"success-60"));
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
        var entry=settlement.reconcile(first,601,103,Instant.now());
        assertThat(store.number(entry,"entry_no")).isEqualTo(1);assertThat(store.money(entry,"balance_after")).isEqualByComparingTo("40");
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"SUCCESS",41,null,"overpayment"))).isInstanceOf(ConflictException.class);
        long last=settlement.attempt(attempt(instruction,"SUCCESS",40,null,"success-40"));
        settlement.reconcile(last,601,103,Instant.now());
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isZero();
        assertThat(store.outstanding(positiveSlip).get("settlement_status")).isEqualTo("SETTLED");
        assertThat(store.slip(positiveSlip,false).get("period_status")).isEqualTo("APPROVED");
    }
    @Test void reversalPreservesOriginalLineageAndOnlyReconciliationRestoresDebt(){
        long instruction=cash();long success=settlement.attempt(attempt(instruction,"SUCCESS",100,null,"original"));
        long reversal=settlement.reverse(success,LocalDate.now(ZoneOffset.UTC),"reversal-evidence",601,"reverse",106,Instant.now());
        assertThatThrownBy(()->settlement.reconcile(reversal,601,103,Instant.now())).isInstanceOf(ConflictException.class);
        settlement.reconcile(success,601,103,Instant.now());
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isZero();
        var original=store.payment(success);var reversed=store.payment(reversal);
        assertThat(store.number(reversed,"original_success_id")).isEqualTo(success);
        assertThat(reversed.get("amount")).isEqualTo(original.get("amount"));
        assertThat(reversed.get("original_payment_date")).isEqualTo(original.get("payment_date"));
        assertThat(store.payment(success).get("status")).isEqualTo("SUCCESS");
        var entry=settlement.reconcile(reversal,601,103,Instant.now());
        assertThat(store.number(entry,"original_entry_no")).isEqualTo(1);assertThat(store.number(entry,"entry_no")).isEqualTo(2);
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
        assertThat(store.ledger(positiveSlip)).hasSize(2);
    }
    @Test void zeroNetNeverProducesFakePaymentAndPendingCannotEnterLedger(){
        long zeroInstruction=settlement.instruction(slip,0,"CASH",null,101,Instant.now());
        var zero=new FinanceSettlementStore.Attempt(slip,zeroInstruction,"SUCCESS",BigDecimal.ONE,LocalDate.now(ZoneOffset.UTC),"fake",601L,null,null,"fake",101,Instant.now());
        assertThatThrownBy(()->settlement.attempt(zero)).isInstanceOf(ConflictException.class);
        assertThat(store.payments(slip)).isEmpty();assertThat(store.ledger(slip)).isEmpty();
        long pending=settlement.attempt(attempt(cash(),"PENDING",100,null,"still-pending"));
        assertThatThrownBy(()->settlement.reconcile(pending,601,103,Instant.now())).isInstanceOf(ConflictException.class);
        assertThat(store.ledger(positiveSlip)).isEmpty();
    }
    @Test void nativeUniqueIdempotencyPreventsDuplicatePaymentRecords(){
        long instruction=cash();settlement.attempt(attempt(instruction,"FAILED",10,null,"native-idempotency"));
        assertThatThrownBy(()->settlement.attempt(attempt(instruction,"FAILED",10,null,"native-idempotency")))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void transactionRollbackRemovesInstructionAttemptAndReconciliationTogether()throws Exception {
        long instruction=cash();long success=settlement.attempt(attempt(instruction,"SUCCESS",100,null,"rollback"));
        settlement.reconcile(success,601,103,Instant.now());
        var command=command("rollback-audit",Map.of("payment",Long.toString(success)));
        var receipt=audit.append(command,trail(success),"isolated atomic rollback",Instant.now());
        assertThat(audit.replay(command)).isEqualTo(receipt);
        connection.rollback();
        assertThat(store.instructions(positiveSlip)).isEmpty();assertThat(store.payments(positiveSlip)).isEmpty();assertThat(store.ledger(positiveSlip)).isEmpty();
        assertThat(audit.replay(command)).isNull();
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
        assertThat(store.slip(positiveSlip,false).get("run_status")).isEqualTo("APPROVED");
    }
    @Test void auditReplayBindsExactActorActionTargetAndCanonicalRequestWithoutLoggingRawRequest(){
        var first=new LinkedHashMap<String,Object>();first.put("reference","private-evidence-reference");first.put("amount",100);
        var reordered=new LinkedHashMap<String,Object>();reordered.put("amount",100);reordered.put("reference","private-evidence-reference");
        var command=command("exact-replay",first);
        assertThat(audit.requestDigest(reordered)).isEqualTo(command.requestDigest());
        var receipt=audit.append(command,trail(123),"isolated replay",Instant.now());
        assertThat(audit.replay(command)).isEqualTo(receipt);
        assertThat(store.one("select after_data::text as data from audit_logs where id=?",receipt.auditId()).get("data").toString())
            .doesNotContain("private-evidence-reference");
        assertThatThrownBy(()->audit.replay(new FinanceAuditStore.Command(command.action(),positiveSlip,103,command.requestKey(),command.requestDigest())))
            .isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->audit.replay(new FinanceAuditStore.Command("PAYROLL_FINANCE_RECONCILE",positiveSlip,101,command.requestKey(),command.requestDigest())))
            .isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->audit.replay(new FinanceAuditStore.Command(command.action(),slip,101,command.requestKey(),command.requestDigest())))
            .isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->audit.replay(command("exact-replay",Map.of("amount",99)))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->audit.append(command,trail(124),"duplicate",Instant.now())).isInstanceOf(ConflictException.class);
    }
    @Test void missingAuditActorRollsBackNativeChangesRatherThanLeavingUnauditedPayment()throws Exception {
        long success=settlement.attempt(attempt(cash(),"SUCCESS",100,null,"audit-missing-actor"));
        var command=new FinanceAuditStore.Command("PAYROLL_FINANCE_PAYMENT",positiveSlip,999999,"missing-actor",audit.requestDigest(Map.of("payment",success)));
        assertThatThrownBy(()->audit.append(command,trail(success),"missing actor",Instant.now())).isInstanceOf(ConflictException.class);
        connection.rollback();assertThat(store.payments(positiveSlip)).isEmpty();assertThat(store.instructions(positiveSlip)).isEmpty();
        assertThat(audit.replay(command)).isNull();
    }
    @Test void nativeAuditCannotBeRewrittenAfterReceiptWasRecorded(){
        var receipt=audit.append(command("immutable-audit",Map.of("amount",100)),trail(123),"immutable evidence",Instant.now());
        assertThatThrownBy(()->store.jdbc.update("update audit_logs set reason='changed' where id=?",receipt.auditId()))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void exceptionProposalsAppendVersionsWithoutChangingOriginalDueOrOutstanding(){
        var original=store.outstanding(positiveSlip);long first=proposal(0,5);long second=proposal(1,7);
        assertThat(second).isNotEqualTo(first);assertThat(store.exceptions(positiveSlip)).hasSize(2);
        assertThat(store.exception(first,false).get("approved_at")).isNull();
        var current=store.outstanding(positiveSlip);
        assertThat(current.get("close_exception_id")).isNull();assertThat(current.get("original_due_date")).isEqualTo(original.get("original_due_date"));
        assertThat(store.money(current,"outstanding_amount")).isEqualByComparingTo("100");
        assertThatThrownBy(()->proposal(1,8)).isInstanceOf(ConflictException.class);
    }
    @Test void approvingExceptionAppendsExactProposalAndNewUnapprovedVersionCannotHideIt(){
        long proposal=proposal(0,5);var before=store.exception(proposal,false);
        long approved=exceptions.approve(proposal,1,approval(103));var after=store.exception(approved,false);
        assertThat(approved).isNotEqualTo(proposal);assertThat(store.number(after,"version_no")).isEqualTo(2);
        for(String key:List.of("payslip_id","run_id","period_id","employee_id","original_due_date","supplementary_expected_date",
                "outstanding_amount","responsible_by_id","reason","evidence_asset_id","made_by_id","made_at"))
            assertThat(after.get(key)).as(key).isEqualTo(before.get(key));
        assertThat(store.exception(proposal,false).get("approved_at")).isNull();
        assertThat(store.number(store.outstanding(positiveSlip),"close_exception_id")).isEqualTo(approved);
        proposal(2,7);
        assertThat(store.number(store.outstanding(positiveSlip),"close_exception_id")).isEqualTo(approved);
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
        assertThat(store.slip(positiveSlip,false).get("period_status")).isEqualTo("APPROVED");
    }
    @Test void exceptionApprovalRejectsSelfApprovalSupersededProposalOrChangedObligation(){
        long first=proposal(0,5);
        assertThatThrownBy(()->exceptions.approve(first,1,approval(101))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        long second=proposal(1,6);
        assertThatThrownBy(()->exceptions.approve(first,2,approval(103))).isInstanceOf(ConflictException.class);
        long success=settlement.attempt(attempt(cash(),"SUCCESS",40,null,"debt-changed"));
        settlement.reconcile(success,601,103,Instant.now());
        assertThatThrownBy(()->exceptions.approve(second,2,approval(103))).isInstanceOf(ConflictException.class);
        assertThat(store.outstanding(positiveSlip).get("close_exception_id")).isNull();
    }
    @Test void exceptionApprovalAndAuditRollbackTogetherWithoutClosingPeriod()throws Exception {
        long proposed=proposal(0,5);long approved=exceptions.approve(proposed,1,approval(103));
        var command=new FinanceAuditStore.Command("PAYROLL_FINANCE_CLOSE_EXCEPTION",positiveSlip,103,"exception-approval",audit.requestDigest(Map.of("proposal",proposed)));
        audit.append(command,trail(approved),"isolated exception approval",Instant.now());
        connection.rollback();
        assertThat(store.exceptions(positiveSlip)).isEmpty();assertThat(audit.replay(command)).isNull();
        assertThat(store.outstanding(positiveSlip).get("close_exception_id")).isNull();
        assertThat(store.slip(positiveSlip,false).get("period_status")).isEqualTo("APPROVED");
    }
    @Test void nativeExceptionApprovalHistoryCannotBeOverwritten(){
        long proposed=proposal(0,5);long approved=exceptions.approve(proposed,1,approval(103));
        assertThatThrownBy(()->store.jdbc.update("update payroll_close_exceptions set supplementary_expected_date=supplementary_expected_date+1 where id=?",approved))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void approvedSoDBlocksSelfAndSystemOwnerBeforeAnyFinancialWrite(){
        long owner=store.jdbc.queryForObject("select id from user_accounts where account_type='SYSTEM_OWNER'",Long.class);
        for(long actor:List.of(104L,owner)) {
            assertThatThrownBy(()->settlement.instruction(positiveSlip,0,"CASH",null,actor,Instant.now()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            assertThatThrownBy(()->exceptions.propose(positiveSlip,0,LocalDate.now(ZoneOffset.UTC).plusDays(5),106,601,"self or owner",actor,Instant.now()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        }
        assertThat(store.instructions(positiveSlip)).isEmpty();assertThat(store.exceptions(positiveSlip)).isEmpty();
        long proposed=proposal(0,5);
        assertThatThrownBy(()->exceptions.approve(proposed,1,approval(104)))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(store.exception(proposed,false).get("approved_at")).isNull();
    }
    @Test void reconciliationAndReversalAreIndependentFromOriginalSuccessRecorder(){
        long success=settlement.attempt(attempt(cash(),"SUCCESS",100,null,"sod-original"));
        assertThatThrownBy(()->settlement.reconcile(success,601,101,Instant.now()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(()->settlement.reverse(success,LocalDate.now(ZoneOffset.UTC),"self reversal",601,"sod-bad",101,Instant.now()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(store.payments(positiveSlip)).hasSize(1);assertThat(store.ledger(positiveSlip)).isEmpty();
        settlement.reconcile(success,601,103,Instant.now());
        long reversed=settlement.reverse(success,LocalDate.now(ZoneOffset.UTC),"verified reversal",601,"sod-reverse",106,Instant.now());
        assertThatThrownBy(()->settlement.reconcile(reversed,601,101,Instant.now()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        // Approved SoD compares with SUCCESS recorder, not with the reversal recorder.
        settlement.reconcile(reversed,601,106,Instant.now());
        assertThat(store.money(store.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
    }
    @Test @Order(Integer.MAX_VALUE)
    void competingWriterFailsFastThenRereadsReservationsAfterWinnerCommits()throws Exception {
        long instruction=cash();settlement.attempt(attempt(instruction,"SUCCESS",60,null,"winner-60"));
        try(var other=DriverManager.getConnection(System.getProperty("entity.test.upgrade.url"),"entity_test","")){
            other.createStatement().execute("set search_path to finance_native_reader,public");other.setAutoCommit(false);
            var jdbc=new JdbcTemplate(new SingleConnectionDataSource(other,true));
            var secondStore=new FinanceStore(jdbc,store.json);var second=new FinanceSettlementStore(secondStore,new PayrollRunStore(jdbc));
            assertThatThrownBy(()->second.attempt(attempt(instruction,"SUCCESS",50,null,"loser-50"))).isInstanceOf(ConflictException.class);
            other.rollback();connection.commit();
            assertThatThrownBy(()->second.attempt(attempt(instruction,"SUCCESS",50,null,"stale-after-winner"))).isInstanceOf(ConflictException.class);
            second.attempt(attempt(instruction,"SUCCESS",40,null,"retry-40"));other.commit();
            assertThat(secondStore.payments(positiveSlip)).hasSize(2);
            assertThat(secondStore.money(secondStore.outstanding(positiveSlip),"outstanding_amount")).isEqualByComparingTo("100");
            assertThat(secondStore.ledger(positiveSlip)).isEmpty();
        }
    }
    @Test void businessTimezoneIsLocalToTransactionAndPinsApprovedRevision()throws Exception {
        var jdbc=store.jdbc;
        String original=jdbc.queryForObject("select current_setting('TimeZone')",String.class);
        connection.rollback();connection.setAutoCommit(true);
        jdbc.queryForObject("select set_config('TimeZone','America/New_York',false)",String.class);
        connection.setAutoCommit(false);
        try {
            var instant=jdbc.queryForObject("select transaction_timestamp()",Timestamp.class).toInstant();
            var row=store.one("select id,revision,version,business_timezone from organization_settings where singleton_key=1");
            var selected=new com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext(store.number(row,"id"),
                (String)row.get("business_timezone"),instant.atZone(ZoneId.of((String)row.get("business_timezone"))).toLocalDate(),instant);
            var time=new FinanceBusinessTime(null,jdbc,Clock.fixed(instant,ZoneOffset.UTC));
            var pinned=time.pin(selected);
            assertThat(pinned.revision()).isEqualTo(store.number(row,"revision"));
            assertThat(pinned.settingsVersion()).isEqualTo(store.number(row,"version"));
            assertThat(jdbc.queryForObject("select current_setting('TimeZone')",String.class)).isEqualTo(selected.timezone());
            assertThat(jdbc.queryForObject("select CURRENT_DATE",java.sql.Date.class).toLocalDate()).isEqualTo(pinned.date());
            connection.rollback();
            assertThat(jdbc.queryForObject("select current_setting('TimeZone')",String.class)).isEqualTo("America/New_York");
        }finally {
            connection.rollback();connection.setAutoCommit(true);
            jdbc.queryForObject("select set_config('TimeZone',?,false)",String.class,original);
            connection.setAutoCommit(false);
        }
    }
    @Test void immutableAuditInstantsRemainUtcAcrossSessionAndJvmTimezones(){
        var instant=Instant.parse("2026-12-30T00:00:00.123456Z");
        store.jdbc.queryForObject("select set_config('TimeZone','Asia/Bangkok',true)",String.class);
        var receipt=audit.append(command("timezone-audit",Map.of("amount",100)),trail(123),"UTC audit chronology",instant);
        var event=store.events("PayrollFinance",positiveSlip).stream().filter(e->store.number(e,"id")==receipt.auditId()).findFirst().orElseThrow();
        assertThat(store.instant(event,"occurred_at")).isEqualTo(instant);
    }
    @Test void transactionDateBeforeClockMidnightFailsClosedWithoutChangingDebt(){
        var instant=store.jdbc.queryForObject("select transaction_timestamp()",Timestamp.class).toInstant().plusSeconds(86400);
        var row=store.one("select id,business_timezone from organization_settings where singleton_key=1");
        String zone=(String)row.get("business_timezone");
        var selected=new com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext(store.number(row,"id"),zone,
            instant.atZone(ZoneId.of(zone)).toLocalDate(),instant);
        var time=new FinanceBusinessTime(null,store.jdbc,Clock.fixed(instant,ZoneOffset.UTC));
        assertThatThrownBy(()->time.pin(selected)).isInstanceOf(ConflictException.class);
        assertThat(store.payments(slip)).isEmpty();assertThat(store.ledger(slip)).isEmpty();
    }
}
