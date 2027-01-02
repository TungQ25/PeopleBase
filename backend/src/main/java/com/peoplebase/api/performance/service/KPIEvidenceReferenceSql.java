package com.peoplebase.api.performance.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** One source-reference predicate for producer guards and projections. Expressions are caller literals. */
@Component
@RequiredArgsConstructor
public class KPIEvidenceReferenceSql {
    private final JdbcTemplate jdbc;
    public String attendance(String id){return predicate("kpi_attendance_source_referenced","attendance_version_id",id);}
    public String leave(String id){return predicate("kpi_leave_source_referenced","leave_request_id",id);}
    public String overtime(String id){return predicate("kpi_overtime_source_referenced","overtime_confirmation_id",id);}
    private String predicate(String function,String legacyColumn,String id){
        if(Boolean.TRUE.equals(jdbc.queryForObject("select to_regprocedure(?) is not null",Boolean.class,function+"(bigint)")))return function+"("+id+")";
        // V77 -> V78 populated-upgrade fixtures execute the old producers before migration.
        // An installed V78 missing its gate is corruption, not permission to fall back.
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from flyway_schema_history where version='78' and success)",Boolean.class)))throw new IllegalStateException("Native KPI reference gate unavailable");
        return "exists(select from kpi_evidence where "+legacyColumn+"="+id+")";
    }
}
