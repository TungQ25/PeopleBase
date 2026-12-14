package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.organization.dto.OrganizationStructure.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.Team;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** Organization catalog access never implies access to employee identities or protected targets. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrganizationStructureService {
    private final AuthorizationService authorization;
    private final DepartmentService departments;
    private final EmployeeAssignmentService assignments;
    private final EntityManager em;

    public List<DepartmentEntry> directory(String username) {
        var access = authorization.access(username);
        if (!access.has("organization.view")) throw AuthorizationService.denied();
        return departments.getAll(null, username).stream().filter(d -> coversDepartment(access, d.id()))
                .map(d -> new DepartmentEntry(d, manager(access, d.id(), null), count(access, d.id(), null),
                        teams(access, d.id()).size())).toList();
    }

    public DepartmentDetail department(Long id, String username) {
        var access = authorization.access(username);
        if (!coversDepartment(access, id)) throw AuthorizationService.denied();
        var department = departments.getById(id, username);
        var employees = employees(access, id, null);
        return new DepartmentDetail(department, access.date(), manager(access, id, null),
                access.has("employee.view") ? (long) employees.size() : null, teams(access, id), employees,
                department.active() && access.covers("team.create",null,new AuthorizationService.Location(null,id)));
    }

    public TeamDetail team(Long departmentId, Long teamId, String username) {
        var access = authorization.access(username);
        if (!covers(access, teamId, departmentId)) throw AuthorizationService.denied();
        Team team = em.find(Team.class, teamId);
        if (team == null || !team.getDepartment().getId().equals(departmentId))
            throw new ResourceNotFoundException("Team does not belong to this department.");
        return new TeamDetail(teamView(access, team), access.date(), employees(access, departmentId, teamId));
    }

    private boolean covers(AuthorizationService.Access access, Long team, Long department) {
        return access.covers("organization.view", null, new AuthorizationService.Location(team, department));
    }

    private boolean coversDepartment(AuthorizationService.Access access, Long department) {
        return covers(access, department.equals(access.teamDepartmentId()) ? access.teamId() : null, department);
    }

    private List<TeamView> teams(AuthorizationService.Access access, Long department) {
        return em.createQuery("select t from Team t where t.department.id = :id order by t.name, t.id", Team.class)
                .setParameter("id", department).getResultList().stream()
                .filter(t -> covers(access, t.getId(), department)).map(t -> teamView(access, t)).toList();
    }

    private TeamView teamView(AuthorizationService.Access access, Team team) {
        return new TeamView(team.getId(), team.getCode(), team.getName(), team.getDescription(), team.isActive(),
                team.getDepartment().getId(), team.getVersion(), manager(access, team.getDepartment().getId(), team.getId()),
                count(access, team.getDepartment().getId(), team.getId()),OrganizationMutationSupport.revision(team),
                access.covers("team.update",null,new AuthorizationService.Location(team.getId(),team.getDepartment().getId())));
    }

    private Long count(AuthorizationService.Access access, Long department, Long team) {
        return access.has("employee.view") ? (long) employees(access, department, team).size() : null;
    }

    private List<EmployeePreview> employees(AuthorizationService.Access access, Long department, Long team) {
        if (!access.has("employee.view")) return List.of();
        return em.createQuery("""
                select a from EmployeeAssignment a join fetch a.employee e join fetch a.position
                where a.department.id = :department and (:team is null or a.team.id = :team)
                and a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)
                order by e.lastName, e.firstName, e.id
                """, EmployeeAssignment.class).setParameter("department", department).setParameter("team", team)
                .setParameter("date", access.date()).getResultList().stream()
                .filter(a -> authorization.canEmployee(access, "employee.view", "employee.view_protected", a.getEmployee().getId(), access.date()))
                .map(a -> new EmployeePreview(a.getEmployee().getId(), a.getEmployee().getEmployeeCode(),
                        a.getEmployee().getFirstName() + " " + a.getEmployee().getLastName(), a.getPosition().getName(),
                        a.getManagementLevel().name(), a.getEmployee().getStatus().name())).toList();
    }

    private Manager manager(AuthorizationService.Access access, Long department, Long team) {
        return office(access, department, team, access.date()).manager();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Leadership leadership(String username, LocalDate requested) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, "organization.view");
        LocalDate date = requested == null ? access.date() : requested;
        Long hr = em.createQuery("select d.id from Department d where d.hrDepartment = true", Long.class)
                .getResultStream().findFirst().orElse(null);
        var ceo = assignments.effectiveCeo(date)
                .map(a -> visibleOffice(access, date, a.getEmployee(), null, a.getEffectiveFrom(), a.getEffectiveTo()))
                .orElseGet(() -> vacant(access, null, null));
        return new Leadership(date, ceo, hr, hr == null ? vacant(access, null, null) : office(access, hr, null, date));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Office officeAt(String username, Long department, Long team, LocalDate requested) {
        var access = authorization.access(username);
        if (!covers(access, team, department)) throw AuthorizationService.denied();
        if (team == null) {
            if (em.find(Department.class, department) == null) throw AuthorizationService.denied();
        } else {
            Team unit = em.find(Team.class, team);
            if (unit == null || !unit.getDepartment().getId().equals(department)) throw AuthorizationService.denied();
        }
        return office(access, department, team, requested == null ? access.date() : requested);
    }

    private Office office(AuthorizationService.Access access, Long department, Long team, LocalDate date) {
        // Repository accepts either unit key. Never match the parent in a team lookup.
        return assignments.effectiveOffice(team == null ? department : null, team, date)
                .map(m -> visibleOffice(access, date, m.getManager(), m.getId(), m.getEffectiveFrom(), m.getEffectiveTo()))
                .orElseGet(() -> vacant(access, department, team));
    }

    private Office vacant(AuthorizationService.Access access, Long department, Long team) {
        // A grant for a different unit must not reveal a vacancy or a change in occupancy here.
        boolean visible = access.covers("employee.view", null, new AuthorizationService.Location(team, department));
        return new Office(new Manager(visible ? "UNASSIGNED" : "NOT_AUTHORIZED", null, null),
                null, null, null);
    }

    private Office visibleOffice(AuthorizationService.Access access, LocalDate date, Employee employee, Long appointmentId,
                                 LocalDate from, LocalDate to) {
        if (!authorization.canEmployee(access, "employee.view", "employee.view_protected", employee.getId(), date)) {
            return new Office(new Manager("NOT_AUTHORIZED", null, null), null, null, null);
        }
        return new Office(new Manager("ASSIGNED", employee.getId(), employee.getFullName()), appointmentId, from, to);
    }
}
