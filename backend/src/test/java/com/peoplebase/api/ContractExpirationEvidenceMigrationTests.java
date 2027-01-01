package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.sql.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class ContractExpirationEvidenceMigrationTests {
    @Test void upgradePreservesFactsThenCapturesActualExpiryAtomicallyAndRejectsVersionReuse() throws Exception {
        String url=System.getProperty("entity.test.upgrade.url"),schema="int04_"+UUID.randomUUID().toString().replace("-","");
        var base=Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("76").load();
        base.migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","");var s=c.createStatement()) {
            s.execute("set search_path to "+schema+",public");
            s.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','synthetic-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-fixture.sql"));
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-contract-expiration.sql"));
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-contract-payroll-integration.sql"));
            var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(url+"?currentSchema="+schema+",public","entity_test","");
            var jdbc=new org.springframework.jdbc.core.JdbcTemplate(ds);
            var legacy=new ContractPayrollSnapshotFixture(jdbc,new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));legacy.prepare();
            String frozen=value(s,"select convert_from(source_bytes,'UTF8')::jsonb->'employees'->0->'contract' from payroll_snapshot_manifests where snapshot_id="+legacy.snapshot());
            String observation=value(s,"select payroll_source_observation_key("+legacy.period()+")");
            var allBefore=facts(s);
            String before=digest(s);
            var latest=Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("77").load();
            assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);latest.validate();
            assertThat(latest.migrate().migrationsExecuted).isZero();assertThat(digest(s)).isEqualTo(before);
            assertThat(facts(s)).isEqualTo(allBefore);
            assertThat(value(s,"select payroll_source_observation_key("+legacy.period()+")")).isEqualTo(observation);
            s.execute("set timezone='Pacific/Auckland'");
            c.setAutoCommit(false);
            s.executeUpdate("update contracts set status='EXPIRED' where id=901");
            assertThat(value(s,"select count(*) from contract_expiration_evidence where contract_id=901 and previous_version=0 and resulting_version=1")).isEqualTo("1");
            c.rollback();s.execute("set local timezone='UTC'");assertThat(digest(s)).isEqualTo(before);s.execute("set local timezone='Pacific/Auckland'");
            s.executeUpdate("update contracts set status='EXPIRED' where id=901");
            s.executeUpdate("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason) select 'ContractExpirationReason',id,'RECORD_REASON',actor_id,actor_username,occurred_at,'Natural expiry confirmed' from audit_logs where entity_type='Contract' and entity_id=901 and action='EXPIRE'");
            c.commit();
            assertThat(value(s,"select business_timezone from contract_expiration_evidence where contract_id=901")).isEqualTo("UTC");
            assertThat(value(s,"select (business_date=(occurred_at at time zone business_timezone)::date)::text from contract_expiration_evidence where contract_id=901")).isEqualTo("true");
            assertThat(value(s,"select status||':'||version from contracts where id=901")).isEqualTo("EXPIRED:1");
            try(var q=c.prepareStatement("select payroll_contract_source_equivalent(?,108,(select work_date from payroll_snapshot_attendance_days where snapshot_id=?),cast(? as jsonb))")) {
                q.setLong(1,legacy.snapshot());q.setLong(2,legacy.snapshot());q.setString(3,frozen);
                try(var result=q.executeQuery()){result.next();assertThat(result.getBoolean(1)).isFalse();}
            }
            assertThat(value(s,"select count(*) from payroll_contract_lineage_attestations")).isEqualTo("0");

            assertThatThrownBy(()->s.executeUpdate("update contracts set version=0 where id=901")).isInstanceOf(SQLException.class);c.rollback();
            assertThatThrownBy(()->s.executeUpdate("delete from contract_expiration_evidence where contract_id=901")).isInstanceOf(SQLException.class);c.rollback();
            assertThatThrownBy(()->s.executeUpdate("truncate contract_expiration_evidence")).isInstanceOf(SQLException.class);c.rollback();
            s.executeUpdate("update contracts set status='EXPIRED' where id=910");
            assertThatThrownBy(c::commit).isInstanceOf(SQLException.class);c.rollback();
            assertThat(value(s,"select status||':'||version from contracts where id=910")).isEqualTo("ACTIVE:0");
            assertThat(value(s,"select count(*) from contract_expiration_evidence where contract_id=910")).isEqualTo("0");
        }
    }
    String value(Statement s,String sql)throws SQLException { try(var r=s.executeQuery(sql)){r.next();return r.getString(1);} }
    String digest(Statement s)throws SQLException { return value(s,"select md5(coalesce(string_agg(to_jsonb(c)::text,'|' order by c.id),'')) from contracts c"); }
    Map<String,String> facts(Statement s)throws SQLException {
        var result=new LinkedHashMap<String,String>();
        for(String table:List.of("employees","employee_assignments","employee_status_periods","user_accounts","organization_settings",
            "contracts","audit_logs","permissions","role_permissions","management_level_permissions","account_roles",
            "payroll_periods","payroll_source_snapshots","payroll_source_references","payroll_snapshot_manifests","payroll_manual_inputs",
            "payroll_runs","payroll_items","payroll_payslips"))
            result.put(table,value(s,"select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t"));
        return result;
    }

    @Test void legacyMissingCapturedContractIsDetectedAndItsUnknownStateCannotReuseCorrectionExpectation() throws Exception {
        String url=System.getProperty("entity.test.upgrade.url"),schema="int04_missing_"+UUID.randomUUID().toString().replace("-","");
        Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("76").load().migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","");var st=c.createStatement()) {
            st.execute("set search_path to "+schema+",public");
            st.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','synthetic-fixture','ACTIVE',now(),now())");
            for(String resource:List.of("api-fixture.sql","api-contract-expiration.sql","api-contract-payroll-integration.sql"))
                ScriptUtils.executeSqlScript(c,new ClassPathResource(resource));
            var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(url+"?currentSchema="+schema+",public","entity_test","");
            var fixture=new ContractPayrollSnapshotFixture(new org.springframework.jdbc.core.JdbcTemplate(ds),new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));
            fixture.omitContractRows=true;fixture.prepare();long snapshot=fixture.snapshot(),period=fixture.period();
            String frozen=value(st,"select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id="+snapshot);
            Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("77").load().migrate();
            assertThat(value(st,"select count(*) from payroll_source_changes("+snapshot+") where kind='CONTRACT'")).isEqualTo("1");
            String stale=value(st,"select payroll_source_observation_key("+period+")");
            st.executeUpdate("update contracts set updated_by_id=106 where id=901");
            assertThat(value(st,"select payroll_source_observation_key("+period+")")).isNotEqualTo(stale);
            assertThat(value(st,"select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id="+snapshot)).isEqualTo(frozen);
            assertThat(value(st,"select count(*) from payroll_contract_lineage_attestations")).isEqualTo("0");
        }
    }

    @Test void modernCaptureExecutesAttestationAndProvesTheSingleNaturalExpiryWithoutChangingFrozenBytes()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url"),schema="int04_modern_"+UUID.randomUUID().toString().replace("-","");
        Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("77").load().migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","");var st=c.createStatement()) {
            st.execute("set search_path to "+schema+",public");
            st.execute("insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','synthetic-fixture','ACTIVE',now(),now())");
            for(String resource:List.of("api-fixture.sql","api-contract-expiration.sql","api-contract-payroll-integration.sql"))
                ScriptUtils.executeSqlScript(c,new ClassPathResource(resource));
            var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(url+"?currentSchema="+schema+",public","entity_test","");
            var fixture=new ContractPayrollSnapshotFixture(new org.springframework.jdbc.core.JdbcTemplate(ds),new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));fixture.prepare();
            long snapshot=fixture.snapshot();
            String frozen=value(st,"select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id="+snapshot);
            assertThat(value(st,"select count(*) from payroll_contract_lineage_attestations where contract_id=901 and contract_version=1")).isEqualTo("1");
            c.setAutoCommit(false);st.executeUpdate("update contracts set status='EXPIRED' where id=901");
            st.executeUpdate("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason) select 'ContractExpirationReason',id,'RECORD_REASON',actor_id,actor_username,occurred_at,'Modern natural expiry' from audit_logs where entity_type='Contract' and entity_id=901 and action='EXPIRE'");c.commit();
            assertThat(value(st,"select count(*) from contract_expiration_evidence where previous_version=1 and resulting_version=2")).isEqualTo("1");
            assertThat(value(st,"select count(*) from payroll_source_changes("+snapshot+") where kind='CONTRACT'")).isEqualTo("0");
            assertThat(value(st,"select encode(source_bytes,'hex')||':'||encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id="+snapshot)).isEqualTo(frozen);
        }
    }

}
