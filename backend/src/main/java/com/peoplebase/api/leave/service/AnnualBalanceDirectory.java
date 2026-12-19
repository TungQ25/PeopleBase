package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.entity.LeaveEntitlement;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.peoplebase.api.leave.service.LeaveBalanceService.*;

@Service
@RequiredArgsConstructor
public class AnnualBalanceDirectory {
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final LeaveBalanceService balances;
    private final EntityManager em;

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public AnnualRoster list(Integer year, Long departmentId, String search, int page, int size, String username) {
        var actor = guard.access(username, ADMIN);
        if (!actor.has("employee.view")) throw AuthorizationService.denied();
        if (page < 0 || size < 1 || size > 100 || search != null && search.length() > 150
                || year != null && (year < 1 || year > 9998))
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var today = guard.businessDate();
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var person = query.from(Employee.class);
        var yearRow = query.from(LeaveEntitlement.class);
        var id = person.<Long>get("id");
        var code = person.<String>get("employeeCode");
        var first = person.<String>get("firstName");
        var last = person.<String>get("lastName");
        var start = yearRow.<LocalDate>get("yearStart");
        var filters = new ArrayList<Predicate>();
        filters.add(cb.equal(yearRow.get("employeeId"), id));
        filters.add(auth.employeeScope(actor, "employee.view", "employee.view_protected").toPredicate(person, query, cb));
        filters.add(auth.employeeScope(actor, ADMIN, PROTECTED).toPredicate(person, query, cb));
        if (year != null) {
            var startOfYear = LocalDate.of(year, 1, 1);
            filters.add(cb.greaterThanOrEqualTo(start, startOfYear));
            filters.add(cb.lessThan(start, startOfYear.plusYears(1)));
        }
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.strip().toLowerCase(Locale.ROOT)
                    .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            filters.add(cb.or(cb.like(cb.lower(code), pattern, '!'),
                    cb.like(cb.lower(cb.concat(cb.concat(first, " "), last)), pattern, '!')));
        }
        if (departmentId != null) {
            var units = query.subquery(Long.class);
            var placement = units.from(EmployeeAssignment.class);
            units.select(placement.get("id")).where(cb.equal(placement.get("employee"), person),
                    cb.equal(placement.get("department").get("id"), departmentId),
                    cb.lessThanOrEqualTo(placement.get("effectiveFrom"), today),
                    cb.or(cb.isNull(placement.get("effectiveTo")), cb.greaterThan(placement.get("effectiveTo"), today)));
            filters.add(cb.exists(units));
        }
        query.multiselect(yearRow, id, code, first, last).where(filters)
                .orderBy(cb.asc(first), cb.asc(last), cb.asc(id), cb.desc(start));
        var rows = new ArrayList<AnnualRow>();
        for (var row : em.createQuery(query).getResultList()) {
            var balance = balances.visibleBalance(row.get(0, LeaveEntitlement.class), actor);
            balance.ifPresent(value -> rows.add(new AnnualRow(
                    new AnnualEmployee(row.get(id), row.get(code), row.get(first) + " " + row.get(last)), value)));
        }
        int from = (int) Math.min((long) page * size, rows.size());
        return new AnnualRoster(rows.subList(from, Math.min(from + size, rows.size())), rows.size(), page, size, today);
    }
}
