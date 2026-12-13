package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

@Component
@RequiredArgsConstructor
public class EmployeeDirectory {
    private final EntityManager em;
    private final AuthorizationService authorization;

    public record Filters(Long departmentId, Long teamId, EmployeeStatus status,
                          String employeeTypeCode, ManagementLevel managementLevel, String search) {}
    public record Unit(Long departmentId, String departmentName, Long teamId, String teamName) {}
    public record Type(String code, String name) {}
    public record Entry(Long id, String employeeCode, String fullName, String companyEmail,
                        String departmentName, Long teamId, String teamName, String positionName, ManagementLevel managementLevel,
                        String employeeTypeCode, String employeeTypeName, EmployeeStatus status, boolean canEdit) {}
    public record DirectoryPage(List<Entry> items, long total, int page, int size, Map<EmployeeStatus, Long> counts,
                                Set<Unit> units, Set<Type> types, Set<ManagementLevel> levels) {}

    private record Group(EmployeeStatus status, String typeCode, String typeName, ManagementLevel level,
                         Long departmentId, String department, Long teamId, String team, Long count) {}
    private record Row(Long id, String code, String firstName, String lastName, String email, String department,
                       String team, String position, ManagementLevel level, String typeCode, String typeName,
                       EmployeeStatus status, Long teamId, Long departmentId) {
        Entry entry(Access access, List<Long> protectedIds) {
            var target = new EmployeeAccess(access, id, new Location(teamId, departmentId), protectedIds.contains(id));
            return new Entry(id, code, firstName + " " + lastName, email, department, teamId, team, position, level,
                    typeCode, typeName, status, target.allows("employee.update", "employee.update_protected"));
        }
    }

    // All three queries use the same snapshot, date, visibility predicate and effective assignment.
    DirectoryPage list(Access access, Filters filters, int page, int size) {
        if (!access.has("employee.view")) throw AuthorizationService.denied();
        var scope = authorization.employeeScope(access, "employee.view", "employee.view_protected");
        var cb = em.getCriteriaBuilder();
        var summary = cb.createQuery(Group.class);
        var visible = new Rows(cb, summary, scope, access.date(), null);
        var counts = new EnumMap<EmployeeStatus, Long>(EmployeeStatus.class);
        var units = new LinkedHashSet<Unit>();
        var types = new LinkedHashSet<Type>();
        var levels = EnumSet.noneOf(ManagementLevel.class);
        var dimensions = visible.dimensions();
        summary.select(cb.construct(Group.class, visible.status, visible.typeCode, visible.typeName, visible.level,
                visible.departmentId, visible.departmentName, visible.teamId, visible.teamName, cb.count(visible.employee)))
                .groupBy(dimensions).orderBy(cb.asc(visible.departmentName), cb.asc(visible.teamName), cb.asc(visible.typeName));
        for (Group group : em.createQuery(summary).getResultList()) {
            counts.merge(group.status, group.count, Long::sum);
            types.add(new Type(group.typeCode, group.typeName));
            if (group.level != null) levels.add(group.level);
            if (group.departmentId != null) units.add(new Unit(group.departmentId, group.department, group.teamId, group.team));
        }

        var count = cb.createQuery(Long.class);
        var filtered = new Rows(cb, count, scope, access.date(), filters);
        long total = em.createQuery(count.select(cb.count(filtered.employee))).getSingleResult();
        long offset = (long) page * size;
        if (offset >= total) return new DirectoryPage(List.of(), total, page, size, counts, units, types, levels);

        var query = cb.createQuery(Row.class);
        var rows = new Rows(cb, query, scope, access.date(), filters);
        var e = rows.employee;
        query.select(cb.construct(Row.class, e.get("id"), e.get("employeeCode"), e.get("firstName"), e.get("lastName"),
                e.get("companyEmail"), rows.departmentName, rows.teamName,
                rows.assignment.join("position", JoinType.LEFT).get("name"), rows.level, rows.typeCode,
                rows.typeName, rows.status, rows.teamId, rows.departmentId))
                .orderBy(cb.asc(e.get("firstName")), cb.asc(e.get("lastName")), cb.asc(e.get("id")));
        var protectedIds = authorization.protectedEmployees(access.date());
        var items = em.createQuery(query).setFirstResult(Math.toIntExact(offset)).setMaxResults(size)
                .getResultList().stream().map(row -> row.entry(access, protectedIds)).toList();
        return new DirectoryPage(items, total, page, size, counts, units, types, levels);
    }

    private static final class Rows {
        final Root<Employee> employee;
        final Join<Employee, EmployeeAssignment> assignment;
        final Path<?> status, typeCode, typeName, level, departmentId, departmentName, teamId, teamName;

        Rows(CriteriaBuilder cb, CriteriaQuery<?> query, Specification<Employee> scope, LocalDate date, Filters f) {
            employee = query.from(Employee.class);
            assignment = employee.join(EmployeeAssignment.class, JoinType.LEFT);
            assignment.on(cb.equal(assignment.get("employee"), employee),
                    cb.lessThanOrEqualTo(assignment.get("effectiveFrom"), date),
                    cb.or(cb.isNull(assignment.get("effectiveTo")), cb.greaterThan(assignment.get("effectiveTo"), date)));
            var department = assignment.join("department", JoinType.LEFT);
            var team = assignment.join("team", JoinType.LEFT);
            departmentId = department.get("id");
            departmentName = department.get("name");
            teamId = team.get("id");
            teamName = team.get("name");
            level = assignment.get("managementLevel");
            status = employee.get("status");
            typeCode = employee.get("employeeType").get("code");
            typeName = employee.get("employeeType").get("name");
            var predicates = new ArrayList<Predicate>();
            predicates.add(scope.toPredicate(employee, query, cb));
            if (f != null) {
                if (f.departmentId != null) predicates.add(cb.equal(departmentId, f.departmentId));
                if (f.teamId != null) predicates.add(cb.equal(teamId, f.teamId));
                if (f.status != null) predicates.add(cb.equal(status, f.status));
                if (f.employeeTypeCode != null) predicates.add(cb.equal(typeCode, f.employeeTypeCode));
                if (f.managementLevel != null) predicates.add(cb.equal(level, f.managementLevel));
                if (f.search != null && !f.search.isBlank()) {
                    String pattern = "%" + f.search.strip().toLowerCase(Locale.ROOT)
                            .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                    predicates.add(cb.or(cb.like(cb.lower(employee.get("employeeCode")), pattern, '!'),
                            cb.like(cb.lower(employee.get("companyEmail")), pattern, '!'),
                            cb.like(cb.lower(cb.concat(cb.concat(employee.get("firstName"), " "),
                                    employee.get("lastName"))), pattern, '!')));
                }
            }
            query.where(predicates);
        }

        List<Expression<?>> dimensions() {
            return List.of(status, typeCode, typeName, level, departmentId, departmentName, teamId, teamName);
        }
    }
}
