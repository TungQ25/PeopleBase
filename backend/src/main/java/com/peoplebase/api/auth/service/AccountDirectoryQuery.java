package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.dto.AccountDirectoryResponse.*;
import com.peoplebase.api.auth.entity.AccountRole;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** Read-only predicates and aggregates, always rooted in the authorized Account set. */
@Component
@RequiredArgsConstructor
public class AccountDirectoryQuery {
    private final EntityManager em;

    public Specification<UserAccount> filters(String search, AccountType type, AccountStatus status,
            ManagementLevel level, String role, Long departmentId, LocalDate date, Instant now) {
        return (account, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            var employee = account.join("employee", JoinType.LEFT);
            if (search != null && !search.isBlank()) {
                String literal = search.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                String pattern = "%" + literal + "%";
                var name = cb.concat(cb.concat(employee.get("firstName"), " "), employee.get("lastName"));
                predicates.add(cb.or(cb.like(cb.lower(account.get("username")), pattern, '\\'),
                        cb.like(cb.lower(name), pattern, '\\'), cb.like(cb.lower(employee.get("employeeCode")), pattern, '\\')));
            }
            if (type != null) predicates.add(cb.equal(account.get("accountType"), type));
            if (status != null) predicates.add(cb.equal(account.get("status"), status));
            if (level != null || departmentId != null) {
                var assignmentQuery = query.subquery(Long.class);
                var assignment = assignmentQuery.from(EmployeeAssignment.class);
                List<Predicate> assigned = new ArrayList<>(List.of(cb.equal(assignment.get("employee"), employee), effective(assignment, date, cb)));
                if (level != null) assigned.add(cb.equal(assignment.get("managementLevel"), level));
                if (departmentId != null) assigned.add(cb.equal(assignment.get("department").get("id"), departmentId));
                assignmentQuery.select(assignment.get("id")).where(assigned.toArray(Predicate[]::new));
                predicates.add(cb.exists(assignmentQuery));
            }
            if (role != null && !role.isBlank()) {
                var grantQuery = query.subquery(Long.class);
                var grant = grantQuery.from(AccountRole.class);
                grantQuery.select(grant.get("id")).where(cb.equal(grant.get("account"), account),
                        cb.equal(grant.get("role").get("code"), role.strip()), currentRole(grant, date, now, cb));
                predicates.add(cb.exists(grantQuery));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    public Summary summary(Specification<UserAccount> visible) {
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Object[].class);
        var account = query.from(UserAccount.class);
        query.multiselect(account.get("status"), cb.count(account)).where(visible.toPredicate(account, query, cb)).groupBy(account.get("status"));
        Map<AccountStatus, Long> counts = new EnumMap<>(AccountStatus.class);
        em.createQuery(query).getResultList().forEach(row -> counts.put((AccountStatus) row[0], (Long) row[1]));
        return new Summary(counts.values().stream().mapToLong(Long::longValue).sum(), counts.getOrDefault(AccountStatus.ACTIVE, 0L),
                counts.getOrDefault(AccountStatus.PENDING_ACTIVATION, 0L), counts.getOrDefault(AccountStatus.LOCKED, 0L), counts.getOrDefault(AccountStatus.DISABLED, 0L));
    }

    public Filters options(Specification<UserAccount> visible, LocalDate date, Instant now) {
        var cb = em.getCriteriaBuilder();
        var roleQuery = cb.createQuery(String.class);
        var account = roleQuery.from(UserAccount.class);
        var grant = roleQuery.from(AccountRole.class);
        var code = grant.get("role").<String>get("code");
        roleQuery.select(code).distinct(true).where(visible.toPredicate(account, roleQuery, cb),
                cb.equal(grant.get("account"), account), currentRole(grant, date, now, cb)).orderBy(cb.asc(code));
        var departmentQuery = cb.createQuery(Object[].class);
        var member = departmentQuery.from(UserAccount.class);
        var assignment = departmentQuery.from(EmployeeAssignment.class);
        var department = assignment.join("department");
        departmentQuery.multiselect(department.get("id"), department.get("name")).distinct(true)
                .where(visible.toPredicate(member, departmentQuery, cb), cb.equal(assignment.get("employee"), member.get("employee")), effective(assignment, date, cb))
                .orderBy(cb.asc(department.get("name")), cb.asc(department.get("id")));
        return new Filters(em.createQuery(roleQuery).getResultList(), em.createQuery(departmentQuery).getResultList().stream()
                .map(row -> new DepartmentOption((Long) row[0], (String) row[1])).toList());
    }

    private Predicate effective(From<?, ?> assignment, LocalDate date, CriteriaBuilder cb) {
        return cb.and(cb.lessThanOrEqualTo(assignment.get("effectiveFrom"), date),
                cb.or(cb.isNull(assignment.get("effectiveTo")), cb.greaterThan(assignment.get("effectiveTo"), date)));
    }

    // Matches AccountService.directoryRoles, including the HR appointment provenance rule.
    private Predicate currentRole(Root<AccountRole> grant, LocalDate date, Instant now, CriteriaBuilder cb) {
        var role = grant.join("role");
        var binding = grant.join("hrAppointment", JoinType.LEFT);
        var department = binding.join("department", JoinType.LEFT);
        var manager = binding.join("manager", JoinType.LEFT);
        var employee = grant.join("account").join("employee", JoinType.LEFT);
        return cb.and(cb.isTrue(role.get("active")), cb.lessThanOrEqualTo(grant.get("validFrom"), now),
                cb.or(cb.isNull(grant.get("validTo")), cb.greaterThan(grant.get("validTo"), now)),
                cb.or(cb.notEqual(role.get("code"), AuthorizationService.HR_MANAGER),
                        cb.and(cb.isTrue(department.get("hrDepartment")), cb.equal(manager, employee), effective(binding, date, cb),
                                cb.lessThanOrEqualTo(manager.get("actualJoinDate"), date),
                                cb.or(cb.isNull(manager.get("terminationDate")), cb.greaterThanOrEqualTo(manager.get("terminationDate"), date)),
                                cb.equal(employee.get("status"), EmployeeStatus.ACTIVE))));
    }
}
