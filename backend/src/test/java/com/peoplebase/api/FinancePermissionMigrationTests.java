package com.peoplebase.api;

import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class FinancePermissionMigrationTests {
    static final String URL=System.getProperty("entity.test.upgrade.url");
    Flyway flyway(String schema,String target){return Flyway.configure().dataSource(URL,"entity_test","").schemas(schema).defaultSchema(schema).target(target).load();}
    String snapshot(JdbcTemplate jdbc,String table){return jdbc.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by id)::text,'[]') from "+table+" t",String.class);}
    @Test void upgrades73To74WithoutBindingActivationScopeOrHistoryChanges()throws Exception{
        String schema="finance_permission_upgrade";flyway(schema,"73").migrate();
        try(var connection=DriverManager.getConnection(URL,"entity_test","")){
            connection.createStatement().execute("set search_path to "+schema+",public");
            var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            jdbc.update("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','isolated-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(connection,new ClassPathResource("api-fixture.sql"));
            var before=new HashMap<String,String>();
            for(String table:List.of("roles","role_permissions","account_roles","management_level_permissions","audit_logs"))before.put(table,snapshot(jdbc,table));
            assertThat(flyway(schema,"74").migrate().migrationsExecuted).isEqualTo(1);
            var codes=jdbc.queryForList("select code from permissions where created_by='FLYWAY_FINANCE' and active and module='payroll' order by code",String.class);
            assertThat(codes).containsExactlyInAnyOrder("payroll.view_payment","payroll.reconcile_payment","payroll.reverse_payment","payroll.view_adjustment",
                "payroll.approve_adjustment","payroll.create_close_exception","payroll.approve_close_exception","payroll.deliver_payslip","payroll.close_period");
            for(var entry:before.entrySet())assertThat(snapshot(jdbc,entry.getKey())).as(entry.getKey()).isEqualTo(entry.getValue());
            assertThat(flyway(schema,"74").migrate().migrationsExecuted).isZero();flyway(schema,"74").validate();
        }
    }
    @Test void catalogCollisionFailsInsteadOfReusingUnreviewedPermission()throws Exception{
        String schema="finance_permission_collision";flyway(schema,"73").migrate();
        try(var connection=DriverManager.getConnection(URL,"entity_test","")){
            connection.createStatement().execute("set search_path to "+schema+",public");
            var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            jdbc.update("insert into permissions(code,name,module,active) values('payroll.view_payment','Unreviewed collision','payroll',true)");
            assertThatThrownBy(()->flyway(schema,"74").migrate()).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
            assertThat(jdbc.queryForObject("select count(*) from permissions where created_by='FLYWAY_FINANCE'",Long.class)).isZero();
            assertThat(jdbc.queryForObject("select name from permissions where code='payroll.view_payment'",String.class)).isEqualTo("Unreviewed collision");
        }
    }
}
