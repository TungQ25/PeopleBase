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

/** Real V70 data and committed native decisions, in a dedicated CI upgrade schema. */
@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class KPIReviewCancellationMigrationTests {
    static final String SCHEMA="kpi_v71_upgrade";
    Flyway flyway(String url,String target){return Flyway.configure().dataSource(url,"entity_test","")
        .schemas(SCHEMA).defaultSchema(SCHEMA).target(target).load();}
    String scalar(Connection c,String query)throws SQLException {try(var s=c.createStatement();var r=s.executeQuery(query)){assertThat(r.next()).isTrue();return r.getString(1);}}
    void execute(Connection c,String query)throws SQLException {try(var s=c.createStatement()){s.execute(query);}}
    void rejected(Connection c,String query)throws SQLException {
        try{execute(c,query);fail("Native guard accepted an invalid cancellation or history mutation");}
        catch(SQLException expected){assertThat(expected.getSQLState()).isEqualTo("23514");}
    }
    Map<String,String> rows(Connection c)throws SQLException {
        var tables=new ArrayList<String>();try(var s=c.createStatement();var r=s.executeQuery("select table_name from information_schema.tables where table_schema=current_schema() and table_type='BASE TABLE' and table_name<>'flyway_schema_history' order by table_name")){while(r.next())tables.add(r.getString(1));}
        var out=new LinkedHashMap<String,String>();for(String table:tables)out.put(table,scalar(c,"select md5(coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text)::text,'')) from \""+table+"\" t"));return out;
    }
    String otherFunctions(Connection c)throws SQLException {return scalar(c,"select md5(string_agg(pg_get_functiondef(p.oid),E'\\n' order by p.proname,p.oid)) from pg_proc p join pg_namespace n on n.oid=p.pronamespace where n.nspname=current_schema() and p.proname<>'protect_performance_review_version'");}
    String otherConstraints(Connection c)throws SQLException {return scalar(c,"select md5(string_agg(c.relname||':'||t.conname||':'||pg_get_constraintdef(t.oid),E'\\n' order by c.relname,t.conname)) from pg_constraint t join pg_class c on c.oid=t.conrelid join pg_namespace n on n.oid=c.relnamespace where n.nspname=current_schema() and t.conname<>'ck_performance_version_approval'");}
    @Test void upgradeV70ToV71PreservesAllRowsAndEveryOtherGuardWithExactApprovalLineage()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url")+"?currentSchema="+SCHEMA+",public";
        flyway(url,"70").migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","")){
            execute(c,"insert into user_accounts(username,account_type,password_hash,status,activated_at,password_changed_at) values('apiowner','SYSTEM_OWNER','isolated-upgrade-fixture','ACTIVE',now(),now())");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("api-fixture.sql"));
            execute(c,"insert into performance_cycles(code,start_date,scoring_policy_id,rating_policy_id,created_by_id) values('UPGRADE-V71',date_trunc('month',current_date)::date,1,1,1)");
            c.setAutoCommit(false);
            execute(c,"insert into performance_reviews(employee_id,cycle_id,created_by_id) values(102,1,101)");
            execute(c,"insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,created_by_id) select 1,1,102,id,scoring_policy_id,rating_policy_id,start_date,end_date,101,101,101 from performance_cycles where id=1");
            execute(c,"update performance_reviews set current_version_no=1 where id=1");
            execute(c,"update performance_review_versions set status='UNDER_MANAGER_REVIEW',reviewer_comment='Original qualitative evidence',final_kpi_score=100,rating='B',rating_span='[100,110)'::numrange where id=1");c.commit();
            execute(c,"insert into performance_review_decisions(review_version_id,employee_id,reviewer_id,action,actor_id,permission_id,authority_source,authority_scope,role_grant_id,role_id,authorization_snapshot,decided_at,idempotency_key) select 1,102,101,'SUBMIT',101,p.id,'ROLE','ORGANIZATION',g.id,g.role_id,'{}'::jsonb,clock_timestamp(),'upgrade-submit' from permissions p join account_roles g on g.account_id=101 and g.role_id=101 where p.code='kpi.review'");
            execute(c,"update performance_review_versions set status='PENDING_APPROVAL',submit_decision_id=(select id from performance_review_decisions where idempotency_key='upgrade-submit') where id=1");c.commit();
            execute(c,"insert into performance_review_decisions(review_version_id,employee_id,reviewer_id,action,actor_id,permission_id,authority_source,authority_scope,role_grant_id,role_id,authorization_snapshot,decided_at,idempotency_key) select 1,102,101,'APPROVE',103,p.id,'ROLE','ORGANIZATION',g.id,g.role_id,'{}'::jsonb,clock_timestamp(),'upgrade-approve' from permissions p join account_roles g on g.account_id=103 and g.role_id=102 where p.code='kpi.approve'");
            execute(c,"update performance_review_versions set status='APPROVED',approval_decision_id=(select id from performance_review_decisions where idempotency_key='upgrade-approve') where id=1");c.commit();c.setAutoCommit(true);
            rejected(c,"update performance_review_versions set status='CANCELLED',cancellation_reason='Not allowed before V71' where id=1");
            var before=rows(c);String functions=otherFunctions(c),constraints=otherConstraints(c);
            String approved=scalar(c,"select (to_jsonb(v)-'status'-'cancellation_reason')::text from performance_review_versions v where id=1");
            var migrated=flyway(url,"71").migrate();assertThat(migrated.migrationsExecuted).isEqualTo(1);
            assertThat(rows(c)).isEqualTo(before);assertThat(otherFunctions(c)).isEqualTo(functions);assertThat(otherConstraints(c)).isEqualTo(constraints);
            assertThat(flyway(url,"71").validateWithResult().validationSuccessful).isTrue();
            rejected(c,"update performance_review_versions set status='CANCELLED',cancellation_reason='Erase approval',approval_decision_id=null where id=1");
            rejected(c,"update performance_review_versions set status='CANCELLED',cancellation_reason='Rewrite score',final_kpi_score=101 where id=1");
            rejected(c,"update performance_review_versions set status='CANCELLED',cancellation_reason='Swap approval',approval_decision_id=99999 where id=1");
            execute(c,"update performance_review_versions set status='CANCELLED',cancellation_reason='Approved withdrawal, exact lineage retained' where id=1");
            assertThat(scalar(c,"select (to_jsonb(v)-'status'-'cancellation_reason')::text from performance_review_versions v where id=1")).isEqualTo(approved);
            assertThat(scalar(c,"select count(*) from performance_review_decisions d join performance_review_versions v on v.approval_decision_id=d.id and v.id=d.review_version_id where v.id=1 and d.action='APPROVE' and v.status='CANCELLED'")).isEqualTo("1");
            rejected(c,"update performance_review_versions set status='APPROVED',cancellation_reason=null where id=1");
            rejected(c,"delete from performance_review_versions where id=1");
            var after=rows(c);after.remove("performance_review_versions");before.remove("performance_review_versions");assertThat(after).isEqualTo(before);
            assertThat(flyway(url,"71").migrate().migrationsExecuted).isZero();
        }
    }
}
