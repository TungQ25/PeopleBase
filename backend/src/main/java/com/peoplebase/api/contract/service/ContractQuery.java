package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.contract.dto.ContractPage;
import com.peoplebase.api.contract.dto.ContractEvents;
import com.peoplebase.api.contract.dto.ContractPage.*;
import com.peoplebase.api.contract.dto.MyContractPage;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ContractQuery {
    private final EntityManager em;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService calendar;
    private final ContractRenewalPolicy renewals;
    private final ContractFinalizationPolicy finalization;
    private final ContractHistory history;
    private final ContractTerminationPolicy terminations;
    private final ContractActivationPolicy activations;
    private final ContractExpirationPolicy expirations;
    private final Clock clock;

    private record Scope(Access actor, Specification<Employee> targets, Specification<Employee> identities) {}

    private Scope scope(String username) {
        Access actor = authorization.access(username).withoutSelfGrants();
        // H03 requires an organization grant even when the actor manages the employee's unit.
        authorization.requireOrganization(actor, "contract.view");
        checkBusinessDate(actor);
        return new Scope(actor, authorization.employeeScope(actor, "contract.view", null),
                authorization.employeeScope(actor, "employee.view", "employee.view_protected"));
    }

    private void checkBusinessDate(Access actor) {
        if (!actor.date().equals(calendar.businessDate(clock.instant()))) {
            throw new BusinessRuleException("Ngày nghiệp vụ đã thay đổi. Vui lòng tải lại.");
        }
    }

    private static ResourceNotFoundException unavailable() {
        return new ResourceNotFoundException("Không tìm thấy hợp đồng trong phạm vi được xem.");
    }

    private static final Set<ContractStatus> PERSONAL = Set.of(ContractStatus.PENDING_EFFECTIVE,
            ContractStatus.ACTIVE, ContractStatus.EXPIRED, ContractStatus.TERMINATED);

    private Access personalAccess(String username) {
        var actor = authorization.access(username);
        if (actor.employeeId() == null || !authorization.canSelf(actor, "contract.view", actor.employeeId())) {
            throw AuthorizationService.denied();
        }
        checkBusinessDate(actor);
        return actor;
    }

    private static Predicate expiring(CriteriaBuilder cb, Root<Contract> contract, LocalDate today) {
        return cb.and(cb.equal(contract.get("status"), ContractStatus.ACTIVE),
                cb.isNotNull(contract.get("endDate")),
                cb.between(contract.get("endDate"), today, today.plusDays(30)));
    }

    static String literalSearch(String search) {
        return "%" + search.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static Predicate personalScope(CriteriaBuilder cb, Root<Contract> contract, Access actor) {
        return cb.and(cb.equal(contract.get("employee").get("id"), actor.employeeId()),
                contract.get("status").in(PERSONAL));
    }

    private static Selection<MyContractPage.Item> personalItem(CriteriaBuilder cb, Root<Contract> c, LocalDate today) {
        return cb.construct(MyContractPage.Item.class, c.get("contractCode"), c.get("contractType"), c.get("status"),
                c.get("signedDate"), c.get("startDate"), c.get("endDate"), c.get("terminationDate"), expiring(cb, c, today));
    }

    public MyContractPage.Item myDetail(String username, String id) {
        var actor = personalAccess(username);
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(MyContractPage.Item.class);
        var c = query.from(Contract.class);
        Predicate match;
        try {
            // UI-08 receives only the official code. A URL-safe representation preserves slashes and Unicode.
            if (id.startsWith("~")) {
                byte[] bytes = Base64.getUrlDecoder().decode(id.substring(1));
                String code = new String(bytes, StandardCharsets.UTF_8);
                if (code.indexOf(0) >= 0 || !Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(code.getBytes(StandardCharsets.UTF_8)).equals(id.substring(1))) throw unavailable();
                match = cb.equal(c.get("contractCode"), code);
            } else {
                match = cb.equal(c.get("id"), Long.parseLong(id));
            }
        } catch (IllegalArgumentException invalid) {
            throw unavailable();
        }
        query.select(personalItem(cb, c, actor.date())).where(personalScope(cb, c, actor), match);
        var result = em.createQuery(query).getSingleResultOrNull();
        if (result == null) throw unavailable();
        return result;
    }

    public MyContractPage mine(String username, MyContractPage.Filters filters) {
        var actor = personalAccess(username);
        if (filters.status() != null && !PERSONAL.contains(filters.status())) {
            throw new BusinessRuleException("Trạng thái hợp đồng cá nhân không hợp lệ.");
        }
        var cb = em.getCriteriaBuilder();
        var counts = cb.createQuery(MyContractPage.Summary.class);
        var c = counts.from(Contract.class);
        counts.select(cb.construct(MyContractPage.Summary.class, cb.count(c),
                countIf(cb, cb.equal(c.get("status"), ContractStatus.ACTIVE)),
                countIf(cb, cb.equal(c.get("status"), ContractStatus.PENDING_EFFECTIVE)),
                countIf(cb, expiring(cb, c, actor.date())))).where(personalScope(cb, c, actor));
        var summary = em.createQuery(counts).getSingleResult();

        MyContractPage.Item current = null;
        if (summary.active() > 0) {
            var active = cb.createQuery(MyContractPage.Item.class);
            var row = active.from(Contract.class);
            active.select(personalItem(cb, row, actor.date())).where(personalScope(cb, row, actor),
                    cb.equal(row.get("status"), ContractStatus.ACTIVE),
                    cb.lessThanOrEqualTo(row.get("startDate"), actor.date()),
                    cb.or(cb.isNull(row.get("endDate")), cb.greaterThanOrEqualTo(row.get("endDate"), actor.date())));
            current = em.createQuery(active).getSingleResultOrNull();
        }

        int page = filters.page() == null ? 0 : filters.page();
        int size = filters.size() == null ? 10 : filters.size();
        var count = cb.createQuery(Long.class);
        var target = count.from(Contract.class);
        count.select(cb.count(target)).where(filteredPersonal(cb, target, actor, filters));
        long total = em.createQuery(count).getSingleResult();
        long offset = (long) page * size;
        List<MyContractPage.Item> items = List.of();
        if (offset < total) {
            var query = cb.createQuery(MyContractPage.Item.class);
            var item = query.from(Contract.class);
            query.select(personalItem(cb, item, actor.date())).where(filteredPersonal(cb, item, actor, filters))
                    .orderBy(cb.desc(item.get("startDate")), cb.desc(item.get("id")));
            items = em.createQuery(query).setFirstResult(Math.toIntExact(offset)).setMaxResults(size).getResultList();
        }
        return new MyContractPage(items, total, page, size, summary, current);
    }

    private static Predicate filteredPersonal(CriteriaBuilder cb, Root<Contract> item, Access actor,
                                              MyContractPage.Filters filters) {
        Predicate visible = personalScope(cb, item, actor);
        if (filters.status() != null) visible = cb.and(visible, cb.equal(item.get("status"), filters.status()));
        if (filters.type() != null) visible = cb.and(visible, cb.equal(item.get("contractType"), filters.type()));
        if (filters.search() != null && !filters.search().isBlank()) {
            visible = cb.and(visible, cb.like(cb.lower(item.get("contractCode")), literalSearch(filters.search()), '!'));
        }
        return visible;
    }

    private static Expression<Long> countIf(CriteriaBuilder cb, Predicate condition) {
        return cb.count(cb.<Integer>selectCase().when(condition, 1).otherwise(cb.nullLiteral(Integer.class)));
    }

    public Detail detail(String username, long id) {
        var scope = scope(username);
        var item = readItem(scope, id, true);
        if (item == null) throw unavailable();
        Actions actions = null;
        if (item.status() == ContractStatus.DRAFT || item.status() == ContractStatus.PENDING_EFFECTIVE) {
            var contract = em.find(Contract.class, id);
            var state = history.inspect(id);
            actions = history.actions(contract, state, scope.actor);
            if (item.status() == ContractStatus.DRAFT) {
                boolean finalizer = ContractFinalizationPolicy.authorized(scope.actor);
                var source = contract.getPreviousContract();
                var offer = source == null || item.draftVersion() == null && !finalizer
                        || readItem(scope, source.getId(), false) == null ? null
                        : renewals.offer(source, id, scope.actor.date());
                if (!ContractHistory.draft(state) || source != null && offer == null
                        || state == ContractHistory.State.RETURNED
                        && history.payrollUsed(id, contract.getStartDate(), contract.getEndDate())) item = item.withoutEdit();
                var preview = finalizer ? finalization.preview(contract, offer, scope.actor.date(), state) : null;
                return new Detail(item, offer, preview, actions, null, null, null);
            }
        }
        // readItem has applied H03, anti-self and protection at start and today.
        var termination = item.status() == ContractStatus.ACTIVE && ContractTerminationPolicy.authorized(scope.actor)
                ? terminations.offer(em.find(Contract.class, id), scope.actor) : null;
        var activation = item.status() == ContractStatus.PENDING_EFFECTIVE && ContractActivationPolicy.authorized(scope.actor)
                ? activations.preview(em.find(Contract.class,id),scope.actor) : null;
        var expiration = item.status() == ContractStatus.ACTIVE && ContractExpirationPolicy.authorized(scope.actor)
                ? expirations.preview(em.find(Contract.class,id),scope.actor) : null;
        if (item.status() != ContractStatus.DRAFT && item.employeeId() != null
                && ContractDraftPolicy.canCreate(scope.actor) && scope.actor.hasOrganization(ContractDraftPolicy.RENEW)) {
            return new Detail(item, renewals.offer(em.find(Contract.class, id), null, scope.actor.date()), null, actions, termination, activation, expiration);
        }
        return new Detail(item, null, null, actions, termination, activation, expiration);
    }

    private Item readItem(Scope scope, long id, boolean detail) {
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Item.class);
        var rows = new Rows(cb, query, scope, null, null);
        rows.conditions.add(cb.equal(rows.contract.get("id"), id));
        return em.createQuery(query.select(rows.item(detail)).where(rows.where())).getSingleResultOrNull();
    }

    public ContractEvents events(String username, long id, ContractEvents.Filters filters) {
        var scope = scope(username);
        if (readItem(scope, id, false) == null) throw unavailable();
        // Use the target from the authorized row, never a client-supplied employee or audit ID.
        return history.events(em.find(Contract.class, id), filters);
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
            query.select(rows.item(false)).where(rows.where())
                    .orderBy(cb.desc(rows.contract.get("startDate")), cb.desc(rows.contract.get("id")));
            items = em.createQuery(query).setFirstResult(Math.toIntExact(offset)).setMaxResults(size).getResultList();
        }
        return new ContractPage(items, total, page, size, scope.actor.date(), summary, departments,
                ContractDraftPolicy.canCreate(scope.actor));
    }

    private static Predicate visible(Scope scope, Root<Employee> employee, CriteriaQuery<?> query, CriteriaBuilder cb) {
        if (scope.actor.owner()) return cb.conjunction();
        return cb.and(cb.notEqual(employee.get("id"), scope.actor.employeeId()),
                scope.targets.toPredicate(employee, query, cb));
    }

    /** Report projection reuses H03 predicates; no terms, file metadata, commands or unpaged list API. */
    public com.peoplebase.api.reports.ReportReadAccess.Page report(String username, Filters filters, String timeState,
            com.peoplebase.api.reports.ReportReadAccess.Context context) {
        var scope=scope(username);var cb=em.getCriteriaBuilder();
        var query=cb.createTupleQuery();var rows=new Rows(cb,query,scope,null,filters);
        if(filters.employeeId()!=null) {
            rows.conditions.add(rows.identity);
            rows.conditions.add(cb.equal(rows.employee.get("id"),filters.employeeId()));
        }
        var c=rows.contract;
        var effective=cb.and(cb.equal(c.get("status"),ContractStatus.ACTIVE),cb.lessThanOrEqualTo(c.get("startDate"),context.date()),
                cb.or(cb.isNull(c.get("endDate")),cb.greaterThanOrEqualTo(c.get("endDate"),context.date())));
        var pastEnd=cb.and(cb.equal(c.get("status"),ContractStatus.ACTIVE),cb.isNotNull(c.get("endDate")),cb.lessThan(c.get("endDate"),context.date()));
        if("CURRENT_EFFECTIVE".equals(timeState))rows.conditions.add(effective);
        else if("ACTIVE_PAST_END".equals(timeState))rows.conditions.add(pastEnd);
        else if(!"ALL".equals(timeState))throw new BusinessRuleException("Bộ lọc hiệu lực hợp đồng không hợp lệ.");
        query.multiselect(c.get("id"),c.get("contractCode"),c.get("contractType"),c.get("status"),c.get("startDate"),c.get("endDate"),c.get("version"),
            cb.<Long>selectCase().when(rows.identity,rows.employee.get("id")).otherwise(cb.nullLiteral(Long.class)),
            rows.permitted(rows.employee.get("employeeCode")),rows.permitted(rows.name),
            cb.<Long>selectCase().when(rows.identity,rows.departmentId).otherwise(cb.nullLiteral(Long.class)),rows.permitted(rows.departmentName),rows.expiring,effective,pastEnd)
            .where(rows.where()).orderBy(cb.asc(c.get("contractCode")),cb.asc(c.get("id")));
        var items=em.createQuery(query).getResultList().stream().map(t->com.peoplebase.api.reports.ReportReadAccess.row(
            "contractId",t.get(0).toString(),"code",t.get(1),"type",t.get(2).toString(),"status",t.get(3).toString(),
            "startDate",t.get(4).toString(),"endDate",t.get(5)==null?null:t.get(5).toString(),"contractVersion",t.get(6).toString(),
            "employeeId",t.get(7)==null?null:t.get(7).toString(),"employeeCode",t.get(8),"employeeName",t.get(9),
            "departmentId",t.get(10)==null?null:t.get(10).toString(),"departmentName",t.get(11),
            "expiringSoon",t.get(12),"currentlyEffective",t.get(13),"activePastEnd",t.get(14))).toList();
        var summary=com.peoplebase.api.reports.ReportReadAccess.row("total",(long)items.size(),"statuses",com.peoplebase.api.reports.ReportReadAccess.counts(items,"status"),
            "types",com.peoplebase.api.reports.ReportReadAccess.counts(items,"type"),"currentlyEffective",items.stream().filter(r->Boolean.TRUE.equals(r.get("currentlyEffective"))).count(),
            "expiringSoon",items.stream().filter(r->Boolean.TRUE.equals(r.get("expiringSoon"))).count(),"activePastEnd",items.stream().filter(r->Boolean.TRUE.equals(r.get("activePastEnd"))).count());
        var options=new java.util.LinkedHashMap<String,java.util.Map<String,Object>>();
        for(var item:items)if(item.get("departmentId")!=null)options.put(item.get("departmentId").toString(),com.peoplebase.api.reports.ReportReadAccess.row("id",item.get("departmentId"),"name",item.get("departmentName")));
        int page=filters.page()==null?0:filters.page(),size=filters.size()==null?20:filters.size();
        return new com.peoplebase.api.reports.ReportReadAccess.Page(com.peoplebase.api.reports.ReportReadAccess.meta(context,"H03_CURRENT_PERSISTED_AND_DATE_SEMANTICS_V1"),summary,
            java.util.Map.of(),java.util.Map.of("departments",java.util.List.copyOf(options.values())),com.peoplebase.api.reports.ReportReadAccess.slice(items,page,size),items.size(),page,size,
            java.util.Map.of("expiryWarningDays","30","historicalAsOf","NOT_IMPLEMENTED"));
    }

    private static final class Rows {
        final CriteriaQuery<?> query;
        final Access actor;
        final CriteriaBuilder cb;
        final Root<Contract> contract;
        final Root<Employee> employee;
        final List<Predicate> conditions = new ArrayList<>();
        final Predicate identity, expiring;
        final Expression<String> name, departmentName;
        final Path<Long> departmentId;

        Rows(CriteriaBuilder cb, CriteriaQuery<?> query, Scope scope, Long employeeId, Filters filters) {
            this.cb = cb;
            this.query = query;
            actor = scope.actor;
            contract = query.from(Contract.class);
            employee = query.from(Employee.class);
            conditions.add(cb.equal(contract.get("employee"), employee));
            conditions.add(visible(scope, employee, query, cb));
            if (employeeId != null) conditions.add(cb.equal(employee.get("id"), employeeId));
            if (!actor.owner()) conditions.add(ContractDraftPolicy.unprotected(cb, query, employee, contract.get("startDate")));

            var today = scope.actor.date();
            var assignment = employee.join(EmployeeAssignment.class, JoinType.LEFT);
            assignment.on(cb.equal(assignment.get("employee"), employee),
                    ContractDraftPolicy.effective(cb, assignment, cb.literal(today)));
            var department = assignment.join("department", JoinType.LEFT);
            departmentId = department.get("id");
            departmentName = department.get("name");
            name = cb.concat(cb.concat(employee.get("firstName"), " "), employee.get("lastName"));
            identity = scope.identities.toPredicate(employee, query, cb);
            expiring = expiring(cb, contract, today);
            if (filters != null) filter(filters);
        }

        private void filter(Filters f) {
            if (f.status() != null) conditions.add(cb.equal(contract.get("status"), f.status()));
            if (f.type() != null) conditions.add(cb.equal(contract.get("contractType"), f.type()));
            if (f.departmentId() != null) conditions.add(cb.and(identity, cb.equal(departmentId, f.departmentId())));
            if (f.startYear() != null) conditions.add(cb.between(contract.get("startDate"),
                    LocalDate.of(f.startYear(), 1, 1), LocalDate.of(f.startYear(), 12, 31)));
            if (Boolean.TRUE.equals(f.expiringSoon())) conditions.add(expiring);
            if (f.search() != null && !f.search().isBlank()) {
                String term = literalSearch(f.search());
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
            return countIf(cb, condition);
        }

        Expression<String> permitted(Expression<String> value) {
            return cb.<String>selectCase().when(identity, value).otherwise(cb.nullLiteral(String.class));
        }

        Selection<Item> item(boolean detail) {
            return cb.construct(Item.class, contract.get("id"), contract.get("contractCode"), contract.get("contractType"),
                    contract.get("status"), contract.get("signedDate"), contract.get("startDate"), contract.get("endDate"),
                    contract.get("terminationDate"), expiring,
                    cb.<Long>selectCase().when(identity, employee.get("id")).otherwise(cb.nullLiteral(Long.class)),
                    permitted(employee.get("employeeCode")),
                    permitted(name), permitted(departmentName),
                    ContractDraftPolicy.editableVersion(cb, query, employee, contract, actor, detail));
        }
    }
}
