package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.sql.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class LifecycleTaskMigrationTests {
    private static final String SCHEMA="life07_v75_upgrade";
    private Flyway flyway(String url,String version) {
        return Flyway.configure().dataSource(url,"entity_test","").schemas(SCHEMA).defaultSchema(SCHEMA).target(version).load();
    }
    @Test void upgradesPopulatedV74ToV75WithoutChangingEmploymentGrantsOrHistoricalFacts()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url");
        flyway(url,"74").migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","");var s=c.createStatement()) {
            s.execute("set search_path to "+SCHEMA+",public");
            s.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','synthetic-upgrade-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-fixture.sql"));
            var before=snapshot(c);
            assertThat(flyway(url,"75").migrate().migrationsExecuted).isEqualTo(1);
            flyway(url,"75").validate();
            assertThat(flyway(url,"75").migrate().migrationsExecuted).isZero();
            assertThat(snapshot(c)).isEqualTo(before);
            try(var r=s.executeQuery("select count(*) from permissions where module='lifecycle_task' and active")) {
                r.next();assertThat(r.getInt(1)).isEqualTo(7);
            }
            try(var r=s.executeQuery("select count(*) from role_permissions rp join permissions p on p.id=rp.permission_id where p.module='lifecycle_task'")) {
                r.next();assertThat(r.getInt(1)).isZero();
            }
            try(var r=s.executeQuery("select count(*) from management_level_permissions rp join permissions p on p.id=rp.permission_id where p.module='lifecycle_task'")) {
                r.next();assertThat(r.getInt(1)).isZero();
            }
            for(String table:List.of("lifecycle_cases","lifecycle_tasks","lifecycle_task_events")) {
                try(var r=s.executeQuery("select count(*) from "+table)){r.next();assertThat(r.getInt(1)).isZero();}
            }
        }
    }
    private Map<String,String> snapshot(Connection c)throws SQLException {
        var facts=new LinkedHashMap<String,String>();
        for(String table:List.of("employees","employee_assignments","employee_status_periods","user_accounts","roles",
                "role_permissions","management_level_permissions","account_roles","organization_settings","employee_types",
                "contracts","contract_documents","workflow_requests","resignation_requests","audit_logs","permissions")) {
            try(var s=c.createStatement();var r=s.executeQuery("select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t"
                    +(table.equals("permissions")?" where module<>'lifecycle_task'":""))) {
                r.next();facts.put(table,r.getString(1));
            }
        }
        return facts;
    }
}
