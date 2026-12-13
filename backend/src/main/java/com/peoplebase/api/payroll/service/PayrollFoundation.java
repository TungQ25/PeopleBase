package com.peoplebase.api.payroll.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollFoundation {
    public enum Command {
        MANAGE_WORK_CREDIT_POLICY("WorkCreditPolicy"),
        MANAGE_OVERTIME_BASIS_POLICY("OvertimeBasisPolicy"),
        MANAGE_POLICY("PayrollPolicy"),
        CREATE_PERIOD("PayrollPeriod"),
        MANAGE_PERIOD("PayrollPeriod");

        public final String permission;
        private final String entity;

        Command(String entity) {
            this.permission = "payroll." + name().toLowerCase(Locale.ROOT);
            this.entity = entity;
        }
    }

    public record Target(long employeeId, LocalDate workDate) {}
    public record View(long actorId, Proof grant, Proof protectedGrant) {}
    public record Authority(long actorId, Command command, Proof grant) {}

    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final UserAccountRepository accounts;
    private final EntityManager em;
    private final Clock clock;

    public View viewConfiguration(String username) {
        var actor = auth.access(username);
        return new View(actor.accountId(), grants.organizationRole(actor, "payroll.view"), null);
    }

    // An organization grant already covers every location. Resolve protected IDs once per date,
    // then use the normal scoped checks for the subset needing additional authority.
    void checkOrganizationCoverage(String username, Collection<Target> targets) {
        var actor = auth.access(username);
        grants.organizationRole(actor, "payroll.view");
        Map<LocalDate, List<Long>> protectedByDate = new HashMap<>();
        var current = protectedByDate.computeIfAbsent(actor.date(), auth::protectedEmployees);
        var sensitive = targets.stream().filter(t -> current.contains(t.employeeId())
                || protectedByDate.computeIfAbsent(t.workDate(), auth::protectedEmployees).contains(t.employeeId()))
                .toList();
        if (!sensitive.isEmpty()) viewCoverage(username, sensitive);
    }

    // Supply the complete server-resolved employee/date set, including historical targets.
    public View viewCoverage(String username, Collection<Target> targets) {
        var actor = auth.access(username);
        var checks = targets.stream()
                .flatMap(t -> Stream.of(t, new Target(t.employeeId(), actor.date())))
                .distinct().map(t -> auth.employeeAccess(actor, t.employeeId(), t.workDate())).toList();
        var grant = grants.scopedRole(actor, "payroll.view", checks);
        var sensitive = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = sensitive.isEmpty() ? null : grants.scopedRole(actor, "payroll.view_protected", sensitive);
        return new View(actor.accountId(), grant, extra);
    }

    // Same lock order as role administration. Acquire before any policy or period locks.
    public Authority lockCommand(String username, Command command) {
        var actor = lockActor(username);
        return new Authority(actor.accountId(), command, grants.organizationRole(actor, command.permission));
    }

    AuthorizationService.Access lockActor(String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var id = auth.access(username).accountId();
        accounts.lockById(id).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        if (!id.equals(actor.accountId())) throw AuthorizationService.denied();
        return actor;
    }

    // Revalidate the exact grant after any lock wait, within the writer's transaction.
    public void audit(Authority authority, long targetId, String reason,
                      Map<String, String> before, Map<String, String> after) {
        var account = em.getReference(UserAccount.class, authority.actorId());
        var command = authority.command();
        if (!authority.equals(lockCommand(account.getUsername(), command))) throw AuthorizationService.denied();
        var values = new LinkedHashMap<>(after);
        values.put("permission", command.permission);
        values.put("grant", authority.grant().toString());
        recordAudit(account.getId(), "PAYROLL_" + command.name(), command.entity, targetId, reason, before, values);
    }

    void recordAudit(long actorId, String action, String entity, long targetId, String reason,
                     Map<String, String> before, Map<String, String> values) {
        String normalized = TextNormalizer.nullable(reason);
        if (normalized == null || normalized.length() > 2000 || targetId <= 0)
            throw new BusinessRuleException("Cần đối tượng hợp lệ và lý do từ 1 đến 2000 ký tự.");
        var account = em.getReference(UserAccount.class, actorId);
        var event = new AuditLog();
        event.setActor(account);
        event.setActorUsername(account.getUsername());
        event.setAction(action);
        event.setEntityType(entity);
        event.setEntityId(targetId);
        if (!before.isEmpty()) event.setBeforeData(new AuditData(1, Map.copyOf(before)));
        event.setAfterData(new AuditData(1, values));
        event.setReason(normalized);
        event.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(event);
        em.flush();
    }
}
