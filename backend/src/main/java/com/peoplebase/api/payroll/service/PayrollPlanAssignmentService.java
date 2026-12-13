package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollPlanDtos.*;
import com.peoplebase.api.payroll.repository.PayrollPlanAssignmentStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import com.peoplebase.api.payroll.service.PayrollPlanFoundation.Change;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class PayrollPlanAssignmentService {
    private final PayrollPlanFoundation access;
    private final PayrollPlanAssignmentStore store;
    private final PayrollPolicyDecision decisions;
    private final Clock clock;

    public Assigned assign(@NotNull @Valid Assign input, String username) {
        var target = new Target(input.employeeId(), input.effectiveFrom(), input.effectiveTo());
        var proof = access.lock(username, target);
        checkDecision(input.decisionAssetId(), proof.actorId());
        var policy = store.policyAt(input.sourcePolicyId(), target.from())
                .orElseThrow(() -> new BusinessRuleException("Chính sách nguồn không có hiệu lực vào ngày bắt đầu."));
        requireWritable(policy.plan(), target.from(), target.to());
        long id = store.insert(target.employeeId(), policy, target.from(), target.to(), proof.actorId());
        access.audit(username, proof, id, Change.ASSIGN, input.reason(), input.decisionAssetId());
        return new Assigned(id);
    }

    public void end(@Positive long id, @NotNull @Valid End input, String username) {
        var original = new Target(input.employeeId(), input.expectedFrom(), null);
        if (!input.effectiveTo().isAfter(original.from()) || input.effectiveTo().getYear() > 9999)
            throw new BusinessRuleException("Ngày kết thúc phải sau ngày bắt đầu phân bổ.");
        var proof = access.lock(username, original);
        checkDecision(input.decisionAssetId(), proof.actorId());
        var row = store.lockSource(id, original.employeeId())
                .filter(r -> r.to() == null && r.from().equals(original.from()))
                .orElseThrow(PayrollPlanAssignmentService::stale);
        // Only the removed tail changes membership.
        requireWritable(row.plan(), input.effectiveTo(), null);
        if (!store.close(id, original.employeeId(), original.from(), input.effectiveTo())) throw stale();
        access.audit(username, proof, id, Change.END, input.reason(), input.decisionAssetId());
    }

    private void checkDecision(long asset, long actor) {
        if (!decisions.lockDecision(asset, actor, clock.instant()))
            throw new BusinessRuleException("Chứng từ quyết định lương không hợp lệ hoặc không thuộc người thực hiện.");
    }

    private void requireWritable(String plan, LocalDate from, LocalDate to) {
        if (!store.writable(plan, from, to))
            throw new ConflictException("Khoảng thay đổi giao với kỳ lương đã khóa hoặc đã có snapshot.");
    }

    private static ConflictException stale() {
        return new ConflictException("Phân bổ không khớp hoặc đã có ngày kết thúc.");
    }
}
