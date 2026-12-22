package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Source;
import com.peoplebase.api.payroll.service.PayrollKpiBonusFoundation.Context;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollKpiBonusSourceResolver {
    private final PayrollKpiBonusFoundation access;
    private final PayrollKpiBonusSourceStore store;

    public record Result(Context context, List<Source> sources) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result resolve(String username, long period, long employee) {
        var context = access.view(username, period, employee);
        return new Result(context, List.copyOf(store.approved(employee, context.payoutPeriodCode())));
    }
}
