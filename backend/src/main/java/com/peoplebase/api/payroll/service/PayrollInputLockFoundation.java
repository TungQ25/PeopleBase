package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore.Period;
import com.peoplebase.api.payroll.service.PayrollFoundation.Target;
import java.time.YearMonth;
import java.util.Collection;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollInputLockFoundation {
    public enum Action {
        LOCK("payroll.lock_input"), UNLOCK("payroll.unlock_input");

        public final String permission;

        Action(String permission) {
            this.permission = permission;
        }
    }

    public record Context(long actorId, Action action, Proof grant, Period period) {}
    public record Authority(Context context, Proof protectedGrant) {}

    private final PayrollFoundation payroll;
    private final PayrollInputLockStore store;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;

    public Context begin(String username, long periodId, Action action) {
        if (periodId <= 0 || action == null) throw new BusinessRuleException("Kỳ hoặc thao tác không hợp lệ.");
        var actor = payroll.lockActor(username);
        var grant = grants.organizationRole(actor, action.permission);
        var period = store.lockPeriod(periodId);
        validate(period, action);
        return new Context(actor.accountId(), action, grant, period);
    }

    static void validate(Period period, Action action) {
        if (period.start().getDayOfMonth() != 1 || !YearMonth.from(period.start()).atEndOfMonth().equals(period.end()))
            throw new ConflictException("Kỳ lương không trọn tháng dương lịch.");
        if (period.historyUnknown())
            throw new ConflictException("Cần đối soát lịch sử khóa đầu vào.");
        boolean valid = switch (action) {
            case LOCK -> period.status() == PayrollPeriodStatus.OPEN && period.snapshotId() == null;
            case UNLOCK -> period.status() == PayrollPeriodStatus.INPUT_LOCKED
                    && period.snapshotId() != null && period.firstLockedAt() != null;
        };
        if (!valid) throw new ConflictException("Trạng thái kỳ lương không phù hợp với thao tác khóa đầu vào.");
    }

    // The writer supplies all affected employee/date pairs from sources or the pinned snapshot.
    public Authority authorize(String username, Context context, Collection<Target> targets) {
        var actor = payroll.lockActor(username);
        if (targets.isEmpty() || context.actorId() != actor.accountId()
                || !context.grant().equals(grants.organizationRole(actor, context.action().permission)))
            throw AuthorizationService.denied();
        var sensitive = targets.stream()
                .flatMap(t -> Stream.of(t, new Target(t.employeeId(), actor.date())))
                .distinct().map(t -> auth.employeeAccess(actor, t.employeeId(), t.workDate()))
                .filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = sensitive.isEmpty() ? null
                : grants.scopedRole(actor, CompensationFoundation.UPDATE_PROTECTED, sensitive);
        return new Authority(context, extra);
    }
}
