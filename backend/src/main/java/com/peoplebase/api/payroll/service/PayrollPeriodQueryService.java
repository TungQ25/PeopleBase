package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.*;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class PayrollPeriodQueryService {
    private final PayrollFoundation foundation;
    private final PayrollPeriodQueryStore periods;
    private final PayrollPeriodMetadataStore metadata;
    private final PayrollPolicyStore policies;
    private final WorkCreditPolicyStore workCredit;
    private final OvertimeBasisPolicyStore overtime;

    public List<Summary> list(String planCode, PayrollPeriodStatus status, LocalDate from, LocalDate to, String username) {
        foundation.viewConfiguration(username);
        String plan = planCode == null ? null : planCode.strip();
        if (plan != null && (plan.isBlank() || plan.length() > 50))
            throw new BusinessRuleException("Mã kế hoạch lương không hợp lệ.");
        if (invalid(from) || invalid(to) || from != null && to != null && from.isAfter(to))
            throw new BusinessRuleException("Khoảng ngày tra cứu không hợp lệ.");
        return periods.list(plan, status, from, to);
    }

    public Detail detail(long id, String username) {
        var period = authorized(id, username);
        var policy = policies.find(period.policyId());
        return new Detail(period, metadata.current(id), policy, workCredit.find(policy.workCreditPolicyId()),
                overtime.find(policy.overtimeBasisPolicyId()), period.status() == PayrollPeriodStatus.OPEN
                        && !metadata.hasSealedSources(id));
    }

    public History history(long id, String username) {
        var period = authorized(id, username);
        return new History(period, periods.revisions(id), periods.events(id));
    }

    private Summary authorized(long id, String username) {
        foundation.viewConfiguration(username);
        if (id <= 0) throw new BusinessRuleException("ID kỳ lương phải lớn hơn 0.");
        return periods.find(id);
    }

    private static boolean invalid(LocalDate date) {
        return date != null && (date.getYear() < 1 || date.getYear() > 9999);
    }
}
