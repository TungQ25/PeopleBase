package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.organization.service.LeadershipGuard;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import static com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.DEPARTMENT_TRANSFER;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@EnabledIfEnvironmentVariable(named="LIFE02_ISOLATED",matches="true")
@Tag("acceptance")
class PersonnelChangeWorkflowTests {
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate tx;
    @Autowired PersonnelChangeDrafts drafts;
    @Autowired PersonnelChangeWorkflow workflow;
    @Autowired PersonnelChangeQuery query;
    @Autowired PersonnelChangeRouting routing;
    @Autowired AuthorizationService auth;
    @Autowired EmployeeIdentityService calendar;
    @Autowired Clock clock;
    @Autowired ObjectMapper json;

    private List<String> snapshot() {
        return List.of("workflow_requests","personnel_change_requests","personnel_change_actions","approval_tasks",
                "approval_decisions","approval_routing_events","workflow_issues","workflow_applications","audit_logs",
                "employees","employee_assignments","manager_assignments","employee_status_periods","contracts",
                "compensation_assignments","account_roles","user_accounts").stream().map(name->sql.queryForObject(
                "select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+name+" t",
                String.class)).toList();
    }

    private void rollback(Runnable attempt) {
        var before=snapshot();
        assertThatThrownBy(()->tx.executeWithoutResult(status->attempt.run()))
                .isInstanceOf(ConflictException.class).hasMessage("synthetic audit failure");
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test void failingAuditRollsBackWholeStep() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                and inet_server_addr()=inet '127.0.0.1' and exists(select from roles where code='LAB_WF_HEAD')
                and exists(select from employees where id=9003 and company_email='actor3@example.test')
                """,Boolean.class)).isTrue();
        var audit=mock(LeadershipGuard.class);
        doThrow(new ConflictException("synthetic audit failure")).when(audit).audit(any(),any(),any(),any(),any(),any(),any());
        var failing=new PersonnelChangeWorkflow(sql,auth,query,routing,audit,calendar,clock,json);
        String author="actor7@example.test",hr="actor4@example.test",ceo="actor12@example.test";
        var options=drafts.options(author,null,"ACTOR-3",0);
        var draft=drafts.save(author,null,new Draft(9003L,options.candidates().getFirst().source().id(),
                options.businessDate(),"Synthetic audit rollback",List.of(new Action(DEPARTMENT_TRANSFER,802L,804L,null)),null));
        long id=draft.entry().id();
        var input=new Submit(draft.version());
        rollback(()->failing.submit(author,id,input));
        var pending=workflow.submit(author,id,input);
        var step=workflow.commands(hr,id,pending.version());
        var first=new Decision(step.version(),step.taskId(),step.step(),step.taskVersion(),"Synthetic HR decision");
        rollback(()->failing.decide(hr,id,first,false));
        rollback(()->failing.decide(hr,id,first,true));
        var middle=workflow.decide(hr,id,first,true);
        var cancel=new Cancel(middle.version(),"Synthetic cancel");
        rollback(()->failing.cancel(author,id,cancel));
        var last=workflow.commands(ceo,id,middle.version());
        var second=new Decision(last.version(),last.taskId(),last.step(),last.taskVersion(),null);
        rollback(()->failing.decide(ceo,id,second,true));
        assertThat(workflow.cancel(author,id,cancel).status()).isEqualTo("CANCELLED");
        assertThat(sql.queryForObject("select count(*) from approval_decisions where request_id=?",Integer.class,id)).isOne();
    }
}
