package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.contract.dto.ContractDraft.*;
import com.peoplebase.api.contract.dto.ContractPage.Renewal;
import com.peoplebase.api.contract.dto.ContractPage.Finalized;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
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
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import static com.peoplebase.api.contract.service.ContractDraftPolicy.*;
import static com.peoplebase.api.contract.service.ContractFinalizationPolicy.FINALIZE;
import static com.peoplebase.api.contract.service.ContractHistory.CANCEL;
import static com.peoplebase.api.contract.service.ContractHistory.RETURN;
import static com.peoplebase.api.contract.service.ContractTerminationPolicy.TERMINATE;

@Service
@RequiredArgsConstructor
public class ContractDraftService {
    private final AuthorizationService auth;
    private final AccountService accounts;
    private final EmployeeIdentityService calendar;
    private final ContractQuery queries;
    private final ContractRepository contracts;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final Clock clock;
    private final ContractHistory history;

    private Access access(String username, String permission) {
        var actor = auth.access(username).withoutSelfGrants();
        auth.requireOrganization(actor, "contract.view");
        auth.requireOrganization(actor, permission);
        if ((CREATE.equals(permission) || RENEW.equals(permission)) && !canCreate(actor)) throw AuthorizationService.denied();
        if (FINALIZE.equals(permission) && !ContractFinalizationPolicy.authorized(actor)) throw AuthorizationService.denied();
        if (TERMINATE.equals(permission) && !ContractTerminationPolicy.authorized(actor)) throw AuthorizationService.denied();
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
        var actor = access(username, CREATE);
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
        var initial = access(username, CREATE);
        var contract = new Contract();
        var terms = input.terms(contract);
        long employeeId = input.employeeId();
        requireEligible(initial, true, employeeId, terms);
        var actor = lock(username, initial, employeeId, null, CREATE);
        requireEligible(actor, true, employeeId, terms);
        contract.setEmployee(em.getReference(Employee.class, employeeId));
        return save(contract, terms, actor, username, CREATE);
    }

    @Transactional
    public Saved renew(Authentication session, long sourceId, Input input) {
        String username = session.getName();
        var initial = access(username, RENEW);
        var selected = queries.detail(username, sourceId).item();
        if (selected.employeeId() == null) throw missing();
        long employeeId = selected.employeeId();
        var actor = lock(username, initial, employeeId, sourceId, RENEW);
        checkSession(session, actor);
        // Re-read eligibility, visibility, version and any committed successor after waiting.
        var current = queries.detail(username, sourceId);
        var offer = current.renewal();
        if (!selected.employeeId().equals(current.item().employeeId())) throw missing();
        if (offer == null || !input.version().equals(offer.sourceVersion())) {
            throw new ConflictException("Hợp đồng nguồn đã thay đổi hoặc không còn đủ điều kiện gia hạn. Vui lòng tải lại.");
        }
        var draft = new Contract();
        var terms = input.terms(draft);
        checkStart(terms, offer);
        requireEligible(actor, true, employeeId, terms);
        draft.setEmployee(em.getReference(Employee.class, employeeId));
        draft.setPreviousContract(em.getReference(Contract.class, sourceId));
        var saved = save(draft, terms, actor, username, RENEW);
        checkSession(session, actor);
        return saved;
    }

    private static void checkStart(Terms terms, Renewal offer) {
        if (offer == null) throw stale();
        if (terms.startDate().isBefore(offer.suggestedStart())) {
            throw new BusinessRuleException("Ngày bắt đầu phải sau ngày kết thúc hiệu lực của hợp đồng nguồn.");
        }
    }

    @Transactional
    public Saved update(Authentication session, long id, Input input) {
        String username = session.getName();
        var initial = access(username, UPDATE);
        var employeeId = visibleEmployee(username, id);
        var actor = lock(username, initial, employeeId, id, UPDATE);
        checkSession(session, actor);
        // Reuse H03 visibility, including the original start date and immutable FINALIZE evidence.
        var detail = queries.detail(username, id);
        if (!input.version().equals(detail.item().draftVersion())) throw stale();
        var contract = contracts.findById(id).orElseThrow(ContractDraftService::missing);
        if (!employeeId.equals(contract.getEmployee().getId()) || !input.version().equals(contract.getVersion())) throw stale();
        var terms = input.terms(contract);
        boolean returned = detail.actions() != null && detail.actions().codeLocked();
        if (returned && (!contract.getContractCode().equals(terms.code())
                || history.payrollUsed(id, terms.startDate(), terms.endDate()))) throw stale();
        if (contract.getPreviousContract() != null) checkStart(terms, detail.renewal());
        requireEligible(actor, false, employeeId, terms);
        if (terms.equals(new Terms(contract.getContractCode(), contract.getContractType(), contract.getStartDate(),
                contract.getEndDate(), contract.getSignedDate()))) return new Saved(id, contract.getVersion());
        long cursor = returned ? history.lastEvent(id) : 0;
        var saved = save(contract, terms, actor, username, UPDATE);
        if (returned) history.verify(contract, cursor, actor.accountId(), input.version(),
                ContractStatus.DRAFT, "UPDATE_DRAFT", null);
        checkSession(session, actor);
        return saved;
    }

    @Transactional
    public Saved returnToDraft(Authentication session, long id, Decision decision) {
        return transition(session, id, decision, RETURN);
    }

    @Transactional
    public Saved cancel(Authentication session, long id, Decision decision) {
        return transition(session, id, decision, CANCEL);
    }

    private Saved transition(Authentication session, long id, Decision decision, String permission) {
        String username = session.getName();
        var initial = access(username, permission);
        boolean cancel = CANCEL.equals(permission);
        if (!ContractHistory.allowed(initial, permission, cancel)) throw AuthorizationService.denied();
        var employee = visibleEmployee(username, id);
        var actor = lock(username, initial, employee, id, permission);
        checkSession(session, actor);
        var detail = queries.detail(username, id);
        var actions = detail.actions();
        var contract = contracts.findById(id).orElseThrow(ContractDraftService::missing);
        if (contract.getStatus() != ContractStatus.DRAFT && contract.getStatus() != ContractStatus.PENDING_EFFECTIVE) {
            throw stale();
        }
        boolean original = history.inspect(id) == ContractHistory.State.ORIGINAL;
        if (!ContractHistory.allowed(actor, permission, original)) throw AuthorizationService.denied();
        if (actions == null || !employee.equals(contract.getEmployee().getId())
                || !Objects.equals(decision.version(), cancel ? actions.cancelVersion() : actions.returnVersion())
                || contract.getVersion() != decision.version()) throw stale();

        long cursor = history.lastEvent(id);
        var account = em.getReference(UserAccount.class, actor.accountId());
        var before = contract.getStatus();
        contract.setUpdatedBy(account);
        if (cancel) {
            contract.setStatus(ContractStatus.CANCELLED);
            contract.setCancelledBy(account);
            contract.setCancellationReason(decision.reason());
            contract.setCancelledAt(clock.instant());
        } else {
            contract.setStatus(ContractStatus.DRAFT);
            contract.setFinalizedBy(null);
            contract.setFinalizedAt(null);
        }
        flushTransition(contract);
        if (!cancel) history.attachReason(id, cursor, actor.accountId(), decision.reason());
        history.verify(contract, cursor, actor.accountId(), decision.version(), before,
                cancel ? "CANCEL" : "RETURN_TO_DRAFT", cancel ? decision.reason() : null);
        if (history.inspect(id) != (cancel ? ContractHistory.State.CANCELLED : ContractHistory.State.RETURNED)) {
            throw stale();
        }
        checkSession(session, actor);
        var live = access(username, permission);
        if (!ContractHistory.allowed(live, permission, original)) throw AuthorizationService.denied();
        if (!live.accountId().equals(actor.accountId()) || !live.date().equals(actor.date())) throw stale();
        return new Saved(id, contract.getVersion());
    }

    @Transactional
    public Saved terminate(Authentication session, long id, Terminate input) {
        var username = session.getName();
        var initial = access(username, TERMINATE);
        var employee = visibleEmployee(username, id);
        var actor = lock(username, initial, employee, id, TERMINATE);
        checkSession(session, actor);
        if (!input.terminationDate().equals(actor.date())) {
            throw new BusinessRuleException("Ngày chấm dứt phải là ngày nghiệp vụ hiện tại.");
        }
        var offer = queries.detail(username, id).termination();
        var decision = input.decision();
        var row = contracts.findById(id).orElseThrow(ContractDraftService::missing);
        if (offer == null || offer.version() != decision.version() || !employee.equals(row.getEmployee().getId())
                || !offer.businessDate().equals(input.terminationDate())) {
            throw new ConflictException("Hợp đồng hoặc điều kiện chấm dứt đã thay đổi. Vui lòng tải lại.");
        }
        long cursor = history.lastEvent(id);
        checkSession(session, actor);
        recheck(username, actor, TERMINATE);
        var account = em.getReference(UserAccount.class, actor.accountId());
        row.setUpdatedBy(account);
        row.setTerminatedBy(account);
        row.setTerminatedAt(clock.instant());
        row.setTerminationDate(input.terminationDate());
        row.setTerminationReason(decision.reason());
        row.setStatus(ContractStatus.TERMINATED);
        flushTransition(row);
        history.verify(row, cursor, actor.accountId(), decision.version(), ContractStatus.ACTIVE,
                "TERMINATE", decision.reason());
        checkSession(session, actor);
        recheck(username, actor, TERMINATE);
        return new Saved(id, row.getVersion());
    }

    private Long visibleEmployee(String username, long id) {
        // Apply H03 scope before acquiring locks. The identity projection can be masked.
        queries.detail(username, id);
        return sql.query("select employee_id from contracts where id=?", (r,n) -> r.getLong(1), id)
                .stream().findFirst().orElseThrow(ContractDraftService::missing);
    }

    private void flushTransition(Contract contract) {
        try {
            contracts.saveAndFlush(contract);
        } catch (OptimisticLockingFailureException | DataIntegrityViolationException conflict) {
            throw stale();
        }
    }

    @Transactional
    public Finalized finalizeContract(Authentication session, long id, long version) {
        String username = session.getName();
        var initial = access(username, FINALIZE);
        var employee = visibleEmployee(username, id);
        var actor = lock(username, initial, employee, id, FINALIZE);
        checkSession(session, actor);
        var detail = queries.detail(username, id);
        var preview = detail.finalization();
        var draft = contracts.findById(id).orElseThrow(ContractDraftService::missing);
        if (preview == null || !employee.equals(draft.getEmployee().getId()) || version != draft.getVersion()
                || !initial.date().equals(actor.date())) throw stale();
        if (preview.blocker() != null) {
            if (draft.getSignedDate() == null || draft.getSignedDate().isAfter(actor.date())) {
                throw new BusinessRuleException(preview.blocker());
            }
            throw new ConflictException(preview.blocker());
        }
        recheck(username, actor, FINALIZE);
        var account = em.getReference(UserAccount.class, actor.accountId());
        long cursor = history.lastEvent(id);
        draft.setFinalizedBy(account);
        draft.setUpdatedBy(account);
        draft.setFinalizedAt(clock.instant());
        draft.setStatus(preview.expectedStatus());
        flushTransition(draft);
        history.verify(draft, cursor, actor.accountId(), version, ContractStatus.DRAFT, "FINALIZE", null);
        checkSession(session, actor);
        recheck(username, actor, FINALIZE);
        return new Finalized(id, draft.getVersion(), draft.getStatus());
    }

    private void recheck(String username, Access actor, String permission) {
        var live = access(username, permission);
        if (!live.accountId().equals(actor.accountId()) || !live.date().equals(actor.date())) throw stale();
    }

    private void checkSession(Authentication session, Access actor) {
        if (session.getDetails() instanceof TokenIdentity token && actor.accountId().equals(token.accountId())) {
            try {
                var live = accounts.sessionForToken(token);
                if (!live.inactive() && session.getName().equals(live.username())) return;
            } catch (UsernameNotFoundException revoked) {
                // Keep the public error independent of the revocation reason.
            }
        }
        throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
    }

    private Access lock(String username, Access initial, long employee, Long contract, String permission) {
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
        if (contract != null) {
            sql.queryForList("select id from contracts where employee_id=? order by id for update", employee);
            // All source and successor periods, under the same owner lock as the payroll writer.
            sql.queryForList("""
                    select p.id from payroll_periods p where exists(select from contracts c
                        where c.employee_id=? and p.period_span && daterange(c.start_date,c.end_date,'[]'))
                    order by p.id for share of p
                    """, employee);
        }
        if (TERMINATE.equals(permission)) {
            sql.queryForList("""
                    select id from compensation_assignments where employee_id=? order by id for share
                    """, employee);
        }
        if (RETURN.equals(permission) || CANCEL.equals(permission) || TERMINATE.equals(permission)) {
            // LIFE locks the workflow header before the employee advisory lock. Do not request the
            // header in reverse order. The shared advisory lock serializes LIFE, pin the LWD row too.
            sql.queryForList("""
                    select r.approved_last_working_date from resignation_requests r
                    join workflow_requests w on w.id=r.request_id
                    where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                    order by w.id for share of r
                    """, employee);
        }
        // Discard preflight entities after all dependency locks.
        em.clear();
        var actor = access(username, permission);
        if (!initial.date().equals(actor.date()) || !day.equals(actor.date()) || !initial.accountId().equals(actor.accountId())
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

    private Saved save(Contract contract, Terms terms, Access actor, String username, String permission) {
        contract.setContractCode(terms.code());
        contract.setContractType(terms.type());
        contract.setStartDate(terms.startDate());
        contract.setEndDate(terms.endDate());
        contract.setSignedDate(terms.signedDate());
        contract.setUpdatedBy(em.getReference(UserAccount.class, actor.accountId()));
        try {
            // V6 enforces unique codes across all states and audits in the same transaction.
            var saved = contracts.saveAndFlush(contract);
            var live = access(username, permission);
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
