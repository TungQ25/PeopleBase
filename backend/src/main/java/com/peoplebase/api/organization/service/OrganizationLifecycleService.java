package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.entity.BaseEntity;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.organization.dto.OrganizationCommands.*;
import com.peoplebase.api.organization.entity.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
@Transactional
public class OrganizationLifecycleService {
    private final EntityManager em;
    private final AuthorizationService authorization;
    private final OrganizationMutationSupport mutations;

    @Transactional(readOnly=true)
    public DeactivationCheck check(Kind kind,Long id,Long departmentId,String username) {
        var access=authorize(kind,id,departmentId,username);
        return check(kind,entity(kind,id,departmentId),access.date());
    }

    public Deactivated deactivate(Kind kind,Long id,Long departmentId,Deactivate request,String username,String revision) {
        var access=authorize(kind,id,departmentId,username);
        request.validate();com.peoplebase.api.organization.dto.OrganizationCommands.requireRevision(revision);
        mutations.lockHierarchy();
        BaseEntity entity=entity(kind,id,departmentId);mutations.refresh(entity,revision);
        var checked=check(kind,entity,access.date());
        if(!checked.active()) throw new ConflictException("The record is already inactive. Reactivation is unavailable.");
        if(checked.approvedChanges()>0) throw new ConflictException("Đơn vị còn đề xuất biến động nhân sự đã duyệt chưa áp dụng.");
        if(!checked.allowed()) throw new ConflictException("Deactivation is blocked by active teams or current/future assignments. No records were changed.");
        var before=OrganizationMutationSupport.snapshot(entity);
        if(entity instanceof Department d)d.setActive(false);else if(entity instanceof Team t)t.setActive(false);else ((Position)entity).setActive(false);
        mutations.audit(access,kind.name()+"_DEACTIVATE",entity,before,request.reason().strip());
        return new Deactivated(id,false,OrganizationMutationSupport.revision(entity));
    }

    private AuthorizationService.Access authorize(Kind kind,Long id,Long departmentId,String username) {
        var access=authorization.access(username);
        boolean allowed=switch(kind) {
            case DEPARTMENT -> access.covers("department.update",null,new AuthorizationService.Location(null,id));
            case TEAM -> access.covers("team.update",null,new AuthorizationService.Location(id,departmentId));
            case POSITION -> access.hasOrganization("position.update");
        };
        if(!allowed)throw AuthorizationService.denied();return access;
    }

    private BaseEntity entity(Kind kind,Long id,Long departmentId) {
        BaseEntity value=switch(kind){case DEPARTMENT->em.find(Department.class,id);case TEAM->em.find(Team.class,id);case POSITION->em.find(Position.class,id);};
        if(value==null || value instanceof Team t&&!t.getDepartment().getId().equals(departmentId)) throw new ResourceNotFoundException("Organization record not found in this unit.");
        return value;
    }

    private DeactivationCheck check(Kind kind,BaseEntity entity,LocalDate date) {
        Long id=entity.getId();String name;boolean active;
        if(entity instanceof Department d){name=d.getName();active=d.isActive();}else if(entity instanceof Team t){name=t.getName();active=t.isActive();}else {var p=(Position)entity;name=p.getName();active=p.isActive();}
        String field=switch(kind){case DEPARTMENT->"department";case TEAM->"team";case POSITION->"position";};
        long teams=kind==Kind.DEPARTMENT?em.createQuery("select count(t) from Team t where t.department.id=:id and t.active=true",Long.class).setParameter("id",id).getSingleResult():0;
        long current=employees(field,id,date,false),future=employees(field,id,date,true);
        long managers=kind==Kind.POSITION?0:managers(kind,id,date,false),futureManagers=kind==Kind.POSITION?0:managers(kind,id,date,true);
        long plans=kind==Kind.POSITION ? 0 : ((Number)em.createNativeQuery("""
                select count(distinct w.id) from workflow_requests w
                join personnel_change_requests p on p.request_id=w.id
                join personnel_change_actions a on a.request_id=w.id
                where w.status='APPROVED' and w.request_type='PERSONNEL_CHANGE'
                and (:id=p.old_%1$s_id or :id=a.new_%1$s_id)
                """.formatted(field)).setParameter("id",id).getSingleResult()).longValue();
        return new DeactivationCheck(kind,id,name,active,OrganizationMutationSupport.revision(entity),teams,current,future,managers,futureManagers,plans);
    }
    private long employees(String field,Long id,LocalDate date,boolean future) {
        return em.createQuery("select count(a) from EmployeeAssignment a where a."+field+".id=:id and (a.effectiveTo is null or a.effectiveTo>:date) and a.effectiveFrom "+(future?">":"<=")+" :date",Long.class)
                .setParameter("id",id).setParameter("date",date).getSingleResult();
    }
    private long managers(Kind kind,Long id,LocalDate date,boolean future) {
        String unit=kind==Kind.DEPARTMENT?"(m.department.id=:id or t.department.id=:id)":"m.team.id=:id";
        return em.createQuery("select count(m) from ManagerAssignment m left join m.team t where "+unit+" and (m.effectiveTo is null or m.effectiveTo>:date) and m.effectiveFrom "+(future?">":"<=")+" :date",Long.class)
                .setParameter("id",id).setParameter("date",date).getSingleResult();
    }
}
