package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.enums.PayCalculationMethod;
import com.peoplebase.api.payroll.enums.PayComponentType;
import com.peoplebase.api.payroll.repository.CompensationEligibilityRepository;
import com.peoplebase.api.payroll.repository.PayrollPolicyRepository;
import com.peoplebase.api.payroll.service.CompensationFoundation.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static com.peoplebase.api.payroll.enums.PayCalculationMethod.*;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class CompensationEligibility {
    private static final Map<String, PayCalculationMethod> METHODS = Map.of(
            "BASE_SALARY", PRORATE_BY_PAYABLE_MINUTES,
            "MEAL_ALLOWANCE", PER_ATTENDED_DAY,
            "TRANSPORT_ALLOWANCE", PER_ATTENDED_DAY,
            "PHONE_ALLOWANCE", FIXED_MONTHLY,
            "POSITION_ALLOWANCE", EFFECTIVE_DATED_PRORATE);

    private final CompensationFoundation access;
    private final PayrollPolicyRepository catalog;
    private final CompensationEligibilityRepository eligibility;
    private final PayrollPolicyDecision decisions;
    private final Clock clock;

    static boolean supports(String component) {
        return component != null && METHODS.containsKey(component);
    }

    public record Checked(Authority authority, long contractId) {}

    // The writer must persist the resolved contract and audit in this same transaction.
    public Checked lockNew(String username, Target target, String component, BigDecimal rate,
                           Long contractId, long decisionAssetId) {
        var authority = access.lockAssignment(username, target);
        if (rate == null || rate.signum() < 0 || rate.stripTrailingZeros().scale() > 0)
            throw new BusinessRuleException("Mức tiền phải là số nguyên VND không âm.");
        if (!supports(component) || catalog.findById(component)
                .filter(c -> c.getDirection() == PayComponentType.EARNING && c.getRateBased()
                        && c.getCalculationMethod() == METHODS.get(component)).isEmpty())
            throw new BusinessRuleException("Thành phần lương không áp dụng mức tiền theo nhân viên.");
        long contract = eligibility.lockContract(target.employeeId(), target.from(), target.to(), component)
                .orElseThrow(() -> new BusinessRuleException(
                        "Nhân viên hoặc hợp đồng không đủ điều kiện trong toàn bộ khoảng hiệu lực."));
        if (contractId != null && contractId != contract)
            throw new BusinessRuleException("Hợp đồng không khớp với nhân viên và khoảng hiệu lực.");
        if (!decisions.lockDecision(decisionAssetId, authority.actorId(), clock.instant()))
            throw new BusinessRuleException("Chứng từ quyết định lương không hợp lệ hoặc không thuộc người thực hiện.");
        if (eligibility.overlaps(target.employeeId(), target.from(), target.to(), component))
            throw new ConflictException("Thành phần lương đã có mức tiền trong khoảng hiệu lực này.");
        return new Checked(authority, contract);
    }
}
