package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.repository.AttendancePeriodRepository;
import com.peoplebase.api.attendance.repository.AttendancePeriodRepository.LockedPeriod;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class AttendancePeriodFoundation {
    public enum Action {
        VIEW(AttendanceReadService.VIEW),
        MANAGE("attendance.manage_period"),
        FINALIZE("attendance.finalize_period"),
        REOPEN("attendance.reopen_period"),
        RECONCILE("attendance.calculate");

        public final String permission;
        public final String protectedPermission;

        Action(String permission) {
            this.permission = permission;
            this.protectedPermission = permission + "_protected";
        }
    }

    public record Target(long employeeId, LocalDate workDate) {}
    public record Authority(long actorId, Proof grant, Proof protectedGrant) {}

    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final AttendancePeriodRepository periods;

    /** Take authority locks before employee/source locks. This alone never authorizes a write. */
    public long lockActor(String username, Action action) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        if (!actor.has(action.permission)) throw AuthorizationService.denied();
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        return actor.accountId();
    }

    public LockedPeriod lockPeriod(long id, long expectedVersion) {
        var row = periods.lockHeader(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ công."));
        requireVersion(row, expectedVersion);
        return row;
    }

    static void requireVersion(LockedPeriod row, long expectedVersion) {
        if (row.getVersion() != expectedVersion)
            throw new ConflictException("Kỳ công đã thay đổi. Vui lòng tải lại.");
    }

    // Filter an inaccessible row inside this transaction boundary so denial cannot mark the list rollback-only.
    public boolean canView(String username, long actorId, Collection<Target> coverage) {
        var actor = auth.access(username);
        return actor.accountId() == actorId && canAccess(actor, Action.VIEW, coverage);
    }

    boolean canAccess(AuthorizationService.Access actor, Action action, Collection<Target> coverage) {
        if (!actor.has(action.permission)) return false;
        try {
            authorize(actor, action, coverage);
            return true;
        } catch (org.springframework.security.access.AccessDeniedException denied) {
            return false;
        }
    }

    /** Caller supplies complete server-derived coverage after source locks, never a request filter. */
    public Authority authorize(String username, long actorId, Action action, Collection<Target> coverage) {
        var actor = auth.access(username);
        if (actor.accountId() != actorId) throw AuthorizationService.denied();
        return authorize(actor,action,coverage);
    }

    private Authority authorize(AuthorizationService.Access actor, Action action, Collection<Target> coverage) {
        if (coverage.isEmpty()) throw AuthorizationService.denied();
        var checks = coverage.stream()
                .flatMap(t -> Stream.of(t, new Target(t.employeeId(), actor.date())))
                .distinct()
                .map(t -> auth.employeeAccess(actor, t.employeeId(), t.workDate())).toList();
        var grant = grants.proof(actor, action.permission, checks);
        var protectedChecks = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = protectedChecks.isEmpty() ? null : grants.proof(actor, action.protectedPermission, protectedChecks);
        return new Authority(actor.accountId(), grant, extra);
    }
}
