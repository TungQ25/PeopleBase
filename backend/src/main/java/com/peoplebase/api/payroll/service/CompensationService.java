package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.repository.CompensationStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Change;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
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
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assigned assignBaseSalary(@NotNull @Valid Assign input, String username) {
        return assign("BASE_SALARY", input, username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assigned assignAllowance(@NotNull AllowanceCode code, @NotNull @Valid Assign input, String username) {
        return assign(code.name(), input, username);
    }

    private Assigned assign(String component, Assign input, String username) {
        var target = new Target(input.employeeId(), input.effectiveFrom(), input.effectiveTo());
        var checked = eligibility.lockNew(username, target, component, input.rate(),
                input.contractId(), input.decisionAssetId());
        if (!store.lockWritableRange(target.from(), target.to()))
            throw new ConflictException("Khoảng hiệu lực giao với kỳ lương đã khóa hoặc đã có snapshot.");
        long id = store.insert(input, component, checked.contractId(), checked.authority().actorId(), clock.instant());
        foundation.audit(username, checked.authority(), id, Change.ASSIGN, input.reason());
        return new Assigned(id);
    }
}
