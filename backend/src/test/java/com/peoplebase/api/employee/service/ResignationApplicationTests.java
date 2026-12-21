package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.dto.Resignation.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.security.access.AccessDeniedException;
import static org.mockito.Mockito.*;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.common.exception.ConflictException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

@Tag("acceptance")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@EnabledIfEnvironmentVariable(named="LIFE05_ISOLATED",matches="true")
class ResignationApplicationTests {
    private static final String OWNER="lifefixture";
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate tx;
    @Autowired ResignationWorkflow service;
    @Autowired ResignationQuery query;
    @MockitoSpyBean Clock clock;
    @MockitoSpyBean EmployeeIdentityService calendar;
    private LocalDate day;
    private Instant now;

    @BeforeEach void guard() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                and inet_server_addr()=inet '127.0.0.1' and exists(select from roles where code='LAB_RES_HEAD')
                and exists(select from user_accounts where username='lifefixture' and account_type='SYSTEM_OWNER')
                and exists(select from employees where id=9008 and company_email='actor8@example.test')
                and exists(select from flyway_schema_history where version='59' and success and checksum=555826389)
                """,Boolean.class)).isTrue();
        now=clock.instant();
        day=calendar.businessDate(now);
    }

    private void advance(int days) {
        Instant future=now.plus(Duration.ofDays(days));
        doReturn(future).when(clock).instant();
        doReturn(day.plusDays(days)).when(calendar).authorizationDate(any(Instant.class));
    }

    private List<String> digest(String... tables) {
        return java.util.Arrays.stream(tables).map(table->sql.queryForObject("""
                select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),''))
                from """+" "+table+" t",String.class)).toList();
    }

    private void rollback(Outcome d,String action,String... tables) {
        rollbackWrite(()->service.command(OWNER,d.id(),action,
                new Command(d.version(),true,"Synthetic rollback",null,null,true)),tables);
    }

    private void rollbackWrite(Runnable write,String... tables) {
        var sources=new String[]{"employees","employee_status_periods","workflow_requests","temporary_inactive_requests","resignation_requests","account_action_tokens",
                "approval_tasks","approval_decisions","approval_routing_events","workflow_applications","workflow_issues",
                "manager_assignments","employee_assignments","account_roles","user_accounts","audit_logs"};
        var before=digest(sources);
        for (String table:tables) {
            // Fault injection belongs to this rollback transaction and never persists in the lab.
            assertThatThrownBy(()->tx.executeWithoutResult(s->{
                sql.execute("""
                        create function pg_temp.rs_test_failure() returns trigger language plpgsql as $$
                        begin raise exception 'Synthetic rollback'; end $$
                        """);
                sql.execute("create trigger rs_fail after insert or update on "+table+
                        " for each row execute function pg_temp.rs_test_failure()");
                write.run();
            })).hasStackTraceContaining("Synthetic rollback");
            assertThat(digest(sources)).as(table).isEqualTo(before);
        }
    }

    private static String user(int n) { return n==0?OWNER:"actor"+n+"@example.test"; }

    private Command input(Outcome d,Availability a,String action) {
        boolean task=java.util.Set.of("approve","reject","reroute").contains(action);
        return new Command(d.version(),true,"Synthetic "+action,task?a.taskId():null,task?a.taskVersion():null,false);
    }

    private Outcome command(int n,Outcome d,String action) {
        var a=service.actions(user(n),d.id(),d.version());
        return service.command(user(n),d.id(),action,input(d,a,action));
    }

    private Outcome draft(int actor,long employee) {
        return service.save(user(actor),null,new Draft(employee,day,"Synthetic resignation",null));
    }

    private Outcome approve(long employee,int manager) {
        var reviewed=command(manager,command(0,draft(0,employee),"submit"),"approve");
        var result=command(5,reviewed,"approve");
        assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(result.blocked()).isNull();
        assertThat(service.actions(OWNER,result.id(),result.version()).evidenceComplete()).isTrue();
        return result;
    }

    private long count(String sqlText,Object...args) {
        return sql.queryForObject(sqlText,Long.class,args);
    }

    @Test @Order(-2) void directHrRequiresTwoVacanciesThroughFinalReview() {
        tx.executeWithoutResult(s->{
            // Simulate the two vacancies only within this isolated transaction.
            assertThat(sql.update("update manager_assignments set effective_to=? where manager_id in (9001,9002) and effective_to is null",day)).isEqualTo(2);
            var d=command(0,draft(0,9003),"submit");
            assertThat(query.detail(OWNER,d.id()).history().approvals().getFirst().code()).isEqualTo("RES_HR");
            assertThat(service.actions(user(5),d.id(),d.version()).actions()).contains("approve");
            sql.update("update manager_assignments set effective_to=null where manager_id=9001 and effective_to=?",day);
            var changed=service.actions(user(5),d.id(),d.version());
            assertThat(changed.actions()).doesNotContain("approve");
            assertThat(changed.problem()).isEqualTo("AUTHORITY_CHANGED");
            s.setRollbackOnly();
        });
    }

    @Test @Order(-1) void temporaryManagerAndMissingPermissionCannotBypassManagerStep() {
        tx.executeWithoutResult(s->{
            var draft=temporary.save(OWNER,null,new com.peoplebase.api.employee.dto.TemporaryInactive.Draft(
                    9001L,day,day.plusDays(3),"Synthetic manager leave",null));
            var started=ti(0,ti(5,ti(2,ti(0,draft,"submit"),"approve"),"approve"),"apply");
            assertThat(started.blocked()).isNull();
            var request=command(0,draft(0,9101),"submit");
            assertThat(service.actions(user(2),request.id(),request.version()).actions()).contains("approve");
            assertThat(command(0,request,"cancel").status()).isEqualTo("CANCELLED");
            assertThat(sql.update("""
                    delete from role_permissions p using roles r,permissions v where p.role_id=r.id
                    and r.code='LAB_RES_DEPT' and p.permission_id=v.id and v.code='resignation.decide_manager'
                    """)).isOne();
            var blocked=command(0,draft(0,9101),"submit");
            assertThat(blocked.blocked()).isNotNull();
            assertThat(query.detail(OWNER,blocked.id()).history().approvals().getFirst().code()).isEqualTo("RES_MANAGER");
            s.setRollbackOnly();
        });
    }

    @Test @Order(0) void workflowFailuresLeaveNoPartialPayloadTaskDecisionOrAudit() {
        rollbackWrite(()->draft(0,9101),"workflow_requests","resignation_requests","audit_logs");
        var d=draft(0,9101);
        rollbackWrite(()->command(0,d,"submit"),"workflow_requests","approval_tasks","approval_routing_events","audit_logs");
        var p=command(0,d,"submit");
        assertThat(service.actions(user(2),p.id(),p.version()).taskId()).isNull();
        rollbackWrite(()->command(1,p,"approve"),"approval_tasks","approval_decisions","approval_routing_events","audit_logs");
        var reviewed=command(1,p,"approve");
        rollbackWrite(()->command(5,reviewed,"approve"),"approval_decisions","resignation_requests","workflow_requests","audit_logs");
        assertThat(command(0,reviewed,"cancel").status()).isEqualTo("CANCELLED");
    }

    @Test @Order(1) void selfDraftEditWithdrawRejectAndGuards() {
        assertThatThrownBy(()->draft(3,9008)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->draft(0,9012)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->draft(0,9009)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->service.save(user(3),null,new Draft(9003L,day.minusDays(1),"Past",null)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->service.save(user(3),null,new Draft(9003L,day," ",null)))
                .isInstanceOf(com.peoplebase.api.common.exception.BusinessRuleException.class);
        var d=draft(3,9003);
        assertThatThrownBy(()->service.save(user(3),d.id(),new Draft(9003L,day.plusDays(1),"Changed",d.version())))
                .isInstanceOf(ConflictException.class);
        var edited=service.save(user(3),d.id(),new Draft(9003L,day,"New reason",d.version()));
        assertThatThrownBy(()->command(3,d,"submit")).isInstanceOf(ConflictException.class);
        assertThat(command(3,edited,"cancel").status()).isEqualTo("CANCELLED");
        var p=command(3,draft(3,9003),"submit");
        assertThatThrownBy(()->draft(3,9003)).isInstanceOf(ConflictException.class);
        assertThat(service.actions(user(3),p.id(),p.version()).taskId()).isNull();
        assertThat(service.inbox(user(1),"",0,5).items()).extracting(Entry::id).contains(p.id());
        var m=command(1,p,"approve");
        assertThat(command(3,m,"cancel").status()).isEqualTo("CANCELLED");
        assertThat(query.detail(OWNER,m.id()).history().approvals()).hasSize(2);
        var onBehalf=command(1,draft(1,9003),"submit");
        assertThat(service.inbox(user(1),"",0,5).items()).extracting(Entry::id).doesNotContain(onBehalf.id());
        assertThat(command(2,onBehalf,"reject").status()).isEqualTo("REJECTED");
        assertThat(query.detail(user(3),onBehalf.id()).history().approvals()).isEmpty();
    }

    @Test @Order(2) void unavailableIncumbentsAreNotVacanciesAndTaskRevisionIsRequired() {
        var d=draft(0,9101);
        sql.update("update user_accounts set status='LOCKED' where employee_id in (9001,9002)");
        Outcome pending;
        try {
            pending=command(0,d,"submit");
            assertThat(pending.blocked()).isNotNull();
            assertThat(query.detail(OWNER,pending.id()).history().approvals().getFirst().code()).isEqualTo("RES_MANAGER");
            assertThat(service.actions(OWNER,pending.id(),pending.version()).actions()).doesNotContain("reroute");
        } finally {
            sql.update("update user_accounts set status='ACTIVE' where employee_id in (9001,9002)");
        }
        var old=service.actions(user(4),pending.id(),pending.version());
        rollbackWrite(()->command(4,pending,"reroute"),"approval_tasks","approval_routing_events","workflow_issues","audit_logs");
        var routed=command(4,pending,"reroute");
        assertThatThrownBy(()->service.command(user(1),routed.id(),"approve",
                new Command(routed.version(),true,"Old task",old.taskId(),old.taskVersion(),false)))
                .isInstanceOf(ConflictException.class);
        var reviewed=command(1,routed,"approve");
        assertThat(command(5,reviewed,"reject").status()).isEqualTo("REJECTED");
        assertThat(count("select count(*) from approval_routing_events where request_id=?",d.id())).isEqualTo(3);
    }

    @Test @Order(3) void applicationRollsBackEachWriteRevokesTokensAndPreservesHistory() {
        sql.update("""
                insert into account_action_tokens(account_id,purpose,digest,email_snapshot,issued_at,expires_at)
                select id,k,repeat(case when k='ACTIVATION' then 'a' else 'b' end,64),username,now(),now()+interval '3 days'
                from user_accounts cross join (values('ACTIVATION'),('PASSWORD_RESET')) p(k) where employee_id=9003
                """);
        var baseline=digest("employees","user_accounts","employee_assignments","manager_assignments",
                "employee_status_periods","account_action_tokens","account_roles");
        var d=approve(9003,1);
        assertThat(digest("employees","user_accounts","employee_assignments","manager_assignments",
                "employee_status_periods","account_action_tokens","account_roles")).isEqualTo(baseline);
        assertThatThrownBy(()->command(0,d,"apply")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->command(0,d,"cancel")).isInstanceOf(AccessDeniedException.class);
        var grants=digest("account_roles");
        long version=count("select token_version from user_accounts where employee_id=9003");
        advance(1);
        rollback(d,"apply","employee_assignments","employee_status_periods","employees","user_accounts",
                "account_action_tokens","workflow_requests","workflow_applications","workflow_issues","audit_logs");
        var out=command(4,d,"apply");
        assertThat(out.blocked()).isNull();
        assertThat(out.status()).isEqualTo("APPROVED");
        assertThatThrownBy(()->command(0,d,"apply")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->command(0,out,"apply")).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from employees where id=9003 and status='RESIGNED' and termination_date=? and employee_code='ACTOR-3' and company_email='actor3@example.test'",day)).isOne();
        assertThat(count("select count(*) from user_accounts where employee_id=9003 and status='DISABLED' and token_version=?",version+1)).isOne();
        assertThat(count("select count(*) from account_action_tokens where revoked_at is not null and account_id=(select id from user_accounts where employee_id=9003)")).isEqualTo(2);
        assertThat(digest("account_roles")).isEqualTo(grants);
        assertThat(query.detail(OWNER,d.id()).entry().phase()).isEqualTo("RECONCILING");
        assertThat(service.exceptions(OWNER,d.id()).contractResolved()).isFalse();
        tx.executeWithoutResult(s->{
            sql.update("""
                    delete from role_permissions p using roles r,permissions v where p.role_id=r.id
                    and r.code='LAB_RES_HEAD' and p.permission_id=v.id and v.code='contract.view'
                    """);
            assertThatThrownBy(()->service.exceptions(user(4),d.id())).isInstanceOf(AccessDeniedException.class);
            s.setRollbackOnly();
        });
        assertThatThrownBy(()->command(0,out,"reconcile")).isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from audit_logs where action='RESIGNATION_EFFECTIVE' and entity_id=?",d.id())).isOne();
    }

    @Autowired TemporaryInactiveWorkflow temporary;
    @Autowired TemporaryInactiveQuery periods;
    private Outcome ti(int actor,Outcome d,String action) {
        var a=temporary.actions(user(actor),d.id(),d.version());
        return temporary.command(user(actor),d.id(),action,new com.peoplebase.api.employee.dto.TemporaryInactive.Command(
                d.version(),true,"Synthetic period",a.taskId(),a.taskVersion()));
    }

    @Test @Order(4) void activeAbsenceEndsWithoutReturnAndWithoutIntermediateActiveDay() {
        var draft=temporary.save(OWNER,null,new com.peoplebase.api.employee.dto.TemporaryInactive.Draft(
                9102L,day,day.plusDays(4),"Synthetic leave",null));
        var started=ti(0,ti(5,ti(1,ti(0,draft,"submit"),"approve"),"approve"),"apply");
        assertThat(started.blocked()).isNull();
        var d=approve(9102,1);
        advance(1);
        rollback(d,"apply","temporary_inactive_requests");
        assertThat(command(0,d,"apply").blocked()).isNull();
        var t=periods.detail(OWNER,draft.id()).entry();
        assertThat(t.phase()).isEqualTo("ENDED_BY_RESIGNATION");
        assertThat(t.actualEndDate()).isEqualTo(day);
        assertThat(t.returnDate()).isNull();
        assertThat(count("select count(*) from employee_status_periods where employee_id=9102 and status='ACTIVE'")).isOne();
        assertThat(count("select count(*) from employee_status_periods where employee_id=9102 and status='RESIGNED' and effective_from=?",day.plusDays(1))).isOne();
        assertThat(count("select count(*) from workflow_applications where target_employee_id=9102")).isEqualTo(2);
        assertThat(count("select count(*) from user_accounts where employee_id=9102")).isZero();
    }

    @Test @Order(5) void overdueStaysBlockedWithoutBackdating() {
        var d=approve(9103,1);
        advance(2);
        assertThat(command(0,d,"apply").blocked()).isNotNull();
        assertThat(query.detail(OWNER,d.id()).entry().phase()).isEqualTo("OVERDUE");
        assertThat(count("select count(*) from workflow_applications where request_id=?",d.id())).isZero();
    }

    @Test @Order(6) void retryAfterTemporalBlockAndReconcileOnlyWithSourceEvidence() {
        var approved=approve(9104,1);
        advance(1);
        // A conflicting source arriving after final approval must still block execution.
        sql.update("update employee_assignments set effective_to=? where employee_id=9104",day.plusDays(4));
        sql.update("""
                insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,
                    management_level,reason,provenance) values(9104,801,802,801,?,'EMPLOYEE','Synthetic','LIFE05')
                """,day.plusDays(4));
        var issue=command(0,approved,"apply");
        assertThat(issue.blocked()).isNotNull();
        assertThat(count("select count(*) from employees where id=9104 and status='ACTIVE'")).isOne();
        assertThat(count("select count(*) from workflow_applications where request_id=?",issue.id())).isZero();
        // The owner of the synthetic fixture clears its conflict. The resignation service never changes that plan.
        sql.update("delete from employee_assignments where employee_id=9104 and provenance='LIFE05'");
        sql.update("update employee_assignments set effective_to=null where employee_id=9104");
        assertThatThrownBy(()->command(0,issue,"apply")).isInstanceOf(ConflictException.class);
        var out=command(0,issue,"retry");
        assertThat(out.blocked()).isNull();
        assertThat(service.exceptions(OWNER,out.id()).clear()).isFalse();
        assertThatThrownBy(()->service.exceptions(user(5),out.id())).isInstanceOf(AccessDeniedException.class);
        sql.update("""
                insert into contracts(contract_code,employee_id,contract_type,start_date,end_date,status,signed_date,updated_by_id)
                select 'LAB-RES-9104',9104,'FIXED_TERM',?,?,'DRAFT',?,id from user_accounts where username='lifefixture'
                """,day.minusMonths(3),day,day.minusMonths(3));
        sql.update("update contracts set status='ACTIVE',finalized_by_id=updated_by_id,finalized_at=now() where employee_id=9104");
        assertThatThrownBy(()->command(0,out,"reconcile")).isInstanceOf(ConflictException.class);
        sql.update("update contracts set status='EXPIRED' where employee_id=9104");
        var contract=digest("contracts");
        assertThat(service.exceptions(OWNER,out.id()).clear()).isTrue();
        rollback(out,"reconcile","resignation_requests","workflow_issues","audit_logs");
        var done=command(0,out,"reconcile");
        assertThat(done.status()).isEqualTo("COMPLETED");
        assertThat(query.detail(OWNER,out.id()).entry().blocked()).isFalse();
        assertThat(digest("contracts")).isEqualTo(contract);
        assertThatThrownBy(()->command(0,done,"reconcile")).isInstanceOf(ConflictException.class);
    }

    @Test @Order(7) void accountsPendingLockedDisabledAndMissing() {
        for(int i=0;i<3;i++) {
            int id=9105+i;
            String state=List.of("PENDING_ACTIVATION","LOCKED","DISABLED").get(i);
            sql.update("""
                    insert into user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
                    select e.company_email,e.id,'MEMBER',?,case when ? then null else a.password_hash end,
                        case when ? then null else now() end,case when ? then null else now() end
                    from employees e cross join user_accounts a where a.account_type='SYSTEM_OWNER' and e.id=?
                    """,state,i==0,i==0,i==0,id);
            advance(0);
            var d=approve(id,1);
            advance(1);
            assertThat(command(0,d,"apply").blocked()).isNull();
            assertThat(count("select count(*) from user_accounts where employee_id=? and status='DISABLED' and token_version=1",id)).isOne();
        }
    }

    private Outcome race(Outcome d,int actor,String action) throws Exception {
        var command=input(d,service.actions(user(actor),d.id(),d.version()),action);
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<Outcome> call=()->{
            barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);
            try { return service.command(user(actor),d.id(),action,command); }
            catch (ConflictException stale) { return null; }
        };
        try (var threads=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=threads.submit(call);
            var second=threads.submit(call);
            var a=first.get(25,java.util.concurrent.TimeUnit.SECONDS);
            var b=second.get(25,java.util.concurrent.TimeUnit.SECONDS);
            assertThat((a==null)^(b==null)).isTrue();
            return a!=null?a:b;
        }
    }

    @Test @Order(8) void simultaneousFinalApprovalAndSimultaneousApplyCommitOnce() throws Exception {
        var m=command(1,command(0,draft(0,9108),"submit"),"approve");
        var d=race(m,5,"approve");
        assertThat(count("select count(*) from approval_decisions where request_id=?",d.id())).isEqualTo(2);
        advance(1);
        assertThat(race(d,0,"apply").blocked()).isNull();
        assertThat(count("select count(*) from workflow_applications where request_id=?",d.id())).isOne();
        assertThat(count("select count(*) from employee_status_periods where resignation_source_id=?",d.id())).isOne();
    }

    @Autowired PersonnelChangeDrafts moves;
    @Autowired PersonnelChangeWorkflow personnel;

    private void move(long employee) {
        long source=count("select id from employee_assignments where employee_id=? and effective_to is null",employee);
        var action=new com.peoplebase.api.employee.dto.PersonnelChange.Action(
                com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.TEAM_TRANSFER,801L,802L,null);
        var draft=moves.save(OWNER,null,new com.peoplebase.api.employee.dto.PersonnelChange.Draft(
                employee,source,day.plusDays(2),"Synthetic",List.of(action),null));
        var submitted=personnel.submit(OWNER,draft.entry().id(),new com.peoplebase.api.employee.dto.PersonnelChange.Submit(draft.version()));
        var t=personnel.commands(user(5),draft.entry().id(),submitted.version());
        personnel.decide(user(5),draft.entry().id(),new com.peoplebase.api.employee.dto.PersonnelChange.Decision(
                t.version(),t.taskId(),t.step(),t.taskVersion(),"Synthetic"),true);
    }

    @Test @Order(9) void bothPlanDirectionsAreSerializedAndRevalidated() {
        move(9109);
        var reviewed=command(1,command(0,draft(0,9109),"submit"),"approve");
        assertThatThrownBy(()->command(5,reviewed,"approve")).isInstanceOf(ConflictException.class);
        assertThat(query.detail(OWNER,reviewed.id()).entry().status().name()).isEqualTo("PENDING");
        approve(9110,1);
        assertThatThrownBy(()->move(9110)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->temporary.save(OWNER,null,new com.peoplebase.api.employee.dto.TemporaryInactive.Draft(
                9110L,day,day.plusDays(1),"Synthetic",null))).isInstanceOf(ConflictException.class);
        var d=temporary.save(OWNER,null,new com.peoplebase.api.employee.dto.TemporaryInactive.Draft(
                9011L,day,day.plusDays(1),"Synthetic",null));
        var plan=ti(5,ti(2,ti(0,d,"submit"),"approve"),"approve");
        assertThat(plan.status()).isEqualTo("APPROVED");
        var m=command(2,command(0,draft(0,9011),"submit"),"approve");
        assertThatThrownBy(()->command(5,m,"approve")).isInstanceOf(ConflictException.class);
    }

    @Test @Order(10) void managerTermEndsAtEffectiveBoundaryAndNobodyIsAppointed() {
        var d=approve(9001,2);
        advance(1);
        rollback(d,"apply","manager_assignments");
        assertThat(command(0,d,"apply").blocked()).isNull();
        assertThat(count("select count(*) from manager_assignments where manager_id=9001 and effective_to=?",day.plusDays(1))).isOne();
        assertThat(count("select count(*) from manager_assignments where team_id=801 and effective_period @> ?::date",day.plusDays(1))).isZero();
    }

    @Test @Order(11) void protectedHeadRequiresOwnerAndExplicitAtomicGrantClosure() {
        var d=approve(9004,12);
        advance(1);
        assertThatThrownBy(()->command(0,d,"apply")).isInstanceOf(AccessDeniedException.class);
        rollback(d,"apply","account_roles","manager_assignments","employees","workflow_applications");
        var result=service.command(OWNER,d.id(),"apply",new Command(d.version(),true,"Synthetic HR end",null,null,true));
        assertThat(result.blocked()).isNull();
        assertThat(count("""
                select count(*) from manager_assignments m join account_roles g on g.hr_appointment_id=m.id
                where m.manager_id=9004 and m.effective_to=? and g.revoked_by_id is not null
                  and g.valid_to=(m.effective_to::timestamp at time zone 'Asia/Ho_Chi_Minh')
                """,day.plusDays(1))).isOne();
    }
}
