package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.AnnualEmployee;
import com.peoplebase.api.leave.entity.LeaveType;
import com.peoplebase.api.leave.repository.CompensatoryJournal;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.overtime.entity.CompensatoryLeaveAccount;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.peoplebase.api.leave.service.CompensatoryLeaveService.*;
import static com.peoplebase.api.leave.service.LeaveBalanceService.PROTECTED;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class CompensatoryWorkspaceService {
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final CompensatoryJournal journal;
    private final CompensatoryLeaveService balances;
    private final EntityManager em;
    private final Clock clock;

    public Policies policies(String username) {
        guard.access(username, VIEW);
        return new Policies(guard.businessDate(),journal.policies());
    }

    public Roster roster(Long departmentId, String search, int page, int size, String username) {
        var actor = guard.access(username, VIEW);
        if (!actor.has("employee.view")) throw AuthorizationService.denied();
        if (page < 0 || size < 1 || size > 100 || search != null && search.length() > 150)
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var today = guard.businessDate();
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var person = query.from(Employee.class);
        var account = query.from(CompensatoryLeaveAccount.class);
        var id = person.<Long>get("id");
        var code = person.<String>get("employeeCode");
        var first = person.<String>get("firstName");
        var last = person.<String>get("lastName");
        var filters = new ArrayList<Predicate>();
        filters.add(cb.equal(account.get("employeeId"), id));
        filters.add(auth.employeeScope(actor, "employee.view", "employee.view_protected").toPredicate(person, query, cb));
        filters.add(auth.employeeScope(actor, VIEW, PROTECTED).toPredicate(person, query, cb));
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.strip().toLowerCase(Locale.ROOT)
                    .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            filters.add(cb.or(cb.like(cb.lower(code),pattern,'!'),
                    cb.like(cb.lower(cb.concat(cb.concat(first," "),last)),pattern,'!')));
        }
        if (departmentId != null) {
            var units = query.subquery(Long.class);
            var placement = units.from(EmployeeAssignment.class);
            units.select(placement.get("id")).where(cb.equal(placement.get("employee"),person),
                    cb.equal(placement.get("department").get("id"),departmentId),
                    cb.lessThanOrEqualTo(placement.get("effectiveFrom"),today),
                    cb.or(cb.isNull(placement.get("effectiveTo")),cb.greaterThan(placement.get("effectiveTo"),today)));
            filters.add(cb.exists(units));
        }
        query.multiselect(id,code,first,last).where(filters).orderBy(cb.asc(first),cb.asc(last),cb.asc(id));
        var rows = em.createQuery(query).getResultList();
        int from = (int) Math.min((long) page * size,rows.size());
        var items = rows.subList(from,Math.min(from + size,rows.size())).stream()
                .map(r -> new AccountRow(new AnnualEmployee(r.get(id),r.get(code),r.get(first)+" "+r.get(last)),
                        journal.balance(r.get(id)))).toList();
        return new Roster(items,rows.size(),page,size);
    }

    public Workspace workspace(long id, String username) {
        var actor = guard.access(username, VIEW);
        var employee = target(actor,id);
        boolean named = auth.canEmployee(actor,"employee.view","employee.view_protected",id,actor.date());
        var person = new AnnualEmployee(id,named ? employee.getEmployeeCode() : null,
                named ? employee.getFirstName()+" "+employee.getLastName() : null);
        var history = journal.movements(id);
        for (var day : history.stream().map(row -> row.entry().businessDate()).distinct().toList())
            if (day == null || !auth.canEmployee(actor,VIEW,PROTECTED,id,day)) throw AuthorizationService.denied();
        return new Workspace(person,guard.businessTime().timezone(),journal.hasAccount(id) ? journal.balance(id) : null,history);
    }

    public List<OtSource> sources(long id, String username) {
        var actor = guard.access(username,VIEW);
        var employee = target(actor,id);
        var type = em.find(LeaveType.class,"COMPENSATORY_LEAVE");
        boolean active = type != null && type.getStatus()==LeaveType.Status.ACTIVE;
        var now = clock.instant();
        var rows = new ArrayList<OtSource>();
        for (var source : journal.candidates(id)) {
            var day = source.day();
            if (source.recordedAt().isAfter(now) || !auth.canEmployee(actor,VIEW,PROTECTED,id,day)) continue;
            var delta = source.expected().subtract(source.net());
            boolean increase = delta.signum()>0 && active && mayWrite(actor,CREDIT,id,day) && balances.eligible(employee,day);
            boolean reconcile = source.reconcilable() && (increase || delta.signum()<0 && mayWrite(actor,ADJUST,id,day));
            rows.add(new OtSource(source.id(),source.version(),day,source.recordedAt(),source.policy(),
                    source.rate(),source.confirmed(),source.expected().stripTrailingZeros().toPlainString(),
                    source.net().stripTrailingZeros().toPlainString(),delta.stripTrailingZeros().toPlainString(),
                    increase && source.creditable() && source.net().signum()==0,reconcile));
        }
        return rows;
    }

    private Employee target(Access actor, long id) {
        if (!auth.canEmployee(actor,VIEW,PROTECTED,id,actor.date())) throw AuthorizationService.denied();
        var employee = em.find(Employee.class,id);
        if (employee == null) throw new ResourceNotFoundException("Không tìm thấy nhân viên.");
        return employee;
    }

    private boolean mayWrite(Access actor, String permission, long id, LocalDate date) {
        return !Long.valueOf(id).equals(actor.employeeId()) && actor.hasOrganization(permission)
                && auth.canEmployee(actor,permission,PROTECTED,id,actor.date())
                && auth.canEmployee(actor,permission,PROTECTED,id,date);
    }
}
