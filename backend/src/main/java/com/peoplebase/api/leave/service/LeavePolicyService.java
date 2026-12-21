package com.peoplebase.api.leave.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import static com.peoplebase.api.leave.service.LeavePolicyGuard.*;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeavePolicyService {
    private final LeavePolicyGuard guard;
    private final LeaveTypeRepository types;
    private final LeavePolicyRepository policies;
    private final LeavePolicyAssignmentRepository assignments;
    private final EntityManager em;

    public List<TypeView> types(String username) {
        guard.access(username, POLICY);
        return types.findAllByOrderByCodeAsc().stream().map(this::view).toList();
    }

    public List<PolicyView> policies(String username) {
        guard.access(username, POLICY);
        return policyViews();
    }

    public PolicyWorkspace workspace(String username) {
        guard.access(username, POLICY);
        var date = guard.businessDate();
        boolean annualLeaveActive = types.findById(ANNUAL)
                .filter(type -> type.getStatus() == LeaveType.Status.ACTIVE).isPresent();
        return new PolicyWorkspace(date, annualLeaveActive, policyViews());
    }

    private List<PolicyView> policyViews() {
        return policies.findAllByOrderByCodeAscRevisionNoDesc().stream().map(this::view).toList();
    }

    @Transactional
    public TypeView changeType(String code, @NotNull @Valid TypeChange input, String username) {
        var cmd = guard.begin(username, code, null, null);
        var type = cmd.type();
        if (code.equals(ANNUAL) && input.status() == LeaveType.Status.INACTIVE
                && policies.hasOpenPolicies(cmd.time().date()))
            throw new ConflictException("Còn chính sách phép năm đang hoặc sẽ có hiệu lực.");
        var before = snapshot(type);
        type.setName(input.name().trim());
        type.setDescription(TextNormalizer.nullable(input.description()));
        type.setStatus(input.status());
        if (!before.equals(snapshot(type)))
            guard.audit(cmd, "LEAVE_TYPE_UPDATED", "LeaveType", null, input.reason(), before, snapshot(type));
        return view(type);
    }

    @Transactional
    public PolicyView create(@NotNull @Valid PolicyCreate input, String username) {
        var cmd = guard.begin(username, ANNUAL, null, input.effectiveFrom());
        if (cmd.type().getStatus() != LeaveType.Status.ACTIVE)
            throw new ConflictException("Loại nghỉ phép năm đã ngừng sử dụng.");
        String code = TextNormalizer.code(input.code());
        var monthly = input.monthlyAccrualDays();
        if (code.length() > 50 || monthly.compareTo(BigDecimal.ONE) < 0 || monthly.compareTo(BigDecimal.TWO) > 0
                || !halfDay(monthly) || !halfDay(input.maxCarryForwardDays()))
            throw new BusinessRuleException("Kiểm tra mã, mức tích lũy 1/1,5/2 và hạn mức chuyển theo nửa ngày.");
        var previous = policies.findFirstByCodeOrderByRevisionNoDesc(code);
        if (previous.isPresent() && (previous.get().getEffectiveTo() == null
                || previous.get().getEffectiveTo().isAfter(input.effectiveFrom())))
            throw new ConflictException("Cần kết thúc phiên bản trước khi tạo phiên bản tiếp theo.");
        var p = new LeavePolicy();
        p.setCode(code);
        p.setName(input.name().trim());
        p.setRevisionNo(previous.map(x -> x.getRevisionNo() + 1).orElse(1));
        p.setLeaveTypeCode(ANNUAL);
        p.setMonthlyAccrualDays(monthly);
        p.setMaxCarryForwardDays(input.maxCarryForwardDays());
        p.setEffectiveFrom(input.effectiveFrom());
        p.setApprovedById(cmd.actor().accountId());
        p.setApprovedAt(cmd.time().checkedAt());
        p.setReason(input.reason().trim());
        policies.saveAndFlush(p);
        em.refresh(p);
        guard.audit(cmd, "LEAVE_POLICY_CREATED", "LeavePolicy", p.getId(), input.reason(), Map.of(),
                Map.of("code", code, "revision", p.getRevisionNo().toString(), "name", p.getName(),
                    "effectiveFrom", p.getEffectiveFrom().toString(), "monthly", monthly.toString(),
                    "carry", p.getMaxCarryForwardDays().toString()));
        return view(p);
    }

    @Transactional
    public PolicyView close(Long id, @NotNull @Valid Close input, String username) {
        var cmd = guard.begin(username, ANNUAL, null, input.effectiveTo());
        var p = policies.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách."));
        if (p.getEffectiveTo() != null || !input.effectiveTo().isAfter(p.getEffectiveFrom())
                || assignments.extendsBeyond(id, input.effectiveTo()))
            throw new ConflictException("Khoảng hiệu lực không hợp lệ hoặc còn nhân viên sử dụng chính sách.");
        p.setEffectiveTo(input.effectiveTo());
        guard.audit(cmd, "LEAVE_POLICY_CLOSED", "LeavePolicy", id, input.reason(),
                Map.of("effectiveTo", "OPEN"), Map.of("effectiveTo", input.effectiveTo().toString()));
        return view(p);
    }

    private boolean halfDay(BigDecimal value) {
        return value.remainder(new BigDecimal("0.5")).signum() == 0;
    }

    private Map<String,String> snapshot(LeaveType t) {
        return Map.of("code", t.getCode(), "name", t.getName(), "status", t.getStatus().name(),
                "description", Objects.toString(t.getDescription(), ""));
    }

    private TypeView view(LeaveType t) {
        return new TypeView(t.getCode(), t.getName(), t.getDescription(), t.getBalanceTracking(),
                t.getBalanceUnit(), t.getStatus());
    }

    private PolicyView view(LeavePolicy p) {
        return new PolicyView(p.getId(), p.getCode(), p.getRevisionNo(), p.getName(), p.getLeaveTypeCode(),
                p.getEffectiveFrom(), p.getEffectiveTo(), p.getMonthlyAccrualDays(),
                p.getAnnualEntitlementDays(), p.getMaxCarryForwardDays());
    }
}
