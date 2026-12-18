package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.organization.service.LeadershipGuard;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.List;

import static com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@Tag("acceptance")
@EnabledIfEnvironmentVariable(named="LIFE03_ISOLATED", matches="true")
class PersonnelChangeApplicationTests {
    private static final String OWNER="lifefixture";
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate tx;
    @Autowired PersonnelChangeDrafts drafts;
    @Autowired PersonnelChangeWorkflow workflow;
    @Autowired PersonnelChangeQuery query;
    @Autowired PersonnelChangeRouting routing;
    @Autowired PersonnelChangeApplication service;
    @Autowired AuthorizationService auth;
    @Autowired RoleAdministrationService roles;
    @Autowired LeadershipGuard audit;
    @Autowired EntityManager em;
    @Autowired ObjectMapper json;
    @MockitoSpyBean Clock clock;
    @MockitoSpyBean EmployeeIdentityService calendar;

    @BeforeEach void guard() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                and inet_server_addr()=inet '127.0.0.1' and exists(select from roles where code='LAB_WF_HEAD')
                and exists(select from employees where id=9225 and company_email='change225@example.test')
                and exists(select from flyway_schema_history where version='57' and success and checksum=836534639)
                """,Boolean.class)).isTrue();
    }

    private Detail approve(long employee,Action action,String reviewer) {
        var day=auth.access(OWNER).date();
        var source=sql.queryForObject("select id from employee_assignments where employee_id=? and effective_period @> ?::date",
                Long.class,employee,day);
        var d=drafts.save(OWNER,null,new Draft(employee,source,day,"Synthetic application",List.of(action),null));
        long id=d.entry().id();
        var submitted=workflow.submit(OWNER,id,new Submit(d.version()));
        var t=workflow.commands(reviewer,id,submitted.version());
        assertThat(t.canDecide()).isTrue();
        workflow.decide(reviewer,id,new Decision(t.version(),t.taskId(),t.step(),t.taskVersion(),"Synthetic decision"),true);
        return query.detail(OWNER,id);
    }

    private List<String> snapshot() {
        return List.of("workflow_requests","workflow_issues","approval_tasks","approval_decisions","approval_routing_events",
                "workflow_applications","employee_assignments","manager_assignments","user_accounts","account_roles",
                "personnel_change_requests","personnel_change_actions","employees","employee_status_periods","audit_logs")
                .stream().map(table->sql.queryForObject("select md5(coalesce(string_agg(to_jsonb(x)::text,'|' order by to_jsonb(x)::text),'')) from "
                        +table+" x",String.class)).toList();
    }

    @Test void failureAtEachWriteRestoresEvenTheHrGrantAndSession() {
        var approved=approve(9004,new Action(DEPARTMENT_TRANSFER,801L,801L,null),"actor12@example.test");
        var before=snapshot();
        for (String point : List.of("grant","MANAGER_TERMINATED","EMPLOYEE_ASSIGNMENT_CHANGED","application","audit")) {
            var measuredRoles=mock(RoleAdministrationService.class,call->{
                Object value=call.getMethod().invoke(roles,call.getArguments());
                if (point.equals("grant") && call.getMethod().getName().equals("decideHrGrant")) {
                    em.flush();
                    assertThat(sql.queryForObject("select revoked_by_id is not null from account_roles where id=?",
                            Boolean.class,value)).isTrue();
                    throw new IllegalStateException(point);
                }
                return value;
            });
            var measuredAudit=mock(LeadershipGuard.class,call->{
                if (!call.getMethod().getName().equals("audit")) return call.getMethod().invoke(audit,call.getArguments());
                String action=call.getArgument(1);
                if (action.equals("PERSONNEL_CHANGE_APPLIED") && point.equals("application")) {
                    assertThat(sql.queryForObject("select count(*) from workflow_applications where request_id=?",
                            Integer.class,approved.entry().id())).isOne();
                    throw new IllegalStateException(point);
                }
                call.getMethod().invoke(audit,call.getArguments());
                if (action.equals(point) || action.equals("PERSONNEL_CHANGE_APPLIED") && point.equals("audit"))
                    throw new IllegalStateException(point);
                return null;
            });
            var writer=new PersonnelChangeApplication(sql,auth,query,routing,measuredAudit,calendar,clock,em,measuredRoles,json);
            assertThatThrownBy(()->tx.executeWithoutResult(status->writer.apply(OWNER,approved.entry().id(),
                    new Apply(approved.version(),true,"Synthetic rollback",true))))
                    .isInstanceOf(IllegalStateException.class).hasMessage(point);
            assertThat(snapshot()).as(point).isEqualTo(before);
        }
    }

    @Test void nextBusinessDayBlocksThenRecoversWithoutRewritingDecisions() {
        var d=approve(9225,new Action(TEAM_TRANSFER,801L,802L,null),"actor5@example.test");
        long id=d.entry().id();
        var tomorrow=clock.instant().plus(Duration.ofDays(1));
        // Advance the two time sources in this test context only. Real Settings still resolve the business date.
        doReturn(tomorrow).when(clock).instant();
        doReturn(calendar.businessDate(tomorrow)).when(calendar).authorizationDate(any(Instant.class));
        var blocked=service.apply(OWNER,id,new Apply(d.version(),true,"Synthetic expired",false));
        assertThat(blocked.status()).isEqualTo("APPROVED");
        var issue=query.detail(OWNER,id);
        assertThat(issue.issues()).extracting(Issue::code).containsExactly("DATE_PASSED");
        assertThat(service.status(OWNER,id,issue.version()).canRecover()).isTrue();
        service.recover(OWNER,id,new Recovery(issue.version(),true,"Synthetic recovery"));
        var recovered=query.detail(OWNER,id);
        assertThat(recovered.entry().status().name()).isEqualTo("CANCELLED");
        assertThat(recovered.steps()).isEqualTo(d.steps());
        assertThat(recovered.entry().effectiveDate()).isEqualTo(d.entry().effectiveDate());
        assertThat(recovered.issues()).extracting(Issue::state).containsExactly("RESOLVED");
        assertThat(sql.queryForObject("select count(*) from employee_assignments where source_request_id=?",Integer.class,id)).isZero();
        assertThat(sql.queryForObject("select count(*) from workflow_applications where request_id=?",Integer.class,id)).isZero();
    }
}
