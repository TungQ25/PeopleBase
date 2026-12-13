package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollInputValidation.Deductions;
import com.peoplebase.api.payroll.service.PayrollInputValidation.Manual;
import com.peoplebase.api.payroll.service.PayrollInputValidation.ManualComponent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollInputService {
    private final PayrollInputFoundation access;
    private final PayrollInputValidation validation;
    private final PayrollInputStore store;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManualReceipt enterManual(long period, @NotNull @Valid EnterManual input, String username) {
        long employee = input.employeeId();
        var authority = validation.lockPeriod(username, Action.ENTER, period, List.of(employee));
        var entry = new Manual(ManualComponent.valueOf(input.componentCode()), input.amount(), input.sourceNote(),
                input.evidenceAssetId(), input.sourceKey());
        validation.checkManualEntry(authority, employee, entry);
        if (entry.component() == ManualComponent.ADVANCE_RECOVERY
                && store.advanceRecorded(employee, entry.evidenceAssetId()))
            throw new ConflictException("Chứng từ tạm ứng đã được ghi nhận cho nhân viên này.");
        long id = store.insertManual(period, employee, entry.component().name(), entry.amount(), entry.sourceNote(),
                entry.evidenceAssetId(), entry.idempotencyKey(), authority.actorId(), clock.instant());
        access.auditManual(username, authority, employee, id);
        return new ManualReceipt(id, period, employee, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DeductionReceipt enterDeductions(long period, @NotNull @Valid EnterDeductions input, String username) {
        long employee = input.employeeId();
        var authority = validation.lockPeriod(username, Action.ENTER, period, List.of(employee));
        var amounts = new Deductions(input.bhxhAmount(), input.bhytAmount(), input.bhtnAmount(), input.pitAmount());
        String note = PayrollInputValidation.source(input.sourceNote());
        validation.checkEmployee(authority, employee);
        int previous = input.expectedLastVersion();
        if (previous == Integer.MAX_VALUE || !store.appendManualDeduction(period, employee, previous + 1,
                amounts.bhxh(), amounts.bhyt(), amounts.bhtn(), amounts.pit(), note, authority.actorId(), clock.instant()))
            throw new ConflictException("Phiên bản không còn phù hợp hoặc dữ liệu khấu trừ không thay đổi.");
        access.auditDeduction(username, authority, employee, previous + 1, null);
        return new DeductionReceipt(period, employee, previous + 1, false);
    }
}
