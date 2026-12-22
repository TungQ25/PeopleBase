package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.dto.TemporaryInactive.*;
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
@EnabledIfEnvironmentVariable(named="LIFE04_ISOLATED",matches="true")
@Transactional
class TemporaryInactiveQueryTests {
    @Autowired JdbcTemplate sql;
    @Autowired TemporaryInactiveQuery read;
    private static final String OWNER="lifefixture";
    private static String member(int id) { return "actor"+id+"@example.test"; }
    private static final Filter ALL=new Filter("TI-READ-",null,null,null,null,0,10,null,null);

    @BeforeEach void syntheticDrafts() {
        assertThat(sql.queryForObject("""
                select current_database()='life01' and current_user='lifelab' and inet_server_port()=55451
                  and inet_server_addr()=inet '127.0.0.1'
                  and exists(select from user_accounts where username='lifefixture' and account_type='SYSTEM_OWNER')
                  and exists(select from flyway_schema_history where version='57' and success and checksum=836534639)
                  and exists(select from roles where code='LAB_PC_TEAM')
                  and exists(select from employees where id=9003 and company_email='actor3@example.test')
                """,Boolean.class)).isTrue();
        sql.update("""
                insert into workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
                select 60000+employee_id,'TI-READ-'||employee_id,'TEMPORARY_INACTIVE',id,employee_id,'Synthetic'
                from user_accounts where employee_id in (9003,9004,9005,9006,9008)
                """);
        sql.update("""
                insert into temporary_inactive_requests(request_id,target_employee_id,start_date,end_date)
                select id,target_employee_id,current_date,current_date+2 from workflow_requests
                where request_code like 'TI-READ-%'
                """);
        sql.execute("set constraints all immediate");
    }

    @Test void scopePrecedesCountAndPage() {
        var filter=new Filter("TI-READ-",null,null,null,null,1,1,null,null);
        var result=read.directory(member(1),filter,false);
        assertThat(result.counts()).isEqualTo(new Counts(2,0,0,0,0,0));
        assertThat(result.items()).extracting(Entry::id).containsExactly(69003L);
        assertThat(read.directory(member(2),ALL,false).counts().total()).isEqualTo(3);
        assertThat(read.directory(member(7),ALL,false).counts().total()).isEqualTo(4);
        assertThat(read.directory(OWNER,ALL,false).counts().total()).isEqualTo(5);
        assertThatThrownBy(()->read.detail(member(1),69008)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->read.detail(member(7),69004)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->read.periods(member(7),9004)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test void selfReadDoesNotDiscloseOtherPeopleOrCreateHistory() {
        var person=member(3);
        assertThat(read.directory(person,ALL,true).items()).extracting(Entry::id).containsExactly(69003L);
        var detail=read.detail(person,69003);
        assertThat(detail.requesterId()).isNull();
        assertThat(detail.entry().phase()).isEqualTo("NONE");
        assertThat(detail.history().approvals()).isEmpty();
        assertThat(detail.periods()).isEmpty();
        assertThatThrownBy(()->read.detail(person,69005)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(sql.queryForObject("select count(*) from workflow_issues where request_id=69003",Long.class)).isZero();
    }

    @Test void searchIsLiteralAndFilterUsesInclusiveEnd() {
        var from=sql.queryForObject("select current_date+2",LocalDate.class);
        assertThat(read.directory(OWNER,new Filter("ti-read-9003",null,"NONE",from,from,0,1,null,null),false)
                .counts().total()).isEqualTo(1);
        assertThat(read.directory(OWNER,new Filter("TI-READ-%",null,null,null,null,0,1,null,null),false).items()).isEmpty();
        assertThatThrownBy(()->read.directory(OWNER,new Filter("",null,null,from,from.minusDays(1),0,1,null,null),false))
                .isInstanceOf(BusinessRuleException.class);
    }
}
