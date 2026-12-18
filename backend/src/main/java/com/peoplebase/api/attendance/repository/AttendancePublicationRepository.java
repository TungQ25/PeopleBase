package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AttendancePublicationRepository {
    private final NamedParameterJdbcTemplate sql;

    // Only the membership captured at publication determines which version owns a result.
    private static final String PUBLISHED = """
            with days as (
                select d.*,o.business_timezone from attendance_finalized_days d
                join organization_settings o on o.id=d.settings_id
                where d.period_version_id in (:versions)
            ), results as (
                select d.period_version_id,d.employee_id,d.work_date,r.slot,d.schedule_id,r.shift_revision_id,
                    r.scheduled_shift_id,r.id result_id,'BASE' source_type,r.run_id,d.correction_id,d.business_timezone,
                    r.requirement,r.completion,r.presence,r.covering_reason,r.effective_check_in,r.effective_check_out,
                    r.normal_working_seconds,r.late_seconds,r.early_leave_seconds,r.late_violation,r.early_leave_violation
                from days d join attendance_calculation_results r on r.run_id=d.base_run_id
                union all
                select d.period_version_id,d.employee_id,d.work_date,r.slot,d.schedule_id,r.shift_revision_id,
                    null,r.id,'CORRECTED',r.run_id,d.correction_id,d.business_timezone,
                    r.requirement,r.completion,r.presence,r.covering_reason,r.effective_check_in,r.effective_check_out,
                    r.normal_working_seconds,r.late_seconds,r.early_leave_seconds,r.late_violation,r.early_leave_violation
                from days d join schedule_source_reconciliation_results r on r.run_id=d.corrected_run_id
                union all
                select v.period_version_id,v.employee_id,v.work_date,v.slot,v.schedule_id,s.shift_revision_id,
                    r.scheduled_shift_id,r.id,'LEGACY',null,null,s.business_timezone,
                    r.requirement,r.completion,r.presence,r.covering_reason,r.effective_check_in,r.effective_check_out,
                    r.normal_working_minutes::numeric*60,r.late_minutes::numeric*60,r.early_leave_minutes::numeric*60,
                    r.late_violation,r.early_leave_violation
                from attendance_version_results v join attendance_results r on r.id=v.result_id
                join scheduled_shifts s on s.id=r.scheduled_shift_id
                where v.period_version_id in (:versions)
            )
            """;
    private static final String CHANGE = """
            , prior as (select * from results where period_version_id=:before),
            next as (select * from results where period_version_id=:after),
            changes as (
                select coalesce(a.employee_id,b.employee_id) employee_id,coalesce(a.work_date,b.work_date) work_date,
                    coalesce(a.slot,b.slot) slot,case
                      when a.result_id is null then 'ADDED' when b.result_id is null then 'REMOVED'
                      when (a.requirement,a.completion,a.presence,a.covering_reason,a.effective_check_in,a.effective_check_out,
                            a.normal_working_seconds,a.late_seconds,a.early_leave_seconds,a.late_violation,a.early_leave_violation)
                        is distinct from
                           (b.requirement,b.completion,b.presence,b.covering_reason,b.effective_check_in,b.effective_check_out,
                            b.normal_working_seconds,b.late_seconds,b.early_leave_seconds,b.late_violation,b.early_leave_violation)
                      then 'RESULT_CHANGED'
                      when (a.source_type,a.run_id,a.result_id,a.correction_id,a.schedule_id,a.shift_revision_id,
                            a.scheduled_shift_id,a.business_timezone)
                        is distinct from
                           (b.source_type,b.run_id,b.result_id,b.correction_id,b.schedule_id,b.shift_revision_id,
                            b.scheduled_shift_id,b.business_timezone)
                      then 'SOURCE_CHANGED'
                    end change_kind
                from prior a full join next b using(employee_id,work_date,slot)
            ), day_sources as (
                select period_version_id,employee_id,work_date,
                    jsonb_build_array(schedule_id,inclusion_id,assignment_id,correction_id,settings_id,base_run_id,corrected_run_id) refs
                from days
                union all
                select period_version_id,employee_id,work_date,
                    jsonb_build_array('LEGACY',jsonb_agg(result_id order by slot))
                from results where source_type='LEGACY' group by period_version_id,employee_id,work_date
            ), prior_days as (select * from day_sources where period_version_id=:before),
            next_days as (select * from day_sources where period_version_id=:after),
            changed_days as (
                select coalesce(a.employee_id,b.employee_id) employee_id
                from prior_days a full join next_days b using(employee_id,work_date)
                where a.refs is distinct from b.refs
            )
            """;
    private static final List<String> FIELDS = List.of("result_id","source_type","run_id","correction_id","schedule_id",
            "shift_revision_id","scheduled_shift_id","business_timezone","requirement","completion","presence","covering_reason",
            "effective_check_in","effective_check_out","normal_working_seconds","late_seconds","early_leave_seconds",
            "late_violation","early_leave_violation");

    public PublishedSummary summary(long version) {
        return sql.queryForObject(PUBLISHED + """
                select (select count(*) from (
                    select employee_id from days union select employee_id from results
                ) employees) employee_count, (select count(*) from days) day_count,(select count(*) from results) result_count
                """,version(version),(rs,n) -> {
            long days=rs.getLong("day_count");
            return new PublishedSummary(rs.getLong("employee_count"),days==0 ? null : days,rs.getLong("result_count"));
        });
    }

    public List<PublishedResult> results(long version,int size,long offset) {
        var args = new HashMap<>(version(version));
        args.put("size",size);
        args.put("offset",offset);
        return sql.query(PUBLISHED + """
                select r.*,e.employee_code,e.first_name || ' ' || e.last_name employee_name
                from results r join employees e on e.id=r.employee_id
                order by r.work_date,r.employee_id,r.slot limit :size offset :offset
                """,args,(rs,n) -> result(rs,""));
    }

    public record ComparisonCounts(long added,long removed,long resultChanged,long sourceOnly,long employees,long sourceDays) {
        public long total() { return added+removed+resultChanged+sourceOnly; }
    }

    public ComparisonCounts counts(long before,long after) {
        return sql.queryForObject(PUBLISHED + CHANGE + """
                select count(*) filter(where change_kind='ADDED') added,count(*) filter(where change_kind='REMOVED') removed,
                    count(*) filter(where change_kind='RESULT_CHANGED') result_changed,
                    count(*) filter(where change_kind='SOURCE_CHANGED') source_only,
                    (select count(*) from (
                      select employee_id from changed_days union select employee_id from changes where change_kind is not null
                    ) affected) employees,
                    (select count(*) from changed_days) source_days
                from changes
                """,pair(before,after),(rs,n)->new ComparisonCounts(rs.getLong(1),rs.getLong(2),rs.getLong(3),
                rs.getLong(4),rs.getLong(5),rs.getLong(6)));
    }

    public List<PublishedChange> changes(long before,long after,int size,long offset) {
        var args = new HashMap<>(pair(before,after));
        args.put("size",size);
        args.put("offset",offset);
        return sql.query(PUBLISHED + CHANGE + """
                select c.*,e.employee_code,e.first_name || ' ' || e.last_name employee_name,
                """ + fields("a","before_") + "," + fields("b","after_") + "\n" + """
                from changes c join employees e on e.id=c.employee_id
                left join prior a on a.employee_id=c.employee_id and a.work_date=c.work_date and a.slot=c.slot
                left join next b on b.employee_id=c.employee_id and b.work_date=c.work_date and b.slot=c.slot
                where c.change_kind is not null order by c.work_date,c.employee_id,c.slot limit :size offset :offset
                """,args,(rs,n)->new PublishedChange(rs.getLong("employee_id"),rs.getString("employee_code"),
                rs.getString("employee_name"),rs.getObject("work_date",LocalDate.class),rs.getString("slot"),
                PublicationChange.valueOf(rs.getString("change_kind")),result(rs,"before_"),result(rs,"after_")));
    }

    private Map<String,Object> version(long version) {
        return Map.of("versions",List.of(version));
    }

    private Map<String,Object> pair(long before,long after) {
        return Map.of("versions",List.of(before,after),"before",before,"after",after);
    }

    private String fields(String table,String prefix) {
        return FIELDS.stream().map(field -> table+"."+field+" as "+prefix+field).collect(Collectors.joining(","));
    }

    private PublishedResult result(ResultSet rs,String prefix) throws SQLException {
        Long id = rs.getObject(prefix+"result_id",Long.class);
        if (id==null) return null;
        var outcome = new PublishedOutcome(rs.getString(prefix+"requirement"),rs.getString(prefix+"completion"),
                rs.getString(prefix+"presence"),rs.getString(prefix+"covering_reason"),instant(rs,prefix+"effective_check_in"),
                instant(rs,prefix+"effective_check_out"),rs.getBigDecimal(prefix+"normal_working_seconds"),
                rs.getBigDecimal(prefix+"late_seconds"),rs.getBigDecimal(prefix+"early_leave_seconds"),
                rs.getBoolean(prefix+"late_violation"),rs.getBoolean(prefix+"early_leave_violation"),rs.getString(prefix+"business_timezone"));
        var source = new PublishedSource(rs.getString(prefix+"source_type"),rs.getObject(prefix+"run_id",Long.class),
                rs.getObject(prefix+"correction_id",Long.class),rs.getLong(prefix+"schedule_id"),rs.getLong(prefix+"shift_revision_id"),
                rs.getObject(prefix+"scheduled_shift_id",Long.class),id);
        return new PublishedResult(rs.getLong("employee_id"),rs.getString("employee_code"),rs.getString("employee_name"),
                rs.getObject("work_date",LocalDate.class),rs.getString("slot"),outcome,source);
    }

    private Instant instant(ResultSet rs,String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value==null ? null : value.toInstant();
    }
}
