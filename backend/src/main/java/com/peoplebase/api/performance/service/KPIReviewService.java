package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.performance.dto.KPIReviewRequests.*;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

/** Native Review workflow over V10 persistence and the approved V69–V71 guards. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class KPIReviewService {
    private final KPIAssignmentSupport s;
    private final WorkflowGrantResolver grants;
    private final ObjectProvider<KPIReviewEvidenceGateway> evidence;

    private Access access(Authentication actor,String permission){
        var a=s.access(actor,permission);if(!a.withoutSelfGrants().has(permission))throw AuthorizationService.denied();return a;
    }
    private List<LocalDate> pinnedDates(Map<String,Object> v){
        var rows=s.rows("select (after_data->'sourceAssignments')::text as sources from audit_logs where entity_type='PerformanceReview' and entity_id=? and action in ('CREATE','CREATE_VERSION','START','SUBMIT') and jsonb_typeof(after_data->'sourceAssignments')='array' order by id",v.get("id"));var dates=new TreeSet<LocalDate>();
        for(var snapshot:rows)for(var row:exactJson((String)snapshot.get("sources"))){if(!row.hasNonNull("effective_date") || !row.hasNonNull("employee_id") || !row.hasNonNull("cycle_id") || row.get("employee_id").asLong()!=s.number(v,"employee_id") || row.get("cycle_id").asLong()!=s.number(v,"cycle_id"))return List.of();
            try{dates.add(LocalDate.parse(row.get("effective_date").asText()));}catch(java.time.format.DateTimeParseException invalid){return List.of();}}
        return List.copyOf(dates);
    }
    private boolean working(Map<String,Object> v){if(v.get("review_id")==null)return true;return Set.of("DRAFT","UNDER_MANAGER_REVIEW").contains(v.get("status")) && s.sql.queryForObject("select max(version_no) from performance_review_versions where review_id=?",Integer.class,v.get("review_id"))==((Number)v.get("version_no")).intValue();}
    private List<Map<String,Object>> displayedSources(Map<String,Object> v){
        if(working(v))return "DRAFT".equals(v.get("status"))?prepared(s.number(v,"employee_id"),s.number(v,"cycle_id")):active(s.number(v,"employee_id"),s.number(v,"cycle_id"));
        var rows=s.rows("select (after_data->'sourceAssignments')::text as sources from audit_logs where entity_type='PerformanceReview' and entity_id=? and action in ('CREATE','CREATE_VERSION','START','SUBMIT') and jsonb_typeof(after_data->'sourceAssignments')='array' order by id desc limit 1",v.get("id"));
        if(rows.isEmpty())return List.of();var out=new ArrayList<Map<String,Object>>();for(var node:exactJson((String)rows.getFirst().get("sources"))){var row=new LinkedHashMap<String,Object>();
            for(String key:List.of("assignment_id","revision_no","definition_id","name","measurement_unit","scoring_method","system_source","target_value","weight_pct","effective_date","employee_assignment_id","reviewer_id","status")){
                var value=node.get(key);row.put(key,value==null || value.isNull()?null:Set.of("target_value","weight_pct").contains(key)?value.isNumber()?value.decimalValue().toPlainString():value.asText():value.isNumber()?value.longValue():value.asText());
            }out.add(row);}return out;
    }
    private Map<String,Object> creationSnapshot(long id){var out=new LinkedHashMap<>(version(id,false));out.put("sourceAssignments",prepared(s.number(out,"employee_id"),s.number(out,"cycle_id")));return out;}
    private Map<String,Object> version(long id,boolean lock){return s.one("select v.*,v.rating_span::text as rating_span from performance_review_versions v where v.id=?"+(lock?" for update":""),id);}
    private Map<String,Object> cycle(long id){return s.one("select * from performance_cycles where id=?",id);}
    private List<Map<String,Object>> active(long employee,long cycle){return s.rows("select r.*,a.status,d.name from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no join kpi_definitions d on d.id=r.definition_id where a.employee_id=? and a.cycle_id=? and a.status='ACTIVE' order by a.id",employee,cycle);}
    private List<Map<String,Object>> prepared(long employee,long cycle){return s.rows("select r.*,a.status,d.name from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no join kpi_definitions d on d.id=r.definition_id where a.employee_id=? and a.cycle_id=? and a.status in ('DRAFT','ACTIVE') order by a.id",employee,cycle);}
    private List<LocalDate> dates(Map<String,Object> v){
        var dates=new TreeSet<LocalDate>(pinnedDates(v));
        for(var b:s.rows("select observation_from,observation_through from kpi_system_evidence_bundles where review_version_id=?",v.get("id")))
            LocalDate.parse((String)b.get("observation_from")).datesUntil(LocalDate.parse((String)b.get("observation_through")).plusDays(1)).forEach(dates::add);
        if(working(v))for(var r:prepared(s.number(v,"employee_id"),s.number(v,"cycle_id")))dates.add(LocalDate.parse((String)r.get("effective_date")));
        for(var r:s.rows("select r.effective_date from performance_review_results x join kpi_assignment_revisions r on r.assignment_id=x.assignment_id and r.revision_no=x.assignment_revision_no where x.review_version_id=?",v.get("id")))dates.add(LocalDate.parse((String)r.get("effective_date")));
        if(dates.isEmpty())dates.add(LocalDate.parse((String)v.get("cycle_end")));return List.copyOf(dates);
    }
    private List<LocalDate> writeDates(Map<String,Object> v){var out=new TreeSet<>(dates(v));for(var r:prepared(s.number(v,"employee_id"),s.number(v,"cycle_id")))out.add(LocalDate.parse((String)r.get("effective_date")));return List.copyOf(out);}
    private List<EmployeeAccess> checks(Access a,long employee,List<LocalDate> dates){return dates.stream().map(d->s.authorization.employeeAccess(a.withoutSelfGrants(),employee,d)).toList();}
    private WorkflowGrantResolver.Proof authority(Access a,String permission,long employee,List<LocalDate> dates){
        var checks=checks(a,employee,dates);
        if(checks.stream().anyMatch(EmployeeAccess::protectedTarget))grants.proof(a.withoutSelfGrants(),permission.equals("kpi.view")?"kpi.view_protected":"kpi.update_protected",checks);
        return grants.proof(a.withoutSelfGrants(),permission,checks);
    }
    private void independent(Access a,Map<String,Object> v,boolean approval){
        Long reviewerEmployee=v.get("reviewer_id")==null?null:s.sql.queryForObject("select employee_id from user_accounts where id=?",Long.class,v.get("reviewer_id"));
        if(a.owner() || a.employeeId()==null || Objects.equals(a.employeeId(),v.get("employee_id")) || approval && Objects.equals(a.employeeId(),reviewerEmployee))throw AuthorizationService.denied();
        if(approval && v.get("self_comment")!=null)throw new ConflictException("Chưa đủ chứng cứ actor self-assessment để kiểm tra xung đột; chưa mở luồng này.");
    }
    private boolean readable(Access a,Map<String,Object> v){
        if(Objects.equals(a.employeeId(),v.get("employee_id")))return false;
        if(pinnedDates(v).isEmpty() && (!a.hasOrganization("kpi.view") || !a.hasOrganization("kpi.view_protected")))return false;
        try {authority(a,"kpi.view",s.number(v,"employee_id"),dates(v));return true;}catch(org.springframework.security.access.AccessDeniedException denied){return false;}
    }
    // Read reports retain the source reader's anti-self, protected and immutable scope rules.
    boolean reportReadable(Access actor,Map<String,Object> version){return readable(actor,version);}
    List<LocalDate> reportDates(Map<String,Object> version){return dates(version);}
    // Inbox eligibility is the native source capability, not a generic workflow permission.
    boolean inboxEligible(Access actor,Map<String,Object> version,boolean assigned){
        if(!readable(actor,version))return false;
        return capabilities(actor,version).contains(assigned?"NARRATIVE":"RETURN_FOR_REVISION");
    }
    private Access writeAccess(Authentication actor,String permission,Map<String,Object> v){
        var a=access(actor,permission);independent(a,v,"kpi.approve".equals(permission));authority(a,permission,s.number(v,"employee_id"),writeDates(v));if(pinnedDates(v).isEmpty())throw new ConflictException("Review thiếu snapshot scope bất biến; chưa mở xử lý dữ liệu legacy không đủ chứng cứ.");return a;
    }
    private Access lock(Authentication actor,String permission,Map<String,Object> initial){
        writeAccess(actor,permission,initial);var a=s.lock(actor,s.number(initial,"employee_id"),s.number(initial,"cycle_id"));
        s.sql.queryForList("select id from performance_reviews where id=? for update",initial.get("review_id"));
        s.sql.queryForList("select id from employee_kpi_assignments where employee_id=? and cycle_id=? order by id for update",initial.get("employee_id"),initial.get("cycle_id"));
        var v=version(s.number(initial,"id"),true);
        return writeAccess(actor,permission,v);
    }
    private String token(Map<String,Object> v){
        var out=new TreeMap<>(v);out.put("results",s.rows("select * from performance_review_results where review_version_id=? order by assignment_id",v.get("id")));
        out.put("evidence",s.rows("select * from performance_review_evidence where review_version_id=? order by evidence_id",v.get("id")));
        out.put("active",prepared(s.number(v,"employee_id"),s.number(v,"cycle_id")));out.put("cycle",cycle(s.number(v,"cycle_id")));
        out.put("auditCursor",s.sql.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type='PerformanceReview' and entity_id=?",Long.class,v.get("id")));
        out.put("issues",s.rows("select id,code,blocking,resolved_at,resolved_by_id,resolution_reason from performance_issues where cycle_id=? and (employee_id is null or employee_id=?) and proposal_id is null and code not in ('BONUS_DECISION_PENDING','DUPLICATE_BONUS_POSTING','BONUS_POLICY_CONFLICT') order by id",v.get("cycle_id"),v.get("employee_id")));
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.json.writeValueAsString(out).getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private void expected(Map<String,Object> v,String supplied){if(s.sql.queryForObject("select max(version_no) from performance_review_versions where review_id=?",Integer.class,v.get("review_id"))!=((Number)v.get("version_no")).intValue() || !token(v).equals(supplied))throw new ConflictException("Review hoặc nguồn đã thay đổi. Hãy tải lại.");}
    private void reviewer(Access a,Map<String,Object> v){if(!Objects.equals(a.accountId(),v.get("reviewer_id")))throw AuthorizationService.denied();}
    private boolean postLockCorrection(Map<String,Object> v){return Boolean.TRUE.equals(s.sql.queryForObject("""
        select exists(select 1 from audit_logs a join performance_review_versions p on p.id=a.entity_id
          join performance_review_versions c on a.after_data->'newVersionId'=to_jsonb(c.id)
          where a.entity_type='PerformanceReview' and a.action='CORRECT' and a.before_data->>'status'='LOCKED' and p.review_id=? and p.locked
            and c.review_id=p.review_id and c.version_no>p.version_no and c.version_no<=?)
        """,Boolean.class,v.get("review_id"),v.get("version_no")));}
    private void window(Map<String,Object> v){var c=cycle(s.number(v,"cycle_id"));
        if(Set.of("EVALUATING","FINALIZED").contains(c.get("status")) && postLockCorrection(v))return;
        KPIReviewRules.evaluating((String)c.get("status"),instant(c,"progress_cutoff"),instant(c,"review_deadline"),Instant.now());}
    private void correctionWindow(Map<String,Object> v){
        if("LOCKED".equals(v.get("status")) && Set.of("EVALUATING","FINALIZED").contains(cycle(s.number(v,"cycle_id")).get("status")))return;
        window(v);
    }
    private Instant instant(Map<String,Object> row,String key){return row.get(key)==null?null:Instant.parse((String)row.get(key));}
    private BigDecimal decimal(Map<String,Object> row,String key){return row.get(key)==null?null:new BigDecimal((String)row.get(key));}
    private Long nullableLong(Map<String,Object> row,String key){return row.get(key)==null?null:s.number(row,key);}
    private String text(String value){return value==null || value.isBlank()?null:value.strip();}
    private List<Map<String,Object>> eligible(Map<String,Object> v,boolean requireFull){
        long employee=s.number(v,"employee_id"),cycle=s.number(v,"cycle_id");var c=cycle(cycle);var e=s.one("select e.*,t.code as type from employees e join employee_types t on t.id=e.employee_type_id where e.id=?",employee);
        if(requireFull && v.get("outcome")!=null && !"SCORED".equals(v.get("outcome")))throw new ConflictException("EXEMPT cần resolution được duyệt; không tự mở ngoại lệ.");
        if(requireFull && Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from performance_issues where cycle_id=? and (employee_id is null or employee_id=?) and proposal_id is null and blocking and resolved_at is null and code not in ('BONUS_DECISION_PENDING','DUPLICATE_BONUS_POSTING','BONUS_POLICY_CONFLICT'))",Boolean.class,cycle,employee)))throw new ConflictException("Còn blocking issue của nguồn đánh giá chưa được giải quyết có chứng cứ.");
        if(!"REGULAR".equals(e.get("type")) || e.get("onboarding_closed_at")!=null)throw new ConflictException("Đối tượng chưa đủ điều kiện KPI V1.");
        var rows=requireFull?active(employee,cycle):s.rows("select r.*,a.status,d.name from employee_kpi_assignments a join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no join kpi_definitions d on d.id=r.definition_id where a.employee_id=? and a.cycle_id=? and a.status in ('DRAFT','ACTIVE') order by a.id",employee,cycle);if(requireFull)KPIReviewRules.fullWeight(rows.stream().map(r->decimal(r,"weight_pct")).toList());
        LocalDate join=e.get("actual_join_date")==null?null:LocalDate.parse((String)e.get("actual_join_date"));
        var lwd=s.sql.queryForObject("select min(d) from (select termination_date as d from employees where id=? union all select r.approved_last_working_date from resignation_requests r join workflow_requests w on w.id=r.request_id where r.target_employee_id=? and w.status='APPROVED') q",java.sql.Date.class,employee,employee);
        if(requireFull && (join==null || join.isAfter(LocalDate.now(KPIAssignmentRules.ZONE))))throw new ConflictException("Cần ngày thực nhận việc; không thay bằng ngày dự kiến hoặc Account.");
        if(Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_assignments where employee_id=? and management_level='CEO' and effective_period && daterange(?::date,?::date,'[]'))",Boolean.class,employee,c.get("start_date"),c.get("end_date"))))throw new ConflictException("CEO không thuộc đối tượng KPI V1; không tự áp ngoại lệ.");
        for(var r:rows){
            LocalDate day=LocalDate.parse((String)r.get("effective_date"));
            if(requireFull && (join==null || day.isBefore(join) || lwd!=null && day.isAfter(lwd.toLocalDate())))throw new ConflictException("Nguồn KPI nằm ngoài thời gian làm việc thực tế.");
            if(s.number(r,"scoring_policy_id")!=s.number(c,"scoring_policy_id") || s.number(r,"rating_policy_id")!=s.number(c,"rating_policy_id"))throw new ConflictException("Không cùng exact policy của kỳ.");
            if(requireFull && Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_status_periods where employee_id=? and status='TEMPORARILY_INACTIVE' and effective_from<=?::date and (effective_to is null or effective_to>?::date)) or exists(select 1 from temporary_inactive_requests r join workflow_requests w on w.id=r.request_id where r.target_employee_id=? and w.status='APPROVED' and r.start_date<=?::date and coalesce(r.actual_end_date,r.end_date)>=?::date)",Boolean.class,employee,day,day,employee,day,day)))throw new ConflictException("Nguồn thuộc thời gian tạm ngừng; cần resolution đã được duyệt, không tự EXEMPT.");
            if(requireFull && !"ACTIVE".equals(e.get("status")) && !Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from employee_status_periods where employee_id=? and status='ACTIVE' and effective_from<=?::date and (effective_to is null or effective_to>?::date))",Boolean.class,employee,day,day)))throw new ConflictException("Chưa đủ lịch sử ACTIVE cho nguồn đánh giá.");
        }
        return rows;
    }
    private void reviewerLive(Map<String,Object> v,List<Map<String,Object>> rows){
        if(v.get("reviewer_id")==null)throw new ConflictException("Chưa có reviewer hợp lệ; chưa mở reroute tự động.");
        boolean lock=!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        var account=s.one("select a.*,e.status as employee_status from user_accounts a left join employees e on e.id=a.employee_id where a.id=?"+(lock?" for share of a":""),v.get("reviewer_id"));
        if(!"ACTIVE".equals(account.get("status")) || !"ACTIVE".equals(account.get("employee_status")) || account.get("employee_id")==null || Objects.equals(account.get("employee_id"),v.get("employee_id")))throw new ConflictException("Reviewer không còn độc lập hoặc khả dụng; cần reroute được kiểm soát.");
        if(v.get("reroute_decision_id")==null && rows.stream().anyMatch(r->!Objects.equals(r.get("reviewer_id"),v.get("reviewer_id"))))throw new ConflictException("Nguồn có reviewer khác nhau; không tự chọn hoặc đổi reporting line.");
        authority(s.authorization.access((String)account.get("username")),"kpi.review",s.number(v,"employee_id"),writeDates(v));
    }
    public Object list(long cycle,Long employee,int page,int size,Authentication actor){
        var a=access(actor,"kpi.view");if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ.");
        var rows=s.rows("select v.*,v.rating_span::text as rating_span from performance_review_versions v where v.cycle_id=? and (?::bigint is null or v.employee_id=?) and not exists(select 1 from performance_review_versions n where n.review_id=v.review_id and n.version_no>v.version_no) order by v.id",cycle,employee,employee).stream().filter(v->readable(a,v)).toList();
        boolean canCreate=false;if(employee!=null && !Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from performance_reviews where employee_id=? and cycle_id=?)",Boolean.class,employee,cycle))){
            var c=cycle(cycle);var v=new LinkedHashMap<String,Object>();v.put("id",-1L);v.put("employee_id",employee);v.put("cycle_id",cycle);v.put("cycle_start",c.get("start_date"));v.put("cycle_end",c.get("end_date"));
            try{independent(a,v,false);authority(a,"kpi.review",employee,writeDates(v));var source=eligible(v,false);canCreate=Set.of("OPEN","EVALUATING").contains(c.get("status")) && !source.isEmpty();if(source.stream().map(r->r.get("reviewer_id")).filter(Objects::nonNull).distinct().count()!=1){authority(a,"kpi.assign",employee,writeDates(v));authority(a,"kpi.reroute_review",employee,writeDates(v));}}catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}
        }
        return Map.of("items",rows.stream().skip((long)page*size).limit(size).map(v->{var out=new LinkedHashMap<>(v);out.put("version",token(v));return out;}).toList(),"total",rows.size(),"page",page,"size",size,"canCreate",canCreate);
    }
    public Object detail(long id,Authentication actor){
        var a=access(actor,"kpi.view");var v=version(id,false);if(!readable(a,v))throw new ResourceNotFoundException("Không tìm thấy Review được phép xem.");var out=new LinkedHashMap<>(v);
        var displayed=systemBindings(displayedSources(v));out.put("version",token(v));out.put("assignments",displayed);
        out.put("results",s.rows("select a.* from performance_review_results r join kpi_assessments a on a.id=r.assessment_id where r.review_version_id=? order by r.assignment_id",id));
        out.put("decisions",s.rows("select action,actor_id,actor_employee_id,authority_source,authority_scope,decided_at,reason from performance_review_decisions where review_version_id=? order by id",id));
        out.put("history",s.rows("select h.*,h.rating_span::text as rating_span from performance_review_versions h where h.review_id=? order by h.version_no",v.get("review_id")).stream().filter(h->readable(a,h)).map(h->{var safe=new LinkedHashMap<String,Object>();for(String key:List.of("id","version_no","status","locked","final_kpi_score","rating","created_at","revision_reason"))safe.put(key,h.get(key));return safe;}).toList());
        out.put("actions",capabilities(a,v));out.put("evidenceAvailable",evidence.getIfUnique()!=null);
        boolean alternate=false;try{independent(a,v,false);authority(a,"kpi.assign",s.number(v,"employee_id"),writeDates(v));authority(a,"kpi.reroute_review",s.number(v,"employee_id"),writeDates(v));alternate=true;}catch(org.springframework.security.access.AccessDeniedException ignored){}out.put("canSelectCorrectionReviewer",alternate);
        if(evidence.getIfUnique()!=null && ((List<?>)out.get("actions")).contains("VERIFY"))out.put("evidenceChoices",s.rows("select e.id,e.assignment_id,e.assignment_revision_no,e.source_kind,e.note,e.system_bundle_id,b.verified_actual from kpi_evidence e left join kpi_system_evidence_bundles b on b.id=e.system_bundle_id where e.employee_id=? and e.cycle_id=? and (b.id is null or b.review_version_id=?) order by e.id",v.get("employee_id"),v.get("cycle_id"),id));
        out.put("blockedDependencies",evidence.getIfUnique()==null?List.of("Minh chứng chưa được xác minh qua dịch vụ đủ điều kiện."):
            displayed.stream().anyMatch(r->!"SUPPORTED".equals(r.get("bindingStatus")))?List.of("Còn tiêu chí chưa cấu hình nguồn hệ thống được hỗ trợ hoặc cần chứng cứ tài liệu chưa tích hợp."):List.of());return out;
    }
    private List<Map<String,Object>> systemBindings(List<Map<String,Object>> sources){
        if(sources.isEmpty())return sources;
        var ids=sources.stream().map(r->r.get("definition_id")).distinct().toList();
        var bindings=new HashMap<Object,Map<String,Object>>();
        for(var row:s.rows("select definition_id,metric_code,measurement_unit,grain,aggregation,observation_rule from kpi_system_metric_bindings where definition_id in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",ids.toArray()))bindings.put(row.get("definition_id"),row);
        return sources.stream().map(row->{var out=new LinkedHashMap<>(row);var binding=bindings.get(row.get("definition_id"));out.put("systemMetricBinding",binding);
            out.put("bindingStatus",binding==null?"UNBOUND":Set.of("HIGHER_IS_BETTER","LOWER_IS_BETTER").contains(row.get("scoring_method"))?"SUPPORTED":"UNSUPPORTED");return (Map<String,Object>)out;}).toList();
    }
    private List<String> capabilities(Access a,Map<String,Object> v){
        if(pinnedDates(v).isEmpty())return List.of();
        var out=new ArrayList<String>();try{independent(a,v,false);authority(a,"kpi.review",s.number(v,"employee_id"),writeDates(v));reviewer(a,v);
            if(Set.of("DRAFT","UNDER_MANAGER_REVIEW").contains(v.get("status")))out.add("NARRATIVE");
            window(v);var rows=eligible(v,true);reviewerLive(v,rows);if("DRAFT".equals(v.get("status")))out.add("START");
            if("UNDER_MANAGER_REVIEW".equals(v.get("status")) && evidence.getIfUnique()!=null)out.add("RESULTS");
        }catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}
        try{window(v);
            if("PENDING_APPROVAL".equals(v.get("status"))){independent(a,v,true);authority(a,"kpi.approve",s.number(v,"employee_id"),writeDates(v));out.add("RETURN_FOR_REVISION");if(evidence.getIfUnique()!=null)out.add("APPROVE");}
            if(evidence.getIfUnique()!=null && "UNDER_MANAGER_REVIEW".equals(v.get("status")) && text((String)v.get("reviewer_comment"))!=null && v.get("final_kpi_score")!=null){independent(a,v,false);reviewer(a,v);authority(a,"kpi.review",s.number(v,"employee_id"),writeDates(v));out.add("SUBMIT");}
        }catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}
        for(String action:List.of("VERIFY","OVERRIDE","LOCK","CORRECT","REROUTE","CANCEL"))try{
            String primary=primary(action,v);independent(a,v,primary.equals("kpi.approve"));authority(a,primary,s.number(v,"employee_id"),writeDates(v));authority(a,extra(action),s.number(v,"employee_id"),writeDates(v));
            switch(action){
                case "VERIFY","OVERRIDE" -> {reviewer(a,v);window(v);if("UNDER_MANAGER_REVIEW".equals(v.get("status")) && evidence.getIfUnique()!=null)out.add(action);}
                case "LOCK" -> {window(v);if("APPROVED".equals(v.get("status")) && evidence.getIfUnique()!=null)out.add(action);}
                case "CORRECT" -> {correctionWindow(v);if(Set.of("LOCKED","RETURNED_FOR_REVISION","CANCELLED","APPROVED").contains(v.get("status")) && !downstream(v))out.add(action);}
                case "REROUTE" -> {if(!"DRAFT".equals(v.get("status")))window(v);if(Set.of("DRAFT","UNDER_MANAGER_REVIEW","RETURNED_FOR_REVISION").contains(v.get("status")))out.add(action);}
                case "CANCEL" -> {if(cancellable(v))out.add(action);}
            }
        }catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}
        if(s.sql.queryForObject("select max(version_no) from performance_review_versions where review_id=?",Integer.class,v.get("review_id"))!=((Number)v.get("version_no")).intValue())out.clear();
        return out;
    }
    private String primary(String action,Map<String,Object> v){return switch(action){case "LOCK"->"kpi.approve";case "REROUTE"->"kpi.assign";case "CANCEL"->Set.of("PENDING_APPROVAL","APPROVED").contains(v.get("status")) || "CANCELLED".equals(v.get("status")) && v.get("submit_decision_id")!=null?"kpi.approve":"kpi.review";default->"kpi.review";};}
    private boolean cancellable(Map<String,Object> v){
        var status=cycle(s.number(v,"cycle_id")).get("status");
        return Set.of("DRAFT","UNDER_MANAGER_REVIEW","PENDING_APPROVAL","APPROVED").contains(v.get("status"))
            && (Set.of("OPEN","EVALUATING").contains(status) || "FINALIZED".equals(status) && postLockCorrection(v));
    }
    private String extra(String action){return switch(action){case "VERIFY"->"kpi.verify";case "OVERRIDE"->"kpi.override_score";case "LOCK"->"kpi.lock_review";case "CORRECT"->"kpi.correct_review";case "REROUTE"->"kpi.reroute_review";case "CANCEL"->"kpi.cancel_review";default->throw new IllegalArgumentException();};}
    public Object reviewers(long id,String search,int page,Authentication actor){
        access(actor,"kpi.assign");access(actor,"kpi.reroute_review");var v=version(id,false);var a=writeAccess(actor,"kpi.assign",v);authority(a,"kpi.reroute_review",s.number(v,"employee_id"),writeDates(v));
        if(s.sql.queryForObject("select max(version_no) from performance_review_versions where review_id=?",Integer.class,v.get("review_id"))!=((Number)v.get("version_no")).intValue())throw new ConflictException("Chỉ chọn reviewer cho version làm việc mới nhất.");
        if(!Set.of("DRAFT","UNDER_MANAGER_REVIEW","RETURNED_FOR_REVISION").contains(v.get("status"))){writeAccess(actor,"kpi.review",v);authority(a,"kpi.correct_review",s.number(v,"employee_id"),writeDates(v));}
        if(search.length()>100 || page<0 || page>100000)throw new BusinessRuleException("Bộ lọc reviewer không hợp lệ.");var valid=new ArrayList<Map<String,Object>>();
        for(var row:s.rows("select a.id,a.username,e.id as employee_id,e.first_name,e.last_name from user_accounts a join employees e on e.id=a.employee_id where a.status='ACTIVE' and e.status='ACTIVE' and e.id<>? and (e.employee_code ilike ? or concat(e.first_name,' ',e.last_name) ilike ?) order by e.employee_code",v.get("employee_id"),"%"+search+"%","%"+search+"%")){
            try{authority(s.authorization.access((String)row.get("username")),"kpi.review",s.number(v,"employee_id"),writeDates(v));valid.add(Map.of("id",row.get("id"),"name",row.get("first_name")+" "+row.get("last_name")));}catch(org.springframework.security.access.AccessDeniedException ignored){}
        }return Map.of("items",valid.stream().skip((long)page*20).limit(20).toList(),"hasNext",((long)page+1)*20<valid.size());
    }
    private boolean downstream(Map<String,Object> v){return Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from kpi_bonus_awards where employee_id=? and cycle_id=?)",Boolean.class,v.get("employee_id"),v.get("cycle_id")));}
    @Transactional public void create(Draft body,Authentication actor){
        var a=access(actor,"kpi.review");var c=cycle(body.cycleId());var draft=new LinkedHashMap<String,Object>();draft.put("employee_id",body.employeeId());draft.put("cycle_id",body.cycleId());draft.put("cycle_start",c.get("start_date"));draft.put("cycle_end",c.get("end_date"));draft.put("id",-1L);
        independent(a,draft,false);authority(a,"kpi.review",body.employeeId(),writeDates(draft));a=s.lock(actor,body.employeeId(),body.cycleId());independent(a,draft,false);authority(a,"kpi.review",body.employeeId(),writeDates(draft));c=cycle(body.cycleId());
        if(!Set.of("OPEN","EVALUATING").contains(c.get("status")))throw new ConflictException("Chỉ chuẩn bị Review trong kỳ OPEN/EVALUATING.");var rows=eligible(draft,false);
        var reviewerIds=rows.stream().map(r->nullableLong(r,"reviewer_id")).filter(Objects::nonNull).distinct().toList();Long selected=reviewerIds.size()==1?reviewerIds.getFirst():null;if(rows.isEmpty())throw new ConflictException("Cần bộ Assignment để chuẩn bị Review.");if(selected==null){authority(a,"kpi.assign",body.employeeId(),writeDates(draft));authority(a,"kpi.reroute_review",body.employeeId(),writeDates(draft));}
        if(Boolean.TRUE.equals(s.sql.queryForObject("select exists(select 1 from performance_reviews where employee_id=? and cycle_id=?)",Boolean.class,body.employeeId(),body.cycleId())))throw new ConflictException("Review đã tồn tại; dùng đúng version hiện hành.");
        long review=s.sql.queryForObject("insert into performance_reviews(employee_id,cycle_id,created_by_id) values(?,?,?) returning id",Long.class,body.employeeId(),body.cycleId(),a.accountId());
        long id=s.sql.queryForObject("insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,created_by_id) values(?,1,?,?,?,?,?,?,?,?,?) returning id",Long.class,review,body.employeeId(),body.cycleId(),c.get("scoring_policy_id"),c.get("rating_policy_id"),LocalDate.parse((String)c.get("start_date")),LocalDate.parse((String)c.get("end_date")),selected,selected,a.accountId());
        s.sql.update("update performance_reviews set current_version_no=1 where id=?",review);s.audit("PerformanceReview",id,"CREATE",null,creationSnapshot(id),body.reason(),actor);s.live(actor);
    }
    @Transactional public void narrative(long id,Narrative body,Authentication actor){
        access(actor,"kpi.review");var initial=version(id,false);var a=lock(actor,"kpi.review",initial);var before=version(id,true);reviewer(a,before);expected(before,body.version());
        if(!Set.of("DRAFT","UNDER_MANAGER_REVIEW").contains(before.get("status")))throw new ConflictException("Nội dung đã gửi duyệt là lịch sử bất biến.");
        s.sql.update("update performance_review_versions set reviewer_comment=?,achievement=?,improvement_area=?,action_plan=? where id=?",text(body.reviewerComment()),text(body.achievement()),text(body.improvementArea()),text(body.actionPlan()),id);
        s.audit("PerformanceReview",id,"NARRATIVE",before,version(id,false),body.reason(),actor);s.live(actor);
    }
    @Transactional public void results(long id,Results body,Authentication actor){
        access(actor,"kpi.review");var initial=version(id,false);var a=lock(actor,"kpi.review",initial);var before=version(id,true);reviewer(a,before);expected(before,body.version());window(before);eligible(before,true);
        if(!"UNDER_MANAGER_REVIEW".equals(before.get("status")))throw new ConflictException("Chỉ gắn assessment trong bước quản lý đánh giá.");
        if(new HashSet<>(body.assessmentIds()).size()!=body.assessmentIds().size())throw new BusinessRuleException("Assessment bị trùng.");
        // Verify all supplied immutable assessments before replacing membership. A failed provider rolls everything back.
        var result=calculate(before,body.assessmentIds());s.sql.update("delete from performance_review_evidence where review_version_id=?",id);s.sql.update("delete from performance_review_results where review_version_id=?",id);
        for(long assessment:body.assessmentIds()){
            s.sql.update("insert into performance_review_results(review_version_id,assignment_id,assignment_revision_no,assessment_id,employee_id,cycle_id) select ?,assignment_id,assignment_revision_no,id,employee_id,cycle_id from kpi_assessments where id=?",id,assessment);
            s.sql.update("insert into performance_review_evidence(review_version_id,assignment_id,assignment_revision_no,employee_id,evidence_id) select ?,a.assignment_id,a.assignment_revision_no,a.employee_id,e.id from kpi_assessments a join kpi_evidence e on e.id in (a.verified_evidence_id,a.override_evidence_id) where a.id=? on conflict do nothing",id,assessment);
        }
        score(id,before,result);s.audit("PerformanceReview",id,"RESULTS",before,version(id,false),body.reason(),actor);s.live(actor);
    }
    @Transactional public void assess(long id,Assessment body,Authentication actor){
        access(actor,"kpi.review");var initial=version(id,false);var a=lock(actor,"kpi.review",initial);var before=version(id,true);reviewer(a,before);
        authority(a,"kpi.verify",s.number(before,"employee_id"),writeDates(before));if(body.overrideScore()!=null)authority(a,"kpi.override_score",s.number(before,"employee_id"),writeDates(before));
        if(replay(id,body.idempotencyKey(),body,a.accountId()))return;expected(before,body.version());window(before);
        if(!"UNDER_MANAGER_REVIEW".equals(before.get("status")))throw new ConflictException("Chỉ xác minh/chấm trong bước quản lý đánh giá; sau LOCKED cần correction.");
        var rows=eligible(before,true);reviewerLive(before,rows);var r=rows.stream().filter(row->s.number(row,"assignment_id")==body.assignmentId() && s.number(row,"revision_no")==body.assignmentRevision()).findFirst().orElseThrow(()->new ConflictException("Không cùng exact Assignment revision ACTIVE."));
        if(body.overrideScore()!=null && Boolean.TRUE.equals(s.sql.queryForObject("select exists(select from kpi_evidence where id=? and system_bundle_id is not null)",Boolean.class,body.evidenceId())))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"KPI_UNSUPPORTED: override cần chứng cứ riêng; Storage/scanner chưa mở.");
        var provider=evidence.getIfUnique();if(provider==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Dịch vụ xác minh minh chứng chưa đủ điều kiện.");
        var context=new KPIReviewEvidenceGateway.Context(s.number(before,"employee_id"),s.number(before,"cycle_id"),id,s.number(before,"scoring_policy_id"),s.number(before,"rating_policy_id"),LocalDate.parse((String)before.get("cycle_start")),LocalDate.parse((String)before.get("cycle_end")));
        var proof=provider.verifyActual(context,new KPIReviewEvidenceGateway.VerificationInput(body.assignmentId(),body.assignmentRevision(),body.evidenceId(),body.verifiedActual(),body.achieved()),a.accountId());
        if(proof==null || proof.evidenceId()!=body.evidenceId() || proof.lineageVersion()==null || proof.lineageVersion().isBlank() || proof.digest()==null || !proof.digest().matches("[0-9a-f]{64}"))throw new ConflictException("Thiếu proof nguồn minh chứng chính xác.");
        var ev=s.one("select * from kpi_evidence where id=? for share",proof.evidenceId());if(s.number(ev,"assignment_id")!=body.assignmentId() || s.number(ev,"assignment_revision_no")!=body.assignmentRevision() || !Objects.equals(ev.get("employee_id"),before.get("employee_id")) || !Objects.equals(ev.get("cycle_id"),before.get("cycle_id")))throw new ConflictException("Minh chứng không thuộc đúng source đánh giá.");
        var method=KPIScoringMethod.valueOf((String)r.get("scoring_method"));
        var metric=new KPIScoringEngine.Metric(body.assignmentId(),body.assignmentRevision(),context.scoringPolicyId(),context.ratingPolicyId(),method,decimal(r,"target_value"),proof.verifiedActual(),proof.achieved(),body.manualScore(),body.overrideScore(),new BigDecimal("100"));
        var computed=KPIScoringEngine.calculate(new KPIScoringEngine.Policy(context.scoringPolicyId(),context.ratingPolicyId(),s.sql.queryForObject("select score_cap_pct from kpi_scoring_policies where id=?",BigDecimal.class,context.scoringPolicyId())),List.of(metric)).metrics().getFirst();
        long assessment=s.sql.queryForObject("insert into kpi_assessments(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,verified_actual,verified_evidence_id,computed_score,reviewed_score,reviewer_id,override_evidence_id,override_reason) values(?,?,?,?,?,?,?,?,?,?,?,?,?) returning id",Long.class,body.assignmentId(),body.assignmentRevision(),before.get("employee_id"),before.get("cycle_id"),r.get("measurement_unit"),r.get("scoring_method"),proof.verifiedActual(),proof.verifiedActual()==null?null:proof.evidenceId(),computed.computedScore(),computed.reviewedScore(),a.accountId(),computed.reviewedScore()==null?null:proof.evidenceId(),computed.reviewedScore()==null?null:body.reason().strip());
        s.sql.update("delete from performance_review_evidence where review_version_id=? and assignment_id=?",id,body.assignmentId());s.sql.update("delete from performance_review_results where review_version_id=? and assignment_id=?",id,body.assignmentId());
        s.sql.update("insert into performance_review_results values(?,?,?,?,?,?)",id,body.assignmentId(),body.assignmentRevision(),assessment,before.get("employee_id"),before.get("cycle_id"));
        s.sql.update("insert into performance_review_evidence values(?,?,?,?,?)",id,body.assignmentId(),body.assignmentRevision(),before.get("employee_id"),proof.evidenceId());
        if(s.sql.queryForObject("select count(*) from performance_review_results where review_version_id=?",Integer.class,id)==rows.size())score(id,before,verified(before));
        else s.sql.update("update performance_review_versions set final_kpi_score=null,rating=null,rating_span=null where id=?",id);
        var after=new LinkedHashMap<String,Object>();after.put("review",version(id,false));after.put("assessmentId",assessment);after.put("request",body);after.put("proof",proof);
        s.audit("PerformanceReview",id,body.overrideScore()==null?"VERIFY":"OVERRIDE",before,after,body.reason(),actor);s.live(actor);
    }
    @Transactional public Object captureSystemEvidence(long id,SystemEvidence body,Authentication actor){
        access(actor,"kpi.review");access(actor,"kpi.verify");var initial=version(id,false);var a=lock(actor,"kpi.review",initial);var v=version(id,true);reviewer(a,v);
        var dates=s.sql.query("select b.observation_from+n from kpi_system_observation_bounds(?,?,?) b cross join lateral generate_series(0,b.observation_through-b.observation_from) n",
                (rs,n)->rs.getObject(1,LocalDate.class),id,body.assignmentId(),body.assignmentRevision());
        if(dates.isEmpty())throw new ConflictException("KPI_SOURCE_UNAVAILABLE: không có khoảng quan sát hợp lệ.");
        var reviewGrant=authority(a,"kpi.review",s.number(v,"employee_id"),dates);var verifyGrant=authority(a,"kpi.verify",s.number(v,"employee_id"),dates);
        var old=s.rows("select actor_id,after_data::text as payload from audit_logs where entity_type='KPISystemEvidence' and action='CAPTURE' and after_data->'request'->>'idempotencyKey'=?",body.idempotencyKey());
        if(!old.isEmpty()){
            var record=old.getFirst();var payload=exactJson((String)record.get("payload"));
            if(old.size()!=1 || s.number(record,"actor_id")!=a.accountId() || payload.path("reviewVersionId").asLong()!=id || !requestMatches(payload.get("request"),exactJson(s.json.writeValueAsString(body))))throw new ConflictException("Idempotency key đã dùng cho yêu cầu khác.");
            long bundle=payload.path("result").path("bundleId").asLong();
            if(!Boolean.TRUE.equals(s.sql.queryForObject("select kpi_native_bundle_valid(?)",Boolean.class,bundle)))throw new ConflictException("KPI_SOURCE_UNAVAILABLE: nguồn đã thay đổi; cần capture mới.");
            s.live(actor);return systemEvidenceResult(bundle);
        }
        expected(v,body.version());window(v);if(!"UNDER_MANAGER_REVIEW".equals(v.get("status")))throw new ConflictException("Chỉ capture minh chứng trong bước quản lý đánh giá.");
        var active=eligible(v,true);reviewerLive(v,active);
        if(active.stream().noneMatch(r->s.number(r,"assignment_id")==body.assignmentId() && s.number(r,"revision_no")==body.assignmentRevision()))throw new ConflictException("Không cùng Assignment revision ACTIVE.");
        var audit=new LinkedHashMap<String,Object>();audit.put("request",body);audit.put("grant",reviewGrant);audit.put("additionalGrant",verifyGrant);audit.put("scopeDates",dates);
        if(checks(a,s.number(v,"employee_id"),dates).stream().anyMatch(EmployeeAccess::protectedTarget))audit.put("protectedGrant",grants.proof(a.withoutSelfGrants(),"kpi.update_protected",checks(a,s.number(v,"employee_id"),dates)));
        try{s.audit("KPISystemEvidence",id,"CAPTURE",null,audit,body.reason(),actor);}
        catch(org.springframework.dao.DataAccessException unavailable){
            for(Throwable cause=unavailable;cause!=null;cause=cause.getCause())if(cause instanceof java.sql.SQLException sql && "55000".equals(sql.getSQLState())){
                String code=sql.getMessage().contains("UNBOUND")?"KPI_UNBOUND":sql.getMessage().contains("UNSUPPORTED")?"KPI_UNSUPPORTED":"KPI_SOURCE_UNAVAILABLE";
                throw new KPIEvidenceUnavailableException(code);
            }throw unavailable;
        }
        long bundle=s.sql.queryForObject("select id from kpi_system_evidence_bundles where idempotency_key=?",Long.class,body.idempotencyKey());s.live(actor);return systemEvidenceResult(bundle);
    }
    private Object systemEvidenceResult(long bundle){
        var row=s.one("select b.id as bundle_id,e.id as evidence_id,b.verified_actual,b.source_digest,b.observation_from,b.observation_through,r.metric_code,r.measurement_unit from kpi_system_evidence_bundles b join kpi_evidence e on e.system_bundle_id=b.id join kpi_system_metric_bindings r on r.definition_id=b.binding_definition_id where b.id=?",bundle);
        return Map.of("status","AVAILABLE","bundleId",row.get("bundle_id"),"evidenceId",row.get("evidence_id"),"verifiedActual",row.get("verified_actual"),"sourceDigest",row.get("source_digest"),"authoritativeZero",new BigDecimal(row.get("verified_actual").toString()).signum()==0,"metric",row.get("metric_code"),"unit",row.get("measurement_unit"),"observationFrom",row.get("observation_from"),"observationThrough",row.get("observation_through"));
    }
    private boolean replay(long id,String key,Object request,long actor){
        var rows=s.rows("select entity_id,actor_id,after_data::text as data from audit_logs where entity_type='PerformanceReview' and after_data->'request'->>'idempotencyKey'=?",key);
        if(rows.isEmpty())return false;var row=rows.getFirst();var data=exactJson((String)row.get("data"));
        if(s.number(row,"entity_id")!=id || s.number(row,"actor_id")!=actor || !requestMatches(data.get("request"),exactJson(s.json.writeValueAsString(request))))throw new ConflictException("Idempotency key đã dùng cho nội dung khác.");return true;
    }
    private tools.jackson.databind.JsonNode exactJson(String value){return s.json.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(value);}
    private boolean requestMatches(tools.jackson.databind.JsonNode a,tools.jackson.databind.JsonNode b){
        if(a==null || b==null)return a==b;
        if(a.isNumber() && b.isNumber())return a.decimalValue().compareTo(b.decimalValue())==0;
        if(a.isObject() && b.isObject())return a.size()==b.size() && a.properties().stream().allMatch(e->requestMatches(e.getValue(),b.get(e.getKey())));
        if(a.isArray() && b.isArray()){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++)if(!requestMatches(a.get(i),b.get(i)))return false;return true;}
        return a.equals(b);
    }
    private KPIScoringEngine.Result verified(Map<String,Object> v){return calculate(v,s.sql.queryForList("select assessment_id from performance_review_results where review_version_id=? order by assignment_id",Long.class,v.get("id")));}
    @Transactional void requireVerifiedLocked(long id){
        var v=version(id,true);if(!"LOCKED".equals(v.get("status")) || !"SCORED".equals(v.get("outcome")))throw new ConflictException("Cần Review LOCKED với đầy đủ chứng cứ, không tự áp EXEMPT.");
        var result=verified(v);if(!same(decimal(v,"final_kpi_score"),result.finalScore()) || !Objects.equals(v.get("rating"),result.rating()))throw new ConflictException("Snapshot LOCKED không khớp exact source/policy.");
    }
    private KPIScoringEngine.Result calculate(Map<String,Object> v,List<Long> ids){
        var active=eligible(v,true);if(!"LOCKED".equals(v.get("status")))reviewerLive(v,active);var provider=evidence.getIfUnique();if(provider==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Storage/System Evidence chưa tích hợp; không thể coi Progress hoặc FK là verified actual.");
        if(ids.size()!=active.size())throw new ConflictException("Thiếu hoặc thừa assessment so với toàn bộ KPI ACTIVE.");var sources=new ArrayList<KPIReviewEvidenceGateway.Source>();var metrics=new ArrayList<KPIScoringEngine.Metric>();var assignments=new HashSet<Long>();
        if(ids.isEmpty())throw new ConflictException("Thiếu assessment của nguồn đánh giá.");
        var assessments=new HashMap<Long,Map<String,Object>>();
        for(var row:s.rows("select a.*,r.definition_id,r.system_source,r.target_value,r.weight_pct,r.scoring_policy_id,r.rating_policy_id from kpi_assessments a join kpi_assignment_revisions r on r.assignment_id=a.assignment_id and r.revision_no=a.assignment_revision_no where a.id in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+") order by a.id for share of a",ids.toArray()))assessments.put(s.number(row,"id"),row);
        for(long id:ids){
            var source=assessments.get(id);if(source==null)throw new ResourceNotFoundException("Không tìm thấy assessment.");
            var match=active.stream().filter(r->Objects.equals(r.get("assignment_id"),source.get("assignment_id")) && Objects.equals(r.get("revision_no"),source.get("assignment_revision_no"))).findFirst();
            if(match.isEmpty() || !Objects.equals(source.get("employee_id"),v.get("employee_id")) || !Objects.equals(source.get("cycle_id"),v.get("cycle_id")) || !assignments.add(s.number(source,"assignment_id")))throw new ConflictException("Assessment không thuộc đúng exact revision/Employee/Cycle hoặc bị trùng.");
            if(!Objects.equals(source.get("reviewer_id"),v.get("reviewer_id")))throw new ConflictException("Assessment chưa thuộc reviewer đang được giao.");
            var attached=new TreeSet<Long>();if(source.get("verified_evidence_id")!=null)attached.add(s.number(source,"verified_evidence_id"));if(source.get("override_evidence_id")!=null)attached.add(s.number(source,"override_evidence_id"));
            sources.add(new KPIReviewEvidenceGateway.Source(id,s.number(source,"assignment_id"),((Number)source.get("assignment_revision_no")).intValue(),s.number(source,"definition_id"),(String)source.get("scoring_method"),(String)source.get("system_source"),decimal(source,"target_value"),decimal(source,"weight_pct"),decimal(source,"verified_actual"),nullableLong(source,"verified_evidence_id"),decimal(source,"computed_score"),decimal(source,"reviewed_score"),nullableLong(source,"override_evidence_id"),(String)source.get("override_reason"),s.number(source,"reviewer_id"),List.copyOf(attached)));
        }
        var context=new KPIReviewEvidenceGateway.Context(s.number(v,"employee_id"),s.number(v,"cycle_id"),s.number(v,"id"),s.number(v,"scoring_policy_id"),s.number(v,"rating_policy_id"),LocalDate.parse((String)v.get("cycle_start")),LocalDate.parse((String)v.get("cycle_end")));
        var proof=provider.verify(context,List.copyOf(sources));if(proof==null || proof.metrics()==null || proof.metrics().size()!=sources.size())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Evidence adapter chưa trả proof đầy đủ.");var used=new HashSet<Long>();
        for(var source:sources){var p=proof.metrics().stream().filter(m->m.assessmentId()==source.assessmentId()).findFirst().orElseThrow(()->new ConflictException("Thiếu proof assessment."));
            if(!used.add(p.assessmentId()) || p.assignmentId()!=source.assignmentId() || p.assignmentRevision()!=source.assignmentRevision() || p.lineageVersion()==null || p.lineageVersion().isBlank() || p.digest()==null || !p.digest().matches("[0-9a-f]{64}"))throw new ConflictException("Proof không cùng exact source hoặc thiếu lineage/digest.");
            var method=KPIScoringMethod.valueOf(source.method());metrics.add(new KPIScoringEngine.Metric(source.assignmentId(),source.assignmentRevision(),context.scoringPolicyId(),context.ratingPolicyId(),method,source.target(),source.verifiedActual(),p.achieved(),method==KPIScoringMethod.MANUAL?source.reviewedScore():null,method==KPIScoringMethod.MANUAL?null:source.reviewedScore(),source.weight()));
        }
        var result=KPIScoringEngine.calculate(new KPIScoringEngine.Policy(context.scoringPolicyId(),context.ratingPolicyId(),s.sql.queryForObject("select score_cap_pct from kpi_scoring_policies where id=?",BigDecimal.class,context.scoringPolicyId())),metrics);
        for(int i=0;i<sources.size();i++){var expected=result.metrics().get(i);var source=sources.get(i);if(!same(expected.computedScore(),source.computedScore()) || !same(expected.reviewedScore(),source.reviewedScore()))throw new ConflictException("Assessment không khớp engine V1 theo exact source/policy.");}
        return result;
    }
    private boolean same(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null && a.compareTo(b)==0;}
    private void score(long id,Map<String,Object> v,KPIScoringEngine.Result result){
        var band=s.one("select rating,score_span::text as span from kpi_rating_bands where policy_id=? and score_span @> ?::numeric",v.get("rating_policy_id"),result.finalScore());
        if(!result.rating().equals(band.get("rating")))throw new ConflictException("Rating band không khớp exact policy.");
        s.sql.update("update performance_review_versions set final_kpi_score=?,rating=?,rating_span=?::numrange where id=?",result.finalScore(),result.rating(),band.get("span"),id);
    }
    private long decision(Map<String,Object> v,Action body,Access a,String permission){
        long id=s.number(v,"id"),employee=s.number(v,"employee_id");var proof=authority(a,permission,employee,writeDates(v));
        var snapshot=new LinkedHashMap<String,Object>();snapshot.put("reviewVersionId",id);snapshot.put("request",body);snapshot.put("grant",proof);snapshot.put("dates",writeDates(v));snapshot.put("sourceVersion",body.version());snapshot.put("assignmentRevisions",prepared(employee,s.number(v,"cycle_id")));Long protectedId=null;
        var checks=checks(a,employee,writeDates(v));if(checks.stream().anyMatch(EmployeeAccess::protectedTarget)){snapshot.put("protectedGrant",grants.proof(a.withoutSelfGrants(),"kpi.update_protected",checks));protectedId=s.sql.queryForObject("select id from permissions where active and code='kpi.update_protected'",Long.class);}
        return s.sql.queryForObject("insert into performance_review_decisions(review_version_id,employee_id,reviewer_id,action,actor_id,actor_employee_id,permission_id,protected_permission_id,authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot,decided_at,reason,idempotency_key) values(?,?,?,?,?,?,(select id from permissions where active and code=?),?,?,?,?,?,?,?,?::jsonb,clock_timestamp(),?,?) returning id",Long.class,id,employee,v.get("reviewer_id"),body.action(),a.accountId(),a.employeeId(),permission,protectedId,proof.source(),proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId(),proof.level(),s.json.writeValueAsString(snapshot),text(body.reason()),body.idempotencyKey());
    }
    private void advanced(long id,Action body,Authentication actor){
        if(Set.of("CORRECT","REROUTE","CANCEL").contains(body.action()) && text(body.reason())==null)throw new BusinessRuleException("Action này bắt buộc Reason.");
        var minimum=access(actor,extra(body.action()));
        if(body.action().equals("CANCEL")){if(!minimum.withoutSelfGrants().has("kpi.review") && !minimum.withoutSelfGrants().has("kpi.approve"))throw AuthorizationService.denied();}
        else access(actor,primary(body.action(),Map.of()));
        var initial=version(id,false);String permission=primary(body.action(),initial);var a=lock(actor,permission,initial);var before=version(id,true);
        authority(a,extra(body.action()),s.number(before,"employee_id"),writeDates(before));if(replay(id,body.idempotencyKey(),body,a.accountId()))return;expected(before,body.version());
        if(!Set.of("REROUTE","CORRECT").contains(body.action()) && body.reviewerId()!=null)throw new BusinessRuleException("Chỉ REROUTE/CORRECT có thẩm quyền được chọn reviewer mới.");
        var after=new LinkedHashMap<String,Object>();
        if(body.action().equals("LOCK")){
            window(before);KPIReviewRules.transition((String)before.get("status"),"LOCK");var result=verified(before);
            if(!same(decimal(before,"final_kpi_score"),result.finalScore()) || !Objects.equals(before.get("rating"),result.rating()))throw new ConflictException("Điểm không khớp nguồn trước Lock.");
            if(downstream(before))throw new ConflictException("Có dependency Bonus/Payroll chưa tích hợp; không đổi nguồn đóng băng.");
            s.sql.update("update performance_review_versions set status='LOCKED',locked_by_id=?,locked_at=clock_timestamp() where id=?",a.accountId(),id);
            var header=s.one("select * from performance_reviews where id=? for update",before.get("review_id"));if(!Objects.equals(header.get("current_version_no"),before.get("version_no")))s.sql.update("update performance_reviews set current_version_no=? where id=?",before.get("version_no"),before.get("review_id"));
        }else if(body.action().equals("CANCEL")){
            if(!cancellable(before))throw new ConflictException("Không hủy bản đã LOCKED, bản lịch sử hoặc luồng không đủ điều kiện.");
            s.sql.update("update performance_review_versions set status='CANCELLED',cancellation_reason=? where id=?",body.reason().strip(),id);
        }else{
            if(body.action().equals("CORRECT"))correctionWindow(before);
            else if(!"DRAFT".equals(before.get("status")) || postLockCorrection(before))window(before);
            else if(!Set.of("OPEN","EVALUATING").contains(cycle(s.number(before,"cycle_id")).get("status")))throw new ConflictException("Kỳ không còn cho chuẩn bị routing.");
            if(downstream(before))throw new ConflictException("Correction có dependency Bonus/Payroll chưa tích hợp; cần phối hợp nguồn điều chỉnh.");
            boolean reroute=body.action().equals("REROUTE");
            if(reroute && (!Set.of("DRAFT","UNDER_MANAGER_REVIEW","RETURNED_FOR_REVISION").contains(before.get("status")) || body.reviewerId()==null))throw new ConflictException("Reroute cần reviewer mới và đúng bước chưa duyệt.");
            if(!reroute && !Set.of("LOCKED","RETURNED_FOR_REVISION","CANCELLED","APPROVED").contains(before.get("status")))throw new ConflictException("Chưa có bản kết thúc bước để tạo correction.");
            
            long next=successor(before,body.reviewerId()!=null?body.reviewerId():nullableLong(before,"reviewer_id"),body,a,actor,reroute);after.put("newVersionId",next);
            if(reroute && Set.of("DRAFT","UNDER_MANAGER_REVIEW").contains(before.get("status")))s.sql.update("update performance_review_versions set status='CANCELLED',cancellation_reason=? where id=?",body.reason().strip(),id);
        }
        after.put("review",version(id,false));after.put("request",body);after.put("grant",authority(a,permission,s.number(before,"employee_id"),writeDates(before)));after.put("additionalGrant",authority(a,extra(body.action()),s.number(before,"employee_id"),writeDates(before)));
        after.put("sources",s.rows("select * from performance_review_results where review_version_id=? order by assignment_id",id));
        s.audit("PerformanceReview",id,body.action(),before,after,body.reason(),actor);s.live(actor);
    }
    private long successor(Map<String,Object> before,Long reviewer,Action body,Access a,Authentication actor,boolean forceReroute){
        if(reviewer==null)throw new ConflictException("Chưa xác định reviewer mới đủ điều kiện.");var source=eligible(before,false);
        Long original=source.stream().map(r->nullableLong(r,"reviewer_id")).filter(Objects::nonNull).findFirst().orElse(nullableLong(before,"original_reviewer_id"));
        boolean reroute=forceReroute || source.stream().anyMatch(r->!Objects.equals(r.get("reviewer_id"),reviewer));
        if(reroute){authority(a,"kpi.assign",s.number(before,"employee_id"),writeDates(before));authority(a,"kpi.reroute_review",s.number(before,"employee_id"),writeDates(before));}
        var target=s.one("select a.*,e.status as employee_status from user_accounts a join employees e on e.id=a.employee_id where a.id=? for share of a",reviewer);
        if(!"ACTIVE".equals(target.get("status")) || !"ACTIVE".equals(target.get("employee_status")) || Objects.equals(target.get("employee_id"),before.get("employee_id")))throw new ConflictException("Reviewer mới không khả dụng hoặc không độc lập.");
        authority(s.authorization.access((String)target.get("username")),"kpi.review",s.number(before,"employee_id"),writeDates(before));
        long id=s.sql.queryForObject("insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,reroute_reason,created_by_id,revision_reason) values(?,?,?,?,?,?,?,?,?,?,?,?,?) returning id",Long.class,before.get("review_id"),((Number)before.get("version_no")).intValue()+1,before.get("employee_id"),before.get("cycle_id"),before.get("scoring_policy_id"),before.get("rating_policy_id"),LocalDate.parse((String)before.get("cycle_start")),LocalDate.parse((String)before.get("cycle_end")),original,reviewer,reroute?body.reason().strip():null,a.accountId(),body.reason().strip());
        var v=version(id,true);if(reroute){var rerouteBody=new Action(body.version(),"REROUTE",body.reason(),body.idempotencyKey()+":route:"+id,reviewer);if(rerouteBody.idempotencyKey().length()>255)rerouteBody=new Action(body.version(),"REROUTE",body.reason(),UUID.randomUUID().toString(),reviewer);long route=decision(v,rerouteBody,a,"kpi.assign");s.sql.update("update performance_review_versions set reroute_decision_id=? where id=?",route,id);}
        var current=s.one("select v.status from performance_reviews h join performance_review_versions v on v.review_id=h.id and v.version_no=h.current_version_no where h.id=?",before.get("review_id"));
        if(!"LOCKED".equals(current.get("status")))s.sql.update("update performance_reviews set current_version_no=? where id=?",v.get("version_no"),before.get("review_id"));
        s.audit("PerformanceReview",id,"CREATE_VERSION",null,creationSnapshot(id),body.reason(),actor);return id;
    }
    @Transactional public void action(long id,Action body,Authentication actor){
        if(Set.of("LOCK","CORRECT","REROUTE","CANCEL").contains(body.action())){advanced(id,body,actor);return;}
        if(body.reviewerId()!=null)throw new BusinessRuleException("reviewerId chỉ dùng cho action reroute có thẩm quyền.");
        if(!Set.of("START","SUBMIT","APPROVE","RETURN_FOR_REVISION").contains(body.action()))throw new ConflictException("Action nâng cao chưa có mapping được duyệt hoặc không thuộc bước hiện hành.");
        if(body.action().equals("RETURN_FOR_REVISION") && text(body.reason())==null)throw new BusinessRuleException("Trả lại Review bắt buộc Reason.");
        boolean approval=Set.of("APPROVE","RETURN_FOR_REVISION").contains(body.action());String permission=approval?"kpi.approve":"kpi.review";access(actor,permission);var initial=version(id,false);var a=lock(actor,permission,initial);var before=version(id,true);if(!approval)reviewer(a,before);
        if(replay(id,body.idempotencyKey(),body,a.accountId()))return;
        var duplicate=s.rows("select action,actor_id,authorization_snapshot::text as snapshot from performance_review_decisions where idempotency_key=?",body.idempotencyKey());
        if(!duplicate.isEmpty()){var d=duplicate.getFirst();var snapshot=exactJson((String)d.get("snapshot"));if(!Objects.equals(d.get("actor_id"),a.accountId()) || !Objects.equals(d.get("action"),body.action()) || snapshot.get("reviewVersionId").asLong()!=id || !requestMatches(snapshot.get("request"),exactJson(s.json.writeValueAsString(body))))throw new ConflictException("Idempotency key đã dùng cho quyết định khác.");return;}
        expected(before,body.version());KPIReviewRules.transition((String)before.get("status"),body.action());window(before);if(!body.action().equals("RETURN_FOR_REVISION")){var rows=eligible(before,true);reviewerLive(before,rows);}
        if(body.action().equals("START")){s.sql.update("update performance_review_versions set status='UNDER_MANAGER_REVIEW' where id=?",id);}
        else {
            if(text((String)before.get("reviewer_comment"))==null)throw new ConflictException("Cần ít nhất một nhận xét định tính của reviewer trước khi gửi duyệt.");
            if(!body.action().equals("RETURN_FOR_REVISION")){var calculated=verified(before);if(!same(decimal(before,"final_kpi_score"),calculated.finalScore()) || !Objects.equals(before.get("rating"),calculated.rating()))throw new ConflictException("Điểm snapshot không còn khớp nguồn xác minh.");}
            long decision=decision(before,body,a,permission);
            switch(body.action()){
                case "SUBMIT" -> s.sql.update("update performance_review_versions set status='PENDING_APPROVAL',submit_decision_id=? where id=?",decision,id);
                case "APPROVE" -> s.sql.update("update performance_review_versions set status='APPROVED',approval_decision_id=? where id=?",decision,id);
                case "RETURN_FOR_REVISION" -> s.sql.update("update performance_review_versions set status='RETURNED_FOR_REVISION',return_decision_id=? where id=?",decision,id);
                default -> throw new IllegalStateException();
            }
        }
        var after=new LinkedHashMap<String,Object>();after.put("review",version(id,false));after.put("request",body);if(Set.of("START","SUBMIT").contains(body.action()))after.put("sourceAssignments",active(s.number(before,"employee_id"),s.number(before,"cycle_id")));after.put("grant",authority(a,permission,s.number(before,"employee_id"),writeDates(before)));s.audit("PerformanceReview",id,body.action(),before,after,body.reason(),actor);writeAccess(actor,permission,version(id,false));s.live(actor);
    }
}
