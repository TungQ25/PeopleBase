package com.peoplebase.api.payroll.service;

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
}
