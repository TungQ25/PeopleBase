package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.contract.dto.ContractDraft.*;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.repository.ContractRepository;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import static com.peoplebase.api.contract.service.ContractDraftPolicy.*;

@Service
@RequiredArgsConstructor
public class ContractDraftService {
    private final AuthorizationService auth;
    private final EmployeeIdentityService calendar;
    private final ContractQuery queries;
    private final ContractRepository contracts;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final Clock clock;

    private Access access(String username, boolean create) {
        var actor = auth.access(username).withoutSelfGrants();
        auth.requireOrganization(actor, "contract.view");
        auth.requireOrganization(actor, create ? CREATE : UPDATE);
        if (create && !canCreate(actor)) throw AuthorizationService.denied();
        if (!actor.date().equals(calendar.businessDate(clock.instant()))) throw stale();
        return actor;
    }

    private Specification<Employee> targets(Access actor, boolean create, LocalDate start, LocalDate end) {
        var visible = auth.employeeScope(actor, create ? CREATE : UPDATE, null);
        var identities = create ? auth.employeeScope(actor, "employee.view", "employee.view_protected") : null;
        return (employee, query, cb) -> {
            var allowed = eligiblePeriod(cb, query, employee, start, end);
            if (create) allowed = cb.and(allowed, identities.toPredicate(employee, query, cb));
            if (!actor.owner()) {
                allowed = cb.and(allowed, cb.notEqual(employee.get("id"), actor.employeeId()),
                        visible.toPredicate(employee, query, cb), unprotected(cb, query, employee, cb.literal(start)));
            }
            return allowed;
        };
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public People candidates(String username, Candidates filter) {
        var actor = access(username, true);
        if (filter.endDate() != null && filter.endDate().isBefore(filter.startDate())) {
            throw new BusinessRuleException("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        var scope = targets(actor, true, filter.startDate(), filter.endDate());
        if (filter.search() != null && !filter.search().isBlank()) {
            var term = ContractQuery.literalSearch(filter.search());
            scope = scope.and((e, q, cb) -> cb.or(cb.like(cb.lower(e.get("employeeCode")), term, '!'),
                    cb.like(cb.lower(cb.concat(cb.concat(e.get("firstName"), " "), e.get("lastName"))), term, '!')));
        }
        int page = filter.page() == null ? 0 : filter.page();
        int size = filter.size() == null ? 10 : filter.size();
        var cb = em.getCriteriaBuilder();
        var count = cb.createQuery(Long.class);
        var all = count.from(Employee.class);
        long total = em.createQuery(count.select(cb.count(all)).where(scope.toPredicate(all, count, cb))).getSingleResult();
        long offset = (long) page * size;
        if (offset >= total) return new People(List.of(), total, page, size);
        var query = cb.createQuery(Person.class);
        var e = query.from(Employee.class);
        query.select(cb.construct(Person.class, e.get("id"), e.get("employeeCode"),
                        cb.concat(cb.concat(e.get("firstName"), " "), e.get("lastName"))))
                .where(scope.toPredicate(e, query, cb)).orderBy(cb.asc(e.get("employeeCode")), cb.asc(e.get("id")));
        return new People(em.createQuery(query).setFirstResult(Math.toIntExact(offset)).setMaxResults(size)
                .getResultList(), total, page, size);
    }

    @Transactional
    public Saved create(String username, Input input) {
        var initial = access(username, true);
        var contract = new Contract();
        var terms = input.terms(contract);
        long employeeId = input.employeeId();
        requireEligible(initial, true, employeeId, terms);
        var actor = lock(username, initial, employeeId, null);
        requireEligible(actor, true, employeeId, terms);
        contract.setEmployee(em.getReference(Employee.class, employeeId));
        return save(contract, terms, actor, username);
    }

    @Transactional
    public Saved update(String username, long id, Input input) {
        var initial = access(username, false);
        // Do not take LIFE or contract locks on an invisible target.
        queries.detail(username, id);
        var employeeId = sql.query("select employee_id from contracts where id=?", (r,n) -> r.getLong(1), id)
                .stream().findFirst().orElseThrow(ContractDraftService::missing);
        var actor = lock(username, initial, employeeId, id);
        // Reuse H03 visibility, including the original start date and immutable FINALIZE evidence.
        var item = queries.detail(username, id);
        if (!input.version().equals(item.draftVersion())) throw stale();
        var contract = contracts.findById(id).orElseThrow(ContractDraftService::missing);
        if (!employeeId.equals(contract.getEmployee().getId()) || !input.version().equals(contract.getVersion())) throw stale();
        var terms = input.terms(contract);
        requireEligible(actor, false, employeeId, terms);
        if (terms.equals(new Terms(contract.getContractCode(), contract.getContractType(), contract.getStartDate(),
                contract.getEndDate(), contract.getSignedDate()))) return new Saved(id, contract.getVersion());
        return save(contract, terms, actor, username);
    }

    private Access lock(String username, Access initial, long employee, Long contract) {
        // Match LIFE plan -> IAM policy -> employee/account -> settings -> hierarchy -> contract order.
        sql.queryForList("select pg_advisory_xact_lock(hashtextextended('personnel-change:' || ?::text,0))", employee);
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for share");
        sql.queryForList("""
                select id from employees where id=? or id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("select id from user_accounts where id=? for share", initial.accountId());
        var day = calendar.lockBusinessDate(clock).date();
        sql.queryForList("""
                select id from employee_assignments where employee_id=? or employee_id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("""
                select id from manager_assignments where manager_id=? or manager_id=? order by id for share
                """, employee, initial.employeeId());
        sql.queryForList("""
                select g.id from account_roles g join roles r on r.id=g.role_id
                where g.account_id=? order by g.id for share of g,r
                """, initial.accountId());
        if (contract != null) sql.queryForList("select id from contracts where id=? for update", contract);
        // Discard the preflight authorization snapshot after any lock wait.
        em.clear();
        var actor = access(username, contract == null);
        if (!day.equals(actor.date()) || !initial.accountId().equals(actor.accountId())
                || !Objects.equals(initial.employeeId(), actor.employeeId())) throw stale();
        return actor;
    }

    private void requireEligible(Access actor, boolean create, long employee, Terms terms) {
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Long.class);
        var e = query.from(Employee.class);
        var allowed = targets(actor, create, terms.startDate(), terms.endDate());
        query.select(e.get("id")).where(cb.equal(e.get("id"), employee), allowed.toPredicate(e, query, cb));
        if (em.createQuery(query).getSingleResultOrNull() == null) throw missing();
    }

    private Saved save(Contract contract, Terms terms, Access actor, String username) {
        boolean create = contract.getId() == null;
        contract.setContractCode(terms.code());
        contract.setContractType(terms.type());
        contract.setStartDate(terms.startDate());
        contract.setEndDate(terms.endDate());
        contract.setSignedDate(terms.signedDate());
        contract.setUpdatedBy(em.getReference(UserAccount.class, actor.accountId()));
        try {
            // V6 enforces unique codes across all states and audits in the same transaction.
            var saved = contracts.saveAndFlush(contract);
            var live = access(username, create);
            if (!Objects.equals(live.accountId(), actor.accountId()) || !actor.date().equals(live.date())) throw stale();
            return new Saved(saved.getId(), saved.getVersion());
        } catch (OptimisticLockingFailureException conflict) {
            throw stale();
        } catch (DataIntegrityViolationException conflict) {
            if (conflict.getCause() instanceof ConstraintViolationException violation
                    && "contracts_contract_code_key".equals(violation.getConstraintName())) {
                throw new ConflictException("Số hợp đồng đã được sử dụng.");
            }
            throw conflict;
        }
    }

    private static ConflictException stale() {
        return new ConflictException("Bản nháp hoặc điều kiện chỉnh sửa đã thay đổi. Vui lòng tải lại.");
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy hợp đồng hoặc nhân viên phù hợp với phạm vi và thời hạn này.");
    }
}
