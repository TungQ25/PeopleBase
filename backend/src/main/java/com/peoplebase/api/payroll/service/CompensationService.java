package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.repository.CompensationStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Change;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class CompensationService {
    private final CompensationEligibility eligibility;
    private final CompensationFoundation foundation;
    private final CompensationStore store;
    private final PayrollPolicyDecision decisions;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assigned assignBaseSalary(@NotNull @Valid Assign input, String username) {
        return assign("BASE_SALARY", input, username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assigned assignAllowance(@NotNull AllowanceCode code, @NotNull @Valid Assign input, String username) {
        return assign(code.name(), input, username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void end(@Positive long id, @NotNull @Valid End input, String username) {
        var authority = lockChange(input, username);
        if (!decisions.lockDecision(input.decisionAssetId(), authority.actorId(), clock.instant()))
            throw new BusinessRuleException("Chứng từ quyết định lương không hợp lệ hoặc không thuộc người thực hiện.");
        close(id, input);
        foundation.audit(username, authority, id, Change.END, input.reason(), Map.of(
                "effectiveTo", input.effectiveTo().toString(),
                "decisionAssetId", input.decisionAssetId().toString()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assigned revise(@Positive long id, @NotNull @Valid Revise input, String username) {
        var next = input.replacement();
        var end = new End(next.employeeId(), input.expectedFrom(), next.effectiveFrom(),
                next.decisionAssetId(), next.reason());
        var authority = lockChange(end, username);
        String component = close(id, end);
        // Validate the successor after closing the old range. Any failure rolls back both changes.
        var successor = assign(component, next, username);
        foundation.audit(username, authority, id, Change.REVISE, end.reason(), Map.of(
                "effectiveTo", end.effectiveTo().toString(),
                "decisionAssetId", end.decisionAssetId().toString(),
                "successorId", Long.toString(successor.id())));
        return successor;
    }

    private CompensationFoundation.Authority lockChange(End input, String username) {
        var original = new Target(input.employeeId(), input.expectedFrom(), null);
        if (!input.effectiveTo().isAfter(original.from()) || input.effectiveTo().getYear() > 9999)
            throw new BusinessRuleException("Ngày kết thúc phải sau ngày bắt đầu của mức tiền cũ.");
        return foundation.lockAssignment(username, original);
    }

    private String close(long id, End input) {
        // The entire removed tail changes, even when the replacement itself has a finite end.
        requireWritable(new Target(input.employeeId(), input.effectiveTo(), null));
        return store.endOpen(id, input.employeeId(), input.expectedFrom(), input.effectiveTo())
                .orElseThrow(() -> new ConflictException("Mức tiền không khớp hoặc đã có ngày kết thúc."));
    }

    private void requireWritable(Target target) {
        if (!store.lockWritableRange(target.from(), target.to()))
            throw new ConflictException("Khoảng hiệu lực giao với kỳ lương đã khóa hoặc đã có snapshot.");
    }

    private Assigned assign(String component, Assign input, String username) {
        var target = new Target(input.employeeId(), input.effectiveFrom(), input.effectiveTo());
        var checked = eligibility.lockNew(username, target, component, input.rate(),
                input.contractId(), input.decisionAssetId());
        requireWritable(target);
        long id = store.insert(input, component, checked.contractId(), checked.authority().actorId(), clock.instant());
        foundation.audit(username, checked.authority(), id, Change.ASSIGN, input.reason());
        return new Assigned(id);
    }
}
