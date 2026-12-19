package com.peoplebase.api.leave.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.leave.entity.LeaveType;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LeavePolicyGuard {
    static final String ANNUAL = "ANNUAL_LEAVE";
    static final String POLICY = "leave.manage_policy";
    static final String ASSIGN = "leave.manage_assignment";
    static final String PROTECTED = "leave.manage_assignment_protected";
    private final EntityManager em;
    private final Clock clock;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final EmployeeIdentityService calendar;
    private final ScheduleAssignmentEmployeeLock employeeLock;

    record Command(String username, Access actor, BusinessDateContext time, LeaveType type,
                   Long employee, LocalDate effective, String permission, String protectedPermission) {}

    Access access(String username, String permission) {
        var actor = auth.access(username);
        auth.requireOrganization(actor, permission);
        return actor;
    }

    LocalDate businessDate() {
        return businessTime().date();
    }

    BusinessDateContext businessTime() {
        return calendar.businessDateContext(clock);
    }

    void target(Access actor, Long employee, LocalDate date) {
        if (!auth.canEmployee(actor, ASSIGN, PROTECTED, employee, date)) throw AuthorizationService.denied();
    }

    Command begin(String username, String code, Long employee, LocalDate effective) {
        return begin(username, code, employee, effective, employee == null ? POLICY : ASSIGN, PROTECTED, false);
    }

    Command begin(String username, String code, Long employee, LocalDate effective, String permission,
                  String protectedPermission, boolean historical) {
        if (!"read committed".equals(em.createNativeQuery("show transaction_isolation").getSingleResult()))
            throw new ConflictException("Cần READ COMMITTED để kiểm tra lại nguồn sau khóa.");
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = access(username, permission);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        if (employee != null) {
            if (!auth.canEmployee(actor, permission, protectedPermission, employee, effective)) throw AuthorizationService.denied();
            employeeLock.lock(employee);
        }
        // Serialize type deactivation, policy revisions and assignment changes on the same parent.
        var type = em.find(LeaveType.class, code, LockModeType.PESSIMISTIC_WRITE);
        if (type == null) throw new ResourceNotFoundException("Không tìm thấy loại nghỉ.");
        var time = calendar.lockBusinessDate(clock);
        if (effective != null) {
            if ((!historical && effective.isBefore(time.date())) || effective.getYear() > 9999)
                throw new BusinessRuleException("Ngày hiệu lực không hợp lệ hoặc đã qua.");
            calendar.lockSettingsAt(effective, clock);
        }
        var fresh = access(username, permission);
        if (!fresh.accountId().equals(actor.accountId())) throw AuthorizationService.denied();
        var cmd = new Command(username, fresh, time, type, employee, effective, permission, protectedPermission);
        if (employee != null) checkTarget(cmd, fresh, effective);
        return cmd;
    }

    void checkTarget(Command cmd, Access actor, LocalDate date) {
        if (!auth.canEmployee(actor, cmd.permission(), cmd.protectedPermission(), cmd.employee(), date))
            throw AuthorizationService.denied();
    }

    void audit(Command cmd, String action, String entity, Long id, String reason,
               Map<String,String> before, Map<String,String> after) {
        em.flush();
        var time = calendar.lockBusinessDate(clock);
        if (!time.settingsId().equals(cmd.time().settingsId()) || !time.date().equals(cmd.time().date()))
            throw new ConflictException("Ngày nghiệp vụ hoặc cấu hình đã đổi.");
        var actor = access(cmd.username(), cmd.permission());
        if (!actor.accountId().equals(cmd.actor().accountId())) throw AuthorizationService.denied();
        if (cmd.employee() != null) checkTarget(cmd, actor, cmd.effective());
        var row = new AuditLog();
        row.setActor(accounts.getReferenceById(actor.accountId()));
        row.setActorUsername(cmd.username());
        row.setAction(action);
        row.setEntityType(entity);
        row.setEntityId(id);
        row.setReason(reason.trim());
        row.setOccurredAt(LocalDateTime.ofInstant(time.checkedAt(), ZoneOffset.UTC));
        if (!before.isEmpty()) row.setBeforeData(new AuditData(1, before));
        var data = new LinkedHashMap<>(after);
        data.put("settingsId", time.settingsId().toString());
        data.put("businessDate", time.date().toString());
        if (cmd.employee() != null) data.put("employeeId", cmd.employee().toString());
        row.setAfterData(new AuditData(1, data));
        em.persist(row);
        em.flush();
    }
}
