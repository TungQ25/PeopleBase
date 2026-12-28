package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.dto.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.entity.EmployeeHistory;
import com.peoplebase.api.employee.entity.EmployeeHistory.Action;
import com.peoplebase.api.employee.entity.EmployeeStatusPeriod;
import com.peoplebase.api.employee.entity.EmployeeType;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.organization.entity.Team;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import com.peoplebase.api.organization.service.LeadershipGuard;
import com.peoplebase.api.organization.dto.LeadershipCommands.InitializeCeo;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.transaction.annotation.Isolation;
import java.util.Objects;
import java.util.Map;
import java.util.function.Consumer;

@Service
@RequiredArgsConstructor
public class EmployeeService {

    private final EmployeeRepository employees;
    private final EmployeeAssignmentService assignments;
    private final EmployeeIdentityService identity;
    private final EmployeeAccountProvisioning employeeAccounts;
    private final AccountProvisioningService provisioning;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;
    private final AuthorizationService authorization;
    private final AccountService accounts;
    private final EmployeeIdentityProtection identityProtection;
    private final EmployeeDirectory directory;
    private final LeadershipGuard leadership;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EmployeeDirectory.DirectoryPage getAll(EmployeeDirectory.Filters filters, int page, int size, Authentication actor) {
        return directory.list(authorization.access(actor.getName()), filters, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EmployeeResponse getById(Long id, Authentication actor) {
        var access = authorization.access(actor.getName());
        var target = authorization.employeeAccess(access, id, access.date());
        if (!target.allows("employee.view", "employee.view_protected")) throw AuthorizationService.denied();
        return toResponse(employees.findById(id).orElseThrow(AuthorizationService::denied),
                assignments.effectiveAssignment(id, access.date()), access.date(), target);
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getMe(Authentication actor) {
        var access = selfAccess(actor, "employee.view_self");
        requireSelfSession(actor, access, true);
        return readResponse(access.employeeId(), Instant.now(), access);
    }

    @Transactional(readOnly = true)
    public List<TypeOption> getTypes(Authentication actor) {
        if (!authorization.access(actor.getName()).has("employee.create")) throw AuthorizationService.denied();
        return entityManager.createQuery("select t from EmployeeType t where t.active = true order by t.name, t.code",
                EmployeeType.class).getResultList().stream()
                .map(type -> new TypeOption(type.getCode(), type.getName(), type.isAutoCreateAccount()))
                .toList();
    }

    public EmployeeCreationResponse create(EmployeeCreateRequest request, Authentication actor) {
        return createProfile(request, actor, null, null);
    }

    public EmployeeCreationResponse initializeCeo(InitializeCeo input, String revision, Authentication actor) {
        if (!Boolean.TRUE.equals(input.confirmed()) || input.reason() == null || input.reason().isBlank())
            throw new BusinessRuleException("Cần xác nhận và lý do khởi tạo CEO.");
        return createProfile(input.profile(), actor, input.reason().strip(), revision);
    }

    private EmployeeCreationResponse createProfile(EmployeeCreateRequest request, Authentication actor,
                                                   String ceoReason, String revision) {
        boolean ceo = ceoReason != null;
        Created created = new TransactionTemplate(transactionManager).execute(transaction -> {
            var access = ceo ? leadership.lock(actor.getName(), "ceo.initialize", null, null, revision)
                    : authorization.access(actor.getName());
            if (ceo) {
                if (!access.hasOrganization("employee.update_protected")) throw AuthorizationService.denied();
                if (request.hireDate().isBefore(access.date()))
                    throw invalid("hireDate", "Không được lùi ngày tuyển dụng CEO.");
                if (entityManager.createQuery("select count(a) from EmployeeAssignment a where a.managementLevel = :level",
                        Long.class).setParameter("level", ManagementLevel.CEO).getSingleResult() > 0)
                    throw new ConflictException("CEO đã được khởi tạo.");
            }
            var location = new Location(request.teamId(), request.departmentId());
            if (!access.covers("employee.create", null, location)) throw AuthorizationService.denied();
            EmployeeType type = entityManager.createQuery(
                    "select t from EmployeeType t where t.code = :code and t.active = true", EmployeeType.class)
                    .setParameter("code", TextNormalizer.code(request.employeeTypeCode()))
                    .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
                    .getResultStream().findFirst()
                    .orElseThrow(() -> invalid("employeeTypeCode", "Loại nhân viên không hợp lệ hoặc đã ngừng sử dụng."));
            if (type.isAutoCreateAccount() && !access.covers("account.provision", null, location)) {
                throw AuthorizationService.denied();
            }
            Employee employee = new Employee();
            employee.setEmployeeType(type);
            employee.setHireDate(request.hireDate());
            applyProfile(employee, request.firstName(), request.lastName(), request.dateOfBirth(),
                    request.gender(), request.phone(), request.personalEmail(), request.address(), request.cccdNumber());
            var context = identity.assignAtCreation(employee, Clock.systemUTC());
            if (employees.existsByCccdFingerprint(employee.getCccdFingerprint())) {
                throw new DuplicateIdentity();
            }
            employees.saveAndFlush(employee);
            if (ceo) {
                assignments.createCeoAssignment(employee, request.positionId(), context.date(), context.checkedAt(), ceoReason);
            } else {
                assignments.createInitial(employee, request.departmentId(), request.teamId(), request.positionId(),
                        request.reportingProfile(), context.date(), context.checkedAt());
            }
            // Check the persisted location after waiting for the allocator and organization locks.
            var current = authorization.access(actor.getName());
            if (!current.date().equals(context.date())) throw new ConflictException("Ngày nghiệp vụ đã thay đổi. Vui lòng thử lại.");
            var target = authorization.employeeAccess(current, employee.getId(), context.date());
            if (!target.allows("employee.create", "employee.update_protected")) throw AuthorizationService.denied();
            if (ceo && (!current.owner() || !current.hasOrganization("ceo.initialize")
                    || !current.hasOrganization("employee.update_protected") || !context.date().equals(access.date())))
                throw AuthorizationService.denied();
            record(employee, Action.CREATED, actor, context.checkedAt(), List.of(), null, null);
            Long accountId = null;
            if (type.isAutoCreateAccount()) {
                if (!target.allows("account.provision", "account.manage_protected")) throw AuthorizationService.denied();
                accountId = employeeAccounts.provision(employee, actor.getName());
            }
            var assignment = assignments.effectiveAssignment(employee.getId(), context.date());
            if (ceo) {
                leadership.audit(current, "CEO_INITIALIZED", "Employee", employee.getId(), Map.of(),
                        Map.of("assignmentId", assignment.getId().toString(), "effectiveFrom", context.date().toString(),
                                "positionId", request.positionId().toString(), "employeeType", type.getCode(),
                                "settingsId", context.settingsId().toString(), "status", employee.getStatus().name(),
                                "accountId", Objects.toString(accountId, "NONE")), ceoReason);
            }
            return new Created(commandResponse(employee, assignment, context.date(), target, true), accountId);
        });
        return new EmployeeCreationResponse(created.employee(), activationWarning(created.accountId(), actor.getName()));
    }

    public static final class DuplicateIdentity extends org.springframework.dao.DataIntegrityViolationException {
        public DuplicateIdentity() {
            super("Số căn cước công dân đã được sử dụng.");
        }
    }

    @Transactional
    public EmployeeResponse update(Long id, EmployeeUpdateRequest request, Authentication actor) {
        Employee employee = employees.findByIdForUpdate(id).orElseThrow(AuthorizationService::denied);
        Instant time = Instant.now();
        LocalDate date = identity.businessDate(time);
        var access = authorization.access(actor.getName());
        var target = authorization.employeeAccess(access, id, access.date());
        if (!date.equals(access.date()) || !target.allows("employee.update", "employee.update_protected")) throw AuthorizationService.denied();
        requireVersion(employee, request.version());
        // Provisioning also locks Employee first. Check the link while this row lock is held,
        // before applying any profile field or recording a successful update.
        if (!Objects.equals(TextNormalizer.email(employee.getPersonalEmail()), TextNormalizer.email(request.personalEmail()))
                && employeeAccounts.findForEmployee(id) != null) {
            String message = "Email cá nhân không thể thay đổi qua hồ sơ nhân viên. Vui lòng tải lại hồ sơ.";
            throw new BusinessRuleException(message, Map.of("personalEmail", message));
        }
        List<String> changed = applyProfile(employee, request.firstName(), request.lastName(), request.dateOfBirth(),
                request.gender(), request.phone(), request.personalEmail(), request.address(), request.cccdNumber());
        if (!changed.isEmpty()) {
            if (changed.contains("personalEmail")) employeeAccounts.revokeEmailTokens(id);
            record(employee, Action.PROFILE_UPDATED, actor, time, changed, null, null);
            employees.flush();
        }
        if (!target.allows("employee.view", "employee.view_protected")) return null;
        return toResponse(employee, assignments.effectiveAssignment(id, access.date()), access.date(), target);
    }

    @Transactional
    public EmployeeResponse updateMe(EmployeeSelfUpdateRequest request, Authentication actor) {
        var initial = selfAccess(actor, "employee.update_self");
        // Match the IAM owner -> Employee -> Account row-lock order used by LIFE/Contract.
        // Contact writes need no plan/advisory lock: they never mutate employment or lifecycle sources.
        entityManager.createQuery("select a from UserAccount a where a.accountType=:type", UserAccount.class)
                .setParameter("type", AccountType.SYSTEM_OWNER).setLockMode(LockModeType.PESSIMISTIC_READ).getResultList();
        // Drop pre-wait entities before acquiring versioned row locks; a competing update may have committed.
        entityManager.clear();
        getForUpdate(initial.employeeId());
        entityManager.find(UserAccount.class, initial.accountId(), LockModeType.PESSIMISTIC_READ);
        requireSelfSession(actor, initial, false);
        var access = selfAccess(actor, "employee.update_self");
        if (!Objects.equals(initial.employeeId(), access.employeeId()) || !initial.accountId().equals(access.accountId()))
            throw AuthorizationService.denied();
        Instant time = Instant.now();
        Employee employee = getEntity(access.employeeId());
        if (!employee.canHaveAccount()) throw AuthorizationService.denied();
        requireVersion(employee, request.version());
        if (request.avatarAssetId() != null && !Objects.equals(request.avatarAssetId(), employee.getAvatarAssetId())) {
            EmployeeAccountSummary account = employeeAccounts.findForEmployee(employee.getId());
            boolean ownImage = !entityManager.createNativeQuery("""
                    select id from document_assets where id = :assetId and uploaded_by_id = :accountId
                    and content_type like 'image/%'
                    """).setParameter("assetId", request.avatarAssetId()).setParameter("accountId", account.accountId())
                    .getResultList().isEmpty();
            if (!ownImage) {
                throw new AccessDeniedException("Chỉ có thể chọn ảnh đại diện do chính tài khoản tải lên.");
            }
        }
        List<String> changed = new ArrayList<>();
        change(changed, "phone", employee.getPhone(), request.phone().strip(), employee::setPhone);
        change(changed, "address", employee.getAddress(), request.address().strip(), employee::setAddress);
        change(changed, "avatarAssetId", employee.getAvatarAssetId(), request.avatarAssetId(), employee::setAvatarAssetId);
        if (!changed.isEmpty()) {
            record(employee, Action.PROFILE_UPDATED, actor, time, changed, null, null);
            employees.flush();
        }
        requireSelfSession(actor, access, false);
        var live = selfAccess(actor, "employee.update_self");
        if (!authorization.canSelf(live, "employee.view_self", live.employeeId())) return null;
        return readResponse(employee.getId(), time, live);
    }

    private Access selfAccess(Authentication actor, String permission) {
        var access = authorization.access(actor.getName());
        if (access.employeeId() == null || !authorization.canSelf(access, permission, access.employeeId()))
            throw AuthorizationService.denied();
        return access;
    }

    private void requireSelfSession(Authentication actor, Access access, boolean readOnly) {
        if (actor.getDetails() instanceof TokenIdentity token && access.accountId().equals(token.accountId())) {
            try {
                var session = accounts.sessionForToken(token);
                if (actor.getName().equals(session.username())) {
                    if (!readOnly && session.inactive()) throw AuthorizationService.denied();
                    return;
                }
            } catch (UsernameNotFoundException revoked) {
                // Authentication failure has the same public result after any wait.
            }
        }
        throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
    }

    // Existing in-process callers submit the initial employee version.
    @Transactional
    public EmployeeResponse confirmJoin(Long id, LocalDate actualJoinDate, String reason, Long evidenceAssetId,
                                        Authentication actor) {
        return confirmJoin(id, actualJoinDate, reason, evidenceAssetId, null, actor);
    }

    @Transactional
    public EmployeeResponse confirmJoin(Long id, LocalDate actualJoinDate, String reason, Long evidenceAssetId,
                                        Long version, Authentication actor) {
        var command = onboarding(id, version, actor, "employee.confirm_join");
        Employee employee = command.employee();
        if (command.assignment() == null) {
            throw new ConflictException("Nhân viên chưa có phân công hiệu lực. Vui lòng kiểm tra lại hồ sơ.");
        }
        if (actualJoinDate == null || actualJoinDate.isAfter(command.date()) || !actualJoinDate.isAfter(employee.getDateOfBirth())) {
            throw invalid("actualJoinDate", "Ngày nhận việc phải sau ngày sinh và không được trong tương lai.");
        }
        if (command.assignment().getManagementLevel() == ManagementLevel.CEO
                && actualJoinDate.isBefore(command.assignment().getEffectiveFrom()))
            throw invalid("actualJoinDate", "Ngày nhận việc không thể trước ngày khởi tạo CEO.");
        validateEvidence(command, reason, evidenceAssetId, actualJoinDate.isAfter(employee.getHireDate()));
        employee.setActualJoinDate(actualJoinDate);
        employee.setStatus(EmployeeStatus.ACTIVE);
        entityManager.persist(new EmployeeStatusPeriod(employee, actualJoinDate, actor.getName(), command.time()));
        record(employee, Action.JOIN_CONFIRMED, actor, command.time(), List.of("actualJoinDate", "status"),
                TextNormalizer.nullable(reason), evidenceAssetId);
        return finishOnboarding(command);
    }

    @Transactional
    public EmployeeResponse cancelOnboarding(Long id, String reason, Long evidenceAssetId, Authentication actor) {
        return cancelOnboarding(id, reason, evidenceAssetId, null, actor);
    }

    @Transactional
    public EmployeeResponse cancelOnboarding(Long id, String reason, Long evidenceAssetId, Long version, Authentication actor) {
        var command = onboarding(id, version, actor, "employee.cancel_onboarding");
        if (command.assignment() != null && command.assignment().getManagementLevel() == ManagementLevel.CEO)
            throw new ConflictException("Không thể hủy phân công CEO qua thao tác tiếp nhận thông thường.");
        validateEvidence(command, reason, evidenceAssetId, true);
        Employee employee = command.employee();
        employee.setOnboardingClosedAt(command.time());
        employeeAccounts.disableForEmployee(id, command.target().actor().accountId(), reason.strip());
        record(employee, Action.ONBOARDING_CANCELLED, actor, command.time(),
                List.of("onboardingClosedAt"), reason.strip(), evidenceAssetId);
        return finishOnboarding(command);
    }

    private record Onboarding(Employee employee, EmployeeAssignment assignment, EmployeeAccess target,
                              LocalDate date, Instant time) {}

    private Onboarding onboarding(Long id, Long version, Authentication actor, String permission) {
        Employee employee = employees.findByIdForUpdate(id).orElseThrow(AuthorizationService::denied);
        var context = identity.lockBusinessDate(Clock.systemUTC());
        var access = authorization.access(actor.getName());
        var target = authorization.employeeAccess(access, id, context.date());
        if (!target.allows(permission, "employee.update_protected")) throw AuthorizationService.denied();
        if (!access.date().equals(context.date())) throw new ConflictException("Ngày nghiệp vụ đã thay đổi. Vui lòng thử lại.");
        requireOpenOnboarding(employee);
        // A legacy POST without a version cannot confirm a subsequently edited profile.
        requireVersion(employee, version == null ? 0L : version);
        return new Onboarding(employee, assignments.effectiveAssignment(id, context.date()), target, context.date(), context.checkedAt());
    }

    private void validateEvidence(Onboarding command, String reason, Long assetId, boolean required) {
        if (required && (reason == null || reason.isBlank())) throw invalid("reason", "Vui lòng nhập lý do.");
        if (reason != null && reason.length() > 2000) throw invalid("reason", "Lý do không được vượt quá 2000 ký tự.");
        if (required && assetId == null) throw invalid("evidenceAssetId", "Vui lòng nhập mã tài liệu minh chứng.");
        if (assetId != null && entityManager.createNativeQuery("""
                select id from document_assets
                where id = :asset and uploaded_by_id = :actor and uploaded_at <= :now
                """).setParameter("asset", assetId).setParameter("actor", command.target().actor().accountId())
                .setParameter("now", command.time()).getResultList().isEmpty()) {
            throw invalid("evidenceAssetId", "Minh chứng không hợp lệ hoặc bạn không có quyền sử dụng.");
        }
    }

    private BusinessRuleException invalid(String field, String message) {
        return new BusinessRuleException(message, Map.of(field, message));
    }

    private EmployeeResponse finishOnboarding(Onboarding command) {
        employees.flush();
        return commandResponse(command.employee(), command.assignment(), command.date(), command.target(), false);
    }

    private EmployeeResponse commandResponse(Employee employee, EmployeeAssignment assignment, LocalDate date,
                                             EmployeeAccess target, boolean created) {
        if (target.allows("employee.view", "employee.view_protected")) {
            return toResponse(employee, assignment, date, target, true);
        }
        return EmployeeResponse.receipt(employee, created);
    }

    public EmployeeCreationResponse retryProvision(Long id, Authentication actor) {
        var result = accounts.provisionManually(id, actor.getName());
        return accountResult(id, result.created() ? result.accountId() : null, actor.getName());
    }

    private EmployeeCreationResponse accountResult(Long id, Long accountId, String actor) {
        String warning = activationWarning(accountId, actor);
        TransactionTemplate read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        EmployeeResponse response = read.execute(transaction -> readResponse(id, Instant.now(), authorization.access(actor)));
        return new EmployeeCreationResponse(response, warning);
    }

    private String activationWarning(Long accountId, String actor) {
        return accountId != null && provisioning.initialActivation(accountId, actor)
                == AccountProvisioningService.Delivery.UNSENT
                ? "Tài khoản đang chờ kích hoạt. Chưa gửi được email kích hoạt." : null;
    }

    private EmployeeResponse readResponse(Long id, Instant time, Access access) {
        LocalDate date = identity.businessDate(time);
        return toResponse(getEntity(id), assignments.effectiveAssignment(id, date), date,
                authorization.employeeAccess(access, id, date), false);
    }

    private List<String> applyProfile(Employee employee, String firstName, String lastName, LocalDate dateOfBirth,
                                      Gender gender, String phone, String personalEmail, String address, String cccd) {
        if (!dateOfBirth.isBefore(employee.getHireDate())
                || (employee.getActualJoinDate() != null && !dateOfBirth.isBefore(employee.getActualJoinDate()))) {
            String message = "Ngày sinh phải trước ngày tuyển dụng và ngày thực nhận việc.";
            throw new BusinessRuleException(message, Map.of("dateOfBirth", message));
        }
        if (cccd != null && cccd.isBlank()) {
            String message = "Số CCCD không được để trống.";
            throw new BusinessRuleException(message, Map.of("cccdNumber", message));
        }
        List<String> changed = new ArrayList<>();
        change(changed, "firstName", employee.getFirstName(), firstName.strip(), employee::setFirstName);
        change(changed, "lastName", employee.getLastName(), lastName.strip(), employee::setLastName);
        change(changed, "dateOfBirth", employee.getDateOfBirth(), dateOfBirth, employee::setDateOfBirth);
        change(changed, "gender", employee.getGender(), gender, employee::setGender);
        change(changed, "phone", employee.getPhone(), phone.strip(), employee::setPhone);
        String normalizedEmail = TextNormalizer.email(personalEmail);
        if (employee.getPersonalEmail() == null || !Objects.equals(TextNormalizer.email(employee.getPersonalEmail()), normalizedEmail)) {
            change(changed, "personalEmail", employee.getPersonalEmail(), normalizedEmail, employee::setPersonalEmail);
        }
        change(changed, "address", employee.getAddress(), address.strip(), employee::setAddress);
        if (cccd != null && identityProtection.replaceIfChanged(employee, cccd.strip())) {
            changed.add("cccdNumber");
        }
        return changed;
    }

    private <T> void change(List<String> changes, String field, T oldValue, T newValue, Consumer<T> setter) {
        if (!Objects.equals(oldValue, newValue)) {
            setter.accept(newValue);
            changes.add(field);
        }
    }

    private void record(Employee employee, Action action, Authentication actor, Instant time,
                        List<String> changed, String reason, Long evidenceAssetId) {
        entityManager.persist(new EmployeeHistory(employee, action, actor.getName(), time,
                changed.isEmpty() ? null : String.join(",", changed), reason, evidenceAssetId));
    }

    private void requireOpenOnboarding(Employee employee) {
        if (!openOnboarding(employee)) {
            throw new ConflictException("Hồ sơ tiếp nhận đã được xử lý.");
        }
    }

    private boolean openOnboarding(Employee employee) {
        return employee.getStatus() == EmployeeStatus.PENDING_ONBOARDING && employee.getOnboardingClosedAt() == null;
    }

    private void requireVersion(Employee employee, Long version) {
        if (!Objects.equals(employee.getVersion(), version)) {
            throw new ConflictException("Hồ sơ đã được cập nhật. Vui lòng tải lại và thử lại.");
        }
    }

    private Employee getEntity(Long id) {
        return employees.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên id=" + id));
    }

    private Employee getForUpdate(Long id) {
        return employees.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên id=" + id));
    }

    private EmployeeResponse toResponse(Employee employee, EmployeeAssignment assignment, LocalDate date, EmployeeAccess target) {
        return toResponse(employee, assignment, date, target, true);
    }

    private EmployeeResponse toResponse(Employee employee, EmployeeAssignment assignment, LocalDate date,
                                        EmployeeAccess target, boolean managementProfile) {
        Department department = assignment == null ? null : assignment.getDepartment();
        Position position = assignment == null ? null : assignment.getPosition();
        Team team = assignment == null ? null : assignment.getTeam();
        var line = assignments.reportingLine(assignment, date);
        Employee m1 = visibleManager(line.m1(), target);
        boolean accountVisible = target.allows("account.view", "account.manage_protected")
                || (!managementProfile && employee.getId().equals(target.actor().employeeId()));
        boolean departmentVisible = managementProfile && department != null
                && target.actor().covers("organization.view", null, new Location(
                        department.getId().equals(target.actor().teamDepartmentId()) ? target.actor().teamId() : null,
                        department.getId()));
        boolean teamVisible = managementProfile && team != null && target.actor().covers("organization.view", null, target.location());
        var account = employeeAccounts.findForEmployee(employee.getId());
        return new EmployeeResponse(
                employee.getId(), employee.getEmployeeCode(), employee.getFirstName(), employee.getLastName(),
                employee.getFullName(), employee.getDateOfBirth(), employee.getGender(), employee.getPhone(),
                employee.getPersonalEmail(), employee.getCompanyEmail(), employee.getAddress(), employee.getHireDate(),
                employee.getActualJoinDate(), employee.getTerminationDate(), employee.getOnboardingClosedAt(),
                employee.getStatus(), employee.getEmployeeType().getCode(), employee.getAvatarAssetId(),
                department == null ? null : department.getId(), department == null ? null : department.getCode(),
                department == null ? null : department.getName(), team == null ? null : team.getId(),
                team == null ? null : team.getName(), position == null ? null : position.getId(),
                position == null ? null : position.getCode(), position == null ? null : position.getName(),
                assignment == null ? null : assignment.getManagementLevel(),
                assignment == null ? null : assignment.getReportingProfile(),
                m1 == null ? null : m1.getId(), m1 == null ? null : m1.getEmployeeCode(), m1 == null ? null : m1.getFullName(),
                reportingManager(visibleManager(line.m2(), target)), reportingManager(visibleManager(line.m3(), target)),
                employee.getCreatedAt(), employee.getUpdatedAt(), employee.getVersion(),
                !accountVisible || account == null ? null : account.accountId(), !accountVisible || account == null ? null : account.status(),
                !accountVisible || account == null ? null : account.username(),
                accountVisible, departmentVisible, teamVisible, employee.getEmployeeType().getName(),
                assignment == null ? null : assignment.getEffectiveFrom(), assignment == null ? null : assignment.getEffectiveTo(),
                true, date, managementProfile && target.allows("employee.update", "employee.update_protected") && account == null,
                managementProfile ? availableActions(employee, account, target, assignment) : List.of());
    }

    private List<EmployeeResponse.Action> availableActions(Employee employee, EmployeeAccountSummary account, EmployeeAccess target, EmployeeAssignment assignment) {
        List<EmployeeResponse.Action> actions = new ArrayList<>();
        if (target.allows("employee.update", "employee.update_protected")) actions.add(EmployeeResponse.Action.EDIT_PROFILE);
        if (openOnboarding(employee)) {
            if (assignment != null && target.allows("employee.confirm_join", "employee.update_protected")) actions.add(EmployeeResponse.Action.CONFIRM_JOIN);
            if ((assignment == null || assignment.getManagementLevel() != ManagementLevel.CEO)
                    && target.allows("employee.cancel_onboarding", "employee.update_protected"))
                actions.add(EmployeeResponse.Action.CANCEL_ONBOARDING);
        }
        if (employee.canHaveAccount()) {
            if (account == null && target.allows("account.provision", "account.manage_protected")) {
                actions.add(EmployeeResponse.Action.PROVISION_ACCOUNT);
            }
            if (account != null && account.status() == AccountStatus.PENDING_ACTIVATION
                    && target.allows("account.view", "account.manage_protected")
                    && target.allows("account.resend_activation", "account.manage_protected")) {
                actions.add(EmployeeResponse.Action.RESEND_ACTIVATION);
            }
        }
        return actions;
    }

    private Employee visibleManager(Employee manager, EmployeeAccess target) {
        if (manager == null) return null;
        return authorization.canEmployee(target.actor(), "employee.view", "employee.view_protected",
                manager.getId(), target.actor().date()) ? manager : null;
    }

    private EmployeeResponse.ReportingManager reportingManager(Employee employee) {
        return employee == null ? null
                : new EmployeeResponse.ReportingManager(employee.getId(), employee.getEmployeeCode(), employee.getFullName());
    }

    private record Created(EmployeeResponse employee, Long accountId) {
    }

    public record TypeOption(String code, String name, boolean autoCreateAccount) {
    }
}
