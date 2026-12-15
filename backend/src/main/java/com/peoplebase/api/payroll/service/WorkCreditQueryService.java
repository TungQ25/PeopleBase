package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.WorkCreditQueryDtos.*;
import com.peoplebase.api.payroll.repository.WorkCreditStore;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class WorkCreditQueryService {
    private final WorkCreditFoundation access;
    private final PayableWorkMinutesService payable;
    private final WorkCreditStore store;

    public Preview preview(long period, long employee, String username) {
        var result = payable.preview(username, period, employee);
        var policy = result.source().policy();
        return new Preview(period, employee, policy.planCode(), policy.policyId(), policy.policyVersion(),
                policy.workCreditPolicyId(), policy.workCreditVersion(), result.source().standardMinutes(),
                result.payableMinutes(), result.blockers(), result.days().stream().map(this::day).toList());
    }

    private Day day(PayableWorkMinutesService.Day day) {
        var source = day.source();
        var schedule = source.schedule().source();
        var pinned = source.finalized();
        Long run = pinned == null ? null : pinned.baseRunId();
        String type = run == null ? null : "BASE";
        if (pinned != null && pinned.correctedRunId() != null) {
            run = pinned.correctedRunId();
            type = "CORRECTED";
        }
        var shifts = source.schedule().shifts().stream().map(s -> {
            var slot = s.source();
            var match = source.shifts().stream().filter(m -> m.slot().equals(slot.slot())).findFirst().orElse(null);
            var credit = day.credits().stream().filter(c -> c.slot().equals(slot.slot())).findFirst().orElse(null);
            var leave = match == null ? null : match.leave();
            var result = match == null ? null : match.attendance();
            return new Shift(slot.slot(), slot.shiftId(), slot.revisionId(), slot.scheduledShiftId(), s.minutes(),
                    credit == null ? null : credit.minutes(), credit == null ? null : credit.reason(),
                    result == null ? null : result.presence(), result == null ? null : result.resultId(),
                    result == null ? null : result.acceptedIssueId(), leave == null ? null : leave.requestId(),
                    leave == null ? null : leave.revision(), match == null || match.decision() == null
                            ? null : match.decision().id(), match == null ? null : match.lastRevision());
        }).toList();
        return new Day(schedule.date(), source.required(), schedule.scheduleId(), schedule.assignmentId(),
                schedule.correctionId(), schedule.correctionRevision(), schedule.calendarId(), schedule.calendarRevision(),
                pinned == null ? null : pinned.periodId(), pinned == null ? null : pinned.periodVersionId(),
                pinned == null ? null : pinned.versionNo(), type, run, source.schedule().minutes(), day.minutes(),
                day.blockers(), shifts);
    }

    public History history(long period, long employee, LocalDate workDate, Long beforeId, int limit, String username) {
        var context = access.view(username, period, employee);
        var target = context.authority().target();
        if (workDate != null && (workDate.isBefore(target.from()) || !workDate.isBefore(target.to())))
            throw new BusinessRuleException("Ngày công phải thuộc kỳ lương.");
        if (beforeId != null && beforeId <= 0 || limit < 1 || limit > 100)
            throw new BusinessRuleException("Mốc hoặc số bản ghi lịch sử không hợp lệ.");
        var rows = store.history(period, employee, workDate, beforeId, limit + 1);
        var items = List.copyOf(rows.subList(0, Math.min(limit, rows.size())));
        return new History(period, employee, context.policy().workCreditPolicyId(), items,
                rows.size() > limit ? items.getLast().id() : null);
    }
}
