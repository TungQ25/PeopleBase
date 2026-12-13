package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.auth.service.AccountService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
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
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
        var access = authorization.access(actor.getName());
        if (!authorization.canSelf(access, "employee.view_self", access.employeeId())) throw AuthorizationService.denied();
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
        Instant time = Instant.now();
        Created created = new TransactionTemplate(transactionManager).execute(transaction -> {
            var access = authorization.access(actor.getName());
            if (!access.covers("employee.create", null, new Location(request.teamId(), request.departmentId()))) {
                throw AuthorizationService.denied();
            }
            EmployeeType type = entityManager.createQuery(
                    "select t from EmployeeType t where t.code = :code and t.active = true", EmployeeType.class)
                    .setParameter("code", TextNormalizer.code(request.employeeTypeCode()))
                    .getResultStream().findFirst()
                    .orElseThrow(() -> new BusinessRuleException("Loại nhân viên không hợp lệ hoặc đã ngừng sử dụng."));
            Employee employee = new Employee();
            employee.setEmployeeType(type);
            employee.setHireDate(request.hireDate());
            applyProfile(employee, request.firstName(), request.lastName(), request.dateOfBirth(),
                    request.gender(), request.phone(), request.personalEmail(), request.address(), request.cccdNumber());
            identity.assignIdentity(employee, time);
            employees.saveAndFlush(employee);
            assignments.createInitial(employee, request.departmentId(), request.teamId(), request.positionId(),
                    request.reportingProfile(), identity.businessDate(time), time);
            record(employee, Action.CREATED, actor, time, List.of(), null, null);
            Long accountId = type.isAutoCreateAccount() ? employeeAccounts.provision(employee, actor.getName()) : null;
            return new Created(employee.getId(), accountId);
        });
        return accountResult(created.id(), created.accountId(), actor.getName());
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
        Instant time = Instant.now();
        LocalDate date = identity.businessDate(time);
        var access = authorization.access(actor.getName());
        if (!authorization.canSelf(access, "employee.update_self", access.employeeId())) throw AuthorizationService.denied();
        Employee employee = getForUpdate(access.employeeId());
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
        return readResponse(employee.getId(), time, access);
    }

    @Transactional
    public EmployeeResponse confirmJoin(Long id, LocalDate actualJoinDate, String reason, Long evidenceAssetId,
                                        Authentication actor) {
        Instant time = Instant.now();
        LocalDate date = identity.businessDate(time);
        Employee employee = getForUpdate(id);
        EmployeeAssignment assignment = assignments.effectiveAssignment(id, date);
        var access = authorization.access(actor.getName());
        authorization.requireEmployee(access, "employee.confirm_join", "employee.update_protected", employee);
        requireOpenOnboarding(employee);
        if (actualJoinDate.isAfter(date) || !actualJoinDate.isAfter(employee.getDateOfBirth())) {
            throw new BusinessRuleException("Ngày thực nhận việc phải hợp lệ và không được trong tương lai.");
        }
        if (actualJoinDate.isAfter(employee.getHireDate()) && (reason == null || reason.isBlank() || evidenceAssetId == null)) {
            throw new BusinessRuleException("Nhận việc trễ cần lý do và bằng chứng.");
        }
        employee.setActualJoinDate(actualJoinDate);
        employee.setStatus(EmployeeStatus.ACTIVE);
        entityManager.persist(new EmployeeStatusPeriod(employee, actualJoinDate, actor.getName(), time));
        record(employee, Action.JOIN_CONFIRMED, actor, time, List.of("actualJoinDate", "status"),
                TextNormalizer.nullable(reason), evidenceAssetId);
        employees.flush();
        return toResponse(employee, assignment, date, authorization.employeeAccess(access, id, date), false);
    }

    @Transactional
    public EmployeeResponse cancelOnboarding(Long id, String reason, Long evidenceAssetId, Authentication actor) {
        Instant time = Instant.now();
        LocalDate date = identity.businessDate(time);
        Employee employee = getForUpdate(id);
        EmployeeAssignment assignment = assignments.effectiveAssignment(id, date);
        var access = authorization.access(actor.getName());
        authorization.requireEmployee(access, "employee.cancel_onboarding", "employee.update_protected", employee);
        requireOpenOnboarding(employee);
        employee.setOnboardingClosedAt(time);
        employeeAccounts.disableForEmployee(id);
        record(employee, Action.ONBOARDING_CANCELLED, actor, time,
                List.of("onboardingClosedAt"), reason.strip(), evidenceAssetId);
        employees.flush();
        return toResponse(employee, assignment, date, authorization.employeeAccess(access, id, date), false);
    }

    public EmployeeCreationResponse retryProvision(Long id, Authentication actor) {
        var result = accounts.provisionManually(id, actor.getName());
        return accountResult(id, result.created() ? result.accountId() : null, actor.getName());
    }

    private EmployeeCreationResponse accountResult(Long id, Long accountId, String actor) {
        String warning = accountId != null && provisioning.initialActivation(accountId, actor)
                == AccountProvisioningService.Delivery.UNSENT
                    ? "Tài khoản đang chờ kích hoạt. Gửi email thất bại, có thể gửi lại." : null;
        TransactionTemplate read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        EmployeeResponse response = read.execute(transaction -> readResponse(id, Instant.now(), authorization.access(actor)));
        return new EmployeeCreationResponse(response, warning);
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
                managementProfile && target.allows("employee.update", "employee.update_protected") && account == null,
                managementProfile ? availableActions(employee, account, target) : List.of());
    }

    private List<EmployeeResponse.Action> availableActions(Employee employee, EmployeeAccountSummary account, EmployeeAccess target) {
        List<EmployeeResponse.Action> actions = new ArrayList<>();
        if (target.allows("employee.update", "employee.update_protected")) actions.add(EmployeeResponse.Action.EDIT_PROFILE);
        if (openOnboarding(employee)) {
            if (target.allows("employee.confirm_join", "employee.update_protected")) actions.add(EmployeeResponse.Action.CONFIRM_JOIN);
            if (target.allows("employee.cancel_onboarding", "employee.update_protected")) actions.add(EmployeeResponse.Action.CANCEL_ONBOARDING);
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

    private record Created(Long id, Long accountId) {
    }

    public record TypeOption(String code, String name, boolean autoCreateAccount) {
    }
}
