package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.OvertimeBasisPolicyDtos.*;
import com.peoplebase.api.payroll.repository.OvertimeBasisPolicyStore;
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
public class OvertimeBasisPolicyService {
    private final PayrollFoundation foundation;
    private final OvertimeBasisPolicyStore store;
    private final PayrollPolicyDecision decision;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Policy> list(LocalDate effectiveOn, String username) {
        foundation.viewConfiguration(username);
        if (effectiveOn != null && (effectiveOn.getYear() < 1 || effectiveOn.getYear() > 9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        return store.list(effectiveOn);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Policy detail(long id, String username) {
        foundation.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID chính sách phải lớn hơn 0.");
        return store.find(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Policy register(@NotNull @Valid Register input, String username) {
        var authority = foundation.lockCommand(username, PayrollFoundation.Command.MANAGE_OVERTIME_BASIS_POLICY);
        var codes = List.copyOf(input.basisComponentCodes());
        if (new HashSet<>(codes).size() != codes.size() || !store.eligibleComponents().containsAll(codes))
            throw new BusinessRuleException("Thành phần căn cứ tính OT bị trùng hoặc không đủ điều kiện.");
        var start = input.effectiveFrom();
        var end = input.effectiveTo();
        var now = decision.validate(authority.actorId(), input.decisionAssetId(), start, end,
                input.expectedLastVersion(), store::lastVersion);
        if (store.registered(input))
            throw new ConflictException("Quyết định đã được ghi nhận cho khoảng hiệu lực này.");
        var policy = store.insert(input, codes, input.expectedLastVersion() + 1, authority.actorId(), now.checkedAt());
        foundation.audit(authority, policy.id(), input.reason(), Map.of(), Map.of(
                "versionNo", Integer.toString(policy.versionNo()),
                "basisComponentCodes", String.join(",", policy.basisComponentCodes()),
                "effectiveFrom", start.toString(), "effectiveTo", Objects.toString(end, "OPEN"),
                "decisionAssetId", Long.toString(policy.decisionAssetId()),
                "approvedAt", policy.approvedAt().toString(), "settingsId", now.settingsId().toString()));
        return policy;
    }
}
