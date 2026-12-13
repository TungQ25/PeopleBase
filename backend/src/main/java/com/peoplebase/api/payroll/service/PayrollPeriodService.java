package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import com.peoplebase.api.payroll.entity.PayrollPeriod;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import com.peoplebase.api.payroll.repository.PayrollPolicyStore;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.YearMonth;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollPeriodService {
    private final PayrollFoundation foundation;
    private final PayrollPolicyStore policies;
    private final PayrollCoreRepository periods;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(@NotNull @Valid Create request, String username) {
        var authority = foundation.lockCommand(username, PayrollFoundation.Command.CREATE_PERIOD);
        var month = YearMonth.parse(request.month());
        var start = month.atDay(1);
        var end = month.atEndOfMonth();
        var payout = request.payoutTargetDate();
        if (payout.isBefore(end) || payout.getYear() > 9999)
            throw new BusinessRuleException("Ngày trả lương dự kiến phải hợp lệ và không trước ngày cuối kỳ.");

        // The immutable V11 policy pins both source versions. Its upper bound is exclusive.
        var policy = policies.find(request.policyId());
        if (policy.effectiveFrom().isAfter(start)
                || policy.effectiveTo() != null && !policy.effectiveTo().isAfter(end))
            throw new ConflictException("Phiên bản chính sách lương không bao phủ toàn bộ tháng.");
        if (periods.findByCode(request.code()).isPresent())
            throw new ConflictException("Mã kỳ lương đã được sử dụng.");
        if (periods.overlaps(policy.planCode(), start, end))
            throw new ConflictException("Kế hoạch lương đã có kỳ giao với tháng này.");

        var period = new PayrollPeriod();
        period.setCode(request.code());
        period.setPlanCode(policy.planCode());
        period.setPolicyId(policy.id());
        period.setStartDate(start);
        period.setEndDate(end);
        period.setPayoutTargetDate(payout);
        period.setStatus(PayrollPeriodStatus.OPEN);
        em.persist(period);
        foundation.audit(authority, period.getId(), request.reason(), Map.of(), Map.of(
                "code", period.getCode(), "planCode", policy.planCode(),
                "policyId", Long.toString(policy.id()), "policyVersionNo", Integer.toString(policy.versionNo()),
                "startDate", start.toString(), "endDate", end.toString(),
                "payoutTargetDate", payout.toString(), "status", period.getStatus().name()));
        return new Created(period.getId(), period.getCode(), policy.planCode(), policy.id(), policy.versionNo(),
                start, end, payout, period.getStatus());
    }
}
