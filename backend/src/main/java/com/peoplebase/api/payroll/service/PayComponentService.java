package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayComponentResponse;
import com.peoplebase.api.payroll.entity.PayComponent;
import com.peoplebase.api.payroll.enums.*;
import com.peoplebase.api.payroll.repository.PayrollPolicyRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayComponentService {
    private final CompensationFoundation access;
    private final PayrollPolicyRepository components;

    public List<PayComponentResponse> list(PayComponentType direction, PayCalculationMethod method,
                                           Boolean rateBased, String username) {
        access.requireCatalogAccess(username);
        return components.findAllByOrderByCodeAsc().stream()
                .filter(c -> direction == null || direction == c.getDirection())
                .filter(c -> method == null || method == c.getCalculationMethod())
                .filter(c -> rateBased == null || rateBased.equals(c.getRateBased()))
                .map(PayComponentService::response)
                .toList();
    }

    public PayComponentResponse detail(String code, String username) {
        access.requireCatalogAccess(username);
        if (!code.matches("[A-Z][A-Z0-9_]{0,29}"))
            throw new BusinessRuleException("Mã thành phần lương không hợp lệ.");
        return components.findById(code).map(PayComponentService::response)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thành phần lương."));
    }

    private static PayComponentResponse response(PayComponent component) {
        return new PayComponentResponse(component.getCode(), component.getDirection(),
                component.getCalculationMethod(), component.getRateBased());
    }
}
