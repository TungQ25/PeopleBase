package com.peoplebase.api.reports;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.reports.ReportReadAccess.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;
import static com.peoplebase.api.reports.ReportReadAccess.*;

@Service
@RequiredArgsConstructor
@Transactional
public class PeopleReportService {
    private final JdbcTemplate sql;
    private final ReportReadAccess access;
    private final com.peoplebase.api.employee.service.EmployeeIdentityService calendar;
    private final java.time.Clock clock;

    public record Filters(Long departmentId,Long teamId,String status,String employeeType,String population,String search) {}
    public Page current(Filters filters,int page,int size,Authentication actor) {
        var c=access.open(actor,"employee.view");bounds(page,size);validate(filters);
        var visible=employees(c).stream().filter(e->access.visible(c,number(e,"employeeId"),List.of(),"employee.view_protected","employee.view")).toList();
        var filtered=visible.stream().filter(e->matches(e,filters,c.date())).toList();
        long active=filtered.stream().filter(e->active(e,c.date())).count();
        long employed=filtered.stream().filter(e->active(e,c.date()) || "TEMPORARILY_INACTIVE".equals(e.get("status"))).count();
        var summary=row("total",(long)filtered.size(),"activeHeadcount",active,"employedHeadcount",employed,"statuses",counts(filtered,"status"));
        var breakdowns=new LinkedHashMap<String,List<Map<String,Object>>>();
        breakdowns.put("departments",groups(filtered,"departmentId","departmentName",c.date()));
        breakdowns.put("teams",groups(filtered,"teamId","teamName",c.date()));
        var options=options(visible);access.close(c,actor);
        return new Page(meta(c,"HR_CURRENT_SNAPSHOT_V1"),summary,breakdowns,options,slice(filtered,page,size),filtered.size(),page,size,
                Map.of("historicalHeadcount","SEPARATE_EXPLICIT_ASOF_READER_REQUIRES_LINEAGE","turnover","NOT_APPROVED"));
    }
    public record Historical(Meta meta,String asOf,String sourceTimezone,Long activeHeadcount,Long employedHeadcount,
            Long total,List<Map<String,Object>> items,List<Map<String,Object>> departments,List<Map<String,Object>> teams,
            int page,int size,String unavailableReason) {}
    public Historical historical(LocalDate asOf,Long department,Long team,int page,int size,Authentication actor) {
        var c=access.open(actor,"employee.view");bounds(page,size);
        if(asOf==null || asOf.isAfter(c.date()) || asOf.getYear()<1 || asOf.getYear()>9999 || department!=null && department<1 || team!=null && team<1)
            throw new BusinessRuleException("Ngày hoặc bộ lọc lịch sử không hợp lệ.");
        String timezone;
        try{timezone=calendar.settingsAtDate(asOf,clock).timezone();}
        catch(BusinessRuleException missing){return historicalUnavailable(c,asOf,page,size,"SETTINGS_LINEAGE_MISSING",actor);}
        var visible=new ArrayList<Map<String,Object>>();
        for(var employee:employees(c)) {
            long id=number(employee,"employeeId");
            if(!access.visible(c,id,List.of(),"employee.view_protected","employee.view"))continue;
            if(employee.get("actualJoinDate")==null || LocalDate.parse(employee.get("actualJoinDate").toString()).isAfter(asOf))continue;
            var units=sql.queryForList("select a.id,a.version,a.management_level,a.department_id,d.name as department_name,a.team_id,t.name as team_name from employee_assignments a left join departments d on d.id=a.department_id left join teams t on t.id=a.team_id where a.employee_id=? and a.effective_from<=? and (a.effective_to is null or a.effective_to>?)",id,asOf,asOf);
            var periods=sql.queryForList("select id,status,effective_from,effective_to,source_request_id from employee_status_periods where employee_id=? and effective_from<=? and (effective_to is null or effective_to>?)",id,asOf,asOf);
            // A canonical RESIGNED interval contributes neither employed nor active headcount.
            if(periods.size()==1 && "RESIGNED".equals(periods.getFirst().get("status")) && periodProof(id,periods.getFirst(),employee))continue;
            // Unknown historical scope/attribution cannot silently become zero, even for a current visible member.
            if(units.size()!=1)return historicalUnavailable(c,asOf,page,size,"ASSIGNMENT_LINEAGE_MISSING",actor);
            if(!access.visible(c,id,List.of(asOf),"employee.view_protected","employee.view"))continue;
            if(periods.size()!=1 || !periodProof(id,periods.getFirst(),employee))return historicalUnavailable(c,asOf,page,size,"STATUS_LINEAGE_MISSING",actor);
            var period=periods.getFirst();if(!Set.of("ACTIVE","TEMPORARILY_INACTIVE").contains(period.get("status")))continue;
            var unit=units.getFirst();var value=new LinkedHashMap<>(employee);
            value.put("status",period.get("status"));value.put("statusPeriodId",period.get("id").toString());value.put("statusEffectiveFrom",period.get("effective_from").toString());
            value.put("statusEffectiveTo",period.get("effective_to")==null?null:period.get("effective_to").toString());value.put("statusSourceRequestId",period.get("source_request_id")==null?null:period.get("source_request_id").toString());
            for(String key:List.of("department","team")){value.put(key+"Id",unit.get(key+"_id")==null?null:unit.get(key+"_id").toString());value.put(key+"Name",unit.get(key+"_name"));}
            value.put("assignmentId",unit.get("id").toString());value.put("assignmentVersion",unit.get("version").toString());value.put("identityBasis","CURRENT_AUTHORIZED_IDENTITY");
            value.put("managementLevel",unit.get("management_level"));
            if((department==null || department.toString().equals(value.get("departmentId"))) && (team==null || team.toString().equals(value.get("teamId"))))visible.add(value);
        }
        long active=visible.stream().filter(e->"ACTIVE".equals(e.get("status"))).count();access.close(c,actor);
        return new Historical(meta(c,"HISTORICAL_HEADCOUNT_V1"),asOf.toString(),timezone,active,(long)visible.size(),(long)visible.size(),slice(visible,page,size),groups(visible,"departmentId","departmentName",asOf),groups(visible,"teamId","teamName",asOf),page,size,null);
    }
    private boolean periodProof(long employee,Map<String,Object> period,Map<String,Object> source) {
        Object request=period.get("source_request_id");String status=period.get("status").toString();
        if(request==null)return status.equals("ACTIVE") && period.get("effective_from").toString().equals(source.get("actualJoinDate"));
        if(status.equals("ACTIVE"))return Boolean.TRUE.equals(sql.queryForObject("select exists(select 1 from temporary_inactive_requests t join workflow_applications x on x.request_id=t.request_id and x.request_type='TEMPORARY_INACTIVE' where t.request_id=? and t.target_employee_id=? and t.actual_end_date is not null and t.return_date=?)",Boolean.class,request,employee,period.get("effective_from")));
        return Boolean.TRUE.equals(sql.queryForObject("select exists(select 1 from workflow_applications where request_id=? and target_employee_id=? and business_date=? and request_type=?)",Boolean.class,request,employee,period.get("effective_from"),status.equals("RESIGNED")?"RESIGNATION":"TEMPORARY_INACTIVE"));
    }
    private Historical historicalUnavailable(Context c,LocalDate day,int page,int size,String reason,Authentication actor) {
        access.close(c,actor);var m=meta(c,"HISTORICAL_HEADCOUNT_V1");
        return new Historical(new Meta("UNAVAILABLE",m.businessDate(),m.timezone(),m.settingsId(),m.settingsRevision(),m.observedAt(),m.definition()),day.toString(),null,null,null,null,List.of(),List.of(),List.of(),page,size,reason);
    }
    private List<Map<String,Object>> employees(Context c) {
        return sql.query("""
            select e.id,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name,e.status,e.actual_join_date,
                   e.version,et.code as employee_type,a.id as assignment_id,a.version as assignment_version,
                   a.department_id,d.name as department_name,a.team_id,t.name as team_name,a.management_level
            from employees e join employee_types et on et.id=e.employee_type_id
            left join employee_assignments a on a.employee_id=e.id and a.effective_from<=? and (a.effective_to is null or a.effective_to>?)
            left join departments d on d.id=a.department_id left join teams t on t.id=a.team_id order by e.employee_code,e.id
            """,(r,n)->row("employeeId",r.getString("id"),"employeeCode",r.getString("employee_code"),"employeeName",r.getString("employee_name"),
                "status",r.getString("status"),"employeeType",r.getString("employee_type"),"actualJoinDate",r.getString("actual_join_date"),
                "employeeVersion",r.getString("version"),"assignmentId",r.getString("assignment_id"),"assignmentVersion",r.getString("assignment_version"),
                "departmentId",r.getString("department_id"),"departmentName",r.getString("department_name"),"teamId",r.getString("team_id"),
                "teamName",r.getString("team_name"),"managementLevel",r.getString("management_level")),c.date(),c.date());
    }
    private void validate(Filters f) {
        if(f.departmentId()!=null && f.departmentId()<1 || f.teamId()!=null && f.teamId()<1
                || !Set.of("","ACTIVE","PENDING_ONBOARDING","TEMPORARILY_INACTIVE","RESIGNED").contains(f.status())
                || !Set.of("ALL","EMPLOYED","ACTIVE").contains(f.population()) || f.search().length()>100)
            throw new BusinessRuleException("Bộ lọc báo cáo nhân sự không hợp lệ.");
    }
    private boolean matches(Map<String,Object> e,Filters f,LocalDate date) {
        return (f.departmentId()==null || f.departmentId().toString().equals(e.get("departmentId")))
            && (f.teamId()==null || f.teamId().toString().equals(e.get("teamId")))
            && (f.status().isEmpty() || f.status().equals(e.get("status")))
            && (f.employeeType().isEmpty() || f.employeeType().equals(e.get("employeeType")))
            && (f.population().equals("ALL") || f.population().equals("ACTIVE") && active(e,date)
                || f.population().equals("EMPLOYED") && (active(e,date) || "TEMPORARILY_INACTIVE".equals(e.get("status"))))
            && (f.search().isBlank() || (e.get("employeeCode")+" "+e.get("employeeName")).toLowerCase(Locale.ROOT).contains(f.search().strip().toLowerCase(Locale.ROOT)));
    }
    private static boolean active(Map<String,Object> e,LocalDate date) {
        return "ACTIVE".equals(e.get("status")) && e.get("actualJoinDate")!=null && !LocalDate.parse((String)e.get("actualJoinDate")).isAfter(date);
    }
    private static List<Map<String,Object>> groups(List<Map<String,Object>> employees,String id,String name,LocalDate date) {
        var grouped=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(var e:employees)grouped.computeIfAbsent(Objects.toString(e.get(id),"UNASSIGNED"),k->new ArrayList<>()).add(e);
        return grouped.entrySet().stream().map(g->row("id",g.getKey(),"name",g.getValue().getFirst().get(name),"total",(long)g.getValue().size(),
            "activeHeadcount",g.getValue().stream().filter(e->active(e,date)).count(),"employedHeadcount",g.getValue().stream().filter(e->active(e,date)||"TEMPORARILY_INACTIVE".equals(e.get("status"))).count())).toList();
    }
    private static Map<String,List<Map<String,Object>>> options(List<Map<String,Object>> employees) {
        var units=new LinkedHashMap<String,Map<String,Object>>();var types=new TreeSet<String>();
        for(var e:employees){if(e.get("departmentId")!=null)units.put(e.get("departmentId")+":"+e.get("teamId"),row("departmentId",e.get("departmentId"),"departmentName",e.get("departmentName"),"teamId",e.get("teamId"),"teamName",e.get("teamName")));types.add((String)e.get("employeeType"));}
        return Map.of("units",List.copyOf(units.values()),"employeeTypes",types.stream().map(t->row("code",t)).toList());
    }
    private static long number(Map<String,Object> row,String key) { return Long.parseLong(row.get(key).toString()); }
}
