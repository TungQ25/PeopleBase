package com.peoplebase.api.leave.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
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
public class LeaveAssignmentService {
    private final LeavePolicyGuard guard;
    private final LeavePolicyRepository policies;
    private final LeavePolicyAssignmentRepository assignments;
    private final LeaveAssignmentChecks checks;

    public List<AssignmentView> list(Long employee, LocalDate effectiveOn, String username) {
        var actor = guard.access(username, ASSIGN);
        guard.target(actor, employee, effectiveOn == null ? actor.date() : effectiveOn);
        var rows = effectiveOn == null ? assignments.findByEmployeeIdOrderByEffectiveFromAsc(employee)
                : assignments.findEffectiveAt(employee, effectiveOn).stream().toList();
        return rows.stream().map(a -> {
            guard.target(actor, employee, a.getEffectiveFrom());
            if (effectiveOn != null) requireVerified(a);
            return view(a);
        }).toList();
    }

    @Transactional
    public AssignmentView assign(Long employee, @NotNull @Valid Assign input, String username) {
        var from = input.effectiveFrom();
        var cmd = guard.begin(username, ANNUAL, employee, from);
        var policy = policies.findById(input.policyId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách."));
        if (cmd.type().getStatus() != LeaveType.Status.ACTIVE || from.isBefore(policy.getEffectiveFrom())
                || policy.getEffectiveTo() != null)
            throw new ConflictException("Cần chính sách đang mở và có hiệu lực tại ngày gán.");
        String issue = checks.eligibility(employee, from);
        if (issue != null) throw new ConflictException("Không đủ điều kiện gán chính sách: " + issue);
        var rows = assignments.findByEmployeeIdOrderByEffectiveFromAsc(employee);
        var previous = rows.isEmpty() ? null : rows.getLast();
        Map<String,String> before = Map.of();
        if (input.replacesAssignmentId() != null) {
            if (previous == null || !previous.getId().equals(input.replacesAssignmentId())
                    || previous.getEffectiveTo() != null || !from.isAfter(previous.getEffectiveFrom())
                    || previous.getPolicyId().equals(input.policyId()))
                throw new ConflictException("Chính sách cần thay đã đổi hoặc ngày thay không hợp lệ.");
            guard.target(cmd.actor(), employee, previous.getEffectiveFrom());
            requireVerified(previous);
            before = snapshot(previous);
            previous.setEffectiveTo(from);
            assignments.flush(); // The temporal exclusion constraint is immediate.
        } else if (previous != null && (previous.getEffectiveTo() == null || from.isBefore(previous.getEffectiveTo()))) {
            throw new ConflictException("Đã có chính sách trong khoảng hiệu lực.");
        }

        var row = new LeavePolicyAssignment();
        row.setEmployeeId(employee);
        row.setLeaveTypeCode(ANNUAL);
        row.setPolicyId(input.policyId());
        row.setEffectiveFrom(from);
        row.setAssignedById(cmd.actor().accountId());
        row.setReason(input.reason().trim());
        assignments.saveAndFlush(row);
        if (!before.isEmpty() && from.isAfter(cmd.time().date())) checks.register(row.getId(), previous.getId());
        guard.audit(cmd, before.isEmpty() ? "LEAVE_POLICY_ASSIGNED" : "LEAVE_POLICY_REPLACED",
                "LeavePolicyAssignment", row.getId(), input.reason(), before, snapshot(row));
        return view(row);
    }

    @Transactional
    public AssignmentView close(Long employee, Long id, @NotNull @Valid Close input, String username) {
        var end = input.effectiveTo();
        var cmd = guard.begin(username, ANNUAL, employee, end);
        var row = assignment(employee, id);
        guard.target(cmd.actor(), employee, row.getEffectiveFrom());
        var blocker = closeBlocker(row, end);
        if (blocker != null) throw new ConflictException(blocker);
        var before = snapshot(row);
        row.setEffectiveTo(end);
        guard.audit(cmd, "LEAVE_ASSIGNMENT_CLOSED", "LeavePolicyAssignment", id, input.reason(), before, snapshot(row));
        return view(row);
    }

    public AssignmentCloseReview reviewClose(Long employee, Long id, LocalDate end, String username) {
        var actor = guard.access(username, ASSIGN);
        guard.target(actor, employee, end);
        if (end.isBefore(guard.businessDate()) || end.getYear() > 9999)
            throw new BusinessRuleException("Ngày hiệu lực không hợp lệ hoặc đã qua.");
        var row = assignment(employee, id);
        guard.target(actor, employee, row.getEffectiveFrom());
        return new AssignmentCloseReview(closeBlocker(row, end));
    }

    private LeavePolicyAssignment assignment(Long employee, Long id) {
        return assignments.findById(id).filter(a -> a.getEmployeeId().equals(employee))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lần gán."));
    }

    private String closeBlocker(LeavePolicyAssignment row, LocalDate end) {
        if (row.getEffectiveTo() != null || !end.isAfter(row.getEffectiveFrom()))
            return "Khoảng hiệu lực không hợp lệ hoặc đã kết thúc.";
        return assignments.hasFutureRequests(row.getId(), end)
                ? "Cần xử lý đơn nghỉ đang chờ duyệt hoặc đã duyệt trước khi ngừng gán."
                : null;
    }

    private void requireVerified(LeavePolicyAssignment a) {
        var status = checks.status(a.getId());
        if (status.issue() != null || status.status().equals("PENDING"))
            throw new ConflictException("Chưa xác nhận được hiệu lực thay chính sách.");
    }

    private Map<String,String> snapshot(LeavePolicyAssignment a) {
        return Map.of("assignmentId", a.getId().toString(), "policyId", a.getPolicyId().toString(),
                "effectiveFrom", a.getEffectiveFrom().toString(), "effectiveTo", Objects.toString(a.getEffectiveTo(), "OPEN"));
    }

    AssignmentView view(LeavePolicyAssignment a) {
        var check = checks.status(a.getId());
        return new AssignmentView(a.getId(), a.getEmployeeId(), a.getPolicyId(), a.getEffectiveFrom(),
                a.getEffectiveTo(), check.status(), check.issue());
    }
}
