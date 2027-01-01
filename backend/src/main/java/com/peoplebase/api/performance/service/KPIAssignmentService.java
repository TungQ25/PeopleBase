package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import com.peoplebase.api.performance.dto.KPIAssignmentRequests.*;
import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.performance.enums.*;
import com.peoplebase.api.performance.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class KPIAssignmentService {
    private final KPIAssignmentSupport s;
    private final KPIAssignmentRepository assignments;
    private final KPIDefinitionRepository definitions;
    private final PerformanceCycleRepository cycles;
    private final EmployeeRepository employees;
    private final UserAccountRepository accounts;
    private final EmployeeAssignmentService organization;

    private LocalDate today(){return LocalDate.now(KPIAssignmentRules.ZONE);}
    private Employee employee(long id){return employees.findById(id).orElseThrow(()->new ResourceNotFoundException("Không tìm thấy nhân viên."));}
    private PerformanceCycle cycle(long id){return cycles.findById(id).orElseThrow(()->new ResourceNotFoundException("Không tìm thấy kỳ KPI."));}
    private LocalDate date(Map<String,Object> h){
        var r=s.rows("select effective_date from kpi_assignment_revisions where assignment_id=? and revision_no=?",h.get("id"),h.get("current_revision_no"));
        return r.isEmpty()?today():LocalDate.parse((String)r.getFirst().get("effective_date"));
    }
    boolean canRead(AuthorizationService.Access a,Map<String,Object> h){
        return s.allows(a,"kpi.view","kpi.view_protected",s.number(h,"employee_id"),date(h),requiresNonSelfRead(h));
    }
    private boolean requiresNonSelfRead(Map<String,Object> h){
        if("DRAFT".equals(h.get("status")))return true;
        if(!"CANCELLED".equals(h.get("status")))return false;
        // Cancelling an unpublished draft must not publish its terms to SELF.
        return !Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from audit_logs where entity_type='KPIAssignment' and entity_id=? and action='CANCEL' and before_data->>'status'='ACTIVE')",Boolean.class,h.get("id")));
    }
    public Map<String,Object> list(long cycleId,Long employeeId,int page,int size,Authentication actor){
        var a=s.access(actor,"kpi.view");if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ.");
        var visible=s.rows("select * from employee_kpi_assignments where cycle_id=? and (?::bigint is null or employee_id=?) order by employee_id,id",cycleId,employeeId,employeeId)
            .stream().filter(h->canRead(a,h)).toList();
        var items=visible.stream().skip((long)page*size).limit(size).map(h->detail(s.number(h,"id"),actor)).toList();
        return Map.of("items",items,"total",visible.size(),"page",page,"size",size,"businessDate",today().toString());
    }
    public Map<String,Object> detail(long id,Authentication actor){
        var a=s.access(actor,"kpi.view");var h=s.header(id,false);if(!canRead(a,h))throw new ResourceNotFoundException("Không tìm thấy Assignment được phép xem.");
        var out=new LinkedHashMap<>(h);out.put("version",s.version(id));long target=s.number(h,"employee_id");var e=employee(target);
        out.put("employeeCode",e.getEmployeeCode());out.put("employeeName",e.getFullName());
        var r=s.rows("select * from kpi_assignment_revisions where assignment_id=? and revision_no=?",id,h.get("current_revision_no"));
        out.put("revision",r.isEmpty()?null:r.getFirst());out.put("revisions",s.rows("select * from kpi_assignment_revisions where assignment_id=? order by revision_no",id).stream()
            .filter(v->s.allows(a,"kpi.view","kpi.view_protected",target,LocalDate.parse((String)v.get("effective_date")),requiresNonSelfRead(h))).toList());
        out.put("progress",s.rows("select * from kpi_progress where assignment_id=? order by observed_at,id",id).stream()
            .filter(v->s.allows(a,"kpi.view","kpi.view_protected",target,Instant.parse((String)v.get("observed_at")).atZone(KPIAssignmentRules.ZONE).toLocalDate(),false)).toList());
        boolean canAssign=s.allows(a,"kpi.assign","kpi.update_protected",target,date(h),true);
        out.put("canAssign",canAssign);
        var cancellationBlockers=canAssign?cancellationBlockers(h):List.<String>of();
        out.put("canCancel",canAssign && cancellationBlockers.isEmpty());out.put("cancellationBlockers",cancellationBlockers);
        out.put("canReport",canReport(a,target,date(h)));
        var active=s.rows("select * from employee_kpi_assignments where employee_id=? and cycle_id=? and status='ACTIVE'",target,s.number(h,"cycle_id"));
        out.put("activeWeightTotal",active.stream().allMatch(v->canRead(a,v))?total(target,s.number(h,"cycle_id"),-1).toPlainString():null);
        out.put("evidenceStatus","UNVERIFIED");return out;
    }
    private boolean canReport(AuthorizationService.Access a,long target,LocalDate date){
        if(Objects.equals(a.employeeId(),target))return s.authorization.canSelf(a,"kpi.progress_self",target)
            && s.allows(a,"kpi.progress_self","kpi.update_protected",target,date,false);
        return s.allows(a,"kpi.progress_for_others","kpi.update_protected",target,date,true);
    }
    private void scope(AuthorizationService.Access a,long target,LocalDate date){s.require(a,"kpi.assign",target,date);}
    private void ordinary(PerformanceCycle c){
        if(c.getStatus()!=PerformanceCycleStatus.OPEN)throw new ConflictException("Chỉ giao hoặc sửa KPI trong kỳ đang mở.");
        if(c.getAssignmentDeadline()==null || Instant.now().isAfter(c.getAssignmentDeadline()))throw new ConflictException("Đã quá hạn giao KPI; chưa mở ngoại lệ.");
    }
    private KPIDefinition definition(long id){return definitions.findById(id).orElseThrow(()->new ResourceNotFoundException("Không tìm thấy revision tiêu chí."));}
    private void activeDefinition(KPIDefinition d,boolean newAssignment){
        if(d.getStatus()!=KPIDefinitionStatus.ACTIVE)throw new ConflictException("Revision tiêu chí không ACTIVE.");
        if(newAssignment){var current=s.one("select id,status from kpi_definitions where code=? order by revision_no desc limit 1",d.getCode());
            if(s.number(current,"id")!=d.getId())throw new ConflictException("Catalog đã có revision mới; hãy chọn lại revision được giao.");}
    }
    private void bounds(PerformanceCycle c,LocalDate date){if(date.isBefore(c.getStartDate()) || date.isAfter(c.getEndDate()))throw new BusinessRuleException("Ngày hiệu lực phải thuộc kỳ KPI.");}
    private LocalDate lwd(Employee e){
        var dates=s.sql.queryForList("select r.approved_last_working_date from resignation_requests r join workflow_requests w on w.id=r.request_id where r.target_employee_id=? and w.status='APPROVED'",java.sql.Date.class,e.getId());
        LocalDate day=e.getTerminationDate();for(var d:dates)if(d!=null && (day==null || d.toLocalDate().isBefore(day)))day=d.toLocalDate();return day;
    }
    private void basicEligibility(Employee e,LocalDate date,boolean active){
        if(!"REGULAR".equals(e.getEmployeeType().getCode()) || e.getOnboardingClosedAt()!=null)throw new ConflictException("Nhân viên chưa thuộc đối tượng KPI V1 hợp lệ.");
        var end=lwd(e);if(end!=null && date.isAfter(end))throw new ConflictException("Ngày hiệu lực sau ngày làm việc cuối cùng.");
        if(active){
            if(e.getActualJoinDate()==null || date.isBefore(e.getActualJoinDate()) || e.getStatus()==EmployeeStatus.PENDING_ONBOARDING)
                throw new ConflictException("Cần ngày thực nhận việc đã được xác nhận; ngày dự kiến không đủ để kích hoạt KPI.");
            inactive(e.getId(),date);
            if(e.getStatus()!=EmployeeStatus.ACTIVE && !Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_status_periods where employee_id=? and status='ACTIVE' and effective_from<=? and (effective_to is null or effective_to>?))",Boolean.class,e.getId(),date,date)))
                throw new ConflictException("Chưa xác minh được thời gian làm việc ACTIVE; EXEMPT không tự được áp dụng.");
        }
    }
    private void inactive(long employee,LocalDate date){
        if(Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_status_periods where employee_id=? and status='TEMPORARILY_INACTIVE' and effective_from<=? and (effective_to is null or effective_to>?))",Boolean.class,employee,date,date))
            || Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from temporary_inactive_requests r join workflow_requests w on w.id=r.request_id where r.target_employee_id=? and w.status='APPROVED' and r.start_date<=? and coalesce(r.actual_end_date,r.end_date)>=?)",Boolean.class,employee,date,date)))
            throw new ConflictException("Ngày ghi nhận thuộc thời gian tạm ngừng; chưa mở ngoại lệ hoặc EXEMPT.");
    }
    private record Context(EmployeeAssignment assignment,Long reviewer){}
    private Context context(Employee e,LocalDate date,boolean required){return context(e,date,required,null);}
    private Context context(Employee e,LocalDate date,boolean required,Long assignmentId){
        var assignment=organization.effectiveAssignment(e.getId(),date);
        var currentAssignment=organization.effectiveAssignment(e.getId(),today());
        if(assignment!=null && assignment.getManagementLevel()==ManagementLevel.CEO || currentAssignment!=null && currentAssignment.getManagementLevel()==ManagementLevel.CEO)throw new ConflictException("CEO không thuộc đối tượng KPI V1.");
        var line=organization.reportingLine(assignment,date);var manager=line.m1()!=null?line.m1():line.m2();Long reviewer=null;
        if(manager!=null && !manager.getId().equals(e.getId()) && manager.getStatus()==EmployeeStatus.ACTIVE){
            s.sql.queryForList("select id from employees where id=? for share",manager.getId());s.em.refresh(manager);
            var account=accounts.findByEmployeeId(manager.getId()).orElse(null);
            if(account!=null){s.sql.queryForList("select id from user_accounts where id=? for share",account.getId());s.em.refresh(account);}
            if(account!=null && account.getStatus()==AccountStatus.ACTIVE && manager.getStatus()==EmployeeStatus.ACTIVE){var access=s.authorization.access(account.getUsername());
                if(s.allows(access,"kpi.review","kpi.update_protected",e.getId(),date,true))reviewer=account.getId();}
        }
        if(assignmentId!=null){Long routed=controlledReviewer(e.getId(),assignmentId,date);if(routed!=null)reviewer=routed;}
        if(required && (assignment==null || reviewer==null))throw new ConflictException("Thiếu phân công hoặc reviewer độc lập đủ điều kiện; không tự lấp cấp hoặc reroute.");
        return new Context(assignment,reviewer);
    }
    private Long controlledReviewer(long employee,long assignment,LocalDate date){
        var h=s.header(assignment,false);var revision=s.revision(assignment);
        var routes=s.rows("select v.reviewer_id,d.authorization_snapshot::text as snapshot from performance_review_versions v join performance_review_decisions d on d.id=v.reroute_decision_id where v.employee_id=? and v.cycle_id=? and v.status='DRAFT' and not exists(select 1 from performance_review_versions n where n.review_id=v.review_id and n.version_no>v.version_no)",employee,h.get("cycle_id"));
        if(routes.isEmpty())return null;var route=routes.getFirst();var pinned=s.json.readTree((String)route.get("snapshot")).get("assignmentRevisions");if(pinned==null)return null;
        boolean bound=false;for(var r:pinned)if(r.get("assignment_id").asLong()==assignment && r.get("effective_date").asText().equals(date.toString())
                && (r.get("employee_assignment_id").isNull()?revision.get("employee_assignment_id")==null:revision.get("employee_assignment_id")!=null && r.get("employee_assignment_id").asLong()==s.number(revision,"employee_assignment_id")))bound=true;
        if(!bound)throw new ConflictException("Routing chưa phủ đúng phân công/ngày nguồn mới; cần quyết định reroute rõ ràng.");
        var account=accounts.findById(s.number(route,"reviewer_id")).orElseThrow(()->new ConflictException("Reviewer đã được chỉ định không còn khả dụng."));
        s.sql.queryForList("select id from user_accounts where id=? for share",account.getId());s.em.refresh(account);
        if(account.getStatus()!=AccountStatus.ACTIVE || account.getEmployee()==null || account.getEmployee().getId().equals(employee) || account.getEmployee().getStatus()!=EmployeeStatus.ACTIVE
                || !s.allows(s.authorization.access(account.getUsername()),"kpi.review","kpi.update_protected",employee,date,true))throw new ConflictException("Reviewer được reroute không còn độc lập hoặc đủ quyền.");
        return account.getId();
    }
    private BigDecimal total(long employee,long cycle,long exclude){return s.sql.queryForObject("select coalesce(sum(r.weight_pct),0) from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no where a.employee_id=? and a.cycle_id=? and a.status='ACTIVE' and a.id<>?",BigDecimal.class,employee,cycle,exclude);}
    private BigDecimal plannedTotal(long employee,long cycle,long exclude){
        return s.sql.queryForObject("select coalesce(sum(r.weight_pct),0) from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no where a.employee_id=? and a.cycle_id=? and a.status in ('DRAFT','ACTIVE') and a.id<>?",BigDecimal.class,employee,cycle,exclude);
    }
    private void append(EmployeeKPIAssignment a,int revision,KPIDefinition d,BigDecimal target,BigDecimal weight,LocalDate date,String reason,Context ctx,long actor){
        var c=cycle(a.getCycleId());var r=new KPIAssignmentRevision();r.setId(new KPIAssignmentRevisionId(a.getId(),revision));r.setEmployeeId(a.getEmployeeId());r.setCycleId(a.getCycleId());r.setKpiCode(a.getKpiCode());
        r.setScoringPolicyId(c.getScoringPolicyId());r.setRatingPolicyId(c.getRatingPolicyId());r.setCycleStart(c.getStartDate());r.setCycleEnd(c.getEndDate());r.setDefinitionId(d.getId());r.setMeasurementUnit(d.getMeasurementUnit());r.setScoringMethod(d.getScoringMethod());r.setSystemSource(d.getSystemSource());
        r.setTargetValue(target);r.setWeightPct(weight);r.setEffectiveDate(date);r.setReviewerId(ctx.reviewer());r.setActorId(actor);r.setReason(reason.strip());
        if(ctx.assignment()!=null){var v=ctx.assignment();r.setEmployeeAssignmentId(v.getId());r.setDepartmentId(v.getDepartment().getId());r.setTeamId(v.getTeam().getId());r.setPositionId(v.getPosition().getId());r.setManagementLevel(v.getManagementLevel().name());}
        s.em.persist(r);s.em.flush();a.setCurrentRevisionNo(revision);assignments.saveAndFlush(a);
    }
    @Transactional public void create(Draft r,Authentication actor){
        var initial=s.access(actor,"kpi.assign");scope(initial,r.employeeId(),r.effectiveDate());var a=s.lock(actor,r.employeeId(),r.cycleId());scope(a,r.employeeId(),r.effectiveDate());
        var c=cycle(r.cycleId());ordinary(c);bounds(c,r.effectiveDate());s.noReview(r.employeeId(),r.cycleId());var e=employee(r.employeeId());basicEligibility(e,r.effectiveDate(),false);var d=definition(r.definitionId());activeDefinition(d,true);KPIAssignmentRules.terms(d.getScoringMethod(),r.targetValue(),r.weightPct());var ctx=context(e,r.effectiveDate(),false);
        KPIAssignmentRules.aggregate(plannedTotal(e.getId(),c.getId(),-1),r.weightPct());var h=new EmployeeKPIAssignment();h.setEmployeeId(e.getId());h.setCycleId(c.getId());h.setKpiCode(d.getCode());h.setStatus(KPIAssignmentStatus.DRAFT);h.setCreatedById(a.accountId());assignments.saveAndFlush(h);
        append(h,1,d,r.targetValue(),r.weightPct(),r.effectiveDate(),r.reason(),ctx,a.accountId());long id=h.getId();s.audit("KPIAssignment",id,"CREATE",null,Map.of("header",s.header(id,false),"revision",s.revision(id)),r.reason(),actor);scope(s.live(actor),e.getId(),r.effectiveDate());
    }
    @Transactional public void revise(long id,Revision r,Authentication actor){
        s.access(actor,"kpi.assign");var before=s.header(id,false);long employee=s.number(before,"employee_id"),cycle=s.number(before,"cycle_id");scope(s.authorization.access(actor.getName()),employee,date(before));
        var a=s.lock(actor,employee,cycle);before=s.header(id,true);scope(a,employee,date(before));scope(a,employee,r.effectiveDate());s.expected(id,r.version());
        if(!Set.of("DRAFT","ACTIVE").contains(before.get("status")))throw new ConflictException("Assignment đã kết thúc.");
        int old=before.get("current_revision_no")==null?0:((Number)before.get("current_revision_no")).intValue();if(old!=r.expectedRevision())throw new ConflictException("Revision đã thay đổi.");
        var c=cycle(cycle);ordinary(c);bounds(c,r.effectiveDate());s.noReview(employee,cycle);if(old>0 && r.effectiveDate().isBefore(date(before)))throw new ConflictException("Không lùi ngày hiệu lực của revision.");
        var e=employee(employee);boolean active="ACTIVE".equals(before.get("status"));basicEligibility(e,r.effectiveDate(),active);var d=definition(r.definitionId());activeDefinition(d,false);if(!d.getCode().equals(before.get("kpi_code")))throw new BusinessRuleException("Không đổi KPI code của Assignment.");KPIAssignmentRules.terms(d.getScoringMethod(),r.targetValue(),r.weightPct());
        KPIAssignmentRules.aggregate(plannedTotal(employee,cycle,id),r.weightPct());var ctx=context(e,r.effectiveDate(),active,id);var previous=new LinkedHashMap<String,Object>();previous.put("header",before);previous.put("revision",old==0?null:s.revision(id));var h=assignments.findById(id).orElseThrow();append(h,old+1,d,r.targetValue(),r.weightPct(),r.effectiveDate(),r.reason(),ctx,a.accountId());s.audit("KPIAssignment",id,"REVISE",previous,Map.of("header",s.header(id,false),"revision",s.revision(id)),r.reason(),actor);scope(s.live(actor),employee,r.effectiveDate());
    }
    @Transactional public void transition(long id,Transition r,Authentication actor){
        s.access(actor,"kpi.assign");var before=s.header(id,false);long employee=s.number(before,"employee_id"),cycle=s.number(before,"cycle_id");scope(s.authorization.access(actor.getName()),employee,date(before));var a=s.lock(actor,employee,cycle);before=s.header(id,true);scope(a,employee,date(before));s.expected(id,r.version());
        if(r.status()==KPIAssignmentStatus.CANCELLED){
            if(!cancellationBlockers(before).isEmpty())throw new ConflictException("Chỉ hủy DRAFT hoặc ACTIVE chưa có Tiến độ, Minh chứng hoặc Đánh giá.");
            LocalDate day=date(before);
            s.sql.update("update employee_kpi_assignments set status='CANCELLED' where id=?",id);
            s.audit("KPIAssignment",id,"CANCEL",before,s.header(id,false),r.reason().strip(),actor);
            scope(s.live(actor),employee,day);return;
        }
        if(r.status()!=KPIAssignmentStatus.ACTIVE)throw new ConflictException("Transition này chưa được mở; không tự áp EXEMPT.");
        if(!"DRAFT".equals(before.get("status")))throw new ConflictException("Chỉ kích hoạt từ DRAFT.");var c=cycle(cycle);ordinary(c);s.noReview(employee,cycle);var rev=s.revision(id);LocalDate day=date(before);bounds(c,day);var e=employee(employee);basicEligibility(e,day,true);var d=definition(s.number(rev,"definition_id"));activeDefinition(d,true);var ctx=context(e,day,true,id);
        if(!Objects.equals(rev.get("employee_assignment_id"),ctx.assignment().getId()) || !Objects.equals(rev.get("reviewer_id"),ctx.reviewer()))throw new ConflictException("Context đã đổi; hãy tạo revision trước khi kích hoạt.");
        KPIAssignmentRules.aggregate(total(employee,cycle,id),new BigDecimal((String)rev.get("weight_pct")));s.sql.update("update employee_kpi_assignments set status='ACTIVE' where id=?",id);s.audit("KPIAssignment",id,"ACTIVATE",before,s.header(id,false),r.reason(),actor);scope(s.live(actor),employee,day);
    }
    /** Hints for readers; every dependency is checked again after command locks. */
    private List<String> cancellationBlockers(Map<String,Object> header){
        var blockers=new ArrayList<String>();long id=s.number(header,"id");
        if(!Set.of("DRAFT","ACTIVE").contains(header.get("status")))blockers.add("STATE");
        var dependencies=s.one("""
            select exists(select 1 from kpi_progress where assignment_id=?) as progress,
                exists(select 1 from kpi_evidence where assignment_id=?) as evidence,
                (exists(select 1 from performance_reviews where employee_id=? and cycle_id=?)
                 or exists(select 1 from kpi_assessments where assignment_id=?)) as review
            """,id,id,header.get("employee_id"),header.get("cycle_id"),id);
        if(Boolean.TRUE.equals(dependencies.get("progress")))blockers.add("PROGRESS");
        if(Boolean.TRUE.equals(dependencies.get("evidence")))blockers.add("EVIDENCE");
        if(Boolean.TRUE.equals(dependencies.get("review")))blockers.add("REVIEW");
        return List.copyOf(blockers);
    }
    @Transactional public void report(long id,Progress r,Authentication actor){
        var initial=s.authorization.access(actor.getName());
        if(!initial.has("kpi.progress_self") && !initial.has("kpi.progress_for_others"))throw AuthorizationService.denied();
        var h=s.header(id,false);long target=s.number(h,"employee_id"),cycleId=s.number(h,"cycle_id");
        if(!canReport(initial,target,date(h)))throw AuthorizationService.denied();var a=s.lock(actor,target,cycleId);h=s.header(id,true);
        if(!canReport(a,target,date(h)))throw AuthorizationService.denied();
        if(r.evidenceIds()!=null && !r.evidenceIds().isEmpty())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Dịch vụ minh chứng chưa đủ điều kiện; không nhận asset ID chưa được xác minh.");
        Instant observed=r.observedAt().truncatedTo(java.time.temporal.ChronoUnit.MICROS);String note=r.note()==null?null:r.note().strip();
        var existing=s.rows("select * from kpi_progress where idempotency_key=?",r.idempotencyKey().strip());
        if(!existing.isEmpty()){
            var old=existing.getFirst();
            if(s.number(old,"assignment_id")!=id || s.number(old,"actor_id")!=a.accountId() || s.number(old,"assignment_revision_no")!=r.assignmentRevision()
                || new BigDecimal((String)old.get("reported_actual")).compareTo(r.reportedActual())!=0 || !Instant.parse((String)old.get("observed_at")).equals(observed) || !Objects.equals(old.get("note"),note))
                throw new ConflictException("Khóa ghi nhận đã được dùng cho nội dung khác.");
            var live=s.live(actor);if(!canReport(live,target,date(h)) || !canReport(live,target,observed.atZone(KPIAssignmentRules.ZONE).toLocalDate()))throw AuthorizationService.denied();return;
        }
        s.expected(id,r.version());
        if(!"ACTIVE".equals(h.get("status")) || h.get("current_revision_no")==null || s.number(h,"current_revision_no")!=r.assignmentRevision())throw new ConflictException("Chỉ ghi nhận vào revision ACTIVE hiện hành.");
        var c=cycle(cycleId);if(c.getStatus()!=PerformanceCycleStatus.OPEN)throw new ConflictException("Kỳ không còn mở cho ghi nhận tiến độ thông thường.");s.noReview(target,cycleId);
        var revision=s.revision(id);LocalDate effective=LocalDate.parse((String)revision.get("effective_date"));var e=employee(target);
        KPIAssignmentRules.observed(observed,Instant.now(),c.getStartDate(),c.getEndDate(),effective,e.getActualJoinDate(),lwd(e),c.getProgressCutoff());
        LocalDate observedDate=observed.atZone(KPIAssignmentRules.ZONE).toLocalDate();basicEligibility(e,observedDate,true);
        if(!canReport(a,target,observedDate))throw AuthorizationService.denied();
        var working=organization.effectiveAssignment(target,observedDate);
        if(working==null || !Objects.equals(revision.get("employee_assignment_id"),working.getId()))throw new ConflictException("Phân công làm việc đã đổi; cần revision Assignment, không tự ghi đè snapshot.");
        long key=s.sql.queryForObject("""
            insert into kpi_progress(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,
                reported_actual,observed_at,actor_id,note,idempotency_key)
            values(?,?,?,?,?,?,?,?::timestamptz,?,?,?) returning id
            """,Long.class,id,r.assignmentRevision(),target,cycleId,revision.get("measurement_unit"),revision.get("scoring_method"),r.reportedActual(),observed.toString(),a.accountId(),note,r.idempotencyKey().strip());
        s.audit("KPIProgress",key,"REPORT",null,s.one("select * from kpi_progress where id=?",key),null,actor);
        var live=s.live(actor);if(!canReport(live,target,effective) || !canReport(live,target,observedDate))throw AuthorizationService.denied();
    }
    public List<Map<String,Object>> history(long id,Authentication actor){
        detail(id,actor);var a=s.access(actor,"kpi.view");var h=s.header(id,false);long target=s.number(h,"employee_id");
        return s.rows("select id,action,actor_username,occurred_at at time zone 'UTC' as occurred_at,reason,before_data::text as before_data,after_data::text as after_data from audit_logs where entity_type='KPIAssignment' and entity_id=? order by id",id).stream().filter(v->auditVisible(a,target,v.get("before_data")) && auditVisible(a,target,v.get("after_data"))).toList();
    }
    private boolean auditVisible(AuthorizationService.Access a,long target,Object data){
        if(data==null)return true;var node=s.json.readTree(data.toString());var header=node.has("header")?node.get("header"):node;
        var revision=node.get("revision");LocalDate day;
        if(revision!=null && !revision.isNull())day=LocalDate.parse(revision.get("effective_date").asText());
        else {var found=s.rows("select effective_date from kpi_assignment_revisions where assignment_id=? and revision_no=?",header.get("id").asLong(),header.path("current_revision_no").asInt(0));day=found.isEmpty()?today():LocalDate.parse((String)found.getFirst().get("effective_date"));}
        return s.allows(a,"kpi.view","kpi.view_protected",target,day,"DRAFT".equals(header.path("status").asText()));
    }
    public Map<String,Object> choices(Long target,String search,int page,Authentication actor){
        var a=s.access(actor,"kpi.view");
        if(search.length()>100 || page<0 || page>100000)throw new BusinessRuleException("Bộ lọc nhân viên không hợp lệ.");
        if(target==null){var scope=s.authorization.employeeScope(a,"kpi.view","kpi.view_protected");
            if(!search.isBlank())scope=scope.and((root,query,cb)->cb.or(cb.like(cb.lower(root.get("employeeCode")),"%"+search.strip().toLowerCase(Locale.ROOT)+"%"),cb.like(cb.lower(cb.concat(cb.concat(root.get("firstName")," "),root.get("lastName"))),"%"+search.strip().toLowerCase(Locale.ROOT)+"%")));
            var selected=employees.findAll(scope,org.springframework.data.domain.PageRequest.of(page,100,org.springframework.data.domain.Sort.by("employeeCode")));
            return Map.of("employees",selected.stream().filter(e->s.allows(a,"kpi.view","kpi.view_protected",e.getId(),today(),false)).map(e->Map.of("id",e.getId(),"code",e.getEmployeeCode(),"name",e.getFullName())).toList(),"hasNext",selected.hasNext(),"page",page);}
        if(!s.allows(a,"kpi.view","kpi.view_protected",target,today(),false))throw AuthorizationService.denied();boolean canAssign=s.allows(a,"kpi.assign","kpi.update_protected",target,today(),true);
        return Map.of("cycles",s.rows("select id,code,start_date,end_date,status,assignment_deadline,progress_cutoff from performance_cycles c where c.status='OPEN' or exists(select 1 from employee_kpi_assignments a where a.cycle_id=c.id and a.employee_id=?) order by start_date desc",target),
            "definitions",canAssign?s.rows("select d.id,d.code,d.revision_no,d.name,d.measurement_unit,d.scoring_method,d.aggregation_method,d.system_source,d.default_weight_pct from kpi_definitions d where d.status='ACTIVE' and not exists(select 1 from kpi_definitions n where n.code=d.code and n.revision_no>d.revision_no) order by d.code"):List.of(),"canAssign",canAssign,"businessDate",today().toString());
    }
}
