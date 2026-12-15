package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.payroll.dto.PayrollInputLockDtos.*;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore;
import com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollFoundation.Target;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollInputLockService {
    private final PlatformTransactionManager transactions;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final PayrollInputLockFoundation locks;
    private final PayrollInputLockStore store;
    private final PayrollSnapshotSealService snapshots;
    private final PayrollFoundation payroll;

    public Receipt change(@Positive long id, @NotNull Action action, @NotNull @Valid Change request, String username) {
        // Reject unauthorized requests before reserving publication. Recheck after acquiring the writer locks.
        grants.organizationRole(auth.access(username), action.permission);
        var tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        try {
            return tx.execute(status -> transition(id, action, request, username));
        } catch (ConcurrencyFailureException ex) {
            throw concurrentChange();
        } catch (UncategorizedSQLException ex) {
            // PostgreSQL NOWAIT is not consistently translated by the JDBC exception translator.
            if ("55P03".equals(ex.getSQLException().getSQLState())) throw concurrentChange();
            throw ex;
        }
    }

    private static ConflictException concurrentChange() {
        return new ConflictException("Kỳ lương hoặc nguồn đang thay đổi. Hãy kiểm tra phiên bản và thử lại.");
    }

    private Receipt transition(long id, Action action, Change request, String username) {
        store.reserveWriter(action == Action.LOCK);
        var context = locks.begin(username, id, action);
        var period = context.period();
        var history = store.history(id);
        boolean lock = action == Action.LOCK;
        if (!history.complete() || history.hasRun() || history.version() != request.expectedVersion()
                || (lock ? !history.editable() : !Objects.equals(period.snapshotId(), history.snapshot())))
            throw new ConflictException("Phiên bản snapshot hoặc lịch sử kỳ lương không phù hợp.");
        long snapshot;
        int version;
        String event;
        if (lock) {
            var sealed = snapshots.seal(id, username, request.reason());
            snapshot = sealed.snapshotId();
            version = sealed.version();
            event = history.version() == 0 ? "PAYROLL_LOCK_INPUT" : "PAYROLL_RELOCK_INPUT";
        } else {
            snapshot = period.snapshotId();
            version = history.version();
            event = "PAYROLL_UNLOCK_INPUT";
        }
        // Check both current and historical protection across the full month, including excluded dates.
        var targets = store.participants(snapshot).stream().flatMap(employee ->
                period.start().datesUntil(period.end().plusDays(1)).map(date -> new Target(employee, date))).toList();
        var authority = locks.authorize(username, context, targets);
        var updated = store.transition(period, snapshot, lock);
        if (updated.firstLockedAt() == null || period.firstLockedAt() != null
                && !period.firstLockedAt().equals(updated.firstLockedAt()))
            throw new ConflictException("Mốc khóa đầu tiên không hợp lệ.");
        var after = new LinkedHashMap<String, String>();
        after.put("status", updated.status().name());
        after.put("snapshotId", Long.toString(snapshot));
        after.put("version", Integer.toString(version));
        after.put("firstLockedAt", updated.firstLockedAt().toString());
        after.put("permission", action.permission);
        after.put("grant", context.grant().toString());
        if (authority.protectedGrant() != null) after.put("protectedGrant", authority.protectedGrant().toString());
        payroll.recordAudit(context.actorId(), event, "PayrollPeriod", id, request.reason(),
                Map.of("status", period.status().name()), after);
        return new Receipt(id, updated.status(), snapshot, version, updated.firstLockedAt());
    }
}
