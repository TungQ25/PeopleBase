package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.repository.CompensationQueryStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CompensationQueryService {
    private final CompensationFoundation access;
    private final CompensationQueryStore store;

    public List<Assignment> list(long employee, String component, LocalDate on, String username) {
        if (component != null && !CompensationEligibility.supports(component))
            throw new BusinessRuleException("Mã lương hoặc phụ cấp không hợp lệ.");
        if (on != null && (on.getYear() < 1 || on.getYear() > 9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        return find(username, employee, null, component, on);
    }

    public History history(long employee, long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID mức lương hoặc phụ cấp không hợp lệ.");
        var rows = find(username, employee, id, null, null);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy mức lương hoặc phụ cấp.");
        return new History(rows.getFirst(), store.events(id));
    }

    private List<Assignment> find(String username, long employee, Long id, String component, LocalDate on) {
        if (employee <= 0) throw new BusinessRuleException("ID nhân viên không hợp lệ.");
        access.checkReadScope(username, employee, on, List.of());
        var rows = store.find(employee, id, component, on);
        if (!rows.isEmpty()) access.checkReadScope(username, employee, on, rows.stream()
                .map(r -> new Target(r.employeeId(), r.effectiveFrom(), r.effectiveTo())).toList());
        return rows;
    }
}
