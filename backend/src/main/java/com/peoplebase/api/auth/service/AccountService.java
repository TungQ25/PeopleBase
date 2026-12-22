package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.dto.AccountResponse;
import com.peoplebase.api.auth.dto.AccountDirectoryResponse;
import com.peoplebase.api.auth.dto.AccountDetailResponse;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import com.peoplebase.api.auth.entity.AccountActionToken;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeAccountProvisioning;
import com.peoplebase.api.employee.service.EmployeeAccountSummary;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class AccountService implements EmployeeAccountProvisioning {

    private final UserAccountRepository accounts;
    private final EmployeeRepository employees;
    private final AuthorizationService authorization;
    private final PasswordEncoder passwords;
    private final EntityManager em;
    private final AuthAudit audit;
    private final AccountDirectoryQuery directoryQuery;
    private final EmployeeAssignmentRepository assignments;

    @Value("${app.auth.password-min-length:6}")
    private int minimumPasswordLength;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long provision(Employee employee, String actorUsername) {
        if (!employee.canHaveAccount()) throw new BusinessRuleException("Hồ sơ đã kết thúc, không thể cấp tài khoản.");
        return accounts.findByEmployeeId(employee.getId()).map(UserAccount::getId).orElseGet(() -> {
            UserAccount account = new UserAccount();
            account.setUsername(employee.getCompanyEmail());
            account.setEmployee(employee);
            accounts.saveAndFlush(account);
            UserAccount actor = accounts.findByUsernameIgnoreCase(actorUsername).orElseThrow(AuthorizationService::denied);
            audit.account(actor, "ACCOUNT_PROVISIONED", account);
            return account.getId();
        });
    }

    public Provisioned provisionManually(Long employeeId, String username) {
        Employee employee = lockEmployee(employeeId);
        Access access = authorization.access(username);
        authorization.requireEmployee(access, "account.provision", "account.manage_protected", employee);
        authorization.requireEmployee(access, "employee.view", "employee.view_protected", employee);
        boolean created = accounts.findByEmployeeId(employeeId).isEmpty();
        return new Provisioned(provision(employee, username), created);
    }

    public record Provisioned(Long accountId, boolean created) {
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeeAccountSummary findForEmployee(Long employeeId) {
        return accounts.findByEmployeeId(employeeId)
                .map(a -> new EmployeeAccountSummary(a.getId(), a.getUsername(), a.getStatus())).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getAll(String username) {
        Access access = authorization.access(username);
        if (!access.has("account.view")) throw AuthorizationService.denied();
        var protectedIds = authorization.protectedEmployees(access.date());
        var locations = authorization.locationsInScope(access);
        var unscoped = new Location(null, null);
        return accounts.findAll(authorization.visibleAccounts(access, protectedIds), Sort.by("username")).stream()
                .map(account -> {
                    var employee = account.getEmployee();
                    if (employee == null) return response(account, false, null);
                    Long id = employee.getId();
                    var target = new EmployeeAccess(access, id, locations.getOrDefault(id, unscoped), protectedIds.contains(id));
                    return response(account, false, target);
                }).toList();
    }

    @Transactional(readOnly = true)
    public AccountDirectoryResponse directory(String username, String search, AccountType type, AccountStatus status,
            ManagementLevel level, String role, Long departmentId, int page, int size) {
        Access access = authorization.access(username);
        if (!access.has("account.view")) throw AuthorizationService.denied();
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE
                || departmentId != null && departmentId < 1 || search != null && search.length() > 200
                || role != null && role.length() > 100) throw new BusinessRuleException("Tham số danh sách tài khoản không hợp lệ.");
        var visible = authorization.visibleAccounts(access, authorization.protectedEmployees(access.date()));
        var now = Instant.now();
        var filtered = visible.and(directoryQuery.filters(search, type, status, level, role, departmentId, access.date(), now));
        var result = accounts.findAll(filtered, PageRequest.of(page, size, Sort.by("username", "id")));
        var items = result.getContent().stream().map(account -> directoryResponse(account, access)).toList();
        return new AccountDirectoryResponse(items, result.getTotalElements(), page, size,
                directoryQuery.summary(visible), directoryQuery.options(visible, access.date(), now));
    }

    @Transactional(readOnly = true)
    public AccountDetailResponse getById(Long id, String username) {
        Access access = authorization.access(username);
        if (!access.has("account.view")) throw AuthorizationService.denied();
        var visible = authorization.visibleAccounts(access, authorization.protectedEmployees(access.date()));
        UserAccount account = accounts.findOne(visible.and((root, query, cb) -> cb.equal(root.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));
        var employee = account.getEmployee();
        var target = employee == null ? null : authorization.employeeAccess(access, employee.getId(), access.date());
        var assignment = employee == null ? null : assignments.findEffective(employee.getId(), access.date()).orElse(null);
        var department = assignment == null ? null : assignment.getDepartment();
        var linked = employee == null ? null : new AccountDetailResponse.LinkedEmployee(employee.getId(), employee.getEmployeeCode(),
                employee.getFullName(), employee.getStatus(), employee.getCompanyEmail(), department == null ? null
                : new AccountDirectoryResponse.DepartmentOption(department.getId(), department.getName()),
                assignment == null ? null : assignment.getManagementLevel());
        List<AuthorizationService.Grant> effective = null;
        if (access.hasOrganization("role.view")) {
            effective = account.getStatus() == AccountStatus.ACTIVE && eligible(account)
                    ? authorization.access(account.getUsername()).grants() : List.of();
        }
        return new AccountDetailResponse(directoryResponse(account, access), linked, effective,
                target != null && target.allows("employee.view", "employee.view_protected"));
    }

    private AccountResponse directoryResponse(UserAccount account, Access access) {
        var employee = account.getEmployee();
        var target = employee == null ? null : authorization.employeeAccess(access, employee.getId(), access.date());
        var original = response(account, false, target);
        var level = employee == null ? null : assignments.findEffective(employee.getId(), access.date())
                .map(a -> a.getManagementLevel()).orElse(null);
        return new AccountResponse(original.accountId(), original.username(), original.accountType(), original.status(),
                original.employeeId(), original.employeeCode(), original.fullName(), original.lastLoginAt(), level,
                original.roles(), original.grants(), original.lifecycleActions(), original.canResendActivation(), original.navigationContext(), original.version(), original.canResetPassword());
    }

    @Transactional(readOnly = true)
    public AccountResponse getCurrentAccount(String username) {
        UserAccount account = accounts.findByUsernameIgnoreCase(username).orElseThrow(AuthorizationService::denied);
        return response(account, true, null);
    }

    @Transactional(readOnly = true)
    public AccountResponse getCurrentAccount(TokenIdentity token) {
        return accounts.findById(token.accountId()).filter(account -> validSession(account, token))
                .map(account -> response(account, true, null)).orElseThrow(AccountService::invalidSession);
    }

    public void createBootstrapOwner(String username, String password) {
        if (accounts.existsByAccountType(AccountType.SYSTEM_OWNER)) return;
        checkPassword(password);
        LocalDateTime now = utcNow();
        UserAccount owner = new UserAccount();
        owner.setAccountType(AccountType.SYSTEM_OWNER);
        owner.setUsername(TextNormalizer.username(username));
        owner.setActivatedAt(now);
        owner.changePassword(passwords.encode(password), now);
        owner.setStatus(AccountStatus.ACTIVE);
        accounts.saveAndFlush(owner);
        audit.account(null, "SYSTEM_OWNER_BOOTSTRAPPED", owner);
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public UserAccount authenticate(String username, String password) {
        var candidate = accounts.findByUsernameIgnoreCase(TextNormalizer.username(username));
        if (candidate.isEmpty()) {
            passwords.encode(UUID.randomUUID().toString());
            audit.record(null, "LOGIN_DENIED", "UserAccount", null, Map.of(), Map.of(), null);
            throw invalidLogin();
        }
        UserAccount account = lockAccount(candidate.get().getId());
        if (account.getStatus() != AccountStatus.ACTIVE || !eligible(account)
                || account.getPasswordHash() == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, account.getPasswordHash())) {
            audit.account(null, "LOGIN_DENIED", account);
            throw invalidLogin();
        }
        account.setLastLoginAt(utcNow());
        audit.account(account, "LOGIN_SUCCEEDED", account);
        return account;
    }

    @Transactional(readOnly = true)
    public SessionIdentity sessionForToken(TokenIdentity token) {
        return accounts.findById(token.accountId()).filter(account -> validSession(account, token))
                .map(account -> new SessionIdentity(account.getUsername(), account.getEmployee()!=null &&
                        account.getEmployee().getStatus()==EmployeeStatus.TEMPORARILY_INACTIVE))
                .orElseThrow(() -> new UsernameNotFoundException("Session unavailable"));
    }

    public record SessionIdentity(String username,boolean inactive) {}

    public void logout(TokenIdentity token) {
        UserAccount account = lockSession(token);
        account.revokeSessions();
        audit.account(account, "SESSIONS_REVOKED", account);
    }

    public void changePassword(TokenIdentity token, String currentPassword, String newPassword) {
        UserAccount account = lockSession(token);
        if (currentPassword.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(currentPassword, account.getPasswordHash())) {
            throw new BusinessRuleException("Mật khẩu hiện tại không đúng.");
        }
        replacePassword(account, newPassword);
        revokeTokens(account.getId(), Instant.now());
        audit.account(account, "PASSWORD_CHANGED", account);
    }

    public enum LifecycleAction {
        LOCK("account.lock"), UNLOCK("account.unlock"), DISABLE("account.disable"), REVOKE_SESSIONS("account.revoke_sessions");

        private final String permission;
        LifecycleAction(String permission) { this.permission = permission; }
    }

    public AccountResponse lifecycle(Long id, LifecycleAction action, String reason, String username) {
        return lifecycle(id, action, reason, null, username);
    }

    public AccountResponse lifecycle(Long id, LifecycleAction action, String reason, Long version, String username) {
        UserAccount target = lockAccount(id);
        Access actor = authorization.access(username);
        if (target.getAccountType() != AccountType.MEMBER || target.getEmployee() == null || actor.accountId().equals(id)) {
            throw AuthorizationService.denied();
        }
        EmployeeAccess targetAccess = authorization.employeeAccess(actor, target.getEmployee().getId(), actor.date());
        if (!targetAccess.allows(action.permission, "account.manage_protected")) throw AuthorizationService.denied();
        // Optional for existing callers; versioned clients reject stale intent after the aggregate lock.
        if (version != null && !version.equals(target.getVersion())) {
            throw new ConflictException("Tài khoản đã được cập nhật. Vui lòng tải lại và thử lại.");
        }
        if (reason == null || reason.isBlank() || reason.length() > 2000) {
            throw new BusinessRuleException("Lý do bắt buộc và không được vượt quá 2000 ký tự.");
        }
        reason = reason.strip();
        AccountStatus before = target.getStatus();
        switch (action) {
            case LOCK -> transition(target, AccountStatus.ACTIVE, AccountStatus.LOCKED);
            case UNLOCK -> {
                if (!eligible(target)) throw AuthorizationService.denied();
                transition(target, AccountStatus.LOCKED, AccountStatus.ACTIVE);
            }
            case DISABLE -> {
                if (before == AccountStatus.DISABLED) return response(target, false, targetAccess);
                target.setStatus(AccountStatus.DISABLED);
            }
            case REVOKE_SESSIONS -> target.revokeSessions();
        }
        if (action != LifecycleAction.UNLOCK) revokeTokens(target.getId(), Instant.now());
        audit.record(em.getReference(UserAccount.class, actor.accountId()), action.name(), "UserAccount", target.getId(),
                Map.of("status", before.name()), Map.of("status", target.getStatus().name()), reason);
        em.flush();
        return response(target, false, targetAccess);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void disableForEmployee(Long employeeId, Long actorId, String reason) {
        accounts.findByEmployeeIdForUpdate(employeeId).ifPresent(account -> {
            AccountStatus before = account.getStatus();
            revokeTokens(account.getId(), Instant.now());
            if (before == AccountStatus.DISABLED) return;
            account.setStatus(AccountStatus.DISABLED);
            audit.record(em.getReference(UserAccount.class, actorId), "ACCOUNT_DISABLED_BY_EMPLOYEE_LIFECYCLE",
                    "UserAccount", account.getId(), Map.of("status", before.name()),
                    Map.of("status", account.getStatus().name()), reason);
        });
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeEmailTokens(Long employeeId) {
        accounts.findByEmployeeIdForUpdate(employeeId).ifPresent(account -> {
            revokeTokens(account.getId(), Instant.now());
            audit.account(null, "ACCOUNT_EMAIL_TOKENS_REVOKED", account);
        });
    }

    void authorizeMemberAction(Access actor, String permission, UserAccount target) {
        if (!canMemberAction(actor, permission, target)) throw AuthorizationService.denied();
    }

    boolean canMemberAction(Access actor, String permission, UserAccount target) {
        return target.getAccountType() == AccountType.MEMBER && target.getEmployee() != null
                && authorization.canEmployee(actor, permission, "account.manage_protected", target.getEmployee().getId(), actor.date());
    }

    void replacePassword(UserAccount account, String password) {
        checkPassword(password);
        account.changePassword(passwords.encode(password), utcNow());
    }

    void revokeTokens(Long accountId, Instant now) {
        em.createQuery("""
                update AccountActionToken t set t.revokedAt = :now where t.account.id = :id
                and t.consumedAt is null and t.revokedAt is null
                """).setParameter("id", accountId).setParameter("now", now).executeUpdate();
    }

    UserAccount lockAccount(Long id) {
        UserAccount existing = accounts.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));
        if (existing.getEmployee() != null) lockEmployee(existing.getEmployee().getId());
        em.refresh(existing, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return existing;
    }

    Employee lockEmployee(Long id) {
        Employee employee = employees.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ nhân viên."));
        em.refresh(employee);
        return employee;
    }

    boolean eligible(UserAccount account) {
        return account.getAccountType() == AccountType.SYSTEM_OWNER
                || account.getEmployee() != null && account.getEmployee().canHaveAccount();
    }

    boolean activationPending(UserAccount account) {
        return account.getEmployee() != null && account.getStatus() == AccountStatus.PENDING_ACTIVATION && eligible(account);
    }

    private UserAccount lockSession(TokenIdentity token) {
        UserAccount account;
        try {
            account = lockAccount(token.accountId());
        } catch (ResourceNotFoundException unavailable) {
            throw invalidSession();
        }
        if (!validSession(account, token)) throw invalidSession();
        return account;
    }

    private boolean validSession(UserAccount account, TokenIdentity token) {
        return account.getStatus() == AccountStatus.ACTIVE && account.getTokenVersion() == token.tokenVersion()
                && Instant.now().isBefore(token.expiresAt()) && eligible(account);
    }

    private static UnauthorizedException invalidSession() {
        return new UnauthorizedException("Xác thực không hợp lệ hoặc đã hết hạn.");
    }

    private void transition(UserAccount account, AccountStatus from, AccountStatus to) {
        if (account.getStatus() != from) throw new BusinessRuleException("Chuyển trạng thái tài khoản không hợp lệ.");
        account.setStatus(to);
    }

    private void checkPassword(String password) {
        // Match the new-password form: Unicode White_Space plus the ECMAScript BOM whitespace.
        if (password.matches("[\\p{IsWhite_Space}\\uFEFF]*")) {
            throw new BusinessRuleException("Mật khẩu không được chỉ chứa khoảng trắng.");
        }
        if (password.codePointCount(0, password.length()) < minimumPasswordLength
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessRuleException("Mật khẩu cần tối thiểu " + minimumPasswordLength + " ký tự và tối đa 72 byte.");
        }
    }

    private AccountResponse response(UserAccount account, boolean current, EmployeeAccess target) {
        Employee employee = account.getEmployee();
        Access access = current ? authorization.access(account.getUsername()) : null;
        List<String> roleCodes = current ? access.roles() : directoryRoles(account, employee, target);
        return new AccountResponse(account.getId(), account.getUsername(), account.getAccountType(), account.getStatus(),
                employee == null ? null : employee.getId(), employee == null ? null : employee.getEmployeeCode(),
                employee == null ? null : employee.getFullName(), account.getLastLoginAt(),
                current ? access.level() : null, roleCodes, current ? access.grants() : List.of(),
                lifecycleActions(account, target), target != null && activationPending(account)
                        && target.allows("account.resend_activation", "account.manage_protected"),
                !current ? null : new AccountResponse.NavigationContext(employee != null,
                        employee != null && employee.canHaveAccount() && access.level() != null && access.level() != ManagementLevel.CEO), account.getVersion(),
                target != null && account.getAccountType() == AccountType.MEMBER && account.getStatus() == AccountStatus.ACTIVE
                        && eligible(account) && target.allows("account.reset_password", "account.manage_protected"));
    }

    private List<String> directoryRoles(UserAccount account, Employee employee, EmployeeAccess target) {
        if (employee == null) return List.of();
        return em.createQuery("""
                select distinct r.code from AccountRole g join g.role r left join g.hrAppointment binding
                left join binding.department department left join binding.manager manager
                where g.account = :account and g.validFrom <= :now and (g.validTo is null or g.validTo > :now) and r.active = true
                and (r.code <> :hrManager or (department.hrDepartment = true and manager = :employee
                    and binding.effectiveFrom <= :date and (binding.effectiveTo is null or binding.effectiveTo > :date)
                    and manager.actualJoinDate <= :date and (manager.terminationDate is null or manager.terminationDate >= :date)
                    and :hrActive = true))
                order by r.code
                """, String.class).setParameter("account", account).setParameter("now", Instant.now())
                .setParameter("hrManager", AuthorizationService.HR_MANAGER).setParameter("employee", employee)
                .setParameter("date", target.actor().date()).setParameter("hrActive", employee.getStatus() == EmployeeStatus.ACTIVE)
                .getResultList();
    }

    private List<LifecycleAction> lifecycleActions(UserAccount account, EmployeeAccess target) {
        if (target == null || target.actor().accountId().equals(account.getId()) || account.getStatus() == AccountStatus.DISABLED) {
            return List.of();
        }
        return Arrays.stream(LifecycleAction.values())
                .filter(action -> target.allows(action.permission, "account.manage_protected"))
                .filter(action -> switch (action) {
                    case LOCK -> account.getStatus() == AccountStatus.ACTIVE;
                    case UNLOCK -> account.getStatus() == AccountStatus.LOCKED && eligible(account);
                    case DISABLE, REVOKE_SESSIONS -> true;
                }).toList();
    }

    private static UnauthorizedException invalidLogin() {
        return new UnauthorizedException("Thông tin đăng nhập không hợp lệ.");
    }

    static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
