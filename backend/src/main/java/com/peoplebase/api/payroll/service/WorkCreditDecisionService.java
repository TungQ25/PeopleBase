package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.WorkCreditDecisionDtos.*;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class WorkCreditDecisionService {
    private final WorkCreditFoundation access;
    private final PayrollPolicyDecision evidence;
    private final PayrollPlanEligibilityService eligibility;
    private final WorkCreditSourceService sources;
    private final WorkCreditStore store;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Recorded resolve(long period, long employee, @Valid @NotNull Resolve input, String username) {
        // Employee and period locks serialize reopen, plan changes and concurrent revisions.
        var context = access.lockDecision(username, period, employee);
        var target = context.authority().target();
        var date = input.workDate();
        if (date.isBefore(target.from()) || !date.isBefore(target.to()))
            throw new BusinessRuleException("Ngày công phải thuộc kỳ lương.");
        long actor = context.authority().actorId();
        if (!evidence.lockDecision(input.evidenceAssetId(), actor, clock.instant()))
            throw new BusinessRuleException("Chứng từ quyết định không hợp lệ hoặc không thuộc người thực hiện.");
        if (eligibility.candidates(period, employee).stream().noneMatch(c -> c.date().equals(date)
                && c.evaluation().outcome() == PayrollPlanEligibilityService.Outcome.ELIGIBLE))
            throw new ConflictException("Nhân viên chưa đủ điều kiện tham gia kế hoạch lương trong ngày công.");
        var day = sources.resolve(context).days().get(date.getDayOfMonth() - 1);
        var pinned = day.finalized();
        if (pinned == null || pinned.periodVersionId() != input.attendanceVersionId()
                || input.sourceType() != (pinned.correctedRunId() == null ? Source.BASE : Source.CORRECTED)
                || day.blockers().stream().anyMatch(b -> !"WORK_CREDIT_DECISION_REQUIRED".equals(b)))
            throw stale();
        var shift = day.shifts().stream().filter(s -> s.slot().equals(input.slot())).findFirst()
                .orElseThrow(WorkCreditDecisionService::stale);
        var result = shift.attendance();
        if (!"INCOMPLETE".equals(result.presence()) || !input.acceptedIssueId().equals(result.acceptedIssueId())
                || result.resultId() != input.attendanceResultId() || shift.lastRevision() != input.expectedRevision())
            throw stale();
        int limit = day.schedule().shifts().stream().filter(s -> s.source().slot().equals(input.slot()))
                .findFirst().orElseThrow(WorkCreditDecisionService::stale).minutes();
        if (input.payableMinutes() > limit)
            throw new BusinessRuleException("Số phút hưởng lương vượt thời lượng ca.");
        long id = store.append(context.policy(), employee, input, actor, clock.instant());
        access.auditDecision(username, context, id);
        return new Recorded(id, input.expectedRevision() + 1);
    }

    private static ConflictException stale() {
        return new ConflictException("Nguồn chấm công hoặc phiên bản quyết định đã thay đổi hoặc không hợp lệ.");
    }
}
