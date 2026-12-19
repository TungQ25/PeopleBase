package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollPolicyDtos.*;
import com.peoplebase.api.payroll.repository.PayrollPolicyStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollPolicyService {
    private final PayrollFoundation foundation;
    private final PayrollPolicyStore store;
    private final PayrollPolicyDecision decision;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EffectiveSummary effectiveSummary(String username) {
        foundation.viewConfiguration(username);
        var date = decision.businessDate();
        return new EffectiveSummary(date,store.list(null,date).size());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Policy> list(String planCode, LocalDate effectiveOn, String username) {
        foundation.viewConfiguration(username);
        String plan = planCode == null ? null : planCode.strip();
        if (plan != null && (plan.isBlank() || plan.length() > 50))
            throw new BusinessRuleException("Mã kế hoạch lương không hợp lệ.");
        if (effectiveOn != null && (effectiveOn.getYear() < 1 || effectiveOn.getYear() > 9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        return store.list(plan, effectiveOn);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Policy detail(long id, String username) {
        foundation.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID chính sách phải lớn hơn 0.");
        return store.find(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Policy register(@NotNull @Valid Register input, String username) {
        var authority = foundation.lockCommand(username, PayrollFoundation.Command.MANAGE_POLICY);
        var start = input.effectiveFrom();
        var end = input.effectiveTo();
        var now = decision.validate(authority.actorId(), input.decisionAssetId(), start, end,
                input.expectedLastVersion(), () -> store.lastVersion(input.planCode()));
        if (!store.covered(input))
            throw new ConflictException("Cần đúng phiên bản chính sách quy đổi công và căn cứ OT bao phủ toàn bộ khoảng hiệu lực.");
        if (store.registered(input))
            throw new ConflictException("Quyết định đã được ghi nhận cho khoảng hiệu lực này.");
        var policy = store.insert(input, input.expectedLastVersion() + 1, authority.actorId(), now.checkedAt());
        foundation.audit(authority, policy.id(), input.reason(), Map.of(), Map.of(
                "planCode", policy.planCode(),
                "workCreditPolicyId", Long.toString(policy.workCreditPolicyId()),
                "overtimeBasisPolicyId", Long.toString(policy.overtimeBasisPolicyId()),
                "versionNo", Integer.toString(policy.versionNo()),
                "effectiveFrom", start.toString(), "effectiveTo", Objects.toString(end, "OPEN"),
                "decisionAssetId", Long.toString(policy.decisionAssetId()),
                "approvedAt", policy.approvedAt().toString(), "settingsId", now.settingsId().toString()));
        return policy;
    }
}
