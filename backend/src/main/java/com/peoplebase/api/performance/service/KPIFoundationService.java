package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.performance.dto.KPIFoundationRequests.*;
import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.performance.enums.*;
import com.peoplebase.api.performance.repository.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class KPIFoundationService {
    private final AuthorizationService authorization;
    private final AccountService accounts;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final ObjectMapper json;
    private final PerformanceCycleRepository cycles;
    private final KPIDefinitionRepository definitions;
    private final KPICycleFinalization finalization;

    private AuthorizationService.Access access(Authentication actor,String permission) {
        var a=authorization.access(actor.getName());authorization.requireOrganization(a,permission);return a;
    }
    private AuthorizationService.Access lock(Authentication actor,String permission) {
        var initial=access(actor,permission);
        // Same ordering as IAM/Lifecycle. Global configuration writes are deliberately infrequent/serialized.
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update");
        em.clear();
        if(initial.employeeId()!=null)sql.queryForList("select id from employees where id=? for share",initial.employeeId());
        sql.queryForList("select id from user_accounts where id=? for share",initial.accountId());
        return live(actor,permission);
    }
    private AuthorizationService.Access live(Authentication actor,String permission) {
        em.clear();var a=access(actor,permission);
        if(!(actor.getDetails() instanceof TokenIdentity token) || !a.accountId().equals(token.accountId()))
            throw new UnauthorizedException("Phiên đăng nhập không hợp lệ.");
        try { if(!actor.getName().equals(accounts.sessionForToken(token).username()))throw AuthorizationService.denied(); }
        catch(org.springframework.security.core.userdetails.UsernameNotFoundException revoked) {
            throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
        }
        return a;
    }
    private List<Map<String,Object>> rows(String query,Object... args) {
        return sql.queryForList(query,args).stream().map(row->{
            Map<String,Object> result=new LinkedHashMap<>();row.forEach((k,v)->result.put(k,
                v instanceof java.sql.Timestamp t?t.toInstant().toString():v instanceof java.sql.Date d?d.toLocalDate().toString():
                k.equals("default_weight_pct") && v instanceof java.math.BigDecimal n?n.toPlainString():v));return result;
        }).toList();
    }
    private Map<String,Object> one(String query,Object... args) {
        var result=rows(query,args);if(result.isEmpty())throw new ResourceNotFoundException("Không tìm thấy cấu hình KPI.");return result.getFirst();
    }
    private String version(String type,long id,Map<String,Object> row) {
        var snapshot=new TreeMap<String,Object>(row);
        snapshot.put("auditCursor",sql.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type=? and entity_id=?",Long.class,type,id));
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(snapshot).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private Map<String,Object> cycle(long id,boolean forUpdate) {
        return one("select * from performance_cycles where id=?"+(forUpdate?" for update":""),id);
    }
    private void audit(String type,long id,String action,Map<String,Object> before,Map<String,Object> after,String reason,Authentication actor) {
        var a=authorization.access(actor.getName());
        sql.update("""
            insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,before_data,after_data,reason,occurred_at)
            values(?,?,?,?,?,cast(? as jsonb),cast(? as jsonb),?,current_timestamp at time zone 'UTC')
            """,type,id,action,a.accountId(),actor.getName(),before==null?null:json.writeValueAsString(before),json.writeValueAsString(after),reason.strip());
    }
    private void expected(String supplied,String actual) {
        if(supplied==null || !supplied.equals(actual))throw new ConflictException("Cấu hình đã thay đổi. Hãy tải lại trước khi tiếp tục.");
    }
    public Map<String,Object> cycleList(Integer year,Integer month,PerformanceCycleStatus status,String search,int page,int size,Authentication actor) {
        access(actor,"kpi.view");bounds(page,size);
        String where=" where (?::int is null or cycle_year=?) and (?::int is null or cycle_month=?) and (?::text is null or status=?) and code ilike ?";
        Object[] args={year,year,month,month,status==null?null:status.name(),status==null?null:status.name(),"%"+search+"%"};
        var params=new ArrayList<Object>(Arrays.asList(args));params.add(size);params.add(page*size);
        return Map.of("items",rows("select * from performance_cycles"+where+" order by start_date desc limit ? offset ?",params.toArray()),
            "total",sql.queryForObject("select count(*) from performance_cycles"+where,Long.class,args),"page",page,"size",size);
    }
    private void bounds(int page,int size) { if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ."); }
    public Map<String,Object> cycleDetail(long id,Authentication actor) {
        var a=access(actor,"kpi.view");var row=cycle(id,false);var result=new LinkedHashMap<>(row);
        result.put("version",version("KPICycle",id,row));result.put("canManage",a.hasOrganization("kpi.cycle.manage"));
        result.put("finalizationBlockers",finalization.blockers(id));return result;
    }
    @Transactional
    public void saveCycle(Long id,Cycle request,Authentication actor) {
        var a=lock(actor,"kpi.cycle.manage");Map<String,Object> before=null;PerformanceCycle entity;
        if(id==null)entity=new PerformanceCycle();
        else {
            before=cycle(id,true);expected(request.version(),version("KPICycle",id,before));
            if(!"DRAFT".equals(before.get("status")))throw new ConflictException("Chỉ chỉnh cấu hình kỳ DRAFT.");
            entity=cycles.findById(id).orElseThrow();
        }
        if(request.assignmentDeadline()!=null && request.progressCutoff()!=null && request.assignmentDeadline().isAfter(request.progressCutoff())
            || request.progressCutoff()!=null && request.reviewDeadline()!=null && request.progressCutoff().isAfter(request.reviewDeadline()))
            throw new BusinessRuleException("Thứ tự phải là hạn giao KPI ≤ hạn tiến độ ≤ hạn đánh giá.");
        definitions.findScoringPolicy(request.scoringPolicyId()).orElseThrow(()->new BusinessRuleException("Chính sách điểm không tồn tại."));
        definitions.findRatingPolicy(request.ratingPolicyId()).orElseThrow(()->new BusinessRuleException("Chính sách xếp loại không tồn tại."));
        entity.setCode(request.code().strip());entity.setStartDate(LocalDate.of(request.year(),request.month(),1));
        entity.setBusinessTimezone("Asia/Ho_Chi_Minh");entity.setAssignmentDeadline(request.assignmentDeadline());
        entity.setProgressCutoff(request.progressCutoff());entity.setReviewDeadline(request.reviewDeadline());
        entity.setScoringPolicyId(request.scoringPolicyId());entity.setRatingPolicyId(request.ratingPolicyId());
        if(id==null){entity.setStatus(PerformanceCycleStatus.DRAFT);entity.setCreatedById(a.accountId());}
        cycles.saveAndFlush(entity);long key=entity.getId();
        audit("KPICycle",key,id==null?"CREATE":"CONFIGURE",before,cycle(key,false),request.reason(),actor);live(actor,"kpi.cycle.manage");
    }
    @Transactional
    public void transition(long id,Transition request,Authentication actor) {
        var actorAccess=lock(actor,"kpi.cycle.manage");var before=cycle(id,true);expected(request.version(),version("KPICycle",id,before));
        var old=PerformanceCycleStatus.valueOf((String)before.get("status"));
        if(request.status().ordinal()!=old.ordinal()+1)throw new ConflictException("Chỉ được chuyển sang trạng thái kế tiếp.");
        if(request.status()==PerformanceCycleStatus.FINALIZED){
            finalization.require(id);
            sql.update("update performance_cycles set status='FINALIZED',finalized_by_id=?,finalized_at=clock_timestamp() where id=?",actorAccess.accountId(),id);
        }
        if(request.status()==PerformanceCycleStatus.OPEN && (before.get("assignment_deadline")==null || before.get("progress_cutoff")==null || before.get("review_deadline")==null))
            throw new ConflictException("Cần đủ ba thời hạn trước khi mở kỳ.");
        if(request.status()!=PerformanceCycleStatus.FINALIZED)sql.update("update performance_cycles set status=? where id=?",request.status().name(),id);
        audit("KPICycle",id,"TRANSITION",before,cycle(id,false),request.reason(),actor);live(actor,"kpi.cycle.manage");
    }
    public Map<String,Object> definitionList(String search,KPIDefinitionStatus status,int page,int size,Authentication actor) {
        access(actor,"kpi.view");bounds(page,size);
        String where=" where not exists(select 1 from kpi_definitions n where n.code=d.code and n.revision_no>d.revision_no) and (d.code ilike ? or d.name ilike ?) and (?::text is null or d.status=?)";
        String q="%"+search+"%",s=status==null?null:status.name();
        return Map.of("items",rows("select d.*,to_jsonb(b)::text as binding_json from kpi_definitions d left join kpi_system_metric_bindings b on b.definition_id=d.id"+where+" order by d.code limit ? offset ?",q,q,s,s,size,page*size).stream().map(this::binding).toList(),
            "total",sql.queryForObject("select count(*) from kpi_definitions d"+where,Long.class,q,q,s,s),"page",page,"size",size);
    }
    public Map<String,Object> definitionDetail(long id,Authentication actor) {
        var a=access(actor,"kpi.view");var row=one("select d.*,to_jsonb(b)::text as binding_json from kpi_definitions d left join kpi_system_metric_bindings b on b.definition_id=d.id where d.id=?",id);var result=new LinkedHashMap<>(binding(row));
        result.put("revisions",rows("select d.*,to_jsonb(b)::text as binding_json from kpi_definitions d left join kpi_system_metric_bindings b on b.definition_id=d.id where d.code=? order by d.revision_no",row.get("code")).stream().map(this::binding).toList());
        result.put("canManage",a.hasOrganization("kpi.definition.manage"));return result;
    }
    @Transactional
    public void saveDefinition(Long source,Definition r,Authentication actor) {
        var a=lock(actor,"kpi.definition.manage");Map<String,Object> before=null;
        var current=rows("select * from kpi_definitions where code=? order by revision_no desc limit 1",r.code().strip());
        if(source==null) {if(!current.isEmpty() || r.expectedRevision()!=0)throw new ConflictException("Mã KPI đã có hoặc revision không hợp lệ.");}
        else {
            if(current.isEmpty() || ((Number)current.getFirst().get("id")).longValue()!=source || ((Number)current.getFirst().get("revision_no")).intValue()!=r.expectedRevision())
                throw new ConflictException("Revision đã thay đổi. Hãy tải lại tiêu chí.");
            before=current.getFirst();
        }
        KPIDefinition d=new KPIDefinition();d.setCode(r.code().strip());d.setRevisionNo(r.expectedRevision()+1);
        d.setName(r.name().strip());d.setDescription(r.description()==null?null:r.description().strip());
        d.setMeasurementUnit(r.measurementUnit());d.setScoringMethod(r.scoringMethod());d.setAggregationMethod(r.aggregationMethod());
        d.setSystemSource(r.systemSource());d.setDefaultWeightPct(r.defaultWeightPct());d.setStatus(r.status());d.setCreatedById(a.accountId());
        Object metric=null;
        if(r.systemMetric()!=null){
            if(!"ASSIGNMENT_REVISION_WITHIN_CYCLE".equals(r.observationRule()))throw new BusinessRuleException("Chọn rõ quy tắc quan sát cho metric hệ thống.");
            String raw=sql.queryForObject("select kpi_system_metric(?)::text",String.class,r.systemMetric());
            if(raw==null)throw new BusinessRuleException("Metric hệ thống không được hỗ trợ.");
            var selected=json.readTree(raw);
            if(!selected.path("source_kind").asText().equals(r.systemSource().name()) || !selected.path("measurement_unit").asText().equals(r.measurementUnit().name())
                    || r.aggregationMethod()!=com.peoplebase.api.performance.enums.KPIAggregationMethod.SUM_VERIFIED_EVENTS)
                throw new BusinessRuleException("Nguồn, đơn vị và tổng hợp không khớp metric đã duyệt.");
            metric=selected;
        }else if(r.observationRule()!=null)throw new BusinessRuleException("Không gán quy tắc quan sát khi chưa chọn metric.");
        definitions.saveAndFlush(d);var snapshot=new LinkedHashMap<>(one("select * from kpi_definitions where id=?",d.getId()));
        if(metric!=null)snapshot.put("systemMetricBinding",metric);
        audit("KPIDefinition",d.getId(),source==null?"CREATE":"REVISE",before,snapshot,r.reason(),actor);live(actor,"kpi.definition.manage");
    }
    private Map<String,Object> binding(Map<String,Object> row){
        var out=new LinkedHashMap<>(row);String value=(String)out.remove("binding_json");
        out.put("systemMetricBinding",value==null?null:json.readTree(value));
        out.put("bindingStatus",value==null?"UNBOUND":Set.of("HIGHER_IS_BETTER","LOWER_IS_BETTER").contains(row.get("scoring_method"))?"SUPPORTED":"UNSUPPORTED");return out;
    }
    public Map<String,Object> policies(Authentication actor) {
        var a=access(actor,"kpi.view");return Map.of("scoring",rows("select * from kpi_scoring_policies order by code,revision_no"),
            "rating",rows("select * from kpi_rating_policies order by code,revision_no"),"bands",rows("select policy_id,rating,score_span::text as score_span,coefficient from kpi_rating_bands order by policy_id,lower(score_span)"),
            "canManage",a.hasOrganization("kpi.policy.manage"),"rounding","HALF_UP_FINAL_2_DECIMALS");
    }
    @Transactional
    public void revisePolicy(String kind,long id,PolicyRevision r,Authentication actor) {
        lock(actor,"kpi.policy.manage");String table=switch(kind){case "scoring"->"kpi_scoring_policies";case "rating"->"kpi_rating_policies";default->throw new BusinessRuleException("Loại chính sách không hợp lệ.");};
        var before=one("select * from "+table+" where id=?",id);
        int latest=sql.queryForObject("select max(revision_no) from "+table+" where code=?",Integer.class,before.get("code"));
        if(latest!=r.expectedRevision() || ((Number)before.get("revision_no")).intValue()!=latest)throw new ConflictException("Revision chính sách đã thay đổi.");
        long next;
        if(kind.equals("scoring")) next=sql.queryForObject("insert into kpi_scoring_policies(code,revision_no,score_cap_pct) values(?,?,150) returning id",Long.class,before.get("code"),latest+1);
        else {
            next=sql.queryForObject("insert into kpi_rating_policies(code,revision_no) values(?,?) returning id",Long.class,before.get("code"),latest+1);
            sql.update("insert into kpi_rating_bands select ?,rating,score_span,coefficient from kpi_rating_bands where policy_id=?",next,id);
        }
        audit(kind.equals("scoring")?"KPIScoringPolicy":"KPIRatingPolicy",next,"REVISE",before,one("select * from "+table+" where id=?",next),r.reason(),actor);live(actor,"kpi.policy.manage");
    }
    public List<Map<String,Object>> history(String type,long id,Authentication actor) {
        access(actor,"kpi.view");if(!Set.of("KPICycle","KPIDefinition","KPIScoringPolicy","KPIRatingPolicy").contains(type))throw new BusinessRuleException("Loại lịch sử không hợp lệ.");
        return rows("select id,action,actor_username,occurred_at at time zone 'UTC' as occurred_at,reason,before_data::text as before_data,after_data::text as after_data from audit_logs where entity_type=? and entity_id=? order by id",type,id);
    }
    public Map<String,Object> preview(Preview request,Authentication actor) {
        access(actor,"kpi.view");var result=KPIScoringReference.completion(request.method(),request.target(),request.actual(),request.achieved(),request.manualScore());
        return Map.of("completion",result.toPlainString(),"rounded",KPIScoringReference.rounded(result).toPlainString(),"rating",KPIScoringReference.rating(result),"referenceOnly",true);
    }
}
