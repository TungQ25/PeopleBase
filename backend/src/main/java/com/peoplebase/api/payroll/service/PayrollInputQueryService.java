package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.repository.PayrollInputQueryStore;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayrollInputQueryService {
    private final PayrollInputFoundation access;
    private final PayrollInputQueryStore store;

    public Current current(long period, long employee, String username) {
        access.view(username, period, List.of(employee));
        var latest = store.deductions(period, employee, true);
        return new Current(period, employee, latest.isEmpty() ? null : latest.getFirst(), store.manual(period, employee));
    }

    public History history(long period, long employee, String username) {
        access.view(username, period, List.of(employee));
        return new History(period, employee, store.deductions(period, employee, false),
                store.manual(period, employee), store.events(period, employee));
    }

    public DeductionRegister deductions(long period, Long employee, Boolean confirmed, Long after, int limit,
                                        String username) {
        validatePage(period, after, limit);
        var latest = store.latest(period, visible(period, employee, username));
        long confirmedCount = latest.stream().filter(row -> row.deduction().decision().confirmed()).count();
        var result = latest.stream()
                .filter(row -> after == null || row.employeeId() > after)
                .filter(row -> confirmed == null || row.deduction().decision().confirmed() == confirmed)
                .limit(limit + 1L).toList();
        var page = List.copyOf(result.subList(0, Math.min(result.size(), limit)));
        return new DeductionRegister(confirmedCount, latest.size() - confirmedCount, page,
                result.size() > limit ? page.getLast().employeeId() : null);
    }

    public BatchHistory batches(long period, Long employee, Long before, int limit, String username) {
        validatePage(period, before, limit);
        var result = store.batches(period, visible(period, employee, username), before, limit + 1);
        var page = List.copyOf(result.subList(0, Math.min(result.size(), limit)));
        return new BatchHistory(page, result.size() > limit ? page.getLast().id() : null);
    }

    private List<Long> visible(long period, Long employee, String username) {
        if (employee == null) return access.visibleEmployees(username, period, store.deductionEmployees(period));
        access.view(username, period, List.of(employee));
        return List.of(employee);
    }

    private void validatePage(long period, Long cursor, int limit) {
        if (period <= 0 || cursor != null && cursor <= 0 || limit < 1 || limit > 100)
            throw new BusinessRuleException("Kỳ, phân trang hoặc giới hạn (1–100) không hợp lệ.");
    }
}
