package com.peoplebase.api.auth.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.ManagementLevelPermission;
import com.peoplebase.api.auth.entity.Permission;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** UI-35 read projections. Level policy authority never implies Employee or Account read authority. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class ManagementLevelQuery {
    private final AuthorizationService authorization;
    private final EmployeeRepository employees;
    private final UserAccountRepository accounts;
    private final EntityManager em;

    public record PermissionOption(String code,String name,String module,boolean active) {}
    public record Link(String permission,DataScopeType scope,boolean mandatory,Long version,LocalDateTime updatedAt,String updatedBy) {}
    public record Level(ManagementLevel code,List<DataScopeType> allowedScopes,String revision,boolean canConfigure,
                        List<String> editablePermissions,List<Link> permissions,Long visibleEmployeeCount,boolean canViewEmployees) {}
    public record Directory(List<Level> levels,List<PermissionOption> permissions) {}
    public record Member(Long employeeId,String employeeCode,String fullName,String position,String department,String team,
                         boolean canViewAccount,AccountStatus accountStatus) {}
    public record Members(List<Member> items,long total,int page,int size) {}
    public enum ChangeType { GRANT, REVOKE, SCOPE_CHANGE, UNCHANGED }
    public record AuditEntry(Long id,LocalDateTime occurredAt,String actor,ManagementLevel level,String permission,
                             String beforeScope,String afterScope,ChangeType change,String reason) {}
    public record AuditPage(List<AuditEntry> items,long total,int page,int size) {}

    public Directory directory(String username) {
        Access access=readAccess(username);
        var catalog=catalog();
        return new Directory(Arrays.stream(ManagementLevel.values()).map(level->level(level,access,catalog)).toList(),catalog.stream()
                .filter(p->p.isActive()||!em.createQuery("select m.id from ManagementLevelPermission m where m.permission=:p",Long.class).setParameter("p",p).setMaxResults(1).getResultList().isEmpty())
                .map(p->new PermissionOption(p.getCode(),p.getName(),p.getModule(),p.isActive())).toList());
    }
    public Level detail(ManagementLevel code,String username) {return level(code,readAccess(username),catalog());}
    private Access readAccess(String username){Access access=authorization.access(username);authorization.requireOrganization(access,"role.view");return access;}
    List<Permission> catalog(){return em.createQuery("from Permission p order by p.code",Permission.class).getResultList();}
    List<ManagementLevelPermission> links(ManagementLevel level){return em.createQuery("select m from ManagementLevelPermission m join fetch m.permission where m.managementLevel=:level order by m.permission.code",ManagementLevelPermission.class).setParameter("level",level).getResultList();}
    public static List<DataScopeType> allowedScopes(ManagementLevel level){return switch(level){
        case EMPLOYEE->List.of(DataScopeType.SELF);case TEAM_MANAGER->List.of(DataScopeType.SELF,DataScopeType.TEAM);
        case DEPARTMENT_MANAGER->List.of(DataScopeType.SELF,DataScopeType.DEPARTMENT);case CEO->List.of(DataScopeType.SELF,DataScopeType.ORGANIZATION);};}
    private Level level(ManagementLevel level,Access access,List<Permission> catalog){
        var mappings=links(level);
        boolean canConfigure=access.hasOrganization("management_level.configure")&&(access.owner()||level!=access.level());
        var mandatory=mappings.stream().filter(ManagementLevelPermission::isMandatory).map(m->m.getPermission().getCode()).toList();
        var editable=canConfigure?catalog.stream().filter(Permission::isActive).filter(p->!mandatory.contains(p.getCode()))
                .filter(p->access.owner()||access.hasOrganization(p.getCode())).map(Permission::getCode).toList():List.<String>of();
        boolean viewEmployees=access.has("employee.view");
        return new Level(level,allowedScopes(level),revision(level,mappings,catalog),canConfigure,editable,
                mappings.stream().map(m->new Link(m.getPermission().getCode(),m.getScope(),m.isMandatory(),m.getVersion(),m.getUpdatedAt(),m.getUpdatedBy())).toList(),
                viewEmployees?employees.count(memberScope(level,access)):null,viewEmployees);
    }
    String revision(ManagementLevel level){return revision(level,links(level),catalog());}
    private String revision(ManagementLevel level,List<ManagementLevelPermission> mappings,List<Permission> catalog){
        Number last=(Number)em.createNativeQuery("SELECT coalesce(max(id),0) FROM audit_logs WHERE entity_type='ManagementLevel' AND action='LEVEL_PERMISSION_CONFIGURED' AND after_data->'values'->>'level'=:level")
                .setParameter("level",level.name()).getSingleResult();
        StringBuilder snapshot=new StringBuilder(level.name()).append('|').append(last.longValue());
        for(var m:mappings)snapshot.append('|').append(m.getId()).append(':').append(m.getVersion()).append(':').append(m.getPermission().getCode()).append(':').append(m.getScope()).append(':').append(m.isMandatory());
        for(var p:catalog)snapshot.append('|').append(p.getId()).append(':').append(p.getCode()).append(':').append(p.getVersion()).append(':').append(p.isActive());
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(snapshot.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private Specification<Employee> memberScope(ManagementLevel level,Access access){
        return authorization.employeeScope(access,"employee.view","employee.view_protected").and((e,q,cb)->{
            var sub=q.subquery(Long.class);var a=sub.from(EmployeeAssignment.class);
            return cb.exists(sub.select(a.get("id")).where(cb.equal(a.get("employee"),e),cb.equal(a.get("managementLevel"),level),
                    cb.lessThanOrEqualTo(a.get("effectiveFrom"),access.date()),cb.or(cb.isNull(a.get("effectiveTo")),cb.greaterThan(a.get("effectiveTo"),access.date()))));
        });
    }
    public Members members(ManagementLevel level,int page,int size,String username){
        Access access=readAccess(username);if(!access.has("employee.view"))throw AuthorizationService.denied();validatePage(page,size);
        var result=employees.findAll(memberScope(level,access),PageRequest.of(page,size,Sort.by("firstName","lastName","id")));
        var items=result.getContent().stream().map(e->{
            var a=em.createQuery("from EmployeeAssignment a where a.employee=:e and a.effectiveFrom<=:date and (a.effectiveTo is null or a.effectiveTo>:date)",EmployeeAssignment.class)
                    .setParameter("e",e).setParameter("date",access.date()).getSingleResult();
            boolean viewAccount=authorization.canEmployee(access,"account.view","account.manage_protected",e.getId(),access.date());
            return new Member(e.getId(),e.getEmployeeCode(),e.getFullName(),a.getPosition().getName(),a.getDepartment()==null?null:a.getDepartment().getName(),
                    a.getTeam()==null?null:a.getTeam().getName(),viewAccount,viewAccount?accounts.findByEmployeeId(e.getId()).map(account->account.getStatus()).orElse(null):null);
        }).toList();return new Members(items,result.getTotalElements(),page,size);
    }
    public AuditPage audit(ManagementLevel level,ChangeType change,LocalDate from,LocalDate to,int page,int size,String username){
        readAccess(username);validatePage(page,size);if(from!=null&&to!=null&&from.isAfter(to))throw new BusinessRuleException("Khoảng ngày không hợp lệ.");
        String type="CASE WHEN coalesce(after_data->'values'->>'scope','REMOVED')='REMOVED' THEN 'REVOKE' WHEN before_data->'values'->>'scope' IS NULL THEN 'GRANT' WHEN before_data->'values'->>'scope'=after_data->'values'->>'scope' THEN 'UNCHANGED' ELSE 'SCOPE_CHANGE' END";
        String where=" WHERE entity_type='ManagementLevel' AND action='LEVEL_PERMISSION_CONFIGURED'";
        if(level!=null)where+=" AND after_data->'values'->>'level'=:level";
        if(change!=null)where+=" AND ("+type+")=:change";
        if(from!=null)where+=" AND occurred_at>=:fromTime";
        if(to!=null)where+=" AND occurred_at<:toTime";
        var query=em.createNativeQuery("SELECT * FROM audit_logs"+where+" ORDER BY occurred_at DESC,id DESC",AuditLog.class);
        var count=em.createNativeQuery("SELECT count(*) FROM audit_logs"+where);
        for(var q:List.of(query,count)){if(level!=null)q.setParameter("level",level.name());if(change!=null)q.setParameter("change",change.name());if(from!=null)q.setParameter("fromTime",from.atStartOfDay());if(to!=null)q.setParameter("toTime",to.plusDays(1).atStartOfDay());}
        @SuppressWarnings("unchecked") List<AuditLog> events=query.setFirstResult(page*size).setMaxResults(size).getResultList();
        return new AuditPage(events.stream().map(event->{var before=event.getBeforeData()==null?Map.<String,String>of():event.getBeforeData().values();var after=event.getAfterData().values();
            String previous=before.get("scope"),next=after.get("scope");ChangeType kind="REMOVED".equals(next)?ChangeType.REVOKE:previous==null?ChangeType.GRANT:previous.equals(next)?ChangeType.UNCHANGED:ChangeType.SCOPE_CHANGE;
            return new AuditEntry(event.getId(),event.getOccurredAt(),event.getActorUsername(),ManagementLevel.valueOf(after.get("level")),after.get("permission"),previous,"REMOVED".equals(next)?null:next,kind,event.getReason());}).toList(),((Number)count.getSingleResult()).longValue(),page,size);
    }
    private void validatePage(int page,int size){if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)throw new BusinessRuleException("Phân trang không hợp lệ.");}
}
