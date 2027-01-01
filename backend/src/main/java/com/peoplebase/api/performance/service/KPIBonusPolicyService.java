package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.performance.dto.KPIBonusRequests.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class KPIBonusPolicyService {
    private final KPIBonusSupport b;
    private KPIAssignmentSupport s(){return b.s;}
    private Map<String,Object> draft(long id,boolean lock){return s().one("select * from kpi_bonus_policy_drafts where id=?"+(lock?" for update":""),id);}
    private List<Map<String,Object>> tiers(long id,boolean draft){return s().rows("select rating,score_span::text as score_span,coefficient from "+(draft?"kpi_bonus_tier_drafts where draft_id=?":"kpi_bonus_tiers where policy_id=?")+" order by rating",id);}
    private String token(long id,boolean isDraft){
        var out=new LinkedHashMap<String,Object>();out.put("policy",isDraft?draft(id,false):s().one("select * from kpi_bonus_policies where id=?",id));out.put("tiers",tiers(id,isDraft));
        out.put("cursor",s().sql.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type=? and entity_id=?",Long.class,isDraft?"KPIBonusPolicyDraft":"KPIBonusPolicy",id));return b.hash(out);
    }
    public Object list(boolean drafts,int page,int size,Authentication actor){
        b.organization(actor,KPIBonusSupport.VIEW);if(page<0 || page>100000 || size<1 || size>100)throw new BusinessRuleException("Phân trang không hợp lệ.");
        String table=drafts?"kpi_bonus_policy_drafts":"kpi_bonus_policies";return Map.of("items",s().rows("select * from "+table+" order by id desc limit ? offset ?",size,(long)page*size),"total",s().sql.queryForObject("select count(*) from "+table,Long.class),"page",page,"size",size);
    }
    public Object detail(long id,boolean isDraft,Authentication actor){
        b.organization(actor,KPIBonusSupport.VIEW);var out=new LinkedHashMap<>(isDraft?draft(id,false):s().one("select * from kpi_bonus_policies where id=?",id));out.put("tiers",tiers(id,isDraft));out.put("version",token(id,isDraft));
        out.put("canManage",s().authorization.access(actor.getName()).hasOrganization(KPIBonusSupport.POLICY));
        out.put("history",s().rows("select action,actor_username,occurred_at,reason from audit_logs where entity_type=? and entity_id=? order by id",isDraft?"KPIBonusPolicyDraft":"KPIBonusPolicy",id));return out;
    }
    public Object ratingPolicies(Authentication actor){b.organization(actor,KPIBonusSupport.VIEW);return s().rows("select p.id,p.code,p.revision_no,b.rating,b.score_span::text as score_span,b.coefficient from kpi_rating_policies p join kpi_rating_bands b on b.policy_id=p.id order by p.id desc,b.rating");}
    private void validate(PolicyDraft request){
        KPIBonusRules.money(request.baseBonusAmount());
        if(!"VND".equals(request.currency()) || request.code().isBlank() || request.effectiveTo()!=null && !request.effectiveTo().isAfter(request.effectiveFrom()))throw new BusinessRuleException("Mã, tiền tệ hoặc khoảng hiệu lực không hợp lệ.");
        var rows=s().rows("select rating,score_span::text as score_span,coefficient from kpi_rating_bands where policy_id=?",request.ratingPolicyId());
        if(rows.size()!=6 || request.tiers().size()!=6)throw new ConflictException("Cần đủ sáu bậc từ đúng phiên bản xếp loại.");
        var used=new HashSet<String>();
        for(var t:request.tiers()){
            KPIBonusRules.tier(t.rating(),t.scoreSpan(),t.coefficient());
            var source=rows.stream().filter(r->t.rating().equals(r.get("rating"))).findFirst().orElseThrow(()->new BusinessRuleException("Bậc không thuộc chính sách xếp loại đã chọn."));
            if(!used.add(t.rating()) || !source.get("score_span").equals(t.scoreSpan()) || b.decimal(source,"coefficient").compareTo(t.coefficient())!=0)throw new BusinessRuleException("Giữ đúng ngưỡng và hệ số V1 của phiên bản xếp loại.");
            // Also verifies the canonical V1 coefficient, not merely a row that happens to exist.
            BigDecimal lower=new BigDecimal(t.scoreSpan().substring(1,t.scoreSpan().indexOf(',')));
            KPIBonusRules.calculated(request.baseBonusAmount(),request.currency(),lower,t.rating(),t.coefficient());
        }
    }
    private void replaceTiers(long id,PolicyDraft request){
        s().sql.update("delete from kpi_bonus_tier_drafts where draft_id=?",id);
        for(var t:request.tiers())s().sql.update("insert into kpi_bonus_tier_drafts(draft_id,rating_policy_id,rating,score_span,coefficient) values(?,?,?,?::numrange,?)",id,request.ratingPolicyId(),t.rating(),t.scoreSpan(),t.coefficient());
    }
    @Transactional public void create(PolicyDraft request,Authentication actor){
        var a=b.configLock(actor);if(b.replay("KPIBonusPolicyDraft",null,"CREATE",request.idempotencyKey(),request,a.accountId()))return;validate(request);
        if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_policy_drafts where code=? and status='DRAFT')",Boolean.class,request.code().strip())))throw new ConflictException("Mã này đã có bản nháp đang sửa; hãy dùng đúng bản hiện tại.");
        int revision=1;
        if(request.predecessorPolicyId()!=null){
            var source=s().one("select * from kpi_bonus_policies where id=? for update",request.predecessorPolicyId());b.expected(token(request.predecessorPolicyId(),false),request.predecessorVersion());
            if(!source.get("code").equals(request.code().strip()) || !Objects.equals(source.get("revision_no"),s().sql.queryForObject("select max(revision_no) from kpi_bonus_policies where code=?",Integer.class,request.code().strip())))throw new ConflictException("Revision mới phải bắt đầu từ policy cùng mã mới nhất.");
            revision=((Number)source.get("revision_no")).intValue()+1;
        }else if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_policies where code=?)",Boolean.class,request.code().strip())))throw new ConflictException("Chọn policy gốc và version khi tạo revision.");
        long id=s().sql.queryForObject("insert into kpi_bonus_policy_drafts(code,revision_no,predecessor_policy_id,rating_policy_id,base_bonus_amount,currency,allow_draft_cancellation,effective_from,effective_to,reason,created_by_id) values(?,?,?,?,?,?,?,?,?,?,?) returning id",Long.class,request.code().strip(),revision,request.predecessorPolicyId(),request.ratingPolicyId(),request.baseBonusAmount(),request.currency(),request.allowDraftCancellation(),request.effectiveFrom(),request.effectiveTo(),request.reason().strip(),a.accountId());
        replaceTiers(id,request);var after=b.audited(snapshot(id),request);after.put("grant",b.configurationGrant(a));s().audit("KPIBonusPolicyDraft",id,"CREATE",null,after,request.reason(),actor);s().live(actor);
    }
    private Object snapshot(long id){var out=new LinkedHashMap<>(draft(id,false));out.put("tiers",tiers(id,true));return out;}
    @Transactional public void edit(long id,PolicyDraft request,Authentication actor){
        var a=b.configLock(actor);var before=draft(id,true);if(b.replay("KPIBonusPolicyDraft",id,"EDIT",request.idempotencyKey(),request,a.accountId()))return;b.expected(token(id,true),request.version());validate(request);
        if(!"DRAFT".equals(before.get("status")))throw new ConflictException("Policy đã kích hoạt là lịch sử; tạo revision mới.");
        if(!before.get("code").equals(request.code().strip()) || !Objects.equals(before.get("predecessor_policy_id"),request.predecessorPolicyId()))throw new BusinessRuleException("Không đổi định danh hoặc policy gốc của revision.");
        var old=snapshot(id);s().sql.update("delete from kpi_bonus_tier_drafts where draft_id=?",id);
        s().sql.update("update kpi_bonus_policy_drafts set rating_policy_id=?,base_bonus_amount=?,currency=?,allow_draft_cancellation=?,effective_from=?,effective_to=?,reason=? where id=?",request.ratingPolicyId(),request.baseBonusAmount(),request.currency(),request.allowDraftCancellation(),request.effectiveFrom(),request.effectiveTo(),request.reason().strip(),id);
        replaceTiers(id,request);var after=b.audited(snapshot(id),request);after.put("grant",b.configurationGrant(a));s().audit("KPIBonusPolicyDraft",id,"EDIT",old,after,request.reason(),actor);s().live(actor);
    }
    @Transactional public void activate(long id,Action request,Authentication actor){
        var a=b.configLock(actor);var before=draft(id,true);if(!"ACTIVATE".equals(request.action()))throw new BusinessRuleException("Chỉ dùng action kích hoạt policy.");
        if(b.replay("KPIBonusPolicyDraft",id,"ACTIVATE",request.idempotencyKey(),request,a.accountId()))return;b.expected(token(id,true),request.version());
        if(!"DRAFT".equals(before.get("status")))throw new ConflictException("Policy đã kích hoạt; không ghi đè.");
        LocalDate start=LocalDate.parse((String)before.get("effective_from"));Long predecessor=(Long)before.get("predecessor_policy_id");
        if(predecessor!=null){
            var source=s().one("select * from kpi_bonus_policies where id=? for update",predecessor);
            if(!Objects.equals(source.get("revision_no"),s().sql.queryForObject("select max(revision_no) from kpi_bonus_policies where code=?",Integer.class,before.get("code"))) || !start.isAfter(LocalDate.parse((String)source.get("effective_from"))))throw new ConflictException("Policy gốc đã đổi hoặc ngày revision không tiến về sau.");
            if(source.get("effective_to")==null || LocalDate.parse((String)source.get("effective_to")).isAfter(start)){
                if(Boolean.TRUE.equals(s().sql.queryForObject("select exists(select 1 from kpi_bonus_proposals where bonus_policy_id=? and cycle_end>=?)",Boolean.class,predecessor,start)))throw new ConflictException("Ngày hiệu lực mới làm mất policy đã được đề xuất thưởng sử dụng; không sửa lịch sử.");
                s().sql.update("update kpi_bonus_policies set effective_to=? where id=?",start,predecessor);s().audit("KPIBonusPolicy",predecessor,"CLOSE_EFFECTIVITY",source,s().one("select * from kpi_bonus_policies where id=?",predecessor),request.reason(),actor);
            }
        }
        var draftTiers=tiers(id,true);if(draftTiers.size()!=6)throw new ConflictException("Cần đủ sáu bậc trước kích hoạt.");
        for(var tier:draftTiers)KPIBonusRules.tier((String)tier.get("rating"),(String)tier.get("score_span"),b.decimal(tier,"coefficient"));
        var time=s().sql.queryForObject("select clock_timestamp()",Timestamp.class);
        long published=s().sql.queryForObject("insert into kpi_bonus_policies(code,revision_no,rating_policy_id,base_bonus_amount,currency,allow_draft_cancellation,effective_from,effective_to,approved_by_id,approved_at,reason) select code,revision_no,rating_policy_id,base_bonus_amount,currency,allow_draft_cancellation,effective_from,effective_to,?,?,reason from kpi_bonus_policy_drafts where id=? returning id",Long.class,a.accountId(),time,id);
        s().sql.update("insert into kpi_bonus_tiers(policy_id,rating_policy_id,rating,score_span,coefficient) select ?,rating_policy_id,rating,score_span,coefficient from kpi_bonus_tier_drafts where draft_id=?",published,id);
        s().sql.update("update kpi_bonus_policy_drafts set status='ACTIVATED',published_policy_id=?,activated_by_id=?,activated_at=? where id=?",published,a.accountId(),time,id);
        var after=b.audited(snapshot(id),request);after.put("grant",b.configurationGrant(a));s().audit("KPIBonusPolicyDraft",id,"ACTIVATE",before,after,request.reason(),actor);
        s().audit("KPIBonusPolicy",published,"ACTIVATE",null,Map.of("policy",s().one("select * from kpi_bonus_policies where id=?",published),"grant",b.configurationGrant(a)),request.reason(),actor);s().live(actor);
    }
}
