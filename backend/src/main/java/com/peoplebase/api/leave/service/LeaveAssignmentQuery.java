package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.peoplebase.api.leave.service.LeavePolicyGuard.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class LeaveAssignmentQuery {
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final LeaveAssignmentService commands;
    private final LeaveAssignmentChecks checks;
    private final LeavePolicyAssignmentRepository assignments;
    private final LeavePolicyRepository policies;
    private final LeaveTypeRepository types;
    private final EntityManager em;

    public AssignmentRoster roster(String search, LocalDate effectiveOn, AssignmentStatus status,
                                   int page, int size, String username) {
        var actor = guard.access(username, ASSIGN);
        if (!actor.has("employee.view")) throw AuthorizationService.denied();
        if (page < 0 || size < 1 || size > 100 || search != null && search.length() > 150)
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var today = guard.businessDate();
        var day = effectiveOn == null ? today : effectiveOn;
        if (day.getYear() < 1 || day.getYear() > 9999) throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        var people = visibleEmployees(actor, day);
        if (people.isEmpty()) return new AssignmentRoster(List.of(), 0, page, size, today, day);

        var rows = assignments.findEffectiveForEmployees(people.stream().map(AssignmentEmployee::id).toList(), day);
        var byEmployee = rows.stream().collect(Collectors.toMap(LeavePolicyAssignment::getEmployeeId, Function.identity()));
        var policyRefs = references(policies.findAllById(rows.stream().map(LeavePolicyAssignment::getPolicyId).distinct().toList()));
        var term = fold(Objects.toString(search, "").strip());
        var visible = new ArrayList<AssignmentRosterRow>();
        for (var person : people) {
            var row = byEmployee.get(person.id());
            if (row != null && !row.getEffectiveFrom().equals(day) && !actor.hasOrganization(PROTECTED)
                    && !auth.canEmployee(actor, ASSIGN, PROTECTED, person.id(), row.getEffectiveFrom())) continue;
            var policy = row == null ? null : policyRefs.get(row.getPolicyId());
            if (!matches(term, person, policy)) continue;
            var state = rosterStatus(row, today);
            if (status != null && status != state) continue;
            visible.add(new AssignmentRosterRow(person, policy, row == null ? null : row.getEffectiveFrom(), state));
        }
        int from = (int) Math.min((long) page * size, visible.size());
        return new AssignmentRoster(visible.subList(from, Math.min(from + size, visible.size())),
                visible.size(), page, size, today, day);
    }

    public AssignmentWorkspace workspace(Long id, String username) {
        var actor = guard.access(username, ASSIGN);
        var today = guard.businessDate();
        guard.target(actor, id, today);
        var employee = em.find(Employee.class, id);
        if (employee == null) throw new ResourceNotFoundException("Không tìm thấy nhân viên.");
        boolean showIdentity = auth.canEmployee(actor, "employee.view", "employee.view_protected", id, actor.date());
        var person = new AssignmentEmployee(id, showIdentity ? employee.getEmployeeCode() : null,
                showIdentity ? employee.getFirstName() + " " + employee.getLastName() : null);
        var rows = assignments.findByEmployeeIdOrderByEffectiveFromAsc(id);
        rows.forEach(a -> guard.target(actor, id, a.getEffectiveFrom()));

        var catalog = policies.findAllByOrderByCodeAscRevisionNoDesc();
        var refs = references(catalog);
        boolean active = types.findById(ANNUAL).filter(t -> t.getStatus() == LeaveType.Status.ACTIVE).isPresent();
        var candidates = active ? catalog.stream().filter(p -> p.getEffectiveTo() == null)
                .map(p -> refs.get(p.getId())).toList() : List.<AssignmentPolicy>of();
        var timeline = rows.reversed().stream().map(row -> new AssignmentHistoryRow(commands.view(row),
                refs.get(row.getPolicyId()), row.getAssignedAt(), row.getReason())).toList();
        return new AssignmentWorkspace(person, today, active, checks.eligibility(id, today), candidates, timeline, events(rows));
    }

    private List<AssignmentEmployee> visibleEmployees(Access actor, LocalDate day) {
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var employee = query.from(Employee.class);
        var id = employee.<Long>get("id");
        var code = employee.<String>get("employeeCode");
        var first = employee.<String>get("firstName");
        var last = employee.<String>get("lastName");
        query.multiselect(id, code, first, last)
                .where(auth.employeeScope(actor, "employee.view", "employee.view_protected").toPredicate(employee, query, cb),
                        auth.employeeScope(actor, ASSIGN, PROTECTED, day).toPredicate(employee, query, cb))
                .orderBy(cb.asc(first), cb.asc(last), cb.asc(id));
        return em.createQuery(query).getResultList().stream().map(row ->
                new AssignmentEmployee(row.get(id), row.get(code), row.get(first) + " " + row.get(last))).toList();
    }

    private List<AssignmentEvent> events(List<LeavePolicyAssignment> rows) {
        if (rows.isEmpty()) return List.of();
        return em.createQuery("""
                        select log.entityId as assignmentId, log.action as action, actor.id as actorId,
                               log.occurredAt as occurredAt, log.reason as reason
                        from AuditLog log left join log.actor actor
                        where log.entityType = 'LeavePolicyAssignment' and log.entityId in :assignments
                        and log.action in ('LEAVE_POLICY_ASSIGNED','LEAVE_POLICY_REPLACED','LEAVE_ASSIGNMENT_CLOSED')
                        order by log.occurredAt desc, log.id desc
                        """, Tuple.class)
                .setParameter("assignments", rows.stream().map(LeavePolicyAssignment::getId).toList())
                .getResultList().stream().map(row -> new AssignmentEvent(
                        row.get("assignmentId", Long.class), row.get("action", String.class), row.get("actorId", Long.class),
                        row.get("occurredAt", LocalDateTime.class).toInstant(ZoneOffset.UTC), row.get("reason", String.class))).toList();
    }

    private AssignmentStatus rosterStatus(LeavePolicyAssignment row, LocalDate today) {
        if (row == null) return AssignmentStatus.UNASSIGNED;
        var check = checks.status(row.getId());
        return switch (check.status()) {
            case "PENDING" -> AssignmentStatus.PENDING;
            case "BLOCKED" -> AssignmentStatus.BLOCKED;
            default -> row.getEffectiveFrom().isAfter(today) ? AssignmentStatus.SCHEDULED : AssignmentStatus.EFFECTIVE;
        };
    }

    private static Map<Long, AssignmentPolicy> references(List<LeavePolicy> list) {
        return list.stream().collect(Collectors.toMap(LeavePolicy::getId,
                p -> new AssignmentPolicy(p.getId(), p.getCode(), p.getName(), p.getRevisionNo(), p.getEffectiveFrom())));
    }

    private static boolean matches(String term, AssignmentEmployee person, AssignmentPolicy policy) {
        return term.isEmpty() || fold(person.code()).contains(term) || fold(person.name()).contains(term)
                || policy != null && (fold(policy.code()).contains(term) || fold(policy.name()).contains(term));
    }

    private static String fold(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd');
    }
}
