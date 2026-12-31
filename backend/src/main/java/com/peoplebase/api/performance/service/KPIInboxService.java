package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.reports.ReportReadAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.text.Normalizer;
import java.util.*;

/** Typed, read-only native sources. An eligible approver is never persisted as an assignee. */
@Service
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED)
public class KPIInboxService {
    private final KPIAssignmentSupport s;
    private final KPIReviewService reviews;
    private final KPIBonusService bonus;
    private final ReportReadAccess reads;
    public enum Kind { MANAGER_REVIEW, HR_APPROVAL, BONUS_APPROVAL }
    public record Item(Kind kind,String category,String sourceId,String sourceVersion,String cycleId,String cycleCode,
                       String employeeId,String employeeCode,String employeeName,String status) {}
    public record Page(long pendingCount,long assignedCount,long eligibleCount,long total,int page,int size,List<Item> items) {}

    public Page read(Kind kind,String search,int page,int size,Authentication actor){
        var context=reads.open(actor);var a=context.actor();
        var supported=EnumSet.noneOf(Kind.class);
        if(a.has("kpi.view") && a.has("kpi.review"))supported.add(Kind.MANAGER_REVIEW);
        if(a.has("kpi.view") && a.has("kpi.approve"))supported.add(Kind.HR_APPROVAL);
        if(a.has("kpi.bonus_view") && a.has("kpi.bonus_approve"))supported.add(Kind.BONUS_APPROVAL);
        if(supported.isEmpty() || kind!=null && !supported.contains(kind))throw AuthorizationService.denied();
        ReportReadAccess.bounds(page,size);
        if(search==null || search.length()>150)throw new com.peoplebase.api.common.exception.BusinessRuleException("Từ khóa tối đa150 ký tự.");
        var all=new ArrayList<Item>();
        if(supported.contains(Kind.MANAGER_REVIEW) || supported.contains(Kind.HR_APPROVAL)){
            for(var v:s.rows("""
                select v.*,c.code as cycle_code,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name
                from performance_review_versions v join performance_cycles c on c.id=v.cycle_id join employees e on e.id=v.employee_id
                where v.status in ('UNDER_MANAGER_REVIEW','PENDING_APPROVAL') and not exists
                  (select 1 from performance_review_versions n where n.review_id=v.review_id and n.version_no>v.version_no)
                order by v.id desc
                """)){
                boolean assigned="UNDER_MANAGER_REVIEW".equals(v.get("status"));var type=assigned?Kind.MANAGER_REVIEW:Kind.HR_APPROVAL;
                if(supported.contains(type) && (!assigned || Objects.equals(a.accountId(),v.get("reviewer_id"))) && reviews.inboxEligible(a,v,assigned))all.add(item(type,assigned,v));
            }
        }
        if(supported.contains(Kind.BONUS_APPROVAL))for(var p:s.rows("""
            select p.*,c.code as cycle_code,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name
            from kpi_bonus_proposals p join performance_cycles c on c.id=p.cycle_id join employees e on e.id=p.employee_id
            where p.status='PENDING_APPROVAL' and not exists
              (select 1 from kpi_bonus_proposals n where n.award_id=p.award_id and n.version_no>p.version_no)
            order by p.id desc
            """))if(bonus.inboxEligible(a,p))all.add(item(Kind.BONUS_APPROVAL,false,p));
        String term=normalize(search);
        var matching=all.stream().filter(i->kind==null || i.kind()==kind).filter(i->term.isEmpty() || normalize(i.cycleCode()+" "+i.employeeCode()+" "+i.employeeName()+" "+i.sourceId()).contains(term))
            .sorted(Comparator.comparing(Item::kind).thenComparing(i->Long.parseLong(i.sourceId()),Comparator.reverseOrder())).toList();
        var result=new Page(all.size(),all.stream().filter(i->i.category().equals("ASSIGNED")).count(),all.stream().filter(i->i.category().equals("ELIGIBLE")).count(),matching.size(),page,size,ReportReadAccess.slice(matching,page,size));
        reads.close(context,actor);return result;
    }
    private Item item(Kind kind,boolean assigned,Map<String,Object> v){
        return new Item(kind,assigned?"ASSIGNED":"ELIGIBLE",v.get("id").toString(),v.get("version_no").toString(),v.get("cycle_id").toString(),(String)v.get("cycle_code"),v.get("employee_id").toString(),(String)v.get("employee_code"),(String)v.get("employee_name"),(String)v.get("status"));
    }
    private static String normalize(String text){return Normalizer.normalize(text.strip().toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}","").replace('đ','d');}
}
