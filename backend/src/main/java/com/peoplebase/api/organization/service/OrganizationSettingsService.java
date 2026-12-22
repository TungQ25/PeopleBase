package com.peoplebase.api.organization.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.dto.OrganizationCommands;
import com.peoplebase.api.organization.dto.SettingsCommands.*;
import com.peoplebase.api.organization.entity.OrganizationSettings;
import com.peoplebase.api.organization.repository.OrganizationSettingsRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrganizationSettingsService {
    private static final String VIEW = "organization_settings.view";
    private static final String CONFIGURE = "organization_settings.configure";
    private static final String APPROVE = "organization_settings.approve";
    private final OrganizationSettingsRepository settings;
    private final EmployeeIdentityService identity;
    private final AuthorizationService authorization;
    private final UserAccountRepository accounts;
    private final EntityManager em;
    private final Clock clock;
    private final Validator validator;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Directory directory(String username) {
        requireOwner(username, VIEW);
        return directory();
    }

    public Revision revision(String username, int number) {
        requireOwner(username, VIEW);
        return view(find(number));
    }

    public Revision effective(String username, LocalDate date) {
        requireOwner(username, VIEW);
        Instant now = clock.instant();
        return view(date == null ? identity.settingsAt(now) : identity.settingsForDate(date, now));
    }

    @Transactional
    public Directory create(String username, String expected, Draft draft) {
        Access actor = writer(username, CONFIGURE, expected);
        validateInput(draft);
        return insert(actor, draft);
    }

    // The exclusion constraint covers drafts. Only an explicit, future cutover may
    // release an open tail. Approval is always a later, independent command.
    @Transactional
    public Directory successor(String username, String expected, int predecessor, Successor request) {
        Access actor = writer(username, CONFIGURE, expected);
        validateInput(request);
        var previous = locked(predecessor);
        var draft = request.draft();
        var boundary = draft.effectiveFrom();
        Instant now = clock.instant();
        if (previous.getApprovedAt() == null || previous.getApprovedAt().isAfter(now)
                || previous.getEffectiveTo() != null || !boundary.isAfter(previous.getEffectiveFrom())
                || !boundary.isAfter(now.atZone(ZoneId.of(previous.getBusinessTimezone())).toLocalDate())) {
            throw new ConflictException("A successor requires a future boundary on an open approved revision.");
        }
        if (settings.losesCoverage(previous.getId(), boundary))
            throw new ConflictException("The new boundary would invalidate existing Settings coverage.");
        AuditData before = snapshot(previous);
        previous.closeAt(boundary);
        store(actor, previous, "SETTINGS_CLOSED", before, draft.reason());
        return insert(actor, draft);
    }

    private Directory insert(Access actor, Draft draft) {
        int last = settings.maxRevision();
        if (last == Integer.MAX_VALUE) throw new ConflictException("Settings revision limit reached.");
        var row = OrganizationSettings.draft(last + 1, actor.accountId());
        configure(row, draft);
        store(actor, row, "SETTINGS_DRAFT_CREATED", null, draft.reason());
        return directory();
    }

    @Transactional
    public Directory update(String username, String expected, int number, Draft draft) {
        Access actor = writer(username, CONFIGURE, expected);
        validateInput(draft);
        var row = editable(number);
        if (!row.getEffectiveFrom().equals(draft.effectiveFrom()) && settings.hasPredecessor(row.getEffectiveFrom()))
            throw new ConflictException("The preceding approved revision is already closed at this boundary.");
        AuditData before = snapshot(row);
        configure(row, draft);
        if (before.equals(snapshot(row))) throw new BusinessRuleException("No Settings changes submitted.");
        store(actor, row, "SETTINGS_DRAFT_UPDATED", before, draft.reason());
        return directory();
    }

    @Transactional
    public Directory approve(String username, String expected, int number, Approval request) {
        Access actor = writer(username, APPROVE, expected);
        validateInput(request);
        var row = editable(number);
        if (row.getCreatedById() == null) throw new ConflictException("Draft creator is missing.");
        validatePolicy(row);
        AuditData before = snapshot(row);
        // V1.1 exception only for this singleton. No Workflow decision or generic SoD override.
        row.approve(actor.accountId(), clock.instant());
        store(actor, row, "SETTINGS_APPROVED", before, request.reason());
        return directory();
    }

    private Access requireOwner(String username, String permission) {
        Access actor = authorization.access(username);
        if (!actor.owner()) throw AuthorizationService.denied();
        authorization.requireOrganization(actor, permission);
        return actor;
    }

    private Access writer(String username, String permission, String expected) {
        requireOwner(username, permission);
        var owner = accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        settings.lockDirectory();
        em.refresh(owner);
        Access actor = requireOwner(username, permission);
        if (!owner.getId().equals(actor.accountId())) throw AuthorizationService.denied();
        if (!OrganizationCommands.requireRevision(expected).equals("\"" + settings.token() + "\""))
            throw new ConflictException("Settings have changed. Reload the directory.");
        return actor;
    }

    private void validateInput(Object input) {
        if (input == null || !validator.validate(input).isEmpty())
            throw new BusinessRuleException("Invalid Settings command or missing confirmation.");
    }

    private void configure(OrganizationSettings row, Draft draft) {
        var code = draft.employeeCodeFormat();
        row.configure(draft.effectiveFrom(), draft.effectiveTo(), draft.businessTimezone(),
                draft.emailDomain().strip().toLowerCase(Locale.ROOT), draft.emailNamingRule().pattern(),
                code.prefix(), code.minimumDigits());
        validatePolicy(row);
    }

    private void validatePolicy(OrganizationSettings row) {
        var from = row.getEffectiveFrom();
        var to = row.getEffectiveTo();
        if (from.getYear() < 1 || from.getYear() > 9999 || to != null && (!to.isAfter(from) || to.getYear() > 9999))
            throw new BusinessRuleException("Invalid effective range.");
        if (!ZoneId.getAvailableZoneIds().contains(row.getBusinessTimezone()) || !settings.knownZone(row.getBusinessTimezone()))
            throw new BusinessRuleException("Unknown business timezone.");
        var policy = identity.namingPolicy(row);
        if (policy.prefix().isBlank() || row.getEmailNamingRule().size() != 1 || row.getEmployeeCodeFormat().size() != 2)
            throw new BusinessRuleException("Invalid Settings naming fields.");
        if (settings.overlaps(row)) throw new ConflictException("Settings ranges cannot overlap.");
    }

    private OrganizationSettings find(int number) {
        return settings.find(number).orElseThrow(() -> new ResourceNotFoundException("Settings revision not found."));
    }

    private OrganizationSettings locked(int number) {
        var row = find(number);
        settings.lockAndRefresh(row);
        return row;
    }

    private OrganizationSettings editable(int number) {
        var row = locked(number);
        if (row.getApprovedAt() != null) throw new ConflictException("Approved Settings are immutable.");
        return row;
    }

    private Directory directory() {
        return new Directory(settings.token(), settings.revisions().stream().map(this::view).toList());
    }

    private Revision view(OrganizationSettings row) {
        var code = row.getEmployeeCodeFormat();
        var email = row.getEmailNamingRule();
        // Never echo arbitrary JSON keys from legacy Settings.
        return new Revision(row.getId(), row.getRevision(), row.getVersion(), row.getCreatedAt(), row.getCreatedById(),
                row.getApprovedAt(), row.getApprovedById(), row.getEffectiveFrom(), row.getEffectiveTo(),
                row.getBusinessTimezone(), row.getEmailDomain(),
                email != null && email.get("pattern") instanceof String p ? new EmailRule(p) : null,
                code != null && code.get("prefix") instanceof String prefix && code.get("minimumDigits") instanceof Integer digits
                        ? new CodeFormat(prefix, digits) : null,
                row.getMaxAdvanceMonths(), row.getMorningCutoff(), row.getAfternoonCutoff(), row.getDayCutoff());
    }

    private AuditData snapshot(OrganizationSettings row) {
        Revision r = view(row);
        Map<String, String> values = new TreeMap<>();
        values.put("revision", String.valueOf(r.revision()));
        values.put("version", String.valueOf(r.version()));
        values.put("createdById", String.valueOf(r.createdById()));
        values.put("createdAt", String.valueOf(r.createdAt()));
        values.put("approvedById", String.valueOf(r.approvedById()));
        values.put("approvedAt", String.valueOf(r.approvedAt()));
        values.put("effectiveFrom", r.effectiveFrom().toString());
        values.put("effectiveTo", String.valueOf(r.effectiveTo()));
        values.put("businessTimezone", r.businessTimezone());
        values.put("emailDomain", String.valueOf(r.emailDomain()));
        if (r.emailNamingRule() != null) values.put("pattern", r.emailNamingRule().pattern());
        if (r.employeeCodeFormat() != null) {
            values.put("prefix", r.employeeCodeFormat().prefix());
            values.put("minimumDigits", r.employeeCodeFormat().minimumDigits().toString());
        }
        return new AuditData(1, values);
    }

    private void store(Access actor, OrganizationSettings row, String action, AuditData before, String reason) {
        settings.store(row);
        var audit = new AuditLog();
        var user = em.getReference(UserAccount.class, actor.accountId());
        audit.setActor(user);
        audit.setActorUsername(user.getUsername());
        audit.setAction(action);
        audit.setEntityType("OrganizationSettings");
        audit.setEntityId(row.getId());
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        audit.setReason(reason.strip());
        audit.setBeforeData(before);
        var after = snapshot(row);
        if ("SETTINGS_APPROVED".equals(action)) after.values().put("confirmed", "true");
        if ("SETTINGS_CLOSED".equals(action)) after.values().put("confirmClosure", "true");
        audit.setAfterData(after);
        settings.append(audit);
    }
}
