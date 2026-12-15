package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.organization.dto.OrganizationCommands.*;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.Team;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
public class TeamService {
    private final EntityManager em;
    private final AuthorizationService authorization;
    private final OrganizationMutationSupport mutations;

    public TeamResponse create(Long departmentId, TeamCreate request, String username, String revision) {
        var access=authorization.access(username);
        if (!access.covers("team.create",null,new AuthorizationService.Location(null,departmentId))) throw AuthorizationService.denied();
        com.peoplebase.api.organization.dto.OrganizationCommands.requireRevision(revision);
        mutations.lockHierarchy();
        Department parent=em.find(Department.class,departmentId);
        if(parent==null) throw new ResourceNotFoundException("Department not found.");
        mutations.refresh(parent,revision);
        if(!parent.isActive()) throw new ConflictException("The parent department must be active.");
        String code=TextNormalizer.required(request.code());
        // V1 uniqueness is (department_id, code), case sensitive; do not invent a global/code regex rule.
        if(em.createQuery("select count(t) from Team t where t.department.id=:department and t.code=:code",Long.class)
                .setParameter("department",departmentId).setParameter("code",code).getSingleResult()>0)
            throw new DuplicateResourceException("Team code already exists in this department.");
        Team team=new Team();team.setDepartment(parent);team.setCode(code);team.setName(TextNormalizer.required(request.name()));
        team.setDescription(TextNormalizer.nullable(request.description()));team.setActive(true);em.persist(team);
        mutations.audit(access,"TEAM_CREATE",team,Map.of());
        return response(team,access);
    }

    public TeamResponse update(Long departmentId, Long id, TeamUpdate request, String username, String revision) {
        var access=authorization.access(username);
        if(!access.covers("team.update",null,new AuthorizationService.Location(id,departmentId))) throw AuthorizationService.denied();
        com.peoplebase.api.organization.dto.OrganizationCommands.requireRevision(revision);
        mutations.lockHierarchy();
        Team team=em.find(Team.class,id);
        if(team==null || !team.getDepartment().getId().equals(departmentId)) throw new ResourceNotFoundException("Team does not belong to this department.");
        mutations.refresh(team,revision);
        if(request.code()!=null&&!request.code().equals(team.getCode())) throw new BusinessRuleException("Team code is immutable.",Map.of("code","Code cannot be changed."));
        if(request.departmentId()!=null&&!request.departmentId().equals(departmentId)) throw new BusinessRuleException("Team department is immutable.",Map.of("departmentId","Department cannot be changed."));
        var before=OrganizationMutationSupport.snapshot(team);
        team.setName(TextNormalizer.required(request.name()));team.setDescription(TextNormalizer.nullable(request.description()));
        mutations.audit(access,"TEAM_UPDATE",team,before);
        return response(team,access);
    }

    private TeamResponse response(Team t,AuthorizationService.Access access) {
        return new TeamResponse(t.getId(),t.getCode(),t.getName(),t.getDescription(),t.isActive(),t.getDepartment().getId(),
                t.getVersion(),OrganizationMutationSupport.revision(t),access.covers("team.update",null,new AuthorizationService.Location(t.getId(),t.getDepartment().getId())));
    }
}
