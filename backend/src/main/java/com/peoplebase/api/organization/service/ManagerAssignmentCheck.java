package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.Team;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/** Structural preflight only. No grant, approval, vacancy reservation or lifecycle change. */
@Service
@RequiredArgsConstructor
public class ManagerAssignmentCheck {
    private final EntityManager em;
    private final AuthorizationService authorization;

    public record Result(LocalDate effectiveFrom, LocalDate effectiveTo, ManagementLevel requiredLevel,
                         boolean unitActive, boolean activeAtStart, boolean membershipCovered, boolean available) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result check(String username, Long employeeId, Long departmentId, Long teamId,
                        LocalDate from, LocalDate to) {
        var access = authorization.access(username);
        if (!access.covers("organization.view", null, new AuthorizationService.Location(teamId, departmentId))
                || !authorization.canEmployee(access, "employee.view", "employee.view_protected", employeeId, access.date())
                || !authorization.canEmployee(access, "employee.view", "employee.view_protected", employeeId, from)) {
            throw AuthorizationService.denied();
        }
        if (em.find(Employee.class, employeeId) == null) throw AuthorizationService.denied();
        return inspect(employeeId, departmentId, teamId, from, to);
    }

    Result inspect(Long employeeId, Long departmentId, Long teamId, LocalDate from, LocalDate to) {
        if (from == null || to != null && !to.isAfter(from)) {
            throw new BusinessRuleException("Ngày kết thúc nhiệm kỳ phải sau ngày bắt đầu.");
        }
        Department department = em.find(Department.class, departmentId);
        Team team = teamId == null ? null : em.find(Team.class, teamId);
        if (department == null || teamId != null && (team == null || !team.getDepartment().getId().equals(departmentId))) {
            throw new BusinessRuleException("Đơn vị quản lý không hợp lệ.");
        }
        var level = team == null ? ManagementLevel.DEPARTMENT_MANAGER : ManagementLevel.TEAM_MANAGER;
        boolean active = department.isActive() && (team == null || team.isActive());
        // Match V1 PERIOD foreign keys. Adjacent compatible rows can cover a single term.
        boolean covered = Boolean.TRUE.equals(em.createNativeQuery("""
                select coalesce(range_agg(a.effective_period) @> daterange(:start, cast(:stop as date), '[)'), false)
                from employee_assignments a
                where a.employee_id = :employee and a.management_level = :level and a.department_id = :department
                    and (cast(:team as bigint) is null or a.team_id = :team)
                """).setParameter("start", from).setParameter("stop", to)
                .setParameter("employee", employeeId).setParameter("level", level.name())
                .setParameter("department", departmentId).setParameter("team", teamId).getSingleResult());
        boolean activeAtStart = em.createQuery("""
                select count(p) from EmployeeStatusPeriod p join p.employee e
                where e.id = :employee and e.actualJoinDate <= :start
                and (e.terminationDate is null or e.terminationDate >= :start)
                and p.status = com.peoplebase.api.employee.enums.EmployeePeriodStatus.ACTIVE
                and p.effectiveFrom <= :start and (p.effectiveTo is null or p.effectiveTo > :start)
                """, Long.class).setParameter("employee", employeeId).setParameter("start", from).getSingleResult() > 0;
        boolean available = active && activeAtStart && covered && Boolean.TRUE.equals(em.createNativeQuery("""
                select not exists (select from manager_assignments m
                    where m.effective_period && daterange(:start, cast(:stop as date), '[)')
                    and (m.manager_id = :employee or m.department_id = :department or m.team_id = :team))
                """).setParameter("start", from).setParameter("stop", to)
                .setParameter("employee", employeeId).setParameter("department", team == null ? departmentId : null)
                .setParameter("team", teamId).getSingleResult());
        return new Result(from, to, level, active, activeAtStart, covered, available);
    }
}
