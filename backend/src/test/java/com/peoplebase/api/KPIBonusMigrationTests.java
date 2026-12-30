package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.sql.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class KPIBonusMigrationTests {
    static final String SCHEMA="kpi_bonus_upgrade";
    Flyway flyway(String url,String target){return Flyway.configure().dataSource(url,"entity_test","").schemas(SCHEMA).defaultSchema(SCHEMA).target(target).load();}
    String scalar(Connection c,String query)throws SQLException {try(var s=c.createStatement();var r=s.executeQuery(query)){assertThat(r.next()).isTrue();return r.getString(1);}}
    void execute(Connection c,String query)throws SQLException {try(var s=c.createStatement()){s.execute(query);}}
    void rejected(Connection c,String query)throws SQLException {try{execute(c,query);fail("Native draft history guard accepted an invalid mutation");}catch(SQLException expected){assertThat(expected.getSQLState()).isEqualTo("23514");}}
    Map<String,String> rows(Connection c)throws SQLException {
        var tables=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("select table_name from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE' and table_name not in ('flyway_schema_history','permissions','kpi_bonus_policy_drafts','kpi_bonus_tier_drafts') order by table_name")){while(r.next())tables.add(r.getString(1));}
        var out=new LinkedHashMap<String,String>();for(String table:tables)out.put(table,scalar(c,"select md5(coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'')) from \""+table+"\" t"));return out;
    }
    @Test void upgradesV71WithoutChangingPublishedPoliciesOrAnyExistingBusinessData()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url");flyway(url,"71").migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","")){
            execute(c,"set search_path to "+SCHEMA+",public");
            execute(c,"insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','isolated-upgrade-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-fixture.sql"));
            execute(c,"insert into kpi_bonus_policies(code,revision_no,rating_policy_id,base_bonus_amount,currency,effective_from,approved_by_id,approved_at,reason) values('LEGACY_SIGNED',1,1,101,'VND',current_date-60,101,clock_timestamp(),'Known signed legacy policy')");
            execute(c,"insert into kpi_bonus_tiers(policy_id,rating_policy_id,rating,score_span,coefficient) select p.id,p.rating_policy_id,b.rating,b.score_span,b.coefficient from kpi_bonus_policies p join kpi_rating_bands b on b.policy_id=p.rating_policy_id where p.code='LEGACY_SIGNED'");
            var before=rows(c);var oldPermissions=scalar(c,"select md5(jsonb_agg(to_jsonb(p) order by id)::text) from permissions p where code not in ('kpi.view_protected','kpi.update_protected')");
            assertThat(flyway(url,"73").migrate().migrationsExecuted).isEqualTo(2);assertThat(rows(c)).isEqualTo(before);
            assertThat(scalar(c,"select md5(jsonb_agg(to_jsonb(p) order by id)::text) from permissions p where code not in ('kpi.view_protected','kpi.update_protected','kpi.bonus_view','kpi.bonus_create','kpi.bonus_approve','kpi.bonus_policy_manage')")).isEqualTo(oldPermissions);
            assertThat(scalar(c,"select count(*) from permissions where code in ('kpi.bonus_view','kpi.bonus_create','kpi.bonus_approve','kpi.bonus_policy_manage') and active")).isEqualTo("4");
            assertThat(scalar(c,"select count(*) from role_permissions r join permissions p on p.id=r.permission_id where p.code like 'kpi.bonus%' ")).isEqualTo("0");assertThat(scalar(c,"select count(*) from management_level_permissions r join permissions p on p.id=r.permission_id where p.code like 'kpi.bonus%' ")).isEqualTo("0");
            assertThat(scalar(c,"select count(*) from kpi_bonus_policy_drafts")).isEqualTo("0");assertThat(scalar(c,"select count(*) from kpi_bonus_tier_drafts")).isEqualTo("0");assertThat(flyway(url,"73").validateWithResult().validationSuccessful).isTrue();assertThat(flyway(url,"73").migrate().migrationsExecuted).isZero();
            execute(c,"insert into kpi_bonus_policy_drafts(code,revision_no,rating_policy_id,base_bonus_amount,currency,allow_draft_cancellation,effective_from,effective_to,reason,created_by_id) select code,revision_no,rating_policy_id,base_bonus_amount,currency,allow_draft_cancellation,effective_from,effective_to,reason,101 from kpi_bonus_policies where code='LEGACY_SIGNED'");
            rejected(c,"update kpi_bonus_policy_drafts d set status='ACTIVATED',published_policy_id=p.id,activated_by_id=p.approved_by_id,activated_at=p.approved_at from kpi_bonus_policies p where p.code=d.code");
            execute(c,"insert into kpi_bonus_tier_drafts(draft_id,rating_policy_id,rating,score_span,coefficient) select d.id,d.rating_policy_id,b.rating,b.score_span,b.coefficient from kpi_bonus_policy_drafts d join kpi_rating_bands b on b.policy_id=d.rating_policy_id");
            execute(c,"update kpi_bonus_policy_drafts d set status='ACTIVATED',published_policy_id=p.id,activated_by_id=p.approved_by_id,activated_at=p.approved_at from kpi_bonus_policies p where p.code=d.code");
            rejected(c,"update kpi_bonus_policy_drafts set base_bonus_amount=102");rejected(c,"delete from kpi_bonus_policy_drafts");rejected(c,"update kpi_bonus_tier_drafts set coefficient=coefficient");rejected(c,"delete from kpi_bonus_tier_drafts");rejected(c,"truncate kpi_bonus_tier_drafts");assertThat(rows(c)).isEqualTo(before);
        }
    }
}
