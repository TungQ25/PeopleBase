package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.payroll.dto.WorkCreditPolicyDtos.*;
import com.peoplebase.api.payroll.repository.WorkCreditPolicyStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class WorkCreditPolicyService {
    private final PayrollFoundation foundation;
    private final WorkCreditPolicyStore store;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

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
        var authority = foundation.lockCommand(username, PayrollFoundation.Command.MANAGE_WORK_CREDIT_POLICY);
        var business = calendar.lockBusinessDate(clock);
        var start = input.effectiveFrom();
        var end = input.effectiveTo();
        if (start.isBefore(business.date()) || start.getYear() > 9999
                || end != null && (!end.isAfter(start) || end.getYear() > 9999))
            throw new BusinessRuleException("Khoảng hiệu lực không hợp lệ hoặc bắt đầu trong quá khứ.");
        int version = store.lastVersion();
        if (version != input.expectedLastVersion() || version == Integer.MAX_VALUE)
            throw new ConflictException("Phiên bản chính sách đã thay đổi hoặc không thể tăng tiếp.");
        if (!store.lockDecision(input.decisionAssetId(), authority.actorId(), business.checkedAt()))
            throw new BusinessRuleException("Chứng từ quyết định lương không hợp lệ hoặc không thuộc người thực hiện.");
        if (store.registered(input))
            throw new ConflictException("Quyết định đã được ghi nhận cho khoảng hiệu lực này.");
        var now = calendar.lockBusinessDate(clock);
        if (!now.date().equals(business.date()) || !now.settingsId().equals(business.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ đã thay đổi. Vui lòng thực hiện lại.");
        var policy = store.insert(input, version + 1, authority.actorId(), now.checkedAt());
        foundation.audit(authority, policy.id(), input.reason(), Map.of(), Map.of(
                "versionNo", Integer.toString(policy.versionNo()),
                "effectiveFrom", start.toString(), "effectiveTo", Objects.toString(end, "OPEN"),
                "decisionAssetId", Long.toString(policy.decisionAssetId()),
                "approvedAt", policy.approvedAt().toString(), "settingsId", now.settingsId().toString()));
        return policy;
    }
}
