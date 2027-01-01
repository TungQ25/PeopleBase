package com.peoplebase.api;

import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class KPIReportPermissionMigrationTests {
    private Flyway flyway(String schema,String target){return Flyway.configure().dataSource(System.getProperty("entity.test.upgrade.url"),"entity_test","").schemas(schema).defaultSchema(schema).target(target).load();}
    @Test void populated75To76AddsExactlyOnePermissionWithoutChangingFactsBindingsScopesOrHistory()throws Exception {
        String schema="kpi_report_v76_populated";flyway(schema,"75").migrate();
        try(var c=DriverManager.getConnection(System.getProperty("entity.test.upgrade.url"),"entity_test","");var s=c.createStatement()) {
            s.execute("set search_path to "+schema+",public");
            s.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','synthetic-upgrade-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-fixture.sql"));
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-contracts.sql"));
            var before=snapshot(c,schema);
            assertThat(flyway(schema,"76").migrate().migrationsExecuted).isEqualTo(1);
            flyway(schema,"76").validate();assertThat(flyway(schema,"76").migrate().migrationsExecuted).isZero();
            assertThat(snapshot(c,schema)).isEqualTo(before);
            try(var r=s.executeQuery("select code,module,active from permissions where created_by='FLYWAY_KPI_REPORT'")) {
                assertThat(r.next()).isTrue();assertThat(r.getString(1)).isEqualTo("kpi.view_report");assertThat(r.getString(2)).isEqualTo("kpi");assertThat(r.getBoolean(3)).isTrue();assertThat(r.next()).isFalse();
            }
            for(String table:List.of("role_permissions","management_level_permissions"))try(var r=s.executeQuery("select count(*) from "+table+" x join permissions p on p.id=x.permission_id where p.code='kpi.view_report'")) {r.next();assertThat(r.getLong(1)).isZero();}
        }
    }
    @Test void anUnreviewedCatalogCollisionFailsAtomically()throws Exception {
        String schema="kpi_report_v76_collision";flyway(schema,"75").migrate();
        try(var c=DriverManager.getConnection(System.getProperty("entity.test.upgrade.url"),"entity_test","");var s=c.createStatement()) {
            s.execute("set search_path to "+schema+",public");s.execute("insert into permissions(code,name,module,active) values('kpi.view_report','Unreviewed collision','kpi',false)");
            assertThatThrownBy(()->flyway(schema,"76").migrate()).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
            try(var r=s.executeQuery("select name,active from permissions where code='kpi.view_report'")){r.next();assertThat(r.getString(1)).isEqualTo("Unreviewed collision");assertThat(r.getBoolean(2)).isFalse();}
        }
    }
    private Map<String,String> snapshot(Connection c,String schema)throws SQLException {
        var tables=new ArrayList<String>();try(var s=c.prepareStatement("select table_name from information_schema.tables where table_schema=? and table_type='BASE TABLE' and table_name<>'flyway_schema_history' order by table_name")){s.setString(1,schema);try(var r=s.executeQuery()){while(r.next())tables.add(r.getString(1));}}
        var out=new TreeMap<String,String>();for(String table:tables)try(var s=c.createStatement();var r=s.executeQuery("select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t"+(table.equals("permissions")?" where code<>'kpi.view_report'":""))){r.next();out.put(table,r.getString(1));}return out;
    }
}
