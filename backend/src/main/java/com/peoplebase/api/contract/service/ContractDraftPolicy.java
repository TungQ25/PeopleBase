package com.peoplebase.api.contract.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.lifecycle.entity.ResignationRequest;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.persistence.criteria.*;

import java.time.LocalDate;

final class ContractDraftPolicy {
    static final String CREATE = "contract.create";
    static final String UPDATE = "contract.update_draft";
    static final String RENEW = "contract.renew";

    private ContractDraftPolicy() {}

    static boolean canCreate(Access actor) {
        return actor.hasOrganization(CREATE) && actor.hasOrganization("contract.view") && actor.has("employee.view");
    }

    static Predicate effective(CriteriaBuilder cb, From<?, ?> row, Expression<LocalDate> date) {
        return cb.and(cb.lessThanOrEqualTo(row.get("effectiveFrom"), date),
                cb.or(cb.isNull(row.get("effectiveTo")), cb.greaterThan(row.get("effectiveTo"), date)));
    }

    // Use the same historical protection for H03 reads, prospective employees and new terms.
    static Predicate unprotected(CriteriaBuilder cb, CriteriaQuery<?> query, Root<Employee> employee,
                                 Expression<LocalDate> start) {
        var executives = query.subquery(Long.class);
        var level = executives.from(EmployeeAssignment.class);
        executives.select(level.get("id")).where(cb.equal(level.get("employee"), employee),
                cb.equal(level.get("managementLevel"), ManagementLevel.CEO), effective(cb, level, start));
        var heads = query.subquery(Long.class);
        var head = heads.from(ManagerAssignment.class);
        heads.select(head.get("id")).where(cb.equal(head.get("manager"), employee),
                cb.isTrue(head.get("department").get("hrDepartment")), effective(cb, head, start));
        return cb.and(cb.not(cb.exists(executives)), cb.not(cb.exists(heads)));
    }

    private static Predicate eligible(CriteriaBuilder cb, Root<Employee> employee) {
        return cb.and(cb.isNull(employee.get("onboardingClosedAt")),
                employee.get("status").in(EmployeeStatus.PENDING_ONBOARDING, EmployeeStatus.ACTIVE,
                        EmployeeStatus.TEMPORARILY_INACTIVE));
    }

    static Predicate eligiblePeriod(CriteriaBuilder cb, CriteriaQuery<?> query, Root<Employee> employee,
                                    LocalDate start, LocalDate end) {
        var exits = query.subquery(Long.class);
        var exit = exits.from(ResignationRequest.class);
        Path<LocalDate> lwd = exit.get("approvedLastWorkingDate");
        exits.select(exit.get("id")).where(cb.equal(exit.get("targetEmployeeId"), employee.get("id")),
                exit.get("workflowRequest").get("status").in(WorkflowRequestStatus.APPROVED, WorkflowRequestStatus.COMPLETED),
                end == null ? cb.conjunction() : cb.or(cb.isNull(lwd), cb.lessThan(lwd, end)));
        return cb.and(eligible(cb, employee), cb.not(cb.exists(exits)),
                cb.or(cb.isNull(employee.get("actualJoinDate")), cb.lessThanOrEqualTo(employee.get("actualJoinDate"), start)));
    }

    static Expression<Long> editableVersion(CriteriaBuilder cb, CriteriaQuery<?> query, Root<Employee> employee,
                                            Root<Contract> contract, Access actor, boolean detail) {
        if (!actor.hasOrganization(UPDATE)) return cb.nullLiteral(Long.class);
        var origin = cb.and(cb.isNull(contract.get("previousContract")), evidence(cb, query, contract, "CREATE"));
        // Linked drafts need a fresh check of their source and chain on UI-19.
        if (detail) origin = cb.or(origin, cb.and(cb.isNotNull(contract.get("previousContract")),
                evidence(cb, query, contract, "RENEW")));
        var editable = cb.and(eligible(cb, employee), cb.equal(contract.get("status"), ContractStatus.DRAFT),
                origin, cb.isNull(contract.get("finalizedAt")));
        // Only detail replays the full audit chain before exposing a returned draft for editing.
        if (!detail) editable = cb.and(editable, cb.not(evidence(cb, query, contract, "FINALIZE")));
        return cb.<Long>selectCase().when(editable, contract.get("version")).otherwise(cb.nullLiteral(Long.class));
    }

    private static Predicate evidence(CriteriaBuilder cb, CriteriaQuery<?> query, Root<Contract> contract, String action) {
        var events = query.subquery(Long.class);
        var event = events.from(AuditLog.class);
        events.select(event.get("id")).where(cb.equal(event.get("entityType"), "Contract"),
                cb.equal(event.get("entityId"), contract.get("id")), cb.equal(event.get("action"), action));
        return cb.exists(events);
    }
}
