package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.contract.dto.ContractPage;
import com.peoplebase.api.contract.dto.ContractPage.*;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ContractQuery {
    private final EntityManager em;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    private record Scope(Access actor, Specification<Employee> targets, Specification<Employee> identities) {}

    private Scope scope(String username) {
        Access actor = authorization.access(username).withoutSelfGrants();
        // H03 requires an organization grant even when the actor manages the employee's unit.
        authorization.requireOrganization(actor, "contract.view");
        if (!actor.date().equals(calendar.businessDate(clock.instant()))) {
            throw new BusinessRuleException("Ngày nghiệp vụ đã thay đổi. Vui lòng tải lại.");
        }
        return new Scope(actor, authorization.employeeScope(actor, "contract.view", null),
                authorization.employeeScope(actor, "employee.view", "employee.view_protected"));
    }

    private static ResourceNotFoundException unavailable() {
        return new ResourceNotFoundException("Không tìm thấy hợp đồng trong phạm vi được xem.");
    }

    public Item detail(String username, long id) {
        var scope = scope(username);
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Item.class);
        var rows = new Rows(cb, query, scope, null, null);
        rows.conditions.add(cb.equal(rows.contract.get("id"), id));
        var item = em.createQuery(query.select(rows.item()).where(rows.where())).getSingleResultOrNull();
        if (item == null) throw unavailable();
        return item;
    }

    public ContractPage list(String username, Long employeeId, Filters filters) {
        var scope = scope(username);
        var cb = em.getCriteriaBuilder();
        if (employeeId != null) {
            if (employeeId <= 0 || filters.employeeId() != null && !employeeId.equals(filters.employeeId())) {
                throw new BusinessRuleException("Mã định danh nhân viên không hợp lệ.");
            }
            var target = cb.createQuery(Long.class);
            var employee = target.from(Employee.class);
            // An identifier filter must not allow probing the identity hidden in Item.
            target.select(employee.get("id")).where(cb.equal(employee.get("id"), employeeId),
                    visible(scope, employee, target, cb), scope.identities.toPredicate(employee, target, cb));
            if (em.createQuery(target).getSingleResultOrNull() == null) throw unavailable();
        }

        var counts = cb.createQuery(Summary.class);
        var all = new Rows(cb, counts, scope, employeeId, null);
        counts.select(cb.construct(Summary.class, cb.count(all.contract), all.count(ContractStatus.ACTIVE),
                all.count(ContractStatus.PENDING_EFFECTIVE), all.count(all.expiring), all.count(ContractStatus.DRAFT)))
                .where(all.where());
        var summary = em.createQuery(counts).getSingleResult();

        var units = cb.createQuery(Department.class);
        var options = new Rows(cb, units, scope, employeeId, null);
        options.conditions.add(options.identity);
        options.conditions.add(cb.isNotNull(options.departmentId));
        units.select(cb.construct(Department.class, options.departmentId, options.departmentName))
                .distinct(true).where(options.where()).orderBy(cb.asc(options.departmentName), cb.asc(options.departmentId));
        var departments = em.createQuery(units).getResultList();

        var count = cb.createQuery(Long.class);
        var filtered = new Rows(cb, count, scope, employeeId, filters);
        long total = em.createQuery(count.select(cb.count(filtered.contract)).where(filtered.where())).getSingleResult();
        int page = filters.page() == null ? 0 : filters.page();
        int size = filters.size() == null ? 10 : filters.size();
        long offset = (long) page * size;
        List<Item> items = List.of();
        if (offset < total) {
            var query = cb.createQuery(Item.class);
            var rows = new Rows(cb, query, scope, employeeId, filters);
            query.select(rows.item()).where(rows.where())
                    .orderBy(cb.desc(rows.contract.get("startDate")), cb.desc(rows.contract.get("id")));
            items = em.createQuery(query).setFirstResult(Math.toIntExact(offset)).setMaxResults(size).getResultList();
        }
        return new ContractPage(items, total, page, size, scope.actor.date(), summary, departments);
    }

    private static Predicate visible(Scope scope, Root<Employee> employee, CriteriaQuery<?> query, CriteriaBuilder cb) {
        if (scope.actor.owner()) return cb.conjunction();
        return cb.and(cb.notEqual(employee.get("id"), scope.actor.employeeId()),
                scope.targets.toPredicate(employee, query, cb));
    }

    private static final class Rows {
        final CriteriaBuilder cb;
        final Root<Contract> contract;
        final Root<Employee> employee;
        final List<Predicate> conditions = new ArrayList<>();
        final Predicate identity, expiring;
        final Expression<String> name, departmentName;
        final Path<Long> departmentId;

        Rows(CriteriaBuilder cb, CriteriaQuery<?> query, Scope scope, Long employeeId, Filters filters) {
            this.cb = cb;
            contract = query.from(Contract.class);
            employee = query.from(Employee.class);
            conditions.add(cb.equal(contract.get("employee"), employee));
            conditions.add(visible(scope, employee, query, cb));
            if (employeeId != null) conditions.add(cb.equal(employee.get("id"), employeeId));
            if (!scope.actor.owner()) excludeProtectedAtStart(query);

            var today = scope.actor.date();
            var assignment = employee.join(EmployeeAssignment.class, JoinType.LEFT);
            assignment.on(cb.equal(assignment.get("employee"), employee), effective(assignment, cb.literal(today)));
            var department = assignment.join("department", JoinType.LEFT);
            departmentId = department.get("id");
            departmentName = department.get("name");
            name = cb.concat(cb.concat(employee.get("firstName"), " "), employee.get("lastName"));
            identity = scope.identities.toPredicate(employee, query, cb);
            expiring = cb.and(cb.equal(contract.get("status"), ContractStatus.ACTIVE),
                    cb.isNotNull(contract.get("endDate")),
                    cb.between(contract.get("endDate"), today, today.plusDays(30)));
            if (filters != null) filter(filters);
        }

        private Predicate effective(From<?, ?> row, Expression<LocalDate> date) {
            return cb.and(cb.lessThanOrEqualTo(row.get("effectiveFrom"), date),
                    cb.or(cb.isNull(row.get("effectiveTo")), cb.greaterThan(row.get("effectiveTo"), date)));
        }

        // A later transfer must not unmask contracts issued to a protected target.
        private void excludeProtectedAtStart(CriteriaQuery<?> query) {
            Path<LocalDate> start = contract.get("startDate");
            var executives = query.subquery(Long.class);
            var level = executives.from(EmployeeAssignment.class);
            executives.select(level.get("id")).where(cb.equal(level.get("employee"), employee),
                    cb.equal(level.get("managementLevel"), ManagementLevel.CEO), effective(level, start));
            var heads = query.subquery(Long.class);
            var head = heads.from(ManagerAssignment.class);
            heads.select(head.get("id")).where(cb.equal(head.get("manager"), employee),
                    cb.isTrue(head.get("department").get("hrDepartment")), effective(head, start));
            conditions.add(cb.not(cb.exists(executives)));
            conditions.add(cb.not(cb.exists(heads)));
        }

        private void filter(Filters f) {
            if (f.status() != null) conditions.add(cb.equal(contract.get("status"), f.status()));
            if (f.type() != null) conditions.add(cb.equal(contract.get("contractType"), f.type()));
            if (f.departmentId() != null) conditions.add(cb.and(identity, cb.equal(departmentId, f.departmentId())));
            if (f.startYear() != null) conditions.add(cb.between(contract.get("startDate"),
                    LocalDate.of(f.startYear(), 1, 1), LocalDate.of(f.startYear(), 12, 31)));
            if (Boolean.TRUE.equals(f.expiringSoon())) conditions.add(expiring);
            if (f.search() != null && !f.search().isBlank()) {
                String term = "%" + f.search().strip().toLowerCase(Locale.ROOT)
                        .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                conditions.add(cb.or(cb.like(cb.lower(contract.get("contractCode")), term, '!'),
                        cb.and(identity, cb.or(cb.like(cb.lower(employee.get("employeeCode")), term, '!'),
                                cb.like(cb.lower(name), term, '!')))));
            }
        }

        Predicate[] where() {
            return conditions.toArray(Predicate[]::new);
        }

        Expression<Long> count(ContractStatus status) {
            return count(cb.equal(contract.get("status"), status));
        }

        Expression<Long> count(Predicate condition) {
            return cb.count(cb.<Integer>selectCase().when(condition, 1).otherwise(cb.nullLiteral(Integer.class)));
        }

        Expression<String> permitted(Expression<String> value) {
            return cb.<String>selectCase().when(identity, value).otherwise(cb.nullLiteral(String.class));
        }

        Selection<Item> item() {
            return cb.construct(Item.class, contract.get("id"), contract.get("contractCode"), contract.get("contractType"),
                    contract.get("status"), contract.get("signedDate"), contract.get("startDate"), contract.get("endDate"),
                    contract.get("terminationDate"), expiring,
                    cb.<Long>selectCase().when(identity, employee.get("id")).otherwise(cb.nullLiteral(Long.class)),
                    permitted(employee.get("employeeCode")),
                    permitted(name), permitted(departmentName));
        }
    }
}
