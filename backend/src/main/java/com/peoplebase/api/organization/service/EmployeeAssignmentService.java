package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.organization.entity.Team;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.enums.ReportingProfile;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import com.peoplebase.api.organization.repository.ManagerAssignmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class EmployeeAssignmentService {
    private final EmployeeAssignmentRepository assignments;
    private final ManagerAssignmentRepository managers;
    private final EntityManager entityManager;
    private final AuthorizationService authorization;

    @Transactional(propagation = Propagation.MANDATORY)
    public void createInitial(Employee employee, Long departmentId, Long teamId, Long positionId,
                              ReportingProfile profile, LocalDate effectiveFrom, Instant observedAt) {
        Department department = entityManager.find(Department.class, departmentId, LockModeType.PESSIMISTIC_READ);
        if (department == null || !department.isActive()) {
            throw invalid("departmentId", "Phòng ban không hợp lệ hoặc đã ngừng hoạt động.");
        }
        Team team = entityManager.find(Team.class, teamId, LockModeType.PESSIMISTIC_READ);
        if (team == null || !team.getDepartment().getId().equals(departmentId)) {
            throw invalid("teamId", "Nhóm phải thuộc phòng ban đã chọn.");
        }
        if (!team.isActive()) {
            throw invalid("teamId", "Nhóm đã ngừng hoạt động.");
        }
        if (profile == ReportingProfile.HR_SPECIALIST && !department.isHrDepartment()) {
            throw new BusinessRuleException("Tuyến báo cáo HR Specialist chỉ áp dụng trong phòng Nhân sự.");
        }
        createAssignment(employee, department, team, positionId, profile, effectiveFrom, observedAt,
                "Phân công ban đầu khi tạo hồ sơ nhân viên", ManagementLevel.EMPLOYEE);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void createCeoAssignment(Employee employee, Long positionId, LocalDate date, Instant observedAt, String reason) {
        createAssignment(employee, null, null, positionId, null, date, observedAt, reason, ManagementLevel.CEO);
    }

    private void createAssignment(Employee employee, Department department, Team team, Long positionId,
                                  ReportingProfile profile, LocalDate effectiveFrom, Instant observedAt,
                                  String reason, ManagementLevel level) {
        Position position = entityManager.find(Position.class, positionId, LockModeType.PESSIMISTIC_READ);
        if (position == null) {
            throw new ResourceNotFoundException("Không tìm thấy chức danh id=" + positionId);
        }
        if (!position.isActive()) {
            throw invalid("positionId", "Chức danh đã ngừng hoạt động.");
        }

        EmployeeAssignment assignment = new EmployeeAssignment();
        assignment.setEmployee(employee);
        assignment.setDepartment(department);
        assignment.setTeam(team);
        assignment.setPosition(position);
        assignment.setManagementLevel(level);
        assignment.setReportingProfile(profile);
        assignment.setEffectiveFrom(effectiveFrom);
        assignment.setObservedAt(observedAt);
        assignment.setProvenance("EMPLOYEE_CREATION");
        assignment.setReason(reason);
        assignments.saveAndFlush(assignment);
    }

    private static BusinessRuleException invalid(String field, String message) {
        return new BusinessRuleException(message, java.util.Map.of(field, message));
    }

    public record TeamOption(Long id, String name, boolean canProvision) {}

    @Transactional(readOnly = true)
    public List<TeamOption> listTeams(Long departmentId, String username) {
        var access = authorization.access(username);
        boolean entireDepartment = access.covers("employee.create", null,
                new AuthorizationService.Location(null, departmentId));
        Long onlyTeam = entireDepartment ? null : access.teamId();
        if (!entireDepartment && (onlyTeam == null || !departmentId.equals(access.teamDepartmentId())
                || !access.covers("employee.create", null, new AuthorizationService.Location(onlyTeam, departmentId)))) {
            throw AuthorizationService.denied();
        }
        return entityManager.createQuery("""
                select t from Team t where t.department.id = :departmentId and t.active = true and t.department.active = true
                and (:teamId is null or t.id = :teamId)
                order by t.name, t.id
                """, Team.class).setParameter("departmentId", departmentId).setParameter("teamId", onlyTeam).getResultList().stream()
                .map(team -> new TeamOption(team.getId(), team.getName(), access.covers("account.provision", null,
                        new AuthorizationService.Location(team.getId(), departmentId)))).toList();
    }

    public EmployeeAssignment effectiveAssignment(Long employeeId, LocalDate date) {
        return assignments.findEffective(employeeId, date).orElse(null);
    }

    public boolean isProtectedTarget(EmployeeAssignment assignment, LocalDate date) {
        if (assignment == null) {
            return false;
        }
        return assignment.getManagementLevel() == ManagementLevel.CEO
                || (assignment.getManagementLevel() == ManagementLevel.DEPARTMENT_MANAGER
                && assignment.getDepartment().isHrDepartment()
                && assignment.getEmployee().getId().equals(id(managerOf(assignment.getDepartment().getId(), null, date))));
    }

    public ReportingLine reportingLine(EmployeeAssignment assignment, LocalDate date) {
        if (assignment == null || assignment.getManagementLevel() == ManagementLevel.CEO) {
            return new ReportingLine(null, null, null);
        }
        Employee ceo = effectiveCeo(date).map(EmployeeAssignment::getEmployee).orElse(null);
        if (assignment.getManagementLevel() == ManagementLevel.DEPARTMENT_MANAGER) {
            return new ReportingLine(ceo, null, null);
        }

        Employee departmentManager = managerOf(assignment.getDepartment().getId(), null, date);
        if (assignment.getManagementLevel() == ManagementLevel.TEAM_MANAGER
                || assignment.getReportingProfile() == ReportingProfile.HR_SPECIALIST) {
            return new ReportingLine(departmentManager, ceo, null);
        }
        Employee teamManager = managerOf(null, assignment.getTeam().getId(), date);
        return new ReportingLine(teamManager, departmentManager, ceo);
    }

    Optional<EmployeeAssignment> effectiveCeo(LocalDate date) {
        return assignments.findEffectiveByLevel(ManagementLevel.CEO, date)
                .filter(a -> employedOn(a.getEmployee(), date));
    }

    Optional<ManagerAssignment> effectiveOffice(Long departmentId, Long teamId, LocalDate date) {
        return managers.findEffectiveForUnit(departmentId, teamId, date).filter(a -> holdsOffice(a, date));
    }

    private Employee managerOf(Long departmentId, Long teamId, LocalDate date) {
        return effectiveOffice(departmentId, teamId, date).map(ManagerAssignment::getManager).orElse(null);
    }

    private boolean holdsOffice(ManagerAssignment office, LocalDate date) {
        Employee manager = office.getManager();
        EmployeeAssignment assignment = effectiveAssignment(manager.getId(), date);
        if (assignment == null || assignment.getManagementLevel() != office.getManagementLevel()
                || !employedOn(manager, date)) {
            return false;
        }
        return switch (office.getManagementLevel()) {
            case TEAM_MANAGER -> assignment.getTeam().getId().equals(office.getTeam().getId());
            case DEPARTMENT_MANAGER -> assignment.getDepartment().getId().equals(office.getDepartment().getId());
            default -> false;
        };
    }

    private boolean employedOn(Employee employee, LocalDate date) {
        return employee.getActualJoinDate() != null && !employee.getActualJoinDate().isAfter(date)
                && (employee.getTerminationDate() == null || !date.isAfter(employee.getTerminationDate()));
    }

    private Long id(Employee employee) {
        return employee == null ? null : employee.getId();
    }

    public record ReportingLine(Employee m1, Employee m2, Employee m3) {
    }
}
