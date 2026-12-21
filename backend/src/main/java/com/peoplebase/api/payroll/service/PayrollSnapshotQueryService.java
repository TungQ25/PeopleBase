package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollSnapshotDtos.*;
import com.peoplebase.api.payroll.entity.PayrollPeriod;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import com.peoplebase.api.payroll.repository.PayrollSnapshotQueryStore;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class PayrollSnapshotQueryService {
    private final PayrollFoundation access;
    private final PayrollCoreRepository periods;
    private final PayrollInputLockStore locks;
    private final PayrollKpiBonusSourceStore cutoffs;
    private final PayrollSnapshotQueryStore snapshots;
    private final PayrollRunStore runs;

    public History history(long id, Integer before, int limit, String username) {
        if (limit < 1 || limit > 100 || before != null && before < 1)
            throw new BusinessRuleException("Giới hạn từ 1 đến 100 và phiên bản phải dương.");
        var period = authorize(id, username);
        var state = locks.history(id);
        var rows = snapshots.versions(id, null, before, limit + 1);
        var items = List.copyOf(rows.subList(0, Math.min(rows.size(), limit)));
        var cutoff = cutoffs.cutoff(id);
        var current = period.getInputSnapshotId();
        var inputState = new InputState(state.complete(), state.reopened(), state.hasRun(),
                current != null && runs.hasRunForSnapshot(id, current));
        return new History(id, period.getStatus(), cutoff.firstLockedAt(),
                cutoff.historyUnknown(), state.version() == 0 ? null : state.version(),
                current, items, rows.size() > limit ? items.getLast().version() : null, inputState);
    }

    public Detail detail(long id, int version, String username) {
        if (version <= 0) throw new BusinessRuleException("Phiên bản snapshot phải dương.");
        authorize(id, username);
        return snapshots.detail(id, version);
    }

    private PayrollPeriod authorize(long id, String username) {
        access.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID kỳ lương phải dương.");
        var period = periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ lương."));
        var targets = snapshots.participants(id).stream().flatMap(employee ->
                period.getStartDate().datesUntil(period.getEndDate().plusDays(1))
                        .map(date -> new PayrollFoundation.Target(employee, date))).toList();
        if (!targets.isEmpty()) access.checkOrganizationCoverage(username, targets);
        return period;
    }
}
