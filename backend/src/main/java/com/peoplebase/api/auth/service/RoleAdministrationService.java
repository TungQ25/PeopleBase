package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.entity.*;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.transaction.annotation.Propagation;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class RoleAdministrationService {
    private final AuthorizationService authorization;
    private final AccountService accountService;
    private final UserAccountRepository accounts;
    private final EmployeeIdentityService calendar;
    private final EntityManager em;
    private final AuthAudit audit;
    private final ManagementLevelQuery levelQuery;
    private final RoleConfigurationQuery roleQuery;

    @Transactional(readOnly = true)
    public Catalog catalog(String username) {
        Access access = authorization.access(username);
        authorization.requireOrganization(access, "role.view");
        var permissions = em.createQuery("from Permission p where p.active = true order by p.code", Permission.class)
                .getResultList().stream().map(p -> new PermissionEntry(p.getCode(), p.getName(), p.getModule())).toList();
        var roles = em.createQuery("from Role r order by r.code", Role.class).getResultList().stream()
                .map(this::view).toList();
        var policies = em.createQuery("""
                select m from ManagementLevelPermission m join fetch m.permission
                order by m.managementLevel, m.permission.code
                """, ManagementLevelPermission.class).getResultList().stream()
                .map(m -> new LevelEntry(m.getManagementLevel(), m.getPermission().getCode(), m.getScope(), m.isMandatory())).toList();
        return new Catalog(permissions, roles, policies);
    }

    public RoleEntry saveRole(Long id, String code, String name, String description, DataScopeType scope,
                              boolean active, Set<String> permissionCodes, Long version, String reason, String username) {
        return saveRole(id,code,name,description,scope,active,permissionCodes,version,reason,username,null);
    }

    public RoleEntry saveRole(Long id, String code, String name, String description, DataScopeType scope,
                              boolean active, Set<String> permissionCodes, Long version, String reason, String username, String revision) {
        Access access = lockPolicy(username);
        authorization.requireOrganization(access, "role.configure");
        if(code==null||!code.matches("[A-Z][A-Z0-9_]{0,49}")||name==null||name.isBlank()||name.length()>150
                ||description!=null&&description.length()>2000||scope==null||permissionCodes==null||permissionCodes.size()>200
                ||reason==null||reason.isBlank()||reason.length()>2000)throw new BusinessRuleException("Thông tin Role không hợp lệ.");
        reason=reason.strip();
        Role role = id == null ? new Role() : role(id);
        if(id!=null&&revision!=null&&!revision.equals(roleQuery.revision(role)))throw new ConflictException("Role hoặc Permission Catalog đã thay đổi. Vui lòng tải lại.");
        var permissions = permissionCodes.isEmpty()?List.<Permission>of():em.createQuery("select p from Permission p where p.code in :codes and (p.active=true or p.id in (select rp.permission.id from RolePermission rp where rp.role.id=:role))",Permission.class)
                .setParameter("codes",permissionCodes).setParameter("role",id==null?0L:id).getResultList();
        if(permissions.size()!=permissionCodes.size())throw new BusinessRuleException("Danh sách quyền chứa mã không hợp lệ hoặc inactive mới.");
        if (id == null) {
            role.setCode(TextNormalizer.code(code));
            if(em.createQuery("select count(r) from Role r where r.code=:code",Long.class).setParameter("code",role.getCode()).getSingleResult()>0)throw new ConflictException("Role Code đã tồn tại.");
        } else if (!Objects.equals(role.getVersion(), version) || !role.getCode().equals(TextNormalizer.code(code))) {
            throw new ConflictException("Nhóm quyền đã thay đổi.");
        }
        if (reservedCode(role.getCode())) throw new BusinessRuleException("Mã nhóm quyền trùng cấp quản lý hoặc loại tài khoản.");
        checkDelegation(access, role, permissions);
        if (!active && AuthorizationService.HR_MANAGER.equals(role.getCode()) && em.createQuery("""
                select count(g) from AccountRole g where g.role = :role
                and (g.validTo is null or g.validTo > :now)
                """, Long.class).setParameter("role", role).setParameter("now", Instant.now()).getSingleResult() > 0)
            throw new ConflictException("Không thể ngừng vai trò HR_MANAGER trong nhiệm kỳ hiện tại hoặc tương lai.");

        Map<String, String> before = id == null ? Map.of() : roleSnapshot(view(role));
        role.setName(name.strip());
        role.setDescription(TextNormalizer.nullable(description));
        role.setDefaultScope(scope);
        role.setActive(active);
        if (id == null) em.persist(role);
        List<RolePermission> links = rolePermissions(role);
        Set<String> existing = new HashSet<>();
        for (RolePermission link : links) {
            String previousCode = link.getPermission().getCode();
            if (permissionCodes.contains(previousCode)) existing.add(previousCode);
            else em.remove(link);
        }
        for (Permission permission : permissions) {
            if (existing.contains(permission.getCode())) continue;
            RolePermission link = new RolePermission();
            link.setRole(role);
            link.setPermission(permission);
            em.persist(link);
        }
        // Mapping-only changes must also invalidate the configuration revision used by clients.
        if (id != null) {
            em.flush();
            em.lock(role, jakarta.persistence.LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        }
        RoleEntry updated = view(role);
        audit.record(actor(access), id == null ? "ROLE_CREATED" : "ROLE_CONFIGURED", "Role", role.getId(),
                before, roleSnapshot(updated), reason);
        return updated;
    }

    public void setLevelPermission(ManagementLevel level, String code, DataScopeType scope, String reason, String username) {
        Access access = lockPolicy(username);
        authorization.requireOrganization(access, "management_level.configure");
        Permission permission = permissions(Set.of(code)).getFirst();
        applyLevelPermission(access, level, permission, scope, levelReason(reason));
    }

    public record LevelChange(String permission, DataScopeType scope) {}
    public record LevelSaved(String revision) {}

    public LevelSaved configureLevel(ManagementLevel level, String revision, List<LevelChange> changes, String reason, String username) {
        Access access = lockPolicy(username);
        authorization.requireOrganization(access, "management_level.configure");
        if (!access.owner() && level == access.level()) throw AuthorizationService.denied();
        if (!Objects.equals(revision, levelQuery.revision(level))) throw new ConflictException("Cấu hình đã thay đổi. Vui lòng tải lại trước khi lưu.");
        String auditReason = levelReason(reason);
        if (changes == null || changes.isEmpty() || changes.size() > 200
                || changes.stream().anyMatch(change -> change == null || change.permission() == null || change.permission().isBlank())
                || changes.stream().map(LevelChange::permission).distinct().count() != changes.size()) {
            throw new BusinessRuleException("Danh sách thay đổi không hợp lệ.");
        }
        var current = levelQuery.links(level).stream().collect(java.util.stream.Collectors.toMap(m -> m.getPermission().getCode(), m -> m));
        var actual = changes.stream().filter(change -> !Objects.equals(change.scope(),
                current.containsKey(change.permission()) ? current.get(change.permission()).getScope() : null)).toList();
        if (actual.isEmpty()) throw new BusinessRuleException("Không có thay đổi để lưu.");
        for (LevelChange change : changes) {
            Permission permission = permissions(Set.of(change.permission())).getFirst();
            validateLevelChange(access, level, permission, change.scope(), current.get(change.permission()));
        }
        for (LevelChange change : actual) applyLevelPermission(access, level, permissions(Set.of(change.permission())).getFirst(), change.scope(), auditReason);
        em.flush();
        return new LevelSaved(levelQuery.revision(level));
    }

    private String levelReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 2000) throw new BusinessRuleException("Lý do bắt buộc và tối đa 2000 ký tự.");
        return reason.strip();
    }

    private void validateLevelChange(Access access, ManagementLevel level, Permission permission, DataScopeType scope, ManagementLevelPermission existing) {
        String code = permission.getCode();
        if (!access.owner() && (level == access.level() || !access.hasOrganization(code))) throw AuthorizationService.denied();
        if (existing != null && existing.isMandatory() && scope != DataScopeType.SELF) {
            throw new BusinessRuleException("Quyền SELF bắt buộc phải được giữ nguyên.");
        }
        if (scope != null && !ManagementLevelQuery.allowedScopes(level).contains(scope)) throw new BusinessRuleException("Phạm vi không phù hợp với cấp quản lý.");
    }

    private void applyLevelPermission(Access access, ManagementLevel level, Permission permission, DataScopeType scope, String reason) {
        var existing = em.createQuery("""
                from ManagementLevelPermission m where m.managementLevel = :level and m.permission = :permission
                """, ManagementLevelPermission.class).setParameter("level", level).setParameter("permission", permission)
                .getResultList().stream().findFirst().orElse(null);
        validateLevelChange(access, level, permission, scope, existing);
        Map<String, String> before = existing == null ? Map.of() : Map.of("scope", existing.getScope().name());
        if (scope == null) {
            if (existing != null) em.remove(existing);
        } else {
            ManagementLevelPermission policy = existing == null ? new ManagementLevelPermission() : existing;
            policy.setManagementLevel(level);
            policy.setPermission(permission);
            policy.setScope(scope);
            if (existing == null) em.persist(policy);
        }
        audit.record(actor(access), "LEVEL_PERMISSION_CONFIGURED", "ManagementLevel", null, before,
                Map.of("level", level.name(), "permission", permission.getCode(), "scope", scope == null ? "REMOVED" : scope.name()), reason);
    }

    @Transactional(readOnly = true)
    public List<GrantEntry> grants(Long accountId, String username) {
        Access access = authorization.access(username);
        UserAccount target = accounts.findById(accountId).orElseThrow(RoleAdministrationService::missing);
        accountService.authorizeMemberAction(access, "account.view", target);
        return accountGrants(target).stream()
                .map(this::grantEntry).toList();
    }

    @Transactional(readOnly = true)
    public GrantOptions grantOptions(Long accountId, Instant from, Instant to, String username) {
        Access access = authorization.access(username);
        UserAccount target = accounts.findById(accountId).orElseThrow(RoleAdministrationService::missing);
        accountService.authorizeMemberAction(access, "account.view", target);
        if (!canManageGrants(access, target)) return new GrantOptions(false, List.of(), List.of());

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        List<AccountRole> existing = accountGrants(target);
        List<AccountRole> open = existing.stream().filter(grant -> revocable(grant, now)
                && !AuthorizationService.HR_MANAGER.equals(grant.getRole().getCode())).toList();
        boolean canAssign = eligibleForGrant(target);
        Instant start = from == null ? now : from.truncatedTo(ChronoUnit.MICROS);
        Instant end = to == null ? null : to.truncatedTo(ChronoUnit.MICROS);
        List<Role> candidates = List.of();
        Access effective = access;
        if (canAssign && validPeriod(start, end, now)) {
            if (start.isAfter(now)) effective = authorization.accessAt(username, start);
            if (canManageGrants(effective, target)) {
                Set<Long> overlapping = new HashSet<>();
                for (AccountRole grant : existing) {
                    if (overlaps(grant, start, end)) overlapping.add(grant.getRole().getId());
                }
                candidates = em.createQuery("from Role r where r.active = true order by r.name, r.code", Role.class)
                        .getResultList().stream()
                        .filter(role -> !overlapping.contains(role.getId()))
                        .filter(role -> !AuthorizationService.HR_MANAGER.equals(role.getCode())).toList();
            }
        }

        Set<Role> rolesToCheck = new HashSet<>(candidates);
        open.stream().map(AccountRole::getRole).forEach(rolesToCheck::add);
        Set<Long> delegatable = delegatableRoleIds(access, rolesToCheck);
        Set<Long> effectiveDelegatable = effective == access ? delegatable : delegatableRoleIds(effective, candidates);
        return new GrantOptions(canAssign, candidates.stream()
                .filter(role -> delegatable.contains(role.getId()) && effectiveDelegatable.contains(role.getId()))
                .map(role -> new AssignableRole(role.getId(), role.getName(), role.getCode(), role.getDefaultScope())).toList(),
                open.stream().filter(grant -> delegatable.contains(grant.getRole().getId())).map(AccountRole::getId).toList());
    }

    public GrantEntry grant(Long accountId, Long roleId, Instant from, Instant to, String reason, String username) {
        Access access = lockPolicy(username);
        UserAccount target = accountService.lockAccount(accountId);
        if (!canManageGrants(access, target) || !eligibleForGrant(target)) throw AuthorizationService.denied();
        Role role = role(roleId);
        if (!role.isActive()) throw new BusinessRuleException("Nhóm quyền không hoạt động.");
        checkDelegation(access, role, List.of());
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant start = from == null ? now : from.truncatedTo(ChronoUnit.MICROS);
        Instant end = to == null ? null : to.truncatedTo(ChronoUnit.MICROS);
        if (!validPeriod(start, end, now)) throw new BusinessRuleException("Khoảng cấp quyền không hợp lệ.");
        if (start.isAfter(now)) {
            Access scheduledAccess = authorization.accessAt(username, start);
            accountService.authorizeMemberAction(scheduledAccess, "role.assign", target);
            checkDelegation(scheduledAccess, role, List.of());
        }
        if (AuthorizationService.HR_MANAGER.equals(role.getCode()))
            throw new BusinessRuleException("Chỉ cấp HR_MANAGER trong quyết định bổ nhiệm Trưởng phòng Nhân sự.");
        return persistGrant(access, target, role, null, start, end, reason);
    }

    // Only the independent appointment transaction can create or shorten an HR binding.
    @Transactional(propagation = Propagation.MANDATORY)
    public Long decideHrGrant(String username, ManagerAssignment appointment, LocalDate endDate,
                              boolean confirmed, String reason) {
        boolean ending = endDate != null;
        String permission = ending ? "manager_assignment.terminate" : "manager_assignment.appoint";
        Access access = lockPolicy(username);
        if (!confirmed || !access.owner() || !access.hasOrganization(permission)
                || !access.hasOrganization("employee.update_protected")
                || !access.hasOrganization("account.manage_protected")
                || !access.hasOrganization("role.assign")) throw AuthorizationService.denied();
        if (!em.contains(appointment) || appointment.getDepartment() == null
                || !appointment.getDepartment().isHrDepartment()
                || appointment.getManagementLevel() != ManagementLevel.DEPARTMENT_MANAGER)
            throw new ConflictException("Nhiệm kỳ Trưởng phòng Nhân sự không hợp lệ.");
        Long employeeId = appointment.getManager().getId();
        if (authorization.hrHeadAppointment(employeeId, appointment.getEffectiveFrom())
                .filter(found -> found.getId().equals(appointment.getId())).isEmpty())
            throw new ConflictException("Không xác minh được nguồn bổ nhiệm Trưởng phòng Nhân sự.");
        UserAccount target = accounts.findByEmployeeIdForUpdate(employeeId)
                .orElseThrow(() -> new BusinessRuleException("Trưởng phòng Nhân sự cần tài khoản thành viên."));
        if (!canManageGrants(access, target)) throw AuthorizationService.denied();
        if (!ending && !eligibleForGrant(target)) throw new BusinessRuleException("Tài khoản chưa đủ điều kiện cấp vai trò.");
        Role role = em.createQuery("from Role r where r.code = :code", Role.class)
                .setParameter("code", AuthorizationService.HR_MANAGER).getResultStream().findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu vai trò HR_MANAGER."));
        checkDelegation(access, role, List.of());
        Instant now = Instant.now();
        Instant start = grantDayStart(appointment.getEffectiveFrom(), now);
        Instant cutoff = appointment.getEffectiveTo() == null ? null
                : grantDayStart(appointment.getEffectiveTo(), now);
        Instant decision = ending ? grantDayStart(endDate, now) : start;
        Access scheduled = authorization.accessAt(username, decision);
        if (!scheduled.owner() || !scheduled.hasOrganization(permission)
                || !scheduled.hasOrganization("employee.update_protected")
                || !scheduled.hasOrganization("account.manage_protected") || !canManageGrants(scheduled, target))
            throw AuthorizationService.denied();
        checkDelegation(scheduled, role, List.of());
        if (!ending) {
            if (!role.isActive() || appointment.getEffectiveFrom().isBefore(access.date()))
                throw new BusinessRuleException("Không thể cấp HR_MANAGER cho nhiệm kỳ này.");
            return persistGrant(access, target, role, appointment, start, cutoff, reason).id();
        }
        var linked = em.createQuery("from AccountRole g where g.hrAppointment = :term", AccountRole.class)
                .setParameter("term", appointment).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        if (linked.size() != 1) throw new ConflictException("Nhiệm kỳ cần đúng một liên kết HR_MANAGER.");
        var grant = linked.getFirst();
        if (!target.getId().equals(grant.getAccount().getId()) || !role.getId().equals(grant.getRole().getId())
                || !start.equals(grant.getValidFrom()) || !Objects.equals(cutoff, grant.getValidTo())
                || grant.getRevokedBy() != null || !decision.isAfter(start) || (cutoff != null && !decision.isBefore(cutoff)))
            throw new ConflictException("Thời hạn hoặc nguồn cấp HR_MANAGER không khớp nhiệm kỳ.");
        closeGrant(access, target, grant, decision, reason);
        return grant.getId();
    }

    private Instant grantDayStart(LocalDate date, Instant now) {
        // Use the approved settings for the boundary, including an already scheduled successor.
        var settings = calendar.settingsForDate(date, now);
        return date.atStartOfDay(ZoneId.of(settings.getBusinessTimezone())).toInstant();
    }

    private GrantEntry persistGrant(Access access, UserAccount target, Role role, ManagerAssignment hrAppointment,
                                    Instant start, Instant effectiveEnd, String reason) {
        Long accountId = target.getId();
        boolean conflict = em.createQuery("""
                from AccountRole g where g.account = :account and g.role = :role
                """, AccountRole.class).setParameter("account", target).setParameter("role", role)
                .getResultList().stream().anyMatch(g -> overlaps(g, start, effectiveEnd));
        if (conflict) throw new ConflictException("Nhóm quyền đã được cấp trong khoảng thời gian này.");
        AccountRole grant = new AccountRole();
        grant.setAccount(target);
        grant.setRole(role);
        grant.setHrAppointment(hrAppointment);
        grant.setValidFrom(start);
        grant.setValidTo(effectiveEnd);
        grant.setGrantedBy(actor(access));
        grant.setReason(reason);
        em.persist(grant);
        target.revokeSessions();
        var snapshot = new LinkedHashMap<>(Map.of("role", role.getCode(), "grantId", grant.getId().toString(),
                "effectiveFrom", start.toString(), "effectiveTo", effectiveEnd == null ? "OPEN" : effectiveEnd.toString()));
        if (hrAppointment != null) snapshot.put("hrAppointmentId", hrAppointment.getId().toString());
        auditGrant(access, "ROLE_GRANTED", accountId, Map.of(), snapshot, reason);
        return grantEntry(grant);
    }

    public void revoke(Long accountId, Long grantId, String reason, String username) {
        Access access = lockPolicy(username);
        UserAccount target = accountService.lockAccount(accountId);
        if (!canManageGrants(access, target)) throw AuthorizationService.denied();
        AccountRole grant = em.find(AccountRole.class, grantId);
        if (grant == null || !grant.getAccount().getId().equals(accountId)) throw missing();
        checkDelegation(access, grant.getRole(), List.of());
        if (AuthorizationService.HR_MANAGER.equals(grant.getRole().getCode()) || grant.getHrAppointment() != null)
            throw new ConflictException("Chỉ thu hồi HR_MANAGER cùng quyết định kết thúc nhiệm kỳ.");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!revocable(grant, now)) return;
        closeGrant(access, target, grant, now.isBefore(grant.getValidFrom()) ? grant.getValidFrom() : now, reason);
    }

    private void closeGrant(Access access, UserAccount target, AccountRole grant, Instant end, String reason) {
        Long accountId = target.getId();
        Long grantId = grant.getId();
        grant.setRevokedBy(actor(access));
        grant.setValidTo(end);
        target.revokeSessions();
        auditGrant(access, "ROLE_REVOKED", accountId,
                Map.of("role", grant.getRole().getCode(), "grantId", grantId.toString()),
                Map.of("effectiveTo", grant.getValidTo().toString()), reason);
    }

    private void auditGrant(Access access, String action, Long accountId, Map<String, String> before,
                            Map<String, String> after, String reason) {
        try {
            audit.record(actor(access), action, "UserAccount", accountId, before, after, reason);
        } catch (org.hibernate.exception.ConstraintViolationException failure) {
            // IDENTITY inserts can fail here, before Spring's repository exception translation.
            throw new ConflictException("Không ghi được nhật ký thay đổi quyền. Giao dịch đã được hủy.");
        }
    }

    private Access lockPolicy(String username) {
        // All policy writers serialize on the singleton owner row before evaluating the actor's current authority.
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        return authorization.access(username);
    }

    private void checkDelegation(Access actor, Role role, List<Permission> desired) {
        if (actor.owner()) return;
        if (role.getId() != null && !delegatableRoleIds(actor, List.of(role)).contains(role.getId())) throw AuthorizationService.denied();
        if (desired.stream().anyMatch(p -> !actor.hasOrganization(p.getCode()))) throw AuthorizationService.denied();
    }

    private Set<Long> delegatableRoleIds(Access actor, Collection<Role> roles) {
        return roleQuery.delegatableRoleIds(actor, roles);
    }

    private List<AccountRole> accountGrants(UserAccount target) {
        return em.createQuery("""
                select g from AccountRole g join fetch g.role where g.account = :account order by g.validFrom desc, g.id desc
                """, AccountRole.class).setParameter("account", target).getResultList();
    }

    private boolean canManageGrants(Access access, UserAccount target) {
        return !access.accountId().equals(target.getId()) && accountService.canMemberAction(access, "role.assign", target);
    }

    private boolean eligibleForGrant(UserAccount target) {
        return target.getStatus() != AccountStatus.DISABLED && accountService.eligible(target);
    }

    private boolean validPeriod(Instant start, Instant end, Instant now) {
        return !start.isBefore(now) && (end == null || end.isAfter(start));
    }

    private boolean revocable(AccountRole grant, Instant now) {
        return grant.getRevokedBy() == null && (grant.getValidTo() == null || grant.getValidTo().isAfter(now));
    }

    private boolean overlaps(AccountRole grant, Instant start, Instant end) {
        Instant until = grant.getValidTo();
        return (until == null || until.isAfter(start) && until.isAfter(grant.getValidFrom()))
                && (end == null || grant.getValidFrom().isBefore(end));
    }

    private List<Permission> permissions(Set<String> codes) {
        if (codes.isEmpty()) return List.of();
        var result = em.createQuery("from Permission p where p.active = true and p.code in :codes", Permission.class)
                .setParameter("codes", codes).getResultList();
        if (result.size() != codes.size()) throw new BusinessRuleException("Danh sách quyền chứa mã không hợp lệ.");
        return result;
    }

    private List<RolePermission> rolePermissions(Role role) {
        return em.createQuery("""
                select rp from RolePermission rp join fetch rp.permission where rp.role = :role
                """, RolePermission.class).setParameter("role", role).getResultList();
    }

    private RoleEntry view(Role role) {
        return new RoleEntry(role.getId(), role.getCode(), role.getName(), role.getDescription(), role.getDefaultScope(),
                role.isActive(), role.getVersion(), rolePermissions(role).stream().map(r -> r.getPermission().getCode()).sorted().toList());
    }

    private Map<String, String> roleSnapshot(RoleEntry role) {
        return Map.of("code",role.code(),"name", role.name(),"description",role.description()==null?"":role.description(), "scope", role.scope().name(), "active", Boolean.toString(role.active()),
                "version",role.version().toString(),"permissions", String.join(",", role.permissions()));
    }

    private UserAccount actor(Access access) {
        return em.getReference(UserAccount.class, access.accountId());
    }

    private Role role(Long id) {
        Role role = em.find(Role.class, id);
        if (role == null) throw missing();
        return role;
    }

    private boolean reservedCode(String code) {
        return "SYSTEM_OWNER".equals(code) || Arrays.stream(ManagementLevel.values()).anyMatch(level -> level.name().equals(code));
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy bản ghi cấp quyền.");
    }

    public record PermissionEntry(String code, String name, String module) {
    }

    public record RoleEntry(Long id, String code, String name, String description, DataScopeType scope,
                            boolean active, Long version, List<String> permissions) {
    }

    public record LevelEntry(ManagementLevel level, String permission, DataScopeType scope, boolean mandatory) {
    }

    public record Catalog(List<PermissionEntry> permissions, List<RoleEntry> roles, List<LevelEntry> levels) {
    }

    private GrantEntry grantEntry(AccountRole grant) {
        return new GrantEntry(grant.getId(), grant.getRole().getCode(), grant.getValidFrom(), grant.getValidTo(), grant.getReason(),
                grant.getRole().getDefaultScope(), grant.getGrantedBy().getUsername(),
                grant.getRevokedBy() == null ? null : grant.getRevokedBy().getUsername(),
                grant.getHrAppointment() == null ? null : grant.getHrAppointment().getId(), grant.getRole().isActive());
    }

    public record GrantEntry(Long id, String role, Instant effectiveFrom, Instant effectiveTo, String reason,
            DataScopeType scope, String grantedBy, String revokedBy, Long hrAppointmentId, boolean roleActive) {
    }

    public record AssignableRole(Long id, String name, String code, DataScopeType scope) {
    }

    public record GrantOptions(boolean canAssign, List<AssignableRole> roles, List<Long> revocableGrantIds) {
    }
}
