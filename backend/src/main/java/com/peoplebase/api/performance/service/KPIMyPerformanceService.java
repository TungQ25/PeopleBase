package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.performance.dto.KPIAssignmentRequests.Progress;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;

/** SELF projection only; management grants never widen this reader. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class KPIMyPerformanceService {
    private final KPIAssignmentSupport s;
    private final KPIAssignmentService assignments;
    private final EmployeeRepository employees;

    private AuthorizationService.Access self(Authentication actor,String permission){
        var a=s.access(actor,permission);
        if(a.employeeId()==null || a.owner() || !s.authorization.canSelf(a,permission,a.employeeId()))throw AuthorizationService.denied();
        var employee=employees.findById(a.employeeId()).orElseThrow(AuthorizationService::denied);
        if(!"REGULAR".equals(employee.getEmployeeType().getCode()) || employee.getActualJoinDate()==null || employee.getOnboardingClosedAt()!=null
                || Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_assignments where employee_id=? and management_level='CEO' and effective_from<=? and (effective_to is null or effective_to>?))",Boolean.class,a.employeeId(),a.date(),a.date())))throw AuthorizationService.denied();
        return new AuthorizationService.Access(a.accountId(),a.employeeId(),a.owner(),a.date(),a.level(),a.teamId(),a.departmentId(),a.teamDepartmentId(),a.roles(),
            a.grants().stream().filter(g->!g.permission().equals("kpi.view") || g.scope()==DataScopeType.SELF).toList());
    }
    private boolean visible(AuthorizationService.Access a,Map<String,Object> h){
        return Objects.equals(a.employeeId(),h.get("employee_id")) && Set.of("ACTIVE","CANCELLED").contains(h.get("status")) && assignments.canRead(a,h);
    }
    public Object cycles(Authentication actor){
        var a=self(actor,"kpi.view");var headers=s.rows("select * from employee_kpi_assignments where employee_id=? order by id",a.employeeId());
        var visible=new HashSet<Long>();for(var h:headers)if(visible(a,h))visible.add(s.number(h,"cycle_id"));
        var cycles=visible.isEmpty()?List.<Map<String,Object>>of():s.rows("select id,code,start_date,end_date,status,progress_cutoff,business_timezone from performance_cycles where id in ("+String.join(",",Collections.nCopies(visible.size(),"?"))+") order by start_date desc",visible.toArray());
        return Map.of("items",cycles,"businessDate",LocalDate.now(KPIAssignmentRules.ZONE).toString());
    }
    public Object reviews(Authentication actor){
        var a=self(actor,"kpi.view");var rows=s.rows("select v.id,v.cycle_id,v.version_no,v.status,v.final_kpi_score,v.rating,h.current_version_no,c.code,c.start_date,c.end_date from performance_review_versions v join performance_reviews h on h.id=v.review_id join performance_cycles c on c.id=v.cycle_id where v.employee_id=? and v.locked order by c.start_date desc,v.version_no desc",a.employeeId());
        var out=new ArrayList<Map<String,Object>>();for(var row:rows){
            var dates=s.rows("select r.effective_date from performance_review_results x join kpi_assignment_revisions r on r.assignment_id=x.assignment_id and r.revision_no=x.assignment_revision_no where x.review_version_id=?",row.get("id"));
            if(!s.allows(a,"kpi.view","kpi.view_protected",a.employeeId(),LocalDate.parse((String)row.get("end_date")),false) || dates.stream().anyMatch(d->!s.allows(a,"kpi.view","kpi.view_protected",a.employeeId(),LocalDate.parse((String)d.get("effective_date")),false)))continue;
            var safe=new LinkedHashMap<String,Object>();safe.put("cycleId",row.get("cycle_id"));safe.put("cycleCode",row.get("code"));safe.put("cycleStart",row.get("start_date"));safe.put("cycleEnd",row.get("end_date"));safe.put("version",row.get("version_no"));safe.put("status",s.number(row,"current_version_no")>s.number(row,"version_no")?"SUPERSEDED":"LOCKED");safe.put("finalScore",row.get("final_kpi_score"));safe.put("rating",row.get("rating"));out.add(safe);
        }return Map.of("items",out);
    }
    public Object list(long cycle,int page,int size,String search,String status,Authentication actor){
        var a=self(actor,"kpi.view");if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ.");
        if(search.length()>100 || !Set.of("","ACTIVE","CANCELLED").contains(status))throw new BusinessRuleException("Bộ lọc KPI không hợp lệ.");
        var headers=s.rows("select a.*,d.name as definition_name from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no join kpi_definitions d on d.id=r.definition_id where a.employee_id=? and a.cycle_id=? order by a.id",a.employeeId(),cycle);
        var visible=headers.stream().filter(h->visible(a,h)).toList();String query=search.strip().toLowerCase(Locale.ROOT);
        var rows=visible.stream().filter(h->(status.isEmpty() || status.equals(h.get("status"))) && (h.get("kpi_code")+" "+h.get("definition_name")).toLowerCase(Locale.ROOT).contains(query)).toList();
        var out=new LinkedHashMap<String,Object>();out.put("items",rows.stream().skip((long)page*size).limit(size).map(h->project(a,h)).toList());out.put("total",rows.size());out.put("page",page);out.put("size",size);
        out.put("activeCount",visible.stream().filter(h->"ACTIVE".equals(h.get("status"))).count());
        out.put("activeWeightTotal",visible.isEmpty() || headers.stream().anyMatch(h->"ACTIVE".equals(h.get("status")) && !visible(a,h))?null:visible.stream().filter(h->"ACTIVE".equals(h.get("status"))).map(h->new BigDecimal((String)s.revision(s.number(h,"id")).get("weight_pct"))).reduce(BigDecimal.ZERO,BigDecimal::add).toPlainString());return out;
    }
    public Object detail(long id,Authentication actor){
        var a=self(actor,"kpi.view");var h=s.header(id,false);if(!visible(a,h))throw new ResourceNotFoundException("Không tìm thấy KPI cá nhân được phép xem.");return project(a,h);
    }
    private Map<String,Object> project(AuthorizationService.Access a,Map<String,Object> h){
        long id=s.number(h,"id"),employee=s.number(h,"employee_id");
        var r=s.one("select r.revision_no,r.definition_id,r.measurement_unit,r.scoring_method,r.target_value,r.weight_pct,r.effective_date,d.name,d.aggregation_method,concat(re.first_name,' ',re.last_name) as reviewer from kpi_assignment_revisions r join kpi_definitions d on d.id=r.definition_id left join user_accounts ra on ra.id=r.reviewer_id left join employees re on re.id=ra.employee_id where r.assignment_id=? and r.revision_no=?",id,h.get("current_revision_no"));
        var out=new LinkedHashMap<String,Object>();out.put("id",id);out.put("cycleId",h.get("cycle_id"));out.put("code",h.get("kpi_code"));out.put("status",h.get("status"));out.put("version",s.version(id));out.put("revision",r);
        out.put("progress",s.rows("select p.id,p.assignment_revision_no,p.reported_actual,p.observed_at,p.recorded_at,p.note,a.username as actor from kpi_progress p join user_accounts a on a.id=p.actor_id where p.assignment_id=? order by p.observed_at,p.id",id).stream()
            .filter(p->s.allows(a,"kpi.view","kpi.view_protected",employee,Instant.parse((String)p.get("observed_at")).atZone(KPIAssignmentRules.ZONE).toLocalDate(),false)).toList());
        var cycle=s.one("select status,progress_cutoff from performance_cycles where id=?",h.get("cycle_id"));
        out.put("canReport","ACTIVE".equals(h.get("status")) && "OPEN".equals(cycle.get("status")) && cycle.get("progress_cutoff")!=null && !Instant.now().isAfter(Instant.parse((String)cycle.get("progress_cutoff")))
            && s.authorization.canSelf(a,"kpi.progress_self",employee) && s.allows(a,"kpi.progress_self","kpi.update_protected",employee,LocalDate.parse((String)r.get("effective_date")),false));
        out.put("evidenceStatus","UNVERIFIED");return out;
    }
    @Transactional public void report(long id,Progress body,Authentication actor){
        var a=self(actor,"kpi.progress_self");var h=s.header(id,false);
        if(!Objects.equals(a.employeeId(),h.get("employee_id")))throw new ResourceNotFoundException("Không tìm thấy KPI cá nhân được phép cập nhật.");
        assignments.report(id,body,actor);
    }
}
