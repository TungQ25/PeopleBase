package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.organization.service.LeadershipGuard;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.*;
import static com.peoplebase.api.organization.enums.ManagementLevel.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:55451/life01",
        "spring.datasource.username=lifelab","spring.flyway.enabled=false",
        "app.bootstrap.admin.username=","app.bootstrap.admin.password=","spring.mail.host=127.0.0.1","spring.mail.port=1"})
@EnabledIfEnvironmentVariable(named="LIFE01_ISOLATED",matches="true")
@Tag("acceptance")
class PersonnelChangeDraftTests {
    @Autowired JdbcTemplate sql;
    @Autowired NamedParameterJdbcTemplate db;
    @Autowired UserAccountRepository accounts;
    @Autowired EmployeeIdentityService calendar;
    @Autowired Clock clock;
    @Autowired AuthorizationService authorization;
    @Autowired TransactionTemplate tx;
    @Autowired PersonnelChangeDrafts drafts;
    @Autowired PersonnelChangeQuery read;
    long source;
    LocalDate day;
    final Action move = new Action(DEPARTMENT_TRANSFER,802L,804L,null);
    final Action promotion = new Action(PROMOTION,null,null,TEAM_MANAGER);
    final Action team = new Action(TEAM_TRANSFER,801L,802L,null);

    Detail save(Long id, Draft input) {
        return tx.execute(s -> drafts.save("lifefixture",id,input));
    }
    Draft input(Long version, Action... actions) {
        return new Draft(9003L,source,day.plusDays(2),"Synthetic plan",List.of(actions),version);
    }
    List<String> snapshot() {
        List<String> result = new ArrayList<>();
        for (String table : List.of("employees","employee_assignments","manager_assignments","employee_status_periods",
                "account_roles","user_accounts","approval_tasks","approval_decisions","workflow_applications",
                "workflow_issues","permissions","contracts","compensation_assignments","role_permissions","management_level_permissions","organization_settings")) {
            result.add(sql.queryForObject("select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t",String.class));
        }
        return result;
    }
    @Test void transactionalPlans() throws Exception {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                  and inet_server_addr()=inet '127.0.0.1' and exists(select from employees where id=9003 and company_email='actor3@example.test')
                """,Boolean.class)).isTrue();
        var actor=authorization.access("lifefixture");
        day=actor.date();
        source=sql.queryForObject("select id from employee_assignments where employee_id=9003 and effective_period @> ?",Long.class,day);
        assertThat(actor.hasOrganization("personnel_change.create")).isTrue();
        assertThat(actor.hasOrganization("personnel_change.update_draft")).isTrue();
        var before=snapshot();
        var options=tx.execute(s->drafts.options("lifefixture",null,"Actor3",0));
        assertThat(options.candidates()).hasSize(1);
        assertThat(options.destinations()).noneMatch(u->u.teamId()==803L || u.teamId()==805L);
        for (Draft bad:List.of(input(null,move,move),input(null,promotion,promotion),input(null,team,promotion),
                input(null,new Action(TEAM_TRANSFER,802L,804L,null)),input(null,new Action(DEPARTMENT_TRANSFER,801L,802L,null)),
                input(null,new Action(DEPARTMENT_TRANSFER,802L,801L,null)),input(null,new Action(TEAM_TRANSFER,801L,803L,null)),
                input(null,new Action(DEPARTMENT_TRANSFER,803L,805L,null)),input(null,new Action(PROMOTION,null,null,CEO)),
                input(null,new Action(PROMOTION,null,null,DEPARTMENT_MANAGER)),input(null,new Action(DEMOTION,null,null,TEAM_MANAGER)),
                input(null,new Action(MANAGER_ASSIGNMENT,null,null,null)),new Draft(9003L,source,day.minusDays(1),"Synthetic",List.of(team),null)))
            assertThatThrownBy(()->save(null,bad)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(()->save(null,new Draft(9009L,source,day,"Synthetic",List.of(team),null))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->save(null,new Draft(9003L,source+1,day,"Synthetic",List.of(team),null))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->PersonnelChangePlan.validate(input(null,move),
                new Assignment(1,null,null,null,null,"Synthetic",CEO,day,null))).isInstanceOf(BusinessRuleException.class);
        var existing=tx.execute(s->read.detail("lifefixture",59006L));
        assertThatThrownBy(()->save(59006L,new Draft(9006L,existing.source().id(),day,"Synthetic",List.of(move),existing.version())))
                .isInstanceOf(ConflictException.class);
        long ending=sql.queryForObject("select id from employee_assignments where employee_id=9010 and effective_period @> ?",Long.class,day);
        assertThatThrownBy(()->save(null,new Draft(9010L,ending,day.plusDays(5),"Synthetic",List.of(move),null)))
                .isInstanceOf(BusinessRuleException.class);
        var demoted=save(null,new Draft(9008L,sql.queryForObject(
                "select id from employee_assignments where employee_id=9008",Long.class),day.plusDays(1),"Synthetic",
                List.of(new Action(DEMOTION,null,null,EMPLOYEE)),null));
        assertThat(demoted.proposed().level()).isEqualTo(EMPLOYEE);
        assertThat(demoted.current().level()).isEqualTo(TEAM_MANAGER);
        var created=save(null,input(null,promotion,move));
        long id=created.entry().id();
        assertThat(created.actions()).containsExactly(move,promotion);
        assertThat(created.source().id()).isEqualTo(source);
        assertThat(created.entry().effectiveDate()).isNull();
        assertThat(created.entry().kind()).isEqualTo("COMBINED");
        var edited=save(id,input(created.version(),team));
        assertThat(edited.version()).isGreaterThan(created.version());
        assertThat(edited.actions()).containsExactly(team);
        assertThatThrownBy(()->save(id,input(created.version(),move))).isInstanceOf(ConflictException.class);
        var gate=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<String>> races=new ArrayList<>();
            for(Action action:List.of(move,promotion)) races.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                try { save(id,input(edited.version(),action));return "ok"; }
                catch(ConflictException e){return "stale";}
            }));
            assertThat(List.of(races.get(0).get(30,TimeUnit.SECONDS),races.get(1).get(30,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("ok","stale");
        }
        assertThat(sql.queryForObject("select count(*) from audit_logs where entity_type='PersonnelChange' and entity_id=?",Integer.class,id)).isEqualTo(3);
        var current=tx.execute(s->read.detail("lifefixture",id));
        var fail=mock(LeadershipGuard.class);
        doThrow(new ConflictException("test audit failure")).when(fail).audit(any(),any(),any(),any(),any(),any(),any());
        drafts=new PersonnelChangeDrafts(db,authorization,accounts,calendar,clock,read,fail);
        int count=sql.queryForObject("select count(*) from workflow_requests",Integer.class);
        assertThatThrownBy(()->save(id,input(current.version(),move,promotion))).hasMessage("test audit failure");
        assertThatThrownBy(()->save(null,input(null,move,promotion))).hasMessage("test audit failure");
        assertThat(sql.queryForObject("select count(*) from workflow_requests",Integer.class)).isEqualTo(count);
        Detail restored=tx.execute(s->read.detail("lifefixture",id));
        assertThat(restored).isEqualTo(current);
        assertThat(snapshot()).isEqualTo(before);
    }
}
