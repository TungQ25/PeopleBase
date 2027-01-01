package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.performance.dto.KPIBonusRequests.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** C&B/HR native V10 workflow. Publication never captures or posts Payroll earnings. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class KPIBonusService {
    private final KPIBonusSupport b;
    private final ObjectProvider<KPIBonusReviewGateway> reviewGateway;
    private final ObjectProvider<KPIBonusPayoutGateway> payoutGateway;
    private static final String ENTITY="KPIBonusProposal",ISSUE_PREFIX="M08_UI30_POLICY:";
    private KPIAssignmentSupport s(){return b.s;}
    private Map<String,Object> review(long id,boolean lock){return s().one("select * from performance_review_versions where id=?"+(lock?" for update":""),id);}
    private Map<String,Object> proposal(long id,boolean lock){return s().one("select * from kpi_bonus_proposals where id=?"+(lock?" for update":""),id);}
    private List<LocalDate> reviewDates(Map<String,Object> review){
        var dates=new TreeSet<LocalDate>();
        for(var r:s().rows("select after_data::text as snapshot from audit_logs where entity_type='PerformanceReview' and entity_id=? and action in ('CREATE','CREATE_VERSION','START','SUBMIT') order by id",review.get("id"))){
            var node=b.exact((String)r.get("snapshot")).get("sourceAssignments");if(node==null || !node.isArray())continue;
            for(var source:node){if(!source.hasNonNull("employee_id") || !source.hasNonNull("cycle_id") || !source.hasNonNull("effective_date") || source.get("employee_id").asLong()!=s().number(review,"employee_id") || source.get("cycle_id").asLong()!=s().number(review,"cycle_id"))return List.of();dates.add(LocalDate.parse(source.get("effective_date").asText()));}
        }
        if(!dates.isEmpty())dates.add(LocalDate.parse((String)review.get("cycle_end")));return List.copyOf(dates);
    }
    private List<LocalDate> dates(Map<String,Object> proposal){
        var dates=new TreeSet<LocalDate>();
        for(var r:s().rows("select after_data::text as snapshot from audit_logs where entity_type=? and entity_id=? and jsonb_typeof(after_data->'scopeDates')='array' order by id",ENTITY,proposal.get("id"))){
            var node=b.exact((String)r.get("snapshot"));if(node.path("employeeId").asLong()!=s().number(proposal,"employee_id") || node.path("cycleId").asLong()!=s().number(proposal,"cycle_id"))return List.of();
            for(var date:node.get("scopeDates"))dates.add(LocalDate.parse(date.asText()));
        }return List.copyOf(dates);
    }
    private boolean readable(Access a,Map<String,Object> row,boolean isReview){
        if(Objects.equals(a.employeeId(),row.get("employee_id")))return false;
        var dates=isReview?reviewDates(row):dates(row);
        if(dates.isEmpty()){
            if(!a.hasOrganization(KPIBonusSupport.VIEW) || !a.hasOrganization("kpi.view_protected"))return false;
            dates=List.of(LocalDate.parse((String)row.get("cycle_end")));
        }
        try{b.authority(a,KPIBonusSupport.VIEW,s().number(row,"employee_id"),dates,false);return true;}catch(org.springframework.security.access.AccessDeniedException denied){return false;}
    }
    List<LocalDate> reportScopeDates(Map<String,Object> proposal){return dates(proposal);}
    boolean inboxEligible(Access actor,Map<String,Object> proposal){
        return readable(actor,proposal,false) && actions(actor,proposal).contains("REQUEST_REVISION");
    }
    boolean reportMoneyReadable(Access actor,Map<String,Object> proposal){return readable(actor,proposal,false);}
    private KPIBonusReviewGateway.Context context(Map<String,Object> v){
        var source=new LinkedHashMap<String,Object>();source.put("format","M08_BONUS_REVIEW_CONTEXT_V1");source.put("review",v);
        source.put("results",s().rows("select * from performance_review_results where review_version_id=? order by assignment_id",v.get("id")));
        source.put("evidence",s().rows("select * from performance_review_evidence where review_version_id=? order by evidence_id",v.get("id")));
        source.put("decisions",s().rows("select * from performance_review_decisions where review_version_id=? order by id",v.get("id")));source.put("scopeDates",reviewDates(v));
        return new KPIBonusReviewGateway.Context(s().number(v,"employee_id"),s().number(v,"cycle_id"),s().number(v,"review_id"),s().number(v,"id"),((Number)v.get("version_no")).intValue(),s().number(v,"scoring_policy_id"),s().number(v,"rating_policy_id"),b.decimal(v,"final_kpi_score"),(String)v.get("rating"),LocalDate.parse((String)v.get("cycle_start")),LocalDate.parse((String)v.get("cycle_end")),b.hash(source));
    }
    private String version(long id){
        var row=proposal(id,false);var out=new LinkedHashMap<String,Object>();out.put("proposal",row);
        out.put("award",s().one("select * from kpi_bonus_awards where id=?",row.get("award_id")));
        out.put("workingVersion",s().sql.queryForObject("select max(version_no) from kpi_bonus_proposals where award_id=?",Integer.class,row.get("award_id")));
        out.put("decisions",s().rows("select * from kpi_bonus_decisions where proposal_id=? order by id",id));
        out.put("currentReview",s().one("select current_version_no from performance_reviews where id=(select review_id from performance_review_versions where id=?)",row.get("review_version_id")));
        out.put("cursor",s().sql.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type=? and entity_id=?",Long.class,ENTITY,id));return b.hash(out);
    }
    private boolean latest(Map<String,Object> row){return Objects.equals(row.get("version_no"),s().sql.queryForObject("select max(version_no) from kpi_bonus_proposals where award_id=?",Integer.class,row.get("award_id")));}
    private boolean providers(){return reviewGateway.getIfUnique()!=null && payoutGateway.getIfUnique()!=null;}
    private Map<String,Object> visibleProposal(Map<String,Object> p){
        var out=new LinkedHashMap<String,Object>();for(String key:List.of("id","award_id","version_no","previous_version_no","employee_id","employee_name","employee_code","cycle_id","review_version_id","rating_policy_id","rating","final_kpi_score","cycle_end","bonus_policy_id","tier_id","currency","calculated_amount","proposed_amount","approved_amount","payout_period_code","adjustment_reason","status","revision_reason","created_by_id","created_at","submit_decision_id","approval_decision_id","response_decision_id"))if(p.containsKey(key))out.put(key,p.get(key));return out;
    }
    public Object capabilities(Authentication actor){var a=b.access(actor,KPIBonusSupport.VIEW);return Map.of("canViewPolicies",a.hasOrganization(KPIBonusSupport.VIEW),"canManagePolicies",a.hasOrganization(KPIBonusSupport.POLICY),"reviewProofAvailable",reviewGateway.getIfUnique()!=null,"payoutProofAvailable",payoutGateway.getIfUnique()!=null);}
    public Object cycles(Authentication actor){
        var a=b.access(actor,KPIBonusSupport.VIEW);var ids=new TreeSet<Long>();
        for(var v:s().rows("select v.* from performance_reviews h join performance_review_versions v on v.review_id=h.id and v.version_no=h.current_version_no where v.locked"))if(readable(a,v,true))ids.add(s().number(v,"cycle_id"));
        for(var p:s().rows("select * from kpi_bonus_proposals"))if(readable(a,p,false))ids.add(s().number(p,"cycle_id"));
        return s().rows("select id,code,start_date,end_date,status from performance_cycles order by start_date desc").stream().filter(c->ids.contains(s().number(c,"id"))).toList();
    }
    private void page(int page,int size){if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ.");}
    public Object reviews(long cycle,int page,int size,Authentication actor){
        var a=b.access(actor,KPIBonusSupport.VIEW);page(page,size);var rows=s().rows("select v.*,concat(e.first_name,' ',e.last_name) as employee_name,e.employee_code from performance_reviews h join performance_review_versions v on v.review_id=h.id and v.version_no=h.current_version_no join employees e on e.id=v.employee_id where v.cycle_id=? and v.locked order by v.employee_id",cycle).stream().filter(v->readable(a,v,true)).toList();
        return Map.of("items",rows.stream().skip((long)page*size).limit(size).map(v->{var out=new LinkedHashMap<String,Object>();for(String key:List.of("id","employee_id","employee_name","employee_code","cycle_id","version_no","rating","final_kpi_score","cycle_end"))out.put(key,v.get(key));
            boolean create=false;try{b.independent(a,s().number(v,"employee_id"),null,false);b.authority(a,KPIBonusSupport.CREATE,s().number(v,"employee_id"),reviewDates(v),true);create=providers() && !Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_awards where employee_id=? and cycle_id=?)",Boolean.class,v.get("employee_id"),v.get("cycle_id")));}catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}out.put("canPrepare",create);return out;}).toList(),"total",rows.size(),"page",page,"size",size);
    }
    public Object list(Long cycle,String status,int page,int size,Authentication actor){
        var a=b.access(actor,KPIBonusSupport.VIEW);page(page,size);if(!status.isEmpty() && !Set.of("DRAFT","PENDING_APPROVAL","NEEDS_REVISION","APPROVED","REJECTED","CANCELLED").contains(status))throw new BusinessRuleException("Trạng thái không hợp lệ.");
        var rows=s().rows("select p.*,concat(e.first_name,' ',e.last_name) as employee_name,e.employee_code from kpi_bonus_proposals p join employees e on e.id=p.employee_id where (?::bigint is null or p.cycle_id=?) and not exists(select 1 from kpi_bonus_proposals n where n.award_id=p.award_id and n.version_no>p.version_no) order by p.id desc",cycle,cycle).stream().filter(p->readable(a,p,false) && (status.isEmpty() || status.equals(p.get("status")))).toList();
        return Map.of("items",rows.stream().skip((long)page*size).limit(size).map(this::visibleProposal).toList(),"total",rows.size(),"page",page,"size",size);
    }
    public Object detail(long id,Authentication actor){
        var a=b.access(actor,KPIBonusSupport.VIEW);var p=proposal(id,false);if(!readable(a,p,false))throw new ResourceNotFoundException("Không tìm thấy đề xuất được phép xem.");var out=new LinkedHashMap<>(visibleProposal(p));out.put("version",version(id));
        out.putAll(s().one("select employee_code,concat(first_name,' ',last_name) as employee_name from employees where id=?",p.get("employee_id")));
        out.put("decisions",s().rows("select action,actor_id,actor_employee_id,decided_at,reason from kpi_bonus_decisions where proposal_id=? order by id",id));
        out.put("history",s().rows("select * from kpi_bonus_proposals where award_id=? order by version_no",p.get("award_id")).stream().filter(row->readable(a,row,false)).map(row->{var result=new LinkedHashMap<String,Object>();for(String key:List.of("id","version_no","status","review_version_id","bonus_policy_id","tier_id","calculated_amount","proposed_amount","approved_amount","currency","payout_period_code"))result.put(key,row.get(key));return result;}).toList());
        out.put("policy",s().one("select id,code,revision_no,base_bonus_amount,currency from kpi_bonus_policies where id=?",p.get("bonus_policy_id")));
        out.put("tier",s().one("select id,rating,score_span::text as score_span,coefficient from kpi_bonus_tiers where id=?",p.get("tier_id")));
        out.put("actions",actions(a,p));return out;
    }
    private List<String> actions(Access a,Map<String,Object> p){
        if(!latest(p) || dates(p).isEmpty())return List.of();var out=new ArrayList<String>();
        for(String action:List.of("EDIT","SUBMIT","CANCEL","REVISE","APPROVE","REQUEST_REVISION","REJECT"))try{
            String permission=Set.of("APPROVE","REQUEST_REVISION","REJECT").contains(action)?KPIBonusSupport.APPROVE:KPIBonusSupport.CREATE;
            b.independent(a,s().number(p,"employee_id"),proposerEmployee(p),permission.equals(KPIBonusSupport.APPROVE));b.authority(a,permission,s().number(p,"employee_id"),dates(p),true);
            if(Set.of("EDIT","SUBMIT","CANCEL").contains(action) && !Objects.equals(p.get("created_by_id"),a.accountId()))continue;
            if(action.equals("EDIT")){if("DRAFT".equals(p.get("status")) && providers())out.add(action);continue;}
            KPIBonusRules.transition((String)p.get("status"),action);
            if(Set.of("SUBMIT","APPROVE","REVISE").contains(action) && !providers())continue;
            if(action.equals("CANCEL") && !Boolean.TRUE.equals(s().sql.queryForObject("select allow_draft_cancellation from kpi_bonus_policies where id=?",Boolean.class,p.get("bonus_policy_id"))))continue;
            if(hasApprovedOrClaim(p))continue;out.add(action);
        }catch(org.springframework.security.access.AccessDeniedException|ConflictException ignored){}return out;
    }
    private Long proposerEmployee(Map<String,Object> p){return s().sql.queryForObject("select employee_id from user_accounts where id=?",Long.class,p.get("created_by_id"));}
    private boolean hasApprovedOrClaim(Map<String,Object> p){return Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_awards where id=? and current_approved_version_no is not null) or exists(select 1 from payroll_earning_claims where bonus_award_id=?)",Boolean.class,p.get("award_id"),p.get("award_id")));}
    private Access locked(Authentication actor,String permission,Map<String,Object> source){
        var a=s().lock(actor,s().number(source,"employee_id"),s().number(source,"cycle_id"));if(!a.withoutSelfGrants().has(permission))throw AuthorizationService.denied();return a;
    }
    private void currentLocked(Map<String,Object> v){
        if(!"LOCKED".equals(v.get("status")) || !Boolean.TRUE.equals(v.get("locked")) || !Objects.equals(v.get("version_no"),s().sql.queryForObject("select current_version_no from performance_reviews where id=?",Integer.class,v.get("review_id"))))throw new ConflictException("Chỉ dùng đúng Review hiện đang khóa và đã công bố.");
        var subject=s().one("select e.status,e.termination_date,et.code as employee_type from employees e join employee_types et on et.id=e.employee_type_id where e.id=?",v.get("employee_id"));
        if(!"REGULAR".equals(subject.get("employee_type")) || "RESIGNED".equals(subject.get("status")))throw new ConflictException("Không đủ điều kiện thưởng trong HRM; sau nghỉ việc bàn giao theo quy trình riêng.");
        if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from employee_assignments where employee_id=? and management_level='CEO' and (effective_period @> ?::date or effective_period @> ?::date))",Boolean.class,v.get("employee_id"),LocalDate.parse((String)v.get("cycle_end")),LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")))))throw new ConflictException("CEO không thuộc KPI Bonus V1.");
    }
    private record Quote(Map<String,Object> review,Map<String,Object> policy,Map<String,Object> tier,KPIBonusReviewGateway.Proof reviewProof,KPIBonusPayoutGateway.Proof payout,List<LocalDate> dates,BigDecimal calculated,String sourceVersion,List<String> blockers) {}
    private boolean stamp(String lineage,String digest){return lineage!=null && !lineage.isBlank() && digest!=null && digest.matches("[0-9a-f]{64}");}
    private Quote quote(Map<String,Object> v,String period,Access a,String permission,boolean display,Authentication actor){
        currentLocked(v);var sourceDates=reviewDates(v);b.independent(a,s().number(v,"employee_id"),null,false);b.authority(a,permission,s().number(v,"employee_id"),sourceDates,true);if(display)b.authority(a,KPIBonusSupport.VIEW,s().number(v,"employee_id"),sourceDates,false);
        var policies=s().rows("select * from kpi_bonus_policies where rating_policy_id=? and effective_period @> ?::date order by id",v.get("rating_policy_id"),LocalDate.parse((String)v.get("cycle_end")));
        if(policies.size()!=1){issue(v,a,policies.isEmpty()?"MISSING_BONUS_POLICY":"AMBIGUOUS_BONUS_POLICY",actor);return new Quote(v,null,null,null,null,sourceDates,null,null,List.of(policies.isEmpty()?"MISSING_BONUS_POLICY":"AMBIGUOUS_BONUS_POLICY"));}
        var p=policies.getFirst();var tiers=s().rows("select id,policy_id,rating,score_span::text as score_span,coefficient from kpi_bonus_tiers where policy_id=? and rating=? and score_span @> ?::numeric",p.get("id"),v.get("rating"),b.decimal(v,"final_kpi_score"));
        if(tiers.size()!=1){issue(v,a,"MISSING_OR_AMBIGUOUS_BONUS_TIER",actor);return new Quote(v,p,null,null,null,sourceDates,null,null,List.of("MISSING_OR_AMBIGUOUS_BONUS_TIER"));}
        var t=tiers.getFirst();KPIBonusRules.tier((String)t.get("rating"),(String)t.get("score_span"),b.decimal(t,"coefficient"));
        if(Instant.parse((String)p.get("approved_at")).isAfter(s().sql.queryForObject("select clock_timestamp()",Timestamp.class).toInstant()))throw new ConflictException("Policy chưa có ký duyệt hợp lệ trước khi lập đề xuất.");
        var rg=reviewGateway.getIfUnique();var pg=payoutGateway.getIfUnique();if(rg==null || pg==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Bonus source proof provider unavailable");
        var context=context(v);var proof=rg.verify(context);
        if(proof==null || proof.reviewVersionId()!=context.reviewVersionId() || !context.sourceDigest().equals(proof.sourceDigest()) || !stamp(proof.lineageVersion(),proof.digest()))throw new ConflictException("Proof không cùng exact Review hoặc thiếu lineage bất biến.");
        var payoutContext=new KPIBonusPayoutGateway.Context(context.employeeId(),context.cycleId(),context.reviewVersionId(),period);var payout=pg.lockAndVerify(payoutContext);
        if(payout==null || !payoutContext.equals(payout.context()) || payout.period()==null || payout.period().id()<=0 || !period.equals(payout.period().code()) || !stamp(payout.lineageVersion(),payout.digest()) || payout.scopeDates()==null || payout.scopeDates().isEmpty() || payout.period().start()==null || payout.period().end()==null || payout.period().payoutTarget()==null || payout.period().start().getDayOfMonth()!=1 || !YearMonth.from(payout.period().start()).atEndOfMonth().equals(payout.period().end()))throw new ConflictException("Thiếu proof eligibility/phiên bản kỳ chi trả chính xác.");
        KPIBonusRules.payout(payout.period().status(),payout.firstInputLockedAt(),payout.historyUnknown());
        var nativePeriod=s().one("select id,code,start_date,end_date,payout_target_date,status,first_input_locked_at,input_lock_history_unknown from payroll_periods where id=? for share",payout.period().id());
        if(!period.equals(nativePeriod.get("code")) || !payout.period().start().toString().equals(nativePeriod.get("start_date")) || !payout.period().end().toString().equals(nativePeriod.get("end_date")) || !payout.period().payoutTarget().toString().equals(nativePeriod.get("payout_target_date")) || !payout.period().status().equals(nativePeriod.get("status")) || !Objects.equals(payout.firstInputLockedAt(),nativePeriod.get("first_input_locked_at")==null?null:Instant.parse((String)nativePeriod.get("first_input_locked_at"))) || !Objects.equals(payout.historyUnknown(),nativePeriod.get("input_lock_history_unknown")))throw new ConflictException("Proof không khớp kỳ chi trả canonical dưới khóa.");
        if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from employees where id=? and termination_date<?) or exists(select 1 from resignation_requests r join workflow_requests h on h.id=r.request_id where r.target_employee_id=? and h.status in ('APPROVED','COMPLETED') and r.approved_last_working_date<?)",Boolean.class,v.get("employee_id"),payout.period().payoutTarget(),v.get("employee_id"),payout.period().payoutTarget())))throw new ConflictException("Thưởng sau ngày làm việc cuối bàn giao ngoài HRM; không tự nhập Payroll.");
        if(!payout.eligible() || payout.claimed() || payout.frozenDependency())throw new ConflictException("Không đủ điều kiện kỳ chi trả hoặc có dependency đã đóng băng; không tự tạo ngoại lệ.");
        var allDates=new TreeSet<>(sourceDates);for(var date:payout.scopeDates()){if(date==null || date.isBefore(payout.period().start()) || date.isAfter(payout.period().end()))throw new ConflictException("Proof phạm vi không thuộc kỳ chi trả.");allDates.add(date);}allDates.add(payout.period().payoutTarget());
        b.authority(a,permission,context.employeeId(),List.copyOf(allDates),true);if(display)b.authority(a,KPIBonusSupport.VIEW,context.employeeId(),List.copyOf(allDates),false);
        BigDecimal amount=KPIBonusRules.calculated(b.decimal(p,"base_bonus_amount"),(String)p.get("currency"),context.finalScore(),context.rating(),b.decimal(t,"coefficient"));
        var exact=new LinkedHashMap<String,Object>();exact.put("review",context);exact.put("reviewProof",proof);exact.put("policy",p);exact.put("tier",t);exact.put("payout",payout);
        resolveIssues(v,a,actor);return new Quote(v,p,t,proof,payout,List.copyOf(allDates),amount,b.hash(exact),List.of());
    }
    private void issue(Map<String,Object> v,Access a,String code,Authentication actor){
        if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from performance_issues where review_version_id=? and code='BONUS_POLICY_CONFLICT' and detail=? and resolved_at is null)",Boolean.class,v.get("id"),ISSUE_PREFIX+code)))return;
        long id=s().sql.queryForObject("insert into performance_issues(cycle_id,employee_id,review_version_id,code,blocking,detail,created_by_id) values(?,?,?,'BONUS_POLICY_CONFLICT',true,?,?) returning id",Long.class,v.get("cycle_id"),v.get("employee_id"),v.get("id"),ISSUE_PREFIX+code,a.accountId());
        s().audit("KPIBonusIssue",id,"CREATE",null,Map.of("reviewVersionId",v.get("id"),"code",code),"Kiểm tra policy đề xuất thưởng",actor);
    }
    private void resolveIssues(Map<String,Object> v,Access a,Authentication actor){
        for(var r:s().rows("select i.* from performance_issues i where i.review_version_id=? and i.code='BONUS_POLICY_CONFLICT' and i.detail like ? and i.resolved_at is null and exists(select 1 from audit_logs x where x.entity_type='KPIBonusIssue' and x.entity_id=i.id and x.action='CREATE') for update",v.get("id"),ISSUE_PREFIX+"%")){
            s().sql.update("update performance_issues set resolved_by_id=?,resolved_at=clock_timestamp(),resolution_reason='M08 policy and proof revalidated' where id=?",a.accountId(),r.get("id"));s().audit("KPIBonusIssue",s().number(r,"id"),"RESOLVE",r,Map.of("reviewVersionId",v.get("id")),"Policy và proof đã được xác minh lại",actor);
        }
    }
    public Object periods(long reviewId,Authentication actor){
        var a=b.access(actor,KPIBonusSupport.VIEW);var v=review(reviewId,false);if(!readable(a,v,true))throw new ResourceNotFoundException("Không tìm thấy Review được phép xem.");
        var provider=payoutGateway.getIfUnique();if(provider==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Payout proof provider unavailable");return provider.periods(s().number(v,"employee_id"),s().number(v,"cycle_id"),reviewId);
    }
    @Transactional public Object preview(Preview request,Authentication actor){
        b.reservePublication();b.access(actor,KPIBonusSupport.CREATE);var v=review(request.reviewVersionId(),false);var a=locked(actor,KPIBonusSupport.CREATE,v);v=review(request.reviewVersionId(),true);var quote=quote(v,request.payoutPeriodCode(),a,KPIBonusSupport.CREATE,true,actor);
        var out=new LinkedHashMap<String,Object>();out.put("ready",quote.blockers().isEmpty());out.put("blockers",quote.blockers());out.put("sourceVersion",quote.sourceVersion());out.put("reviewVersionId",v.get("id"));out.put("calculatedAmount",quote.calculated()==null?null:quote.calculated().toPlainString());out.put("currency",quote.policy()==null?null:quote.policy().get("currency"));out.put("bonusPolicyId",quote.policy()==null?null:quote.policy().get("id"));out.put("policyRevision",quote.policy()==null?null:quote.policy().get("revision_no"));out.put("tierId",quote.tier()==null?null:quote.tier().get("id"));out.put("payoutPeriodCode",request.payoutPeriodCode());s().live(actor);return out;
    }
    private void chosen(Quote q,Proposal request){
        if(!q.blockers().isEmpty())throw new ConflictException("Thiếu hoặc xung đột policy/tier thưởng; cần kiểm tra nguồn.");
        b.expected(q.sourceVersion(),request.sourceVersion());if(s().number(q.policy(),"id")!=request.bonusPolicyId() || s().number(q.tier(),"id")!=request.tierId())throw new ConflictException("Không cùng exact policy/tier đã xác minh.");
        KPIBonusRules.proposed(q.calculated(),request.proposedAmount(),request.adjustmentReason());
    }
    private Object source(Quote q){return Map.of("review",context(q.review()),"policy",q.policy(),"tier",q.tier(),"reviewProof",q.reviewProof(),"payoutProof",q.payout());}
    private void audit(long id,String action,Map<String,Object> before,Object request,Quote quote,List<LocalDate> dates,Authentication actor){
        var p=proposal(id,false);var out=b.audited(Map.of("proposal",p,"verification",quote==null?Map.of():source(quote)),request);out.put("employeeId",p.get("employee_id"));out.put("cycleId",p.get("cycle_id"));out.put("scopeDates",dates);if(quote!=null)out.put("sourceVersion",quote.sourceVersion());
        String reason=request instanceof Proposal r?r.reason():((Action)request).reason();s().audit(ENTITY,id,action,before,out,reason,actor);s().live(actor);
    }
    private long insert(long award,int version,Quote q,Proposal request,Access a){
        var v=q.review();return s().sql.queryForObject("insert into kpi_bonus_proposals(award_id,version_no,employee_id,cycle_id,review_version_id,rating_policy_id,rating,final_kpi_score,cycle_end,bonus_policy_id,tier_id,currency,calculated_amount,proposed_amount,payout_period_code,eligibility_note,adjustment_reason,revision_reason,created_by_id,created_at,idempotency_key) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,clock_timestamp(),?) returning id",Long.class,award,version,v.get("employee_id"),v.get("cycle_id"),v.get("id"),v.get("rating_policy_id"),v.get("rating"),b.decimal(v,"final_kpi_score"),LocalDate.parse((String)v.get("cycle_end")),q.policy().get("id"),q.tier().get("id"),q.policy().get("currency"),q.calculated(),KPIBonusRules.money(request.proposedAmount()),request.payoutPeriodCode(),"M08 verified source "+q.sourceVersion(),text(request.adjustmentReason()),version==1?null:request.reason().strip(),a.accountId(),request.idempotencyKey());
    }
    private String text(String value){return value==null || value.isBlank()?null:value.strip();}
    @Transactional public void create(Proposal request,Authentication actor){
        b.reservePublication();b.access(actor,KPIBonusSupport.CREATE);var v=review(request.reviewVersionId(),false);var a=locked(actor,KPIBonusSupport.CREATE,v);v=review(request.reviewVersionId(),true);b.independent(a,s().number(v,"employee_id"),null,false);b.authority(a,KPIBonusSupport.CREATE,s().number(v,"employee_id"),reviewDates(v),true);
        if(b.replay(ENTITY,null,"CREATE",request.idempotencyKey(),request,a.accountId()))return;
        if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_awards where employee_id=? and cycle_id=?)",Boolean.class,v.get("employee_id"),v.get("cycle_id"))))throw new ConflictException("Award đã tồn tại; dùng đúng phiên bản làm việc. Correction sau duyệt chưa mở.");
        var q=quote(v,request.payoutPeriodCode(),a,KPIBonusSupport.CREATE,false,actor);chosen(q,request);
        long award=s().sql.queryForObject("insert into kpi_bonus_awards(employee_id,cycle_id) values(?,?) returning id",Long.class,v.get("employee_id"),v.get("cycle_id"));long id=insert(award,1,q,request,a);audit(id,"CREATE",null,request,q,q.dates(),actor);
    }
    private Access lockProposal(long id,String permission,Authentication actor){
        b.reservePublication();b.access(actor,permission);var initial=proposal(id,false);var a=locked(actor,permission,initial);s().sql.queryForList("select id from kpi_bonus_awards where id=? for update",initial.get("award_id"));
        var p=proposal(id,true);b.independent(a,s().number(p,"employee_id"),proposerEmployee(p),permission.equals(KPIBonusSupport.APPROVE));b.authority(a,permission,s().number(p,"employee_id"),dates(p),true);return a;
    }
    private void expected(Map<String,Object> p,String supplied){if(!latest(p))throw new ConflictException("Chỉ thao tác trên phiên bản đề xuất mới nhất.");b.expected(version(s().number(p,"id")),supplied);}
    private void mutableSource(Map<String,Object> p,Proposal request,Quote q){
        if(hasApprovedOrClaim(p))throw new ConflictException("Award đã duyệt hoặc có dependency Payroll; correction/reversal chưa mở.");
        if(s().number(p,"review_version_id")!=request.reviewVersionId() || s().number(p,"bonus_policy_id")!=request.bonusPolicyId() || s().number(p,"tier_id")!=request.tierId() || b.decimal(p,"calculated_amount").compareTo(q.calculated())!=0)throw new ConflictException("Không ghi đè nguồn hoặc số tính đã đóng băng của đề xuất.");
    }
    @Transactional public void change(long id,Proposal request,boolean revise,Authentication actor){
        var a=lockProposal(id,KPIBonusSupport.CREATE,actor);var p=proposal(id,true);String action=revise?"REVISE":"EDIT";
        if(b.replay(ENTITY,id,action,request.idempotencyKey(),request,a.accountId()))return;expected(p,request.version());
        if(revise)KPIBonusRules.transition((String)p.get("status"),"REVISE");else if(!"DRAFT".equals(p.get("status")) || !Objects.equals(p.get("created_by_id"),a.accountId()))throw new ConflictException("Chỉ người lập sửa bản nháp của mình; bản đã gửi cần revision mới.");
        var v=review(request.reviewVersionId(),true);var q=quote(v,request.payoutPeriodCode(),a,KPIBonusSupport.CREATE,false,actor);chosen(q,request);mutableSource(p,request,q);
        var dates=new TreeSet<>(dates(p));dates.addAll(q.dates());b.authority(a,KPIBonusSupport.CREATE,s().number(p,"employee_id"),List.copyOf(dates),true);
        if(revise){long next=insert(s().number(p,"award_id"),((Number)p.get("version_no")).intValue()+1,q,request,a);audit(next,"REVISE",p,request,q,List.copyOf(dates),actor);}
        else{s().sql.update("update kpi_bonus_proposals set proposed_amount=?,adjustment_reason=?,payout_period_code=?,eligibility_note=? where id=?",KPIBonusRules.money(request.proposedAmount()),text(request.adjustmentReason()),request.payoutPeriodCode(),"M08 verified source "+q.sourceVersion(),id);audit(id,"EDIT",p,request,q,List.copyOf(dates),actor);}
    }
    private long decision(Map<String,Object> p,Action request,Access a,String permission){
        var dates=dates(p);var grant=b.authority(a,permission,s().number(p,"employee_id"),dates,true);Long protectedId=null;
        var checks=dates.stream().map(d->s().authorization.employeeAccess(a.withoutSelfGrants(),s().number(p,"employee_id"),d)).toList();
        var snapshot=new LinkedHashMap<String,Object>();snapshot.put("proposalId",p.get("id"));snapshot.put("request",request);snapshot.put("grant",grant);snapshot.put("scopeDates",dates);snapshot.put("sourceVersion",request.version());
        snapshot.put("terms",visibleProposal(p));
        if(checks.stream().anyMatch(AuthorizationService.EmployeeAccess::protectedTarget)){protectedId=s().sql.queryForObject("select id from permissions where code='kpi.update_protected' and active",Long.class);snapshot.put("protectedGrant",b.grants.proof(a.withoutSelfGrants(),"kpi.update_protected",checks));}
        return s().sql.queryForObject("insert into kpi_bonus_decisions(proposal_id,employee_id,proposer_id,action,actor_id,actor_employee_id,permission_id,protected_permission_id,authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot,decided_at,reason,idempotency_key) values(?,?,?,?,?,?,(select id from permissions where code=? and active),?,?,?,?,?,?,?,?::jsonb,clock_timestamp(),?,?) returning id",Long.class,p.get("id"),p.get("employee_id"),p.get("created_by_id"),request.action(),a.accountId(),a.employeeId(),permission,protectedId,grant.source(),grant.scope(),grant.grantId(),grant.roleId(),grant.assignmentId(),grant.level(),s().json.writeValueAsString(snapshot),request.reason().strip(),request.idempotencyKey());
    }
    @Transactional public void action(long id,Action request,Authentication actor){
        if(!Set.of("SUBMIT","CANCEL","APPROVE","REQUEST_REVISION","REJECT").contains(request.action()))throw new BusinessRuleException("Thao tác chưa được mở; dùng endpoint revision cho bản cần chỉnh sửa.");
        boolean approval=Set.of("APPROVE","REQUEST_REVISION","REJECT").contains(request.action());String permission=approval?KPIBonusSupport.APPROVE:KPIBonusSupport.CREATE;
        var a=lockProposal(id,permission,actor);var p=proposal(id,true);if(b.replay(ENTITY,id,request.action(),request.idempotencyKey(),request,a.accountId()))return;expected(p,request.version());KPIBonusRules.transition((String)p.get("status"),request.action());
        if(hasApprovedOrClaim(p))throw new ConflictException("Không thay nguồn đã duyệt/claim hoặc tự mở correction.");
        if(!approval && !Objects.equals(p.get("created_by_id"),a.accountId()))throw AuthorizationService.denied();
        Quote q=null;var scopeDates=dates(p);
        if(Set.of("SUBMIT","APPROVE").contains(request.action())){
            q=quote(review(s().number(p,"review_version_id"),true),(String)p.get("payout_period_code"),a,permission,false,actor);if(!q.blockers().isEmpty())throw new ConflictException("Policy/tier chưa đủ chứng cứ.");
            if(!Objects.equals(p.get("bonus_policy_id"),q.policy().get("id")) || !Objects.equals(p.get("tier_id"),q.tier().get("id")) || b.decimal(p,"calculated_amount").compareTo(q.calculated())!=0)throw new ConflictException("Nguồn đã đổi so với đề xuất đóng băng.");
            var source=s().rows("select after_data->>'sourceVersion' as version from audit_logs where entity_type=? and entity_id=? and after_data->>'sourceVersion' is not null order by id desc limit 1",ENTITY,id);
            if(source.isEmpty() || !q.sourceVersion().equals(source.getFirst().get("version")))throw new ConflictException("Proof kỳ chi trả hoặc Review đã đổi; cần C&B xác nhận bằng revision, không tự cập nhật nguồn.");
            KPIBonusRules.proposed(q.calculated(),b.decimal(p,"proposed_amount"),(String)p.get("adjustment_reason"));var union=new TreeSet<>(scopeDates);union.addAll(q.dates());scopeDates=List.copyOf(union);b.authority(a,permission,s().number(p,"employee_id"),scopeDates,true);
        }
        if(request.action().equals("CANCEL")){
            if(!Boolean.TRUE.equals(s().sql.queryForObject("select allow_draft_cancellation from kpi_bonus_policies where id=?",Boolean.class,p.get("bonus_policy_id"))))throw new ConflictException("Policy không cho hủy bản nháp.");s().sql.update("update kpi_bonus_proposals set status='CANCELLED' where id=?",id);
        }else{
            long d=decision(p,request,a,permission);
            switch(request.action()){
                case "SUBMIT" -> s().sql.update("update kpi_bonus_proposals set status='PENDING_APPROVAL',submit_decision_id=? where id=?",d,id);
                case "REQUEST_REVISION" -> s().sql.update("update kpi_bonus_proposals set status='NEEDS_REVISION',response_decision_id=? where id=?",d,id);
                case "REJECT" -> s().sql.update("update kpi_bonus_proposals set status='REJECTED',response_decision_id=? where id=?",d,id);
                case "APPROVE" -> {s().sql.update("update kpi_bonus_proposals set status='APPROVED',approved_amount=proposed_amount,approval_decision_id=? where id=?",d,id);s().sql.update("update kpi_bonus_awards set current_approved_version_no=? where id=?",p.get("version_no"),p.get("award_id"));}
                default -> throw new BusinessRuleException("Thao tác chưa được mở.");
            }
        }audit(id,request.action(),p,request,q,scopeDates,actor);
    }
}
