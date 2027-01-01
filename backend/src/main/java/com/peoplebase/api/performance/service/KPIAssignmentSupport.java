package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.common.exception.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Shared operations for Assignment/Progress only; accepted Foundation behavior is unchanged. */
@Component
@RequiredArgsConstructor
class KPIAssignmentSupport {
    final JdbcTemplate sql;
    final EntityManager em;
    final AuthorizationService authorization;
    final AccountService accounts;
    final ObjectMapper json;

    AuthorizationService.Access access(Authentication actor,String permission) {
        var a=authorization.access(actor.getName());if(!a.has(permission))throw AuthorizationService.denied();return a;
    }
    AuthorizationService.Access live(Authentication actor) {
        em.clear();var a=authorization.access(actor.getName());
        if(!(actor.getDetails() instanceof TokenIdentity token) || !a.accountId().equals(token.accountId()))
            throw new UnauthorizedException("Phiên đăng nhập không hợp lệ.");
        try {if(!accounts.sessionForToken(token).username().equals(actor.getName()))throw AuthorizationService.denied();}
        catch(org.springframework.security.core.userdetails.UsernameNotFoundException expired){throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");}
        return a;
    }
    AuthorizationService.Access lock(Authentication actor,long employee,long cycle) {
        var initial=authorization.access(actor.getName());
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for update");
        em.clear();var ids=new TreeSet<Long>();ids.add(employee);if(initial.employeeId()!=null)ids.add(initial.employeeId());
        for(long id:ids)sql.queryForList("select id from employees where id=? for update",id);
        sql.queryForList("select id from user_accounts where id=? for share",initial.accountId());
        sql.queryForList("select id from performance_cycles where id=? for update",cycle);
        return live(actor);
    }
    boolean allows(AuthorizationService.Access a,String permission,String protectedPermission,long employee,java.time.LocalDate date,boolean nonSelf) {
        var checked=nonSelf?a.withoutSelfGrants():new AuthorizationService.Access(a.accountId(),a.employeeId(),a.owner(),a.date(),a.level(),a.teamId(),a.departmentId(),a.teamDepartmentId(),a.roles(),
            a.grants().stream().filter(g->!g.permission().equals(protectedPermission) || g.scope()!=com.peoplebase.api.auth.enums.DataScopeType.SELF).toList());
        return authorization.canEmployee(checked,permission,protectedPermission,employee,date);
    }
    void require(AuthorizationService.Access a,String permission,long employee,java.time.LocalDate date) {
        if(!allows(a,permission,"kpi.update_protected",employee,date,true))throw AuthorizationService.denied();
    }
    List<Map<String,Object>> rows(String query,Object... args) {
        return sql.queryForList(query,args).stream().map(row->{Map<String,Object> out=new LinkedHashMap<>();row.forEach((k,v)->out.put(k,
            v instanceof BigDecimal n?n.toPlainString():v instanceof java.sql.Timestamp t?t.toInstant().toString():v instanceof java.sql.Date d?d.toLocalDate().toString():v));return out;}).toList();
    }
    Map<String,Object> one(String query,Object... args) {
        var result=rows(query,args);if(result.isEmpty())throw new ResourceNotFoundException("Không tìm thấy nguồn KPI.");return result.getFirst();
    }
    Map<String,Object> header(long id,boolean lock) {return one("select * from employee_kpi_assignments where id=?"+(lock?" for update":""),id);}
    Map<String,Object> revision(long id) {return one("select r.* from kpi_assignment_revisions r join employee_kpi_assignments a on a.id=r.assignment_id and a.current_revision_no=r.revision_no where a.id=?",id);}
    long number(Map<String,Object> row,String key) {return ((Number)row.get(key)).longValue();}
    String version(long id) {
        var snapshot=new TreeMap<>(header(id,false));
        snapshot.put("revision",rows("select * from kpi_assignment_revisions where assignment_id=? and revision_no=?",id,snapshot.get("current_revision_no")));
        snapshot.put("auditCursor",sql.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type='KPIAssignment' and entity_id=?",Long.class,id));
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(snapshot).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    void expected(long id,String supplied) {if(!version(id).equals(supplied))throw new ConflictException("Assignment đã thay đổi. Hãy tải lại trước khi tiếp tục.");}
    void audit(String type,long id,String action,Object before,Object after,String reason,Authentication actor) {
        var a=authorization.access(actor.getName());sql.update("""
            insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,before_data,after_data,reason,occurred_at)
            values(?,?,?,?,?,cast(? as jsonb),cast(? as jsonb),?,current_timestamp at time zone 'UTC')
            """,type,id,action,a.accountId(),actor.getName(),before==null?null:json.writeValueAsString(before),json.writeValueAsString(after),reason);
    }
    void noReview(long employee,long cycle) {
        if(Boolean.TRUE.equals(sql.queryForObject("""
            select exists(select 1 from performance_review_versions v where v.employee_id=? and v.cycle_id=?
                and (v.locked or v.status not in ('DRAFT','CANCELLED','RETURNED_FOR_REVISION')))
            """,Boolean.class,employee,cycle)))throw new ConflictException("Đã có luồng đánh giá cần đồng bộ nguồn; chưa mở thay đổi tại bước này.");
    }
}
