package com.peoplebase.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.sql.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@Tag("postgres")
@EnabledIfSystemProperty(named="entity.test.upgrade.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:55439/peoplebase_entity_upgrade[\\w]*")
class KPINativeEvidenceMigrationTests {
    @Test void approvedV78UpgradesWithoutBackfillAndRejectsDirectFactoryBypass()throws Exception {
        String url=System.getProperty("entity.test.upgrade.url"),schema="int05_"+UUID.randomUUID().toString().replace("-","");
        var old=Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("77").load();old.migrate();
        try(var c=DriverManager.getConnection(url,"entity_test","");var s=c.createStatement()){
            s.execute("set search_path to "+schema+",public");
            String checksums=value(s,"select string_agg(version||':'||checksum,',' order by installed_rank) from flyway_schema_history where type='SQL'");
            long permissions=count(s,"permissions"),awards=count(s,"kpi_bonus_awards"),grants=count(s,"role_permissions");
            String columns=value(s,"select string_agg(column_name||':'||data_type,',' order by ordinal_position) from information_schema.columns where table_schema=current_schema() and table_name='kpi_approved_bonus_sources'");
            String producerColumns=value(s,"select string_agg(column_name||':'||data_type,',' order by ordinal_position) from information_schema.columns where table_schema=current_schema() and table_name='compensatory_reconciliation_sources'");
            var latest=Flyway.configure().dataSource(url,"entity_test","").schemas(schema).defaultSchema(schema).target("78").load();
            assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);latest.validate();assertThat(latest.migrate().migrationsExecuted).isZero();
            assertThat(value(s,"select string_agg(version||':'||checksum,',' order by installed_rank) from flyway_schema_history where type='SQL' and version<>'78'")).isEqualTo(checksums);
            assertThat(count(s,"permissions")).isEqualTo(permissions);assertThat(count(s,"role_permissions")).isEqualTo(grants);assertThat(count(s,"kpi_bonus_awards")).isEqualTo(awards);
            assertThat(value(s,"select string_agg(column_name||':'||data_type,',' order by ordinal_position) from information_schema.columns where table_schema=current_schema() and table_name='kpi_approved_bonus_sources'")).isEqualTo(columns);
            assertThat(value(s,"select string_agg(column_name||':'||data_type,',' order by ordinal_position) from information_schema.columns where table_schema=current_schema() and table_name='compensatory_reconciliation_sources'")).isEqualTo(producerColumns);
            assertThat(value(s,"select not kpi_attendance_source_referenced(null) and not kpi_leave_source_referenced(null) and not kpi_overtime_source_referenced(null)")).isEqualTo("t");
            for(String table:List.of("kpi_system_metric_bindings","kpi_system_evidence_bundles","kpi_system_evidence_members")){
                assertThat(count(s,table)).isZero();assertThatThrownBy(()->s.execute("truncate "+table)).isInstanceOf(SQLException.class);
            }
            assertThatThrownBy(()->s.execute("insert into kpi_system_metric_bindings(definition_id,metric_code,source_kind,measurement_unit,grain,aggregation,observation_rule,created_by_id,reason,configuration_audit_id) values(1,'LATE_COUNT','ATTENDANCE','COUNT','ATTENDANCE_OCCURRENCE','COUNT_OCCURRENCE','ASSIGNMENT_REVISION_WITHIN_CYCLE',1,'bypass',1)"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("factory owned");
            assertThat(value(s,"select kpi_exact_minutes(90)::numeric=1.5 and kpi_exact_minutes(1.5)::numeric=0.025 and kpi_exact_minutes(0)=0")).isEqualTo("t");
            assertThatThrownBy(()->s.executeQuery("select kpi_exact_minutes(1)")).isInstanceOf(SQLException.class).hasMessageContaining("not representable");
            assertThat(value(s,"select kpi_native_bundle_valid(999999)")).isEqualTo("f");
            assertThat(value(s,"select kpi_native_bonus_source_valid(999999)")).isEqualTo("f");
        }
    }
    private long count(Statement s,String table)throws SQLException{return Long.parseLong(value(s,"select count(*) from "+table));}
    private String value(Statement s,String query)throws SQLException{try(var r=s.executeQuery(query)){r.next();return r.getString(1);}}
}
