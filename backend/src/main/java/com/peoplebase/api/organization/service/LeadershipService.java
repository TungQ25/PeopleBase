package com.peoplebase.api.organization.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.dto.LeadershipCommands.*;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Service
@Transactional
@RequiredArgsConstructor
public class LeadershipService {
    private final EntityManager em;
    private final LeadershipGuard guard;
    private final OrganizationMutationSupport mutations;
    private final EmployeeAssignmentService assignments;
    private final ManagerAssignmentCheck check;
    private final RoleAdministrationService roles;
    private final Clock clock;
    private final Validator validator;

    private void validate(Command input) {
        if (input == null || !validator.validate(input).isEmpty())
            throw new BusinessRuleException("Quyết định cần dữ liệu hợp lệ, lý do và xác nhận.");
    }

    public void designate(Long id, DesignateHr input, String revision, String username) {
        validate(input);
        Access actor = guard.lock(username, "department.designate_hr", id, null, revision);
        Department department = department(id);
        if (em.createQuery("select count(d) from Department d where d.hrDepartment = true", Long.class)
                .getSingleResult() != 0) throw new ConflictException("Đã có phòng nhân sự.");
        // Only department managers acquire HR Head semantics from this flag.
        if (em.createQuery("select count(m) from ManagerAssignment m where m.department.id = :id", Long.class)
                .setParameter("id", id).getSingleResult() != 0)
            throw new ConflictException("Phòng đã có quyết định bổ nhiệm trưởng phòng.");
        var before = OrganizationMutationSupport.snapshot(department);
        department.setHrDepartment(true);
        mutations.audit(actor, "HR_DEPARTMENT_DESIGNATED", department, before, input.reason().strip());
    }

    public OfficeDecision appoint(Long id, Appoint input, String revision, String username) {
        validate(input);
        Long employee = input.employeeId();
        Access actor = guard.lock(username, "manager_assignment.appoint", id, employee, revision);
        Department department = department(id);
        boolean hr = department.isHrDepartment() && input.teamId() == null;
        checkHr(actor, hr, input.confirmHrManagerGrant());
        LocalDate from = input.effectiveFrom(), to = input.effectiveTo();
        if (from.isBefore(actor.date()) || to != null && !to.isAfter(from))
            throw new BusinessRuleException("Khoảng bổ nhiệm không hợp lệ hoặc đã bắt đầu trong quá khứ.");

        var source = assignment(employee, id, input.teamId(), actor.date());
        var level = input.teamId() == null ? ManagementLevel.DEPARTMENT_MANAGER : ManagementLevel.TEAM_MANAGER;
        if (source.getEmployee().getStatus() != EmployeeStatus.ACTIVE
                || source.getManagementLevel() != ManagementLevel.EMPLOYEE && source.getManagementLevel() != level)
            throw new BusinessRuleException("Nhân viên phải đang làm việc và có cấp phù hợp.");
        if (source.getReportingProfile() != null)
            throw new ConflictException("Không thể thay đổi tuyến báo cáo riêng qua lệnh bổ nhiệm.");
        if (source.getEffectiveTo() != null || em.createQuery("""
                select count(a) from EmployeeAssignment a where a.employee.id = :employee and a.effectiveFrom > :day
                """, Long.class).setParameter("employee", employee).setParameter("day", actor.date()).getSingleResult() > 0)
            throw new ConflictException("Phân công đã có mốc kết thúc hoặc quyết định tương lai.");
        var initial = check.inspect(employee, id, input.teamId(), from, to);
        if (!initial.unitActive() || !initial.activeAtStart() || !source.getTeam().isActive()
                || !source.getPosition().isActive())
            throw new BusinessRuleException("Nhân viên hoặc đơn vị không đủ điều kiện bổ nhiệm.");
        if (em.createQuery("""
                select count(m) from ManagerAssignment m where m.manager.id = :employee
                and (m.effectiveTo is null or m.effectiveTo > :start)
                """, Long.class).setParameter("employee", employee).setParameter("start", from).getSingleResult() > 0)
            throw new ConflictException("Nhân viên đã có nhiệm kỳ xung đột.");

        String reason = input.reason().strip();
        var before = snapshot(source);
        var active = startLevel(source, level, from, to, reason);
        if (to != null) revision(active, ManagementLevel.EMPLOYEE, to, null, reason);
        em.flush();
        // Validate the revised PERIOD coverage and the vacancy again before inserting the dependent row.
        if (!check.inspect(employee, id, input.teamId(), from, to).available())
            throw new ConflictException("Nhiệm kỳ bị trùng hoặc không được phân công bao phủ.");
        var term = new ManagerAssignment();
        term.setManager(source.getEmployee());
        if (input.teamId() == null) term.setDepartment(department);
        else term.setTeam(source.getTeam());
        term.setManagementLevel(level);
        term.setEffectiveFrom(from);
        term.setEffectiveTo(to);
        em.persist(term);
        em.flush();
        Long grant = hr ? roles.decideHrGrant(username, term, null, input.confirmHrManagerGrant(), reason) : null;
        return finish(actor, "MANAGER_APPOINTED", term, active, before, grant, reason);
    }

    public OfficeDecision terminate(Long id, Long appointmentId, Terminate input, String revision, String username) {
        validate(input);
        Access actor = guard.lock(username, "manager_assignment.terminate", id, input.employeeId(), revision);
        Department department = department(id);
        var term = em.find(ManagerAssignment.class, appointmentId);
        if (term == null || !term.getManager().getId().equals(input.employeeId())
                || term.getPersonnelActionId() != null || term.getSourceRequestId() != null
                || !id.equals(term.getTeam() == null ? term.getDepartment().getId() : term.getTeam().getDepartment().getId()))
            throw new ConflictException("Không tìm thấy nhiệm kỳ độc lập phù hợp.");
        Long team = term.getTeam() == null ? null : term.getTeam().getId();
        boolean hr = department.isHrDepartment() && team == null;
        checkHr(actor, hr, input.confirmHrManagerEnd());
        LocalDate end = input.effectiveTo();
        if (end.isBefore(actor.date()) || !end.isAfter(term.getEffectiveFrom())
                || term.getEffectiveTo() != null && !end.isBefore(term.getEffectiveTo()))
            throw new BusinessRuleException("Ngày kết thúc phải rút ngắn nhiệm kỳ và không được trong quá khứ.");
        var active = assignment(input.employeeId(), id, team, term.getEffectiveFrom());
        if (!"MANAGER_APPOINTMENT".equals(active.getProvenance())
                || active.getManagementLevel() != term.getManagementLevel()
                || !active.getEffectiveFrom().equals(term.getEffectiveFrom())
                || !Objects.equals(active.getEffectiveTo(), term.getEffectiveTo()))
            throw new ConflictException("Nguồn phân công không khớp quyết định bổ nhiệm độc lập.");
        var before = snapshot(active);
        String reason = input.reason().strip();
        Long grant = hr ? roles.decideHrGrant(username, term, end, input.confirmHrManagerEnd(), reason) : null;
        // Shrink the dependent interval first. Never move or remove a scheduled return to EMPLOYEE.
        LocalDate previousEnd = term.getEffectiveTo();
        term.setEffectiveTo(end);
        em.flush();
        active.setEffectiveTo(end);
        em.flush();
        var restored = revision(active, ManagementLevel.EMPLOYEE, end, previousEnd, reason);
        return finish(actor, "MANAGER_TERMINATED", term, restored, before, grant, reason);
    }

    private Department department(Long id) {
        Department d = em.find(Department.class, id);
        if (d == null || !d.isActive()) throw new BusinessRuleException("Phòng ban không hoạt động.");
        return d;
    }

    private void checkHr(Access actor, boolean hr, Boolean confirmation) {
        if (hr && (!actor.hasOrganization("employee.update_protected")
                || !actor.hasOrganization("account.manage_protected") || !actor.hasOrganization("role.assign")))
            throw AuthorizationService.denied();
        if (hr != Boolean.TRUE.equals(confirmation))
            throw new BusinessRuleException("Xác nhận HR_MANAGER phải khớp quyết định Trưởng phòng Nhân sự.");
    }

    private EmployeeAssignment assignment(Long employee, Long department, Long team, LocalDate date) {
        var a = assignments.effectiveAssignment(employee, date);
        if (a == null || a.getDepartment() == null || !department.equals(a.getDepartment().getId())
                || a.getTeam() == null || team != null && !team.equals(a.getTeam().getId()))
            throw new BusinessRuleException("Phân công nhân viên không thuộc đơn vị đã chọn.");
        return a;
    }

    private EmployeeAssignment startLevel(EmployeeAssignment source, ManagementLevel level, LocalDate from,
                                          LocalDate to, String reason) {
        if (source.getEffectiveFrom().equals(from)) {
            // A new employee's first business day has no prior nonempty date interval.
            if (!"EMPLOYEE_CREATION".equals(source.getProvenance()) || source.getSourceRequestId() != null
                    || source.getPersonnelActionId() != null)
                throw new ConflictException("Không thể thay thế phân công đã quyết định trong ngày.");
            source.setEffectiveTo(to);
            stamp(source, level, reason);
            // An IDENTITY insert of the return row runs immediately, before deferred dirty updates.
            em.flush();
            return source;
        }
        source.setEffectiveTo(from);
        em.flush();
        return revision(source, level, from, to, reason);
    }

    private EmployeeAssignment revision(EmployeeAssignment source, ManagementLevel level, LocalDate from,
                                        LocalDate to, String reason) {
        var row = new EmployeeAssignment();
        row.setEmployee(source.getEmployee());
        row.setDepartment(source.getDepartment());
        row.setTeam(source.getTeam());
        row.setPosition(source.getPosition());
        row.setEffectiveFrom(from);
        row.setEffectiveTo(to);
        stamp(row, level, reason);
        em.persist(row);
        return row;
    }

    private void stamp(EmployeeAssignment row, ManagementLevel level, String reason) {
        row.setManagementLevel(level);
        row.setObservedAt(clock.instant());
        row.setProvenance(level == ManagementLevel.EMPLOYEE ? "MANAGER_TERM_END" : "MANAGER_APPOINTMENT");
        row.setReason(reason);
    }

    private Map<String, String> snapshot(EmployeeAssignment a) {
        var result = new LinkedHashMap<String, String>();
        result.put("assignmentId", a.getId().toString());
        result.put("source", a.getProvenance());
        result.put("employeeId", a.getEmployee().getId().toString());
        result.put("departmentId", a.getDepartment().getId().toString());
        result.put("teamId", a.getTeam().getId().toString());
        result.put("positionId", a.getPosition().getId().toString());
        result.put("managementLevel", a.getManagementLevel().name());
        result.put("effectiveFrom", a.getEffectiveFrom().toString());
        result.put("effectiveTo", Objects.toString(a.getEffectiveTo(), "OPEN"));
        return result;
    }

    private OfficeDecision finish(Access actor, String action, ManagerAssignment term, EmployeeAssignment assignment,
                                  Map<String, String> before, Long grant, String reason) {
        var after = snapshot(assignment);
        after.put("appointmentFrom", term.getEffectiveFrom().toString());
        after.put("appointmentTo", Objects.toString(term.getEffectiveTo(), "OPEN"));
        if (grant != null) after.put("hrManagerGrantId", grant.toString());
        guard.audit(actor, action, "ManagerAssignment", term.getId(), before, after, reason);
        return new OfficeDecision(term.getId(), term.getManager().getId(), assignment.getDepartment().getId(),
                term.getTeam() == null ? null : term.getTeam().getId(), term.getManagementLevel(),
                term.getEffectiveFrom(), term.getEffectiveTo(), grant);
    }
}
