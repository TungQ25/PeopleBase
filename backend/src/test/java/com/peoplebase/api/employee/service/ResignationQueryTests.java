package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.dto.Resignation.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

@Tag("acceptance")
@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@EnabledIfEnvironmentVariable(named="LIFE05_ISOLATED",matches="true")
@Transactional
class ResignationQueryTests {
    @Autowired JdbcTemplate sql;
    @Autowired ResignationQuery read;
    private static final String OWNER="lifefixture";
    private static String member(int id) { return "actor"+id+"@example.test"; }
    private static final Filter ALL=new Filter("RES-READ-",null,null,null,null,0,10,null,null);

    @BeforeEach void syntheticDrafts() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                  and inet_server_addr()=inet '127.0.0.1'
                  and exists(select from user_accounts where username='lifefixture' and account_type='SYSTEM_OWNER')
                  and exists(select from flyway_schema_history where version='57' and success and checksum=836534639)
                  and exists(select from roles where code='LAB_PC_TEAM')
                  and not exists(select from roles where code='LAB_WF_WRITER')
                  and exists(select from employees where id=9003 and company_email='actor3@example.test')
                """,Boolean.class)).isTrue();
        sql.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                select 70000+employee_id,'RES-READ-'||employee_id,'RESIGNATION',id,employee_id,'Synthetic'
                from user_accounts where employee_id in (9003,9004,9005,9006,9008)
                """);
        sql.update("""
                insert into resignation_requests(request_id,target_employee_id,proposed_last_working_date)
                select id,target_employee_id,current_date+2 from workflow_requests
                where request_code like 'RES-READ-%'
                """);
        sql.execute("set constraints all immediate");
    }

    @Test void scopePrecedesCountAndPage() {
        var filter=new Filter("RES-READ-",null,null,null,null,1,1,null,null);
        var result=read.directory(member(1),filter,false);
        assertThat(result.counts()).isEqualTo(new Counts(2,0,0,0,0,0));
        assertThat(result.items()).extracting(Entry::id).containsExactly(79003L);
        assertThat(read.directory(member(2),ALL,false).counts().total()).isEqualTo(3);
        assertThat(read.directory(member(7),ALL,false).counts().total()).isEqualTo(4);
        assertThat(read.directory(OWNER,ALL,false).counts().total()).isEqualTo(5);
        assertThatThrownBy(()->read.detail(member(1),79008)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->read.detail(member(7),79004)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->read.directory(OWNER,ALL,true)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test void selfReadDoesNotDiscloseOtherPeopleOrCreateHistory() {
        assertThatThrownBy(()->read.detail(member(1),79003,true)).isInstanceOf(ResourceNotFoundException.class);
        var person=member(3);
        assertThat(read.directory(person,ALL,true).items()).extracting(Entry::id).containsExactly(79003L);
        var detail=read.detail(person,79003);
        assertThat(detail.requesterId()).isNull();
        assertThat(detail.entry().phase()).isEqualTo("NONE");
        assertThat(detail.history().approvals()).isEmpty();
        assertThat(detail.completion().accountStatus()).isNull();
        assertThatThrownBy(()->read.detail(person,79005)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(sql.queryForObject("select count(*) from workflow_issues where request_id=79003",Long.class)).isZero();
    }

    @Test void searchIsLiteralAndFilterUsesInclusiveEnd() {
        var from=sql.queryForObject("select current_date+2",LocalDate.class);
        assertThat(read.directory(OWNER,new Filter("res-read-9003",null,"NONE",from,from,0,1,null,null),false)
                .counts().total()).isEqualTo(1);
        assertThat(read.directory(OWNER,new Filter("RES-READ-%",null,null,null,null,0,1,null,null),false).items()).isEmpty();
        assertThatThrownBy(()->read.directory(OWNER,new Filter("",null,null,from,from.minusDays(1),0,1,null,null),false))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test void approvalDoesNotMeanResignedAndSelfHistoryDoesNotLeakInternalIssues() {
        sql.execute("set constraints all deferred");
        sql.update("update resignation_requests set approved_last_working_date=current_date+3 where request_id=79005");
        sql.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',
                       decided_at=now(),effective_date=current_date+4 where id=79005
                """);
        sql.update("""
                insert into workflow_issues(request_id,code,blocking,reason,created_by_id)
                select 79005,'SOURCE_CHANGED',true,'Synthetic review',id from user_accounts where account_type='SYSTEM_OWNER'
                """);
        sql.execute("set constraints all immediate");
        assertThat(read.directory(member(1),ALL,false).counts()).isEqualTo(new Counts(2,0,1,0,0,1));
        var mine=read.directory(member(5),new Filter("absent",null,null,null,null,0,2,null,null),true);
        assertThat(mine.items()).isEmpty();
        var current=mine.current();
        assertThat(current.id()).isEqualTo(79005);
        assertThat(current.phase()).isEqualTo("UPCOMING");
        assertThat(current.effectiveDate()).isEqualTo(current.approvedLwd().plusDays(1));
        assertThat(current.employee().employeeStatus().name()).isEqualTo("ACTIVE");
        var personal=read.detail(member(5),current.id());
        assertThat(personal.completion().appliedAt()).isNull();
        assertThat(personal.completion().blocked()).isTrue();
        assertThat(personal.history().issues()).isEmpty();
        var review=read.detail(OWNER,current.id());
        assertThat(review.history().issues()).hasSize(1);
        assertThat(review.completion().accountStatus()).isEqualTo("ACTIVE");
        assertThat(read.directory(OWNER,ALL,false).counts()).isEqualTo(new Counts(5,0,1,0,0,1));
    }

    private void approved(long requestId,LocalDate lwd) {
        sql.execute("set constraints all deferred");
        sql.update("update resignation_requests set approved_last_working_date=? where request_id=?",lwd,requestId);
        sql.update("""
                update workflow_requests set status='APPROVED',submitted_at=now(),routing_snapshot='{}',
                    decided_at=now(),effective_date=? where id=?
                """,lwd.plusDays(1),requestId);
        sql.execute("set constraints all immediate");
    }

    @Test void businessDateBoundariesUseApprovedDateAndNeverExecuteOnRead() {
        LocalDate day=read.directory(OWNER,ALL,false).businessDate();
        approved(79003,day);
        approved(79005,day.minusDays(1));
        approved(79008,day.minusDays(2));
        var scheduled=read.directory(OWNER,new Filter("RES-READ-",null,"SCHEDULED",null,null,0,10,null,null),false);
        assertThat(scheduled.items()).extracting(Entry::phase).containsExactly("OVERDUE","DUE","UPCOMING");
        var due=read.directory(OWNER,new Filter("RES-READ-",null,"DUE",day.minusDays(1),day.minusDays(1),
                0,10,null,null),false);
        assertThat(due.items()).extracting(Entry::id).containsExactly(79005L);
        assertThat(read.detail(OWNER,79008).completion().appliedAt()).isNull();
        assertThat(sql.queryForObject("""
                select count(*) from employees e join user_accounts a on a.employee_id=e.id
                where e.id in (9003,9005,9008) and e.status='ACTIVE' and e.termination_date is null and a.status='ACTIVE'
                """,Long.class)).isEqualTo(3);
        assertThat(sql.queryForObject("select count(*) from workflow_applications where request_id in (79003,79005,79008)",
                Long.class)).isZero();
        assertThat(sql.queryForObject("select count(*) from workflow_issues where request_id in (79003,79005,79008)",
                Long.class)).isZero();
    }

    @Test void onBehalfRejectionDoesNotRevealAuthorReasonOrInternalDecisionToSubject() {
        sql.execute("set constraints all deferred");
        sql.update("""
                update workflow_requests set requester_id=(select id from user_accounts where employee_id=9007)
                where id=79003
                """);
        sql.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,assigned_to_id,
                    routing_business_date,assigned_at,completed_at,status)
                select 79003,1,'SYNTHETIC_REVIEW',p.id,u.id,current_date,now(),now(),'REJECTED'
                from permissions p cross join user_accounts u
                where p.code='workflow.approve' and u.account_type='SYSTEM_OWNER'
                """);
        sql.update("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,
                    authority_source,authority_scope,authorization_snapshot)
                select t.id,w.id,w.requester_id,w.request_type,w.target_employee_id,t.assigned_to_id,
                    'REJECT',t.completed_at,current_date,'Internal review','lab-read-79003',t.required_permission_id,
                    'SYSTEM_OWNER','ORGANIZATION','{}'
                from approval_tasks t join workflow_requests w on w.id=t.request_id where w.id=79003
                """);
        sql.update("""
                update workflow_requests set status='REJECTED',submitted_at=now(),routing_snapshot='{}',
                    decided_at=now() where id=79003
                """);
        sql.execute("set constraints all immediate");
        var internal=read.detail(OWNER,79003);
        assertThat(internal.history().approvals()).singleElement().satisfies(step->{
            assertThat(step.actorId()).isNotNull();
            assertThat(step.reason()).isEqualTo("Internal review");
        });
        assertThat(internal.requesterId()).isNotNull();
        assertThat(internal.reason()).isEqualTo("Synthetic");
        for (boolean mine:new boolean[]{true,false}) {
            var personal=read.detail(member(3),79003,mine);
            assertThat(personal.entry().status().name()).isEqualTo("REJECTED");
            assertThat(personal.history().decidedAt()).isNotNull();
            assertThat(personal.history().approvals()).isEmpty();
            assertThat(personal.reason()).isNull();
            assertThat(personal.requesterId()).isNull();
        }
        assertThat(read.directory(member(3),ALL,true).current()).isNull();
    }

    @Test void formerAssignmentCannotSupplyCurrentTeamScope() {
        assertThat(read.detail(member(1),79003).entry().employee().team()).isNotNull();
        sql.update("update employee_assignments set effective_to=current_date where employee_id=9003");
        assertThatThrownBy(()->read.detail(member(1),79003)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(read.directory(member(1),ALL,false).counts().total()).isEqualTo(1);
        assertThat(read.detail(OWNER,79003).entry().employee().team()).isNull();
    }

    @Test void receiptAndResignedPeriodAreIndependentOfReconciliation() {
        var day=read.directory(OWNER,ALL,false).businessDate();
        approved(79003,day.minusDays(1));
        sql.execute("set constraints all deferred");
        sql.update("""
                insert into workflow_applications(request_id,request_type,target_employee_id,business_date,
                    application_key,applied_at,actor_id,before_data,after_data)
                select 79003,'RESIGNATION',9003,?,'LAB-READ-79003',clock_timestamp(),id,'{}','{}'
                from user_accounts where account_type='SYSTEM_OWNER'
                """,day);
        sql.update("update workflow_requests set application_key='LAB-READ-79003' where id=79003");
        sql.execute("set constraints all immediate");
        assertThat(read.detail(OWNER,79003).entry().phase()).isEqualTo("INCONSISTENT");
        sql.execute("set constraints all deferred");
        sql.update("update employee_status_periods set effective_to=? where employee_id=9003 and status='ACTIVE'",day);
        sql.update("""
                insert into employee_status_periods(employee_id,status,effective_from,source_request_id,actor_username)
                values(9003,'RESIGNED',?,79003,'lifefixture')
                """,day);
        sql.update("update employees set status='RESIGNED',termination_date=? where id=9003",day.minusDays(1));
        sql.update("update employee_assignments set effective_to=? where employee_id=9003",day);
        sql.update("update user_accounts set status='DISABLED' where employee_id=9003");
        sql.execute("set constraints all immediate");
        var pending=read.detail(OWNER,79003);
        assertThat(pending.entry().status().name()).isEqualTo("APPROVED");
        assertThat(pending.entry().phase()).isEqualTo("RECONCILING");
        assertThat(pending.completion().appliedAt()).isNotNull();
        assertThat(pending.completion().reconciledAt()).isNull();
        assertThat(pending.completion().accountStatus()).isEqualTo("DISABLED");
        assertThat(read.directory(OWNER,ALL,false).counts().reconciling()).isEqualTo(1);
        sql.execute("set constraints all deferred");
        sql.update("""
                update resignation_requests set reconciliation_completed_at=clock_timestamp(),
                    contract_basis_confirmed_by_id=(select id from user_accounts where account_type='SYSTEM_OWNER')
                where request_id=79003
                """);
        sql.update("update workflow_requests set status='COMPLETED' where id=79003");
        sql.execute("set constraints all immediate");
        var complete=read.detail(OWNER,79003);
        assertThat(complete.entry().phase()).isEqualTo("COMPLETED");
        assertThat(complete.completion().appliedAt()).isEqualTo(pending.completion().appliedAt());
        assertThat(complete.completion().reconciledAt()).isAfterOrEqualTo(pending.completion().appliedAt());
        assertThat(read.directory(OWNER,ALL,false).counts().completed()).isEqualTo(1);
    }

    @Test void temporaryInactivePlanCanReturnOnLastWorkingDayButNotAfterIt() {
        LocalDate day=read.directory(OWNER,ALL,false).businessDate();
        LocalDate lwd=day.plusDays(3);
        approved(79003,lwd);
        var checks=new TemporaryInactiveChecks(sql);
        assertThat(checks.plan(9003,0,day.plusDays(1),lwd.minusDays(1),day)).isNull();
        assertThat(checks.plan(9003,0,day.plusDays(1),lwd,day)).isEqualTo("LWD_CONFLICT");
        assertThat(read.detail(OWNER,79003).entry().approvedLwd()).isEqualTo(lwd);
    }

    @Test void finalApprovalFreezesBothLastWorkingDatesAndDoesNotAllowAnotherProcessingPlan() {
        var day=read.directory(OWNER,ALL,false).businessDate();
        approved(79003,day.plusDays(3));
        var plan=read.detail(OWNER,79003).entry();
        sql.execute("""
                do $guard$
                begin
                    begin
                        update resignation_requests set proposed_last_working_date=proposed_last_working_date+1
                          where request_id=79003;
                        raise exception 'Unfrozen proposal';
                    exception when check_violation then null;
                    end;
                    begin
                        update resignation_requests set approved_last_working_date=approved_last_working_date+1
                          where request_id=79003;
                        raise exception 'Unfrozen approval';
                    exception when check_violation then null;
                    end;
                    begin
                        set constraints all deferred;
                        insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,status,
                            submitted_at,routing_snapshot,decided_at,effective_date)
                        select 'RES-DUP-9003',request_type,requester_id,target_employee_id,status,
                            submitted_at,routing_snapshot,decided_at,effective_date from workflow_requests where id=79003;
                        raise exception 'Duplicate processing plan';
                    exception when unique_violation then
                        if sqlerrm not like '%uk_resignation_processing%' then raise; end if;
                    end;
                end $guard$
                """);
        assertThat(read.detail(OWNER,79003).entry()).isEqualTo(plan);
    }
}
