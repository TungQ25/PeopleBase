package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.repository.PayrollConfirmationStore;
import com.peoplebase.api.payroll.repository.PayrollImportStore;
import com.peoplebase.api.payroll.repository.PayrollInputStore;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Authority;
import com.peoplebase.api.payroll.service.PayrollInputValidation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class PayrollInputConfirmationService {
    private final PayrollInputValidation validation;
    private final PayrollInputFoundation access;
    private final PayrollConfirmationStore store;
    private final PayrollInputStore inputs;
    private final PayrollImportStore imports;
    private final PayrollWorkbook workbook;
    private final PayrollPolicyDecision decisions;
    private final Clock clock;

    public DeductionReceipt deductions(long period, @Positive int version, @NotNull @Valid ConfirmInput input,
                                       String username) {
        long employee = input.employeeId();
        var authority = lock(period, employee, username);
        var row = store.pendingDeduction(period, employee, version);
        var amounts = new Deductions(row.bhxh(), row.bhyt(), row.bhtn(), row.pit());
        PayrollInputValidation.source(row.note());
        if (row.batch() != null) verifyWorkbook(row, amounts);
        if (amounts.hasZero() && !input.acknowledgeZero())
            throw new BusinessRuleException("Cần xác nhận rõ khoản bảo hiểm hoặc thuế bằng 0.");
        store.confirmDeduction(period, employee, version, authority.actorId(), clock.instant());
        access.auditConfirmation(username, authority, employee, version, row.batch(), input.acknowledgeZero());
        return new DeductionReceipt(period, employee, version, true);
    }

    private void verifyWorkbook(PayrollConfirmationStore.Deduction row, Deductions amounts) {
        if (row.asset() == null) throw new ConflictException("Không khớp nguồn nhập Excel.");
        var asset = imports.asset(row.asset(), row.enteredBy(), row.enteredAt())
                .orElseThrow(() -> new ConflictException("Không xác minh được chứng từ Excel."));
        var matches = workbook.read(asset.key(), asset.size(), asset.digest()).stream()
                .filter(r -> row.employeeCode().equals(r.code())).toList();
        if (matches.size() != 1 || !amounts.equals(matches.getFirst().amounts()))
            throw new ConflictException("Dòng khấu trừ không khớp tệp gốc.");
    }

    public ManualReceipt manual(long period, @Positive long id, @NotNull @Valid ConfirmInput input, String username) {
        long employee = input.employeeId();
        var authority = lock(period, employee, username);
        var row = store.pendingManual(period, employee, id);
        var source = new Manual(ManualComponent.valueOf(row.component()), row.amount(), row.note(), row.asset(), row.key());
        if (source.evidenceAssetId() != null && !decisions.lockDecision(row.asset(), row.enteredBy(), row.enteredAt()))
            throw new ConflictException("Chứng từ không khớp người nhập hoặc thời điểm nhập.");
        if (source.component() == ManualComponent.ADVANCE_RECOVERY && inputs.advanceRecorded(employee, row.asset(), id))
            throw new ConflictException("Trùng chứng từ thu hồi tạm ứng.");
        if (source.amount().signum() == 0 && !input.acknowledgeZero())
            throw new BusinessRuleException("Cần xác nhận rõ khoản nhập tay bằng 0.");
        store.confirmManual(period, employee, id, authority.actorId(), clock.instant());
        access.auditManual(username, authority, employee, id, input.acknowledgeZero());
        return new ManualReceipt(id, period, employee, true);
    }

    private Authority lock(long period, long employee, String username) {
        var authority = validation.lockPeriod(username, Action.CONFIRM, period, List.of(employee));
        validation.checkEmployee(authority, employee);
        return authority;
    }
}
