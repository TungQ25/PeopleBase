package com.peoplebase.api.leave.service;

import com.peoplebase.api.attendance.repository.AssignmentSourceRepository;
import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.LeavePolicyAssignmentRepository;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LeaveAssignmentChecks {
    private final JdbcTemplate jdbc;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final ScheduleAssignmentEmployeeLock locks;
    private final AssignmentSourceRepository sources;
    private final EmployeeAssignmentRepository placements;
    private final LeavePolicyAssignmentRepository assignments;
    private final EntityManager em;

    record Check(String status, String issue) {}
    record Due(Long id, Long employee, LocalDate from) {}

    String eligibility(Long id, LocalDate date) {
        var e = em.find(Employee.class, id);
        em.refresh(e);
        if (e.getActualJoinDate() == null || e.getActualJoinDate().isAfter(date) || e.getOnboardingClosedAt() != null
                || (e.getStatus() != EmployeeStatus.ACTIVE && e.getStatus() != EmployeeStatus.TEMPORARILY_INACTIVE))
            return "EMPLOYEE_INELIGIBLE";
        if (placements.findEffective(id, date).map(p -> p.getManagementLevel() == ManagementLevel.CEO).orElse(false))
            return "CEO_INELIGIBLE";
        var dates = sources.approvedLastWorkingDates(id);
        if (sources.hasUnpublishedPlan(id, date) || dates.size() > 1 || dates.stream()
                .anyMatch(d -> d.getLastWorkingDate() == null || date.isAfter(d.getLastWorkingDate())))
            return "LIFECYCLE_CONFLICT";
        return null;
    }

    void register(Long id, Long previous) {
        jdbc.update("insert into leave_assignment_checks(assignment_id,previous_id) values (?,?)", id, previous);
    }

    Check status(Long id) {
        return jdbc.query("""
                select checked_at,blocking_issue from leave_assignment_checks where assignment_id=?
                """, (rs,n) -> new Check(rs.getTimestamp(1) == null ? "PENDING"
                : rs.getString(2) == null ? "VERIFIED" : "BLOCKED", rs.getString(2)), id)
                .stream().findFirst().orElse(new Check("NOT_REQUIRED", null));
    }

    List<Due> pending() {
        return jdbc.query("""
                select a.id,a.employee_id,a.effective_from from leave_assignment_checks c
                join leave_policy_assignments a on a.id=c.assignment_id
                where c.checked_at is null order by a.effective_from,a.id limit 100
                """, (rs,n) -> new Due(rs.getLong(1), rs.getLong(2), rs.getObject(3, LocalDate.class)));
    }

    LocalDate today() {
        return calendar.businessDate(clock.instant());
    }

    // Each activation commits independently. Concurrent nodes recheck under the same locks as the writer.
    @Transactional
    public void verify(Due due) {
        locks.lock(due.employee());
        var type = em.find(LeaveType.class, LeavePolicyGuard.ANNUAL, LockModeType.PESSIMISTIC_WRITE);
        var now = calendar.lockBusinessDate(clock);
        if (due.from().isAfter(now.date()) || !status(due.id()).status().equals("PENDING")) return;
        var selected = assignments.findEffectiveAt(due.employee(), due.from());
        String issue = eligibility(due.employee(), due.from());
        if (type.getStatus() != LeaveType.Status.ACTIVE || selected.isEmpty() || !selected.get().getId().equals(due.id())
                || !Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select 1 from leave_assignment_checks c
                    join leave_policy_assignments p on p.id=c.previous_id
                    where c.assignment_id=? and p.employee_id=? and p.effective_to=?)
                    """, Boolean.class, due.id(), due.employee(), due.from())))
            issue = "INVALID_POLICY_TRANSITION";
        jdbc.update("update leave_assignment_checks set checked_at=?,blocking_issue=? where assignment_id=?",
                java.sql.Timestamp.from(now.checkedAt()), issue, due.id());
    }
}
