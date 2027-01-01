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
public class MovementReportService {
    private final ReportReadAccess access;
    private final JdbcTemplate sql;
    public Page report(LocalDate from,LocalDate to,Long departmentId,Long teamId,String kind,int page,int size,Authentication actor) {
        var c=access.open(actor,"employee.view","lifecycle.view");bounds(page,size);
        if(from==null || to==null || from.isAfter(to) || from.getYear()<1 || to.getYear()>9999
            || departmentId!=null && departmentId<1 || teamId!=null && teamId<1
            || !Set.of("","JOIN","DEPARTURE","TRANSFER","INACTIVE","RETURN").contains(kind))
            throw new BusinessRuleException("Kỳ hoặc bộ lọc biến động không hợp lệ.");
        var events=new ArrayList<Map<String,Object>>();
        for(var event:sources(from,to)) {
            long employee=Long.parseLong(event.get("employeeId").toString());
            var day=LocalDate.parse((String)event.get("eventDate"));var dates=new ArrayList<LocalDate>();dates.add(day);
            if(Set.of("TRANSFER","DEPARTURE").contains(event.get("kind")))dates.add(day.minusDays(1));
            if(access.visible(c,employee,dates,"employee.view_protected","employee.view","lifecycle.view"))events.add(event);
        }
        var visible=events.stream().filter(e->(kind.isEmpty() || kind.equals(e.get("kind")))
            && (departmentId==null || departmentId.toString().equals(e.get("departmentId")) || departmentId.toString().equals(e.get("fromDepartmentId")))
            && (teamId==null || teamId.toString().equals(e.get("teamId")) || teamId.toString().equals(e.get("fromTeamId")))).toList();
        var summary=row("total",(long)visible.size(),"kinds",counts(visible,"kind"));
        for(String key:List.of("JOIN","DEPARTURE","TRANSFER","INACTIVE","RETURN"))summary.put(key.toLowerCase(Locale.ROOT),visible.stream().filter(e->key.equals(e.get("kind"))).count());
        var units=new LinkedHashMap<String,Map<String,Object>>();var movementUnits=new LinkedHashMap<String,Map<String,Object>>();
        for(var event:events)for(String prefix:List.of("","from")) {
            String idKey=prefix.isEmpty()?"departmentId":"fromDepartmentId",nameKey=prefix.isEmpty()?"departmentName":"fromDepartmentName";
            if(event.get(idKey)!=null)units.put(event.get(idKey).toString(),row("id",event.get(idKey),"name",event.get(nameKey)));
        }
        for(var event:visible) {
            unit(movementUnits,event.get("departmentId"),event.get("departmentName"),(String)event.get("kind"),"IN");
            if("TRANSFER".equals(event.get("kind")))unit(movementUnits,event.get("fromDepartmentId"),event.get("fromDepartmentName"),"TRANSFER","OUT");
        }
        summary.put("unattributedAtEvent",visible.stream().filter(e->e.get("departmentId")==null).count());
        access.close(c,actor);
        return new Page(meta(c,"APPLIED_WORKFORCE_EVENTS_INCLUSIVE_BUSINESS_DATES_V1"),summary,
            Map.of("departments",List.copyOf(movementUnits.values())),Map.of("departments",List.copyOf(units.values())),slice(visible,page,size),visible.size(),page,size,
            Map.of("turnover","NOT_APPROVED_DENOMINATOR","historicalHeadcount","UNAVAILABLE_REQUIRES_COMPLETE_LINEAGE","from",from.toString(),"to",to.toString()));
    }
    private static void unit(Map<String,Map<String,Object>> groups,Object id,Object name,String kind,String direction) {
        String key=Objects.toString(id,"UNATTRIBUTED");var value=groups.computeIfAbsent(key,k->row("id",key,"name",name));
        String counter=kind.equals("TRANSFER")?"TRANSFER_"+direction:kind;value.merge(counter,1L,(a,b)->(Long)a+(Long)b);
    }
    private List<Map<String,Object>> sources(LocalDate from,LocalDate to) {
        return sql.query("""
            with events as (
              select 'JOIN:'||e.id as event_key,'JOIN' as kind,e.id as employee_id,e.actual_join_date as event_date,
                'Employee' as source_type,e.id as source_id,e.version as source_version,null::bigint as request_id,null::bigint as from_assignment_id,
                null::bigint as assignment_id from employees e where e.actual_join_date is not null
              union all
              select 'DEPARTURE:'||s.id,'DEPARTURE',s.employee_id,s.effective_from,'EmployeeStatusPeriod',s.id,w.version,w.id,null::bigint,null::bigint
                from employee_status_periods s join workflow_applications x on x.request_id=s.resignation_source_id
                  and x.request_type='RESIGNATION' and x.business_date=s.effective_from
                join workflow_requests w on w.id=x.request_id
              union all
              select 'INACTIVE:'||s.id,'INACTIVE',s.employee_id,s.effective_from,'EmployeeStatusPeriod',s.id,w.version,w.id,null::bigint,null::bigint
                from employee_status_periods s join workflow_applications x on x.request_id=s.inactive_source_id
                  and x.request_type='TEMPORARY_INACTIVE' and x.business_date=s.effective_from
                join workflow_requests w on w.id=x.request_id
              union all
              select 'RETURN:'||s.id,'RETURN',s.employee_id,s.effective_from,'EmployeeStatusPeriod',s.id,w.version,w.id,null::bigint,null::bigint
                from employee_status_periods s join temporary_inactive_requests t on t.request_id=s.return_source_id
                join workflow_applications x on x.request_id=t.request_id and x.request_type='TEMPORARY_INACTIVE'
                join workflow_requests w on w.id=x.request_id where t.actual_end_date is not null and s.effective_from=t.return_date
              union all
              select 'TRANSFER:'||x.request_id,'TRANSFER',x.target_employee_id,x.business_date,'WorkflowApplication',x.request_id,w.version,w.id,p.from_assignment_id,a.id
                from workflow_applications x join workflow_requests w on w.id=x.request_id
                join personnel_change_requests p on p.request_id=x.request_id
                join employee_assignments a on a.source_request_id=x.request_id and a.effective_from=x.business_date
                where x.request_type='PERSONNEL_CHANGE' and (a.department_id<>p.old_department_id or a.team_id<>p.old_team_id)
            ) select v.*,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name,
                a.department_id,d.name as department_name,a.team_id,t.name as team_name,a.id as event_assignment_id,
                old.department_id as from_department_id,od.name as from_department_name,old.team_id as from_team_id,ot.name as from_team_name
              from events v join employees e on e.id=v.employee_id
              left join employee_assignments a on a.employee_id=v.employee_id and a.effective_from<=v.event_date
                and (a.effective_to is null or a.effective_to>v.event_date)
              left join departments d on d.id=a.department_id left join teams t on t.id=a.team_id
              left join employee_assignments old on old.id=v.from_assignment_id
              left join departments od on od.id=old.department_id left join teams ot on ot.id=old.team_id
              where v.event_date>=? and v.event_date<=? order by v.event_date,v.event_key
            """,(r,n)->row("eventKey",r.getString("event_key"),"kind",r.getString("kind"),"employeeId",r.getString("employee_id"),
                "employeeCode",r.getString("employee_code"),"employeeName",r.getString("employee_name"),"eventDate",r.getString("event_date"),
                "sourceType",r.getString("source_type"),"sourceId",r.getString("source_id"),"sourceVersion",r.getString("source_version"),"requestId",r.getString("request_id"),
                "assignmentId",r.getString("event_assignment_id"),"departmentId",r.getString("department_id"),"departmentName",r.getString("department_name"),
                "teamId",r.getString("team_id"),"teamName",r.getString("team_name"),"fromAssignmentId",r.getString("from_assignment_id"),
                "fromDepartmentId",r.getString("from_department_id"),"fromDepartmentName",r.getString("from_department_name"),"fromTeamId",r.getString("from_team_id"),"fromTeamName",r.getString("from_team_name"),
                "unitState",r.getString("department_id")==null?"UNAVAILABLE_AT_EVENT":"AVAILABLE"),from,to);
    }
}
