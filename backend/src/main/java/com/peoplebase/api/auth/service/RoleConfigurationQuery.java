package com.peoplebase.api.auth.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.*;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

/** UI-36 policy projections. Role read never implies Account read. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class RoleConfigurationQuery {
    private final AuthorizationService authorization;
    private final UserAccountRepository accounts;
    private final EntityManager em;

    public record PermissionOption(String code,String name,String module,String description,boolean active,boolean editable) {}
    public record RoleView(Long id,String code,String name,String description,DataScopeType scope,boolean active,Long version,
            List<String> permissions,String revision,boolean canConfigure,Long visibleAccountCount) {}
    public record Page<T>(List<T> items,long total,int page,int size) {}
    public record Summary(long total,long active,long inactive,long permissions) {}
    public record Directory(Page<RoleView> roles,Summary summary,boolean canCreate,List<DataScopeType> scopeOptions) {}
    public record Workspace(List<RoleView> roles,List<PermissionOption> permissions,List<DataScopeType> scopeOptions,boolean canCreate) {}
    public record Member(Long accountId,String username,String fullName,Long employeeId,String employeeCode) {}
    public record GrantHistory(Long id,Member account,Instant validFrom,Instant validTo,String grantedBy,String revokedBy,Long hrAppointmentId,String reason,boolean roleActive) {}
    public record AuditEntry(Long id,LocalDateTime occurredAt,String actor,Long roleId,String role,String action,Map<String,String> before,Map<String,String> after,String reason) {}

    Access read(String username) {var a=authorization.access(username);authorization.requireOrganization(a,"role.view");return a;}
    List<Role> roles() {return em.createQuery("from Role r order by r.code",Role.class).getResultList();}
    Role role(Long id) {var r=em.find(Role.class,id);if(r==null)throw new ResourceNotFoundException("Không tìm thấy Role.");return r;}
    List<RolePermission> links(Role role) {return em.createQuery("select p from RolePermission p join fetch p.permission where p.role=:role order by p.permission.code",RolePermission.class).setParameter("role",role).getResultList();}
    List<Permission> catalog() {return em.createQuery("from Permission p order by p.code",Permission.class).getResultList();}
    Set<Long> delegatableRoleIds(Access actor,Collection<Role> roles) {
        Set<Long> allowed=new HashSet<>();roles.stream().map(Role::getId).forEach(allowed::add);
        if(actor.owner()||roles.isEmpty())return allowed;
        // A scheduled HR end records its actor immediately. Guard the entire remaining grant window.
        allowed.removeAll(em.createQuery("""
                select g.role.id from AccountRole g where g.account.id = :id and g.role in :roles
                and (g.validTo is null or (g.validTo > :time and g.validTo > g.validFrom))
                """, Long.class)
                .setParameter("id",actor.accountId()).setParameter("roles",roles).setParameter("time",Instant.now()).getResultList());
        em.createQuery("select rp.role.id,p.code from RolePermission rp join rp.permission p where rp.role in :roles",Object[].class).setParameter("roles",roles).getResultList().stream()
                .filter(link->!actor.hasOrganization((String)link[1])).forEach(link->allowed.remove((Long)link[0]));return allowed;
    }
    public Directory directory(String search,Boolean active,DataScopeType scope,int page,int size,String username) {
        Access a=read(username);page(page,size);String term=search==null?"":search.strip().toLowerCase(Locale.ROOT);
        if(term.length()>150)throw new BusinessRuleException("Search tối đa 150 ký tự.");
        var all=roles();var filtered=all.stream().filter(r->active==null||r.isActive()==active).filter(r->scope==null||r.getDefaultScope()==scope)
                .filter(r->(r.getCode()+" "+r.getName()).toLowerCase(Locale.ROOT).contains(term)).toList();
        long enabled=all.stream().filter(Role::isActive).count();
        return new Directory(new Page<>(filtered.stream().skip((long)page*size).limit(size).map(r->view(r,a)).toList(),filtered.size(),page,size),
                new Summary(all.size(),enabled,all.size()-enabled,catalog().size()),a.hasOrganization("role.configure"),List.of(DataScopeType.values()));
    }
    public Workspace workspace(String username) {
        Access a=read(username);return new Workspace(roles().stream().map(r->view(r,a)).toList(),catalog().stream().map(p->new PermissionOption(p.getCode(),p.getName(),p.getModule(),p.getDescription(),p.isActive(),a.hasOrganization("role.configure")&&(a.owner()||a.hasOrganization(p.getCode())))).toList(),List.of(DataScopeType.values()),a.hasOrganization("role.configure"));
    }
    public RoleView detail(Long id,String username) {var a=read(username);return view(role(id),a);}
    RoleView view(Role r,Access a) {
        return new RoleView(r.getId(),r.getCode(),r.getName(),r.getDescription(),r.getDefaultScope(),r.isActive(),r.getVersion(),links(r).stream().map(l->l.getPermission().getCode()).toList(),revision(r),
                a.hasOrganization("role.configure")&&delegatableRoleIds(a,List.of(r)).contains(r.getId()),a.has("account.view")?accounts.count(memberScope(r,a,true)):null);
    }
    String revision(Role role) {
        var text=new StringBuilder().append(role.getId()).append(':').append(role.getVersion());
        for(var l:links(role))text.append('|').append(l.getId()).append(':').append(l.getVersion()).append(':').append(l.getPermission().getCode());
        for(var p:catalog())text.append('|').append(p.getId()).append(':').append(p.getVersion()).append(':').append(p.getCode()).append(':').append(p.isActive());
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private Specification<UserAccount> memberScope(Role role,Access a,boolean current) {
        Instant now=Instant.now();return authorization.visibleAccounts(a,authorization.protectedEmployees(a.date())).and((account,q,cb)->{
            var sub=q.subquery(Long.class);var grant=sub.from(AccountRole.class);var predicates=new ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(grant.get("account"),account));predicates.add(cb.equal(grant.get("role"),role));
            if(current){predicates.add(cb.lessThanOrEqualTo(grant.get("validFrom"),now));predicates.add(cb.or(cb.isNull(grant.get("validTo")),cb.greaterThan(grant.get("validTo"),now)));}
            return cb.exists(sub.select(grant.get("id")).where(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new)));
        });
    }
    private Access memberAccess(String username){var a=read(username);if(!a.has("account.view"))throw AuthorizationService.denied();return a;}
    private Member member(UserAccount account){var e=account.getEmployee();return new Member(account.getId(),account.getUsername(),e==null?null:e.getFullName(),e==null?null:e.getId(),e==null?null:e.getEmployeeCode());}
    public Page<Member> members(Long id,int page,int size,String username) {
        var a=memberAccess(username);page(page,size);var result=accounts.findAll(memberScope(role(id),a,true),PageRequest.of(page,size,Sort.by("username","id")));
        return new Page<>(result.stream().map(this::member).toList(),result.getTotalElements(),page,size);
    }
    public Page<GrantHistory> history(Long id,int page,int size,String username) {
        var a=memberAccess(username);page(page,size);Role r=role(id);
        // Derive the authorized Account predicate inside the history query before count/pagination.
        var cb=em.getCriteriaBuilder();var query=cb.createQuery(AccountRole.class);var g=query.from(AccountRole.class);var account=g.join("account");
        var visible=authorization.visibleAccounts(a,authorization.protectedEmployees(a.date()));
        var visibleIds=query.subquery(Long.class);var root=visibleIds.from(UserAccount.class);visibleIds.select(root.get("id")).where(visible.toPredicate(root,query,cb));
        query.select(g).where(cb.equal(g.get("role"),r),account.get("id").in(visibleIds)).orderBy(cb.desc(g.get("validFrom")),cb.desc(g.get("id")));
        var count=cb.createQuery(Long.class);var cg=count.from(AccountRole.class);var ids=count.subquery(Long.class);var cr=ids.from(UserAccount.class);ids.select(cr.get("id")).where(visible.toPredicate(cr,count,cb));
        count.select(cb.count(cg)).where(cb.equal(cg.get("role"),r),cg.get("account").get("id").in(ids));
        var items=em.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList().stream().map(x->new GrantHistory(x.getId(),member(x.getAccount()),x.getValidFrom(),x.getValidTo(),x.getGrantedBy().getUsername(),x.getRevokedBy()==null?null:x.getRevokedBy().getUsername(),x.getHrAppointment()==null?null:x.getHrAppointment().getId(),x.getReason(),r.isActive())).toList();
        return new Page<>(items,em.createQuery(count).getSingleResult(),page,size);
    }
    public Page<AuditEntry> audit(Long roleId,String action,LocalDate from,LocalDate to,int page,int size,String username) {
        read(username);page(page,size);if(action!=null&&!Set.of("ROLE_CREATED","ROLE_CONFIGURED").contains(action))throw new BusinessRuleException("Action không hợp lệ.");
        if(from!=null&&to!=null&&from.isAfter(to))throw new BusinessRuleException("Khoảng ngày không hợp lệ.");
        if((from!=null&&(from.getYear()<1||from.getYear()>9999))||(to!=null&&(to.getYear()<1||to.getYear()>9999)))throw new BusinessRuleException("Ngày không hợp lệ.");
        String where=" where a.entityType='Role' and a.action in ('ROLE_CREATED','ROLE_CONFIGURED')";
        if(roleId!=null)where+=" and a.entityId=:id";if(action!=null)where+=" and a.action=:action";if(from!=null)where+=" and a.occurredAt>=:from";if(to!=null)where+=" and a.occurredAt<:to";
        var query=em.createQuery("from AuditLog a"+where+" order by a.occurredAt desc,a.id desc",AuditLog.class);var count=em.createQuery("select count(a) from AuditLog a"+where,Long.class);
        for(var q:List.of(query,count)){if(roleId!=null)q.setParameter("id",roleId);if(action!=null)q.setParameter("action",action);if(from!=null)q.setParameter("from",from.atStartOfDay());if(to!=null)q.setParameter("to",to.plusDays(1).atStartOfDay());}
        var items=query.setFirstResult(page*size).setMaxResults(size).getResultList().stream().map(e->{var before=e.getBeforeData()==null?Map.<String,String>of():e.getBeforeData().values();var after=e.getAfterData()==null?Map.<String,String>of():e.getAfterData().values();var r=em.find(Role.class,e.getEntityId());return new AuditEntry(e.getId(),e.getOccurredAt(),e.getActorUsername(),e.getEntityId(),r==null?after.get("code"):r.getCode(),e.getAction(),before,after,e.getReason());}).toList();return new Page<>(items,count.getSingleResult(),page,size);
    }
    private void page(int page,int size){if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)throw new BusinessRuleException("Phân trang không hợp lệ.");}
}
