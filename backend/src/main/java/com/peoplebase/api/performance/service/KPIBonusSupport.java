package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.common.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;

/** Bonus-only authority and immutable request helpers; no Payroll write or default grant. */
@Component
@RequiredArgsConstructor
class KPIBonusSupport {
    final KPIAssignmentSupport s;
    final WorkflowGrantResolver grants;
    static final String VIEW="kpi.bonus_view",CREATE="kpi.bonus_create",APPROVE="kpi.bonus_approve",POLICY="kpi.bonus_policy_manage";
    Access access(Authentication actor,String permission){var a=s.access(actor,permission);if(!a.withoutSelfGrants().has(permission))throw AuthorizationService.denied();return a;}
    Access organization(Authentication actor,String permission){var a=access(actor,permission);s.authorization.requireOrganization(a,permission);return a;}
    Access configLock(Authentication actor){
        var initial=organization(actor,POLICY);reservePublication();s.sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update");s.em.clear();
        if(initial.employeeId()!=null)s.sql.queryForList("select id from employees where id=? for share",initial.employeeId());
        s.sql.queryForList("select id from user_accounts where id=? for share",initial.accountId());var a=s.live(actor);s.authorization.requireOrganization(a,POLICY);return a;
    }
    WorkflowGrantResolver.Proof configurationGrant(Access a){
        return a.owner()?grants.organizationRole(a,POLICY):grants.proof(a.withoutSelfGrants(),POLICY,List.of(s.authorization.employeeAccess(a.withoutSelfGrants(),a.employeeId(),a.date())));
    }
    void reservePublication(){
        // Payroll Input Lock takes SHARE before Owner, including the empty-award case (V43/V44).
        try{s.sql.execute("lock table kpi_bonus_awards in row exclusive mode nowait");}
        catch(org.springframework.dao.DataAccessException busy){
            for(Throwable cause=busy;cause!=null;cause=cause.getCause())
                if(cause instanceof java.sql.SQLException sql && "55P03".equals(sql.getSQLState()))
                    throw new ConflictException("Nguồn thưởng đang được đối soát hoặc khóa kỳ. Hãy tải lại.");
            throw busy;
        }
    }
    WorkflowGrantResolver.Proof authority(Access a,String permission,long employee,List<LocalDate> dates,boolean write){
        if(dates.isEmpty())throw new ConflictException("Thiếu snapshot phạm vi của nguồn thưởng.");
        var checks=dates.stream().distinct().sorted().map(d->s.authorization.employeeAccess(a.withoutSelfGrants(),employee,d)).toList();
        if(checks.stream().anyMatch(EmployeeAccess::protectedTarget))grants.proof(a.withoutSelfGrants(),write?"kpi.update_protected":"kpi.view_protected",checks);
        return grants.proof(a.withoutSelfGrants(),permission,checks);
    }
    void independent(Access a,long subject,Long proposerEmployee,boolean approval){
        if(a.owner() || a.employeeId()==null || a.employeeId()==subject || approval && Objects.equals(a.employeeId(),proposerEmployee))throw AuthorizationService.denied();
    }
    String hash(Object source){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.json.writeValueAsString(source).getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    JsonNode exact(String value){return s.json.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(value);}
    boolean same(JsonNode a,JsonNode b){
        if(a==null || b==null)return a==b;if(a.isNumber() && b.isNumber())return a.decimalValue().compareTo(b.decimalValue())==0;
        if(a.isObject() && b.isObject())return a.size()==b.size() && a.properties().stream().allMatch(e->same(e.getValue(),b.get(e.getKey())));
        if(a.isArray() && b.isArray()){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++)if(!same(a.get(i),b.get(i)))return false;return true;}
        return a.equals(b);
    }
    boolean replay(String type,Long id,String action,String key,Object request,long actor){
        var rows=s.rows("select entity_id,actor_id,action,before_data::text as previous,after_data::text as data from audit_logs where entity_type=? and after_data->'request'->>'idempotencyKey'=? order by id",type,key);
        if(rows.isEmpty())return false;var r=rows.getFirst();var node=exact((String)r.get("data"));
        long target=action.equals("REVISE") && r.get("previous")!=null?exact((String)r.get("previous")).path("id").asLong():s.number(r,"entity_id");
        if(id!=null && target!=id || s.number(r,"actor_id")!=actor || !action.equals(r.get("action")) || !same(node.get("request"),exact(s.json.writeValueAsString(request))))throw new ConflictException("Idempotency key đã dùng cho nội dung hoặc người thao tác khác.");
        return true;
    }
    void expected(String actual,String supplied){if(supplied==null || !actual.equals(supplied))throw new ConflictException("Nguồn thưởng đã thay đổi. Hãy tải lại trước khi tiếp tục.");}
    Map<String,Object> audited(Object value,Object request){var out=new LinkedHashMap<String,Object>();out.put("source",value);out.put("request",request);return out;}
    BigDecimal decimal(Map<String,Object> row,String name){var v=row.get(name);return v==null?null:new BigDecimal(v.toString());}
}
