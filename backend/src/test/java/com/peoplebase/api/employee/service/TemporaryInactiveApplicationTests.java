package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.dto.TemporaryInactive.*;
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
import static org.mockito.Mockito.*;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.common.exception.ConflictException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

@Tag("acceptance")
@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@EnabledIfEnvironmentVariable(named="LIFE04_ISOLATED",matches="true")
class TemporaryInactiveApplicationTests {
    private static final String OWNER="lifefixture";
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate tx;
    @Autowired TemporaryInactiveWorkflow service;
    @Autowired TemporaryInactiveQuery query;
    @MockitoSpyBean Clock clock;
    @MockitoSpyBean EmployeeIdentityService calendar;
    private LocalDate day;
    private Instant now;

    @BeforeEach void guard() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                and inet_server_addr()=inet '127.0.0.1' and exists(select from roles where code='LAB_TI_HEAD')
                and exists(select from user_accounts where username='lifefixture' and account_type='SYSTEM_OWNER')
                and exists(select from employees where id=9008 and company_email='actor8@example.test')
                and exists(select from flyway_schema_history where version='58' and success and checksum=1461480022)
                """,Boolean.class)).isTrue();
        now=clock.instant();
        day=calendar.businessDate(now);
    }

    private void advance(int days) {
        Instant future=now.plus(Duration.ofDays(days));
        doReturn(future).when(clock).instant();
        doReturn(day.plusDays(days)).when(calendar).authorizationDate(any(Instant.class));
    }

    private Outcome command(int actor,Outcome d,String action) {
        String name=actor==0?OWNER:"actor"+actor+"@example.test";
        var options=service.actions(name,d.id(),d.version());
        return service.command(name,d.id(),action,new Command(d.version(),true,"Synthetic "+action,
                options.taskId(),options.taskVersion()));
    }

    private Outcome approved(long employee,int manager,int days) {
        var d=service.save(OWNER,null,new Draft(employee,day,day.plusDays(days),"Synthetic period",null));
        var pending=command(0,d,"submit");
        var reviewed=command(manager,pending,"approve");
        var approved=command(5,reviewed,"approve");
        assertThat(approved.status()).isEqualTo("APPROVED");
        return approved;
    }

    private List<String> digest(String... tables) {
        return java.util.Arrays.stream(tables).map(table->sql.queryForObject("""
                select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),''))
                from """+" "+table+" t",String.class)).toList();
    }

    private void rollback(Outcome d,String action,String... tables) {
        var sources=new String[]{"employees","employee_status_periods","workflow_requests","temporary_inactive_requests",
                "approval_tasks","approval_decisions","approval_routing_events","workflow_applications","workflow_issues",
                "manager_assignments","employee_assignments","account_roles","user_accounts","audit_logs"};
        var before=digest(sources);
        for (String table:tables) {
            // Fault injection belongs to this rollback transaction and never persists in the lab.
            assertThatThrownBy(()->tx.executeWithoutResult(s->{
                sql.execute("""
                        create function pg_temp.ti_test_failure() returns trigger language plpgsql as $$
                        begin raise exception 'Synthetic rollback'; end $$
                        """);
                sql.execute("create trigger ti_fail after insert or update on "+table+
                        " for each row execute function pg_temp.ti_test_failure()");
                service.command(OWNER,d.id(),action,new Command(d.version(),true,"Synthetic rollback",null,null));
            })).hasStackTraceContaining("Synthetic rollback");
            assertThat(digest(sources)).as(table).isEqualTo(before);
        }
    }

    @Autowired TemporaryInactiveChecks checks;
    @Autowired com.peoplebase.api.auth.service.AuthorizationService auth;

    @Test void returnRecomputesLiveGrantsWithoutRestoringExpiredRole() {
        String user="actor3@example.test";
        assertThat(auth.access(user).roles()).contains("LAB_TI_SELF");
        var approved=approved(9003,1,1);
        assertThatThrownBy(()->command(0,approved,"record-issue")).isInstanceOf(ConflictException.class);
        var started=command(0,approved,"apply");
        assertThat(auth.access(user).roles()).isEmpty();
        // Independent grant expiry on the isolated fixture while the account is restricted.
        assertThat(sql.update("""
                update account_roles g set valid_to=clock_timestamp() from user_accounts a,roles r
                where g.account_id=a.id and a.employee_id=9003 and r.id=g.role_id and r.code='LAB_TI_SELF'
                """)).isEqualTo(1);
        var grants=digest("account_roles");
        advance(2);
        command(0,started,"return");
        assertThat(digest("account_roles")).isEqualTo(grants);
        assertThat(auth.access(user).roles()).doesNotContain("LAB_TI_SELF");
        assertThat(auth.access(user).grants()).extracting(g->g.permission())
                .contains("employee.view_self").doesNotContain("temporary_inactive.create_self");
    }

    private void isolatedSources(String... tables) {
        for (String table:tables) sql.execute("create temporary table "+table+
                " on commit drop as select * from public."+table+" with no data");
        // Re-plan pooled statements against this transaction's temporary projections.
        sql.execute("set local search_path to pg_temp,public");
    }

    @Test void approvedLeaveBlocksApplyAndRetryRequiresLiveRevalidation() {
        var approved=approved(9109,1,2);
        var unchanged=digest("employees","employee_status_periods","workflow_applications","approval_decisions");
        // Shadow only the source projection in this connection. The workflow and issue commit on real V4/V5.
        var blocked=tx.execute(status->{
            isolatedSources("leave_workflow_slots");
            sql.update("insert into pg_temp.leave_workflow_slots(employee_id,status,work_date) values(9109,'APPROVED',?)",
                    day.plusDays(2));
            return command(0,approved,"apply");
        });
        assertThat(blocked.blocked()).isNotNull();
        assertThat(digest("employees","employee_status_periods","workflow_applications","approval_decisions")).isEqualTo(unchanged);
        assertThat(query.detail(OWNER,approved.id()).history().issues()).extracting(i->i.code()).containsExactly("LEAVE_CONFLICT");
        assertThatThrownBy(()->command(0,approved,"apply")).isInstanceOf(ConflictException.class);
        command(0,blocked,"apply");
        var detail=query.detail(OWNER,approved.id());
        assertThat(detail.entry().phase()).isEqualTo("ACTIVE");
        assertThat(detail.history().issues()).extracting(i->i.state()).containsExactly("RESOLVED");
    }

    @Test void sourcesAreScopedToAffectedDatesEmployeesAndStates() {
        tx.executeWithoutResult(status->{
            isolatedSources("workflow_requests","overtime_request_details","attendance_periods",
                    "attendance_results","payroll_periods","payroll_items");
            sql.update("insert into pg_temp.workflow_requests(id,status) values(1,'APPROVED')");
            sql.update("insert into pg_temp.overtime_request_details(request_id,employee_id,work_date,blocks_overlap) values(1,9110,?,true)",day);
            assertThat(checks.external(9110,day.plusDays(1),day.plusDays(2),false)).isNull();
            assertThat(checks.external(9110,day,day,false)).isEqualTo("OVERTIME_CONFLICT");
            sql.update("update pg_temp.workflow_requests set status='REJECTED'");
            assertThat(checks.external(9110,day,day,false)).isNull();
            sql.update("insert into pg_temp.attendance_periods(state,period_span) values('FINALIZED',daterange(?,?,'[]'))",day,day);
            sql.update("insert into pg_temp.attendance_results(employee_id,work_date) values(9110,?)",day);
            assertThat(checks.external(9110,day,day,false)).isEqualTo("ATTENDANCE_FINAL");
            assertThat(checks.external(9109,day,day,false)).isNull();
            sql.update("insert into pg_temp.payroll_periods(id,status,period_span) values(1,'APPROVED',daterange(?,?,'[]'))",day,day);
            sql.update("insert into pg_temp.payroll_items(employee_id,period_id) values(9109,1)");
            assertThat(checks.external(9109,day,day,false)).isEqualTo("PAYROLL_FINAL");
            assertThat(checks.external(9109,day,day,true)).isEqualTo("PAYROLL_FINAL");
            assertThat(checks.external(9109,day.plusDays(1),day.plusDays(1),true)).isNull();
        });
    }

    @Test void scheduledReturnAndFailureAtEachWrite() {
        var d=approved(9008,2,0);
        var independent=digest("approval_decisions","account_roles","manager_assignments","employee_assignments","contracts");
        var version=sql.queryForObject("select token_version from user_accounts where employee_id=9008",Long.class);
        rollback(d,"apply","employee_status_periods","employees","workflow_applications","user_accounts","audit_logs");
        var started=command(0,d,"apply");
        assertThat(query.detail(OWNER,d.id()).entry().phase()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->command(0,started,"early-return")).isInstanceOf(ConflictException.class);
        advance(1);
        assertThat(query.detail(OWNER,d.id()).entry().phase()).isEqualTo("RETURN_DUE");
        rollback(started,"return","temporary_inactive_requests","employee_status_periods","employees","user_accounts","audit_logs");
        var ended=command(0,started,"return");
        assertThat(ended.status()).isEqualTo("COMPLETED");
        assertThat(query.detail(OWNER,d.id()).entry().returnDate()).isEqualTo(day.plusDays(1));
        assertThat(sql.queryForObject("select token_version from user_accounts where employee_id=9008",Long.class)).isEqualTo(version+2);
        assertThat(digest("approval_decisions","account_roles","manager_assignments","employee_assignments","contracts")).isEqualTo(independent);
        assertThatThrownBy(()->command(0,ended,"return")).isInstanceOf(ConflictException.class);
    }

    @Test void earlyReturnShortensPeriodAndPreservesTheApprovedPayload() {
        var d=approved(9106,1,8);
        var started=command(0,d,"apply");
        advance(2);
        var finished=command(0,started,"early-return");
        assertThat(finished.status()).isEqualTo("COMPLETED");
        var entry=query.detail(OWNER,d.id()).entry();
        assertThat(entry.endDate()).isEqualTo(day.plusDays(8));
        assertThat(entry.actualEndDate()).isEqualTo(day.plusDays(1));
        assertThat(entry.returnDate()).isEqualTo(day.plusDays(2));
        assertThat(sql.queryForObject("""
                select count(*) from employee_status_periods where employee_id=9106 and source_request_id=?
                  and ((status='ACTIVE' and effective_from=? and effective_to is null) or
                       (status='TEMPORARILY_INACTIVE' and effective_from=? and effective_to=?))
                """,Integer.class,d.id(),day.plusDays(2),day,day.plusDays(2))).isEqualTo(2);
    }

    @Test void overdueReturnStaysBlockedAndUnstartedPlanCanBeRecovered() {
        var d=approved(9107,1,0);
        var started=command(0,d,"apply");
        var missed=approved(9108,1,5);
        advance(2);
        assertThat(service.actions(OWNER,started.id(),started.version()).actions())
                .contains("record-issue").doesNotContain("return","early-return");
        var overdue=command(0,started,"record-issue");
        assertThat(overdue.blocked()).isNotNull();
        assertThatThrownBy(()->command(0,overdue,"return")).isInstanceOf(ConflictException.class);
        var held=query.detail(OWNER,d.id());
        assertThat(held.entry().actualEndDate()).isNull();
        assertThat(held.history().issues()).extracting(i->i.code()).containsExactly("RETURN_OVERDUE");
        var blocked=command(0,missed,"apply");
        assertThat(blocked.blocked()).isNotNull();
        var steps=query.detail(OWNER,missed.id()).history().approvals();
        assertThat(command(0,blocked,"recover").status()).isEqualTo("CANCELLED");
        var cancelled=query.detail(OWNER,missed.id());
        assertThat(cancelled.history().approvals()).isEqualTo(steps);
        assertThat(cancelled.history().appliedAt()).isNull();
        assertThat(cancelled.history().issues()).extracting(i->i.state()).containsExactly("RESOLVED");
    }
}
