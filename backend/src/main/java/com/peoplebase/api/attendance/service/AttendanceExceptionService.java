package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.SourceType;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.entity.AttendanceIssue.State;
import com.peoplebase.api.attendance.repository.AttendanceExceptionReadRepository;
import com.peoplebase.api.attendance.service.AttendanceExceptionFoundation.Context;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AttendanceExceptionService {
    private final AttendanceExceptionFoundation foundation;
    private final AttendanceCalculationService calculations;
    private final AttendanceCycleScheduleLock schedules;
    private final WorkCalendarDateLock dates;
    private final ScheduleSourceCorrectionService corrections;
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final AttendanceExceptionReadRepository issueReads;
    private final AttendanceReadService reader;
    private final AuthorizationService auth;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReviewContext preview(long employee, long issue, LocalDate day, String username) {
        var actor = auth.access(username).withoutSelfGrants();
        var history = reader.exceptionHistoryForManagement(employee,issue,day,actor);
        var timezone = businessTime.businessDateContext(clock).timezone();
        var options = new ArrayList<ReviewOption>();
        Long periodId = history.periodId();
        String periodState = null;
        Long verifiedOvertimeMatch = null;
        if (history.issue().state() == State.OPEN && history.issue().blocking() && actor.has(AttendanceExceptionFoundation.RESOLVE)) {
            for (var action : actions(history.issue().code())) {
                try {
                    var ctx = foundation.preview(actor,employee,issue,action == ReviewAction.ATTENDANCE_CORRECTION);
                    var period = period(ctx,ctx.workDate(),issueSchedule(ctx),false);
                    periodId = period.id();
                    periodState = period.state();
                    requirePeriod(ctx,ctx.workDate(),period,action == ReviewAction.ACCEPT_AS_INCOMPLETE,false);
                    for (var date : ctx.affectedDays()) {
                        if (date.equals(ctx.workDate())) continue;
                        long schedule = correctionSchedule(ctx,date,username);
                        requirePeriod(ctx,date,period(ctx,date,schedule,false),false,false);
                    }
                    if (action == ReviewAction.ACCEPT_AS_INCOMPLETE) requireAcceptanceSources(ctx);
                    if (action == ReviewAction.MATCHED_TO_OVERTIME) verifiedOvertimeMatch = overtimeCoverage(ctx,false).matchId();
                    options.add(new ReviewOption(action,true,null));
                } catch (ConflictException | BusinessRuleException blocked) {
                    options.add(new ReviewOption(action,false,blocked.getMessage()));
                } catch (AccessDeniedException denied) {
                    options.add(new ReviewOption(action,false,"Quyền và phạm vi hiện hành không bao phủ thao tác."));
                }
            }
        }
        return new ReviewContext(history,timezone,periodId,periodState,verifiedOvertimeMatch,List.copyOf(options));
    }

    private List<ReviewAction> actions(Code code) {
        return switch (code) {
            case INCOMPLETE -> List.of(ReviewAction.ACCEPT_AS_INCOMPLETE);
            case UNMATCHED, UNSCHEDULED_ATTENDANCE -> List.of(ReviewAction.ACKNOWLEDGED_NO_ACTION,
                    ReviewAction.ATTENDANCE_CORRECTION,ReviewAction.MATCHED_TO_OVERTIME);
            case LEAVE_ATTENDANCE_CONFLICT -> List.of(ReviewAction.ATTENDANCE_CORRECTION);
            default -> List.of();
        };
    }

    private void requireAcceptanceSources(Context ctx) {
        if (issueReads.pendingAcceptanceSource(ctx.employeeId(),ctx.workDate(),clock.instant()))
            throw new ConflictException("Cần xử lý đơn bổ sung, xung đột hoặc nguồn công đang chặn trong ngày trước khi chấp nhận thiếu lượt.");
    }

    @Transactional
    public ReviewReceipt review(long employee, long issue, ReviewRequest request, String username) {
        var action = request.resolution();
        boolean correction = action == ReviewAction.ATTENDANCE_CORRECTION;
        var ctx = foundation.lockCalculationIssue(employee, issue, username, correction);
        if (action == null || request.reason() == null || request.reason().isBlank()
                || request.reason().length() > 2000)
            throw new BusinessRuleException("Cần hướng xử lý và lý do hợp lệ.");
        boolean accept = action == ReviewAction.ACCEPT_AS_INCOMPLETE;
        if (!actions(ctx.code()).contains(action))
            throw new BusinessRuleException("Hướng xử lý không phù hợp với loại ngoại lệ.");

        var periods = lockPeriods(ctx, username, accept);
        long period = periods.get(ctx.workDate());
        if (accept) requireAcceptanceSources(ctx);
        String reason = request.reason().strip();
        var overtime = action == ReviewAction.MATCHED_TO_OVERTIME ? overtimeCoverage(ctx,true) : null;
        var now = jdbc.queryForObject("select clock_timestamp()", Timestamp.class);
        audit(ctx, period, action, reason, now, overtime);
        int updated = jdbc.update("""
                update attendance_issues set state='RESOLVED', resolution=?, resolution_reason=?,
                    resolved_by_id=?, resolved_at=?, overtime_match_id=?
                where id=? and employee_id=? and state='OPEN' and blocking
                """, action.name(), reason, ctx.actorId(), now, overtime == null ? null : overtime.matchId(), issue, employee);
        if (updated != 1) throw new ConflictException("Ngoại lệ đã thay đổi.");
        if (correction) {
            periods.forEach((date, id) -> recalculate(ctx, date, id, reason, username));
        }
        return new ReviewReceipt(issue, period, ctx.code(), action, ctx.actorId(), now.toInstant());
    }

    private void recalculate(Context ctx, LocalDate date, long period, String reason, String username) {
        var run = calculations.calculateForCorrection(ctx.employeeId(),
                new CalculateRequest(date, reason), username, period);
        boolean originalDay = date.equals(ctx.workDate());
        if (!run.current() || run.id() == null
                || (originalDay && (run.id() == ctx.runId() || !run.sourceType().equals(ctx.sourceType().name())))
                || run.matches().stream().noneMatch(m -> ctx.logId().equals(m.logId()) && "EXCLUDED".equals(m.status())))
            throw new ConflictException("Chưa thể xác nhận kết quả tính lại sau điều chỉnh.");
    }

    private Map<LocalDate, Long> lockPeriods(Context ctx, String username, boolean accept) {
        var days = ctx.affectedDays();
        var ids = new TreeMap<LocalDate, Long>();
        for (var date : days) {
            long schedule = date.equals(ctx.workDate()) ? issueSchedule(ctx) : correctionSchedule(ctx,date,username);
            ids.put(date, schedule);
        }
        schedules.lockAll(ids.values());
        days.forEach(dates::lock);
        var periods = new TreeMap<LocalDate, Long>();
        for (var date : days) {
            if (!date.equals(ctx.workDate())
                    && !ids.get(date).equals(calculations.correctionSchedule(ctx.employeeId(), date, username)))
                throw new ConflictException("Lịch liên quan đã thay đổi.");
            var period = period(ctx,date,ids.get(date),true);
            requirePeriod(ctx,date,period,accept,true);
            periods.put(date,period.id());
        }
        return periods;
    }

    private long issueSchedule(Context ctx) {
        var value = jdbc.queryForObject("select schedule_id from reviewable_attendance_issues where issue_id=?",
                Long.class,ctx.issueId());
        if (value == null) throw new ConflictException("Thiếu lịch của ngày công liên quan.");
        return value;
    }

    private long correctionSchedule(Context ctx, LocalDate date, String username) {
        var value = calculations.correctionSchedule(ctx.employeeId(),date,username);
        if (value == null) throw new ConflictException("Thiếu lịch của ngày công liên quan.");
        return value;
    }

    private record Period(long id, String state) {}

    private Period period(Context ctx, LocalDate date, long schedule, boolean lock) {
        var periods = jdbc.query("""
                select p.id,p.state from attendance_cycle_schedules cs
                join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> cast(? as date)
                where cs.schedule_id=? and cs.effective_period @> cast(? as date)
                    and exists (select from reviewable_attendance_issues v join attendance_issues i on i.id=v.issue_id
                        where v.issue_id=? and (v.work_date<>cast(? as date)
                            or (v.schedule_id=cs.schedule_id and (i.period_id is null or i.period_id=p.id))))
                """ + (lock ? " for update of p for share of cs" : ""),
                (rs,n) -> new Period(rs.getLong(1),rs.getString(2)),date,schedule,date,ctx.issueId(),date);
        if (periods.size() != 1) throw new ConflictException("Không xác định được kỳ công liên quan.");
        return periods.getFirst();
    }

    private void requirePeriod(Context ctx, LocalDate date, Period period, boolean accept, boolean lock) {
        if (!"REVIEWING".equals(period.state()) && (accept || !List.of("OPEN","REOPENED").contains(period.state())))
            throw new ConflictException(accept ? "Cần kỳ công đang rà soát (REVIEWING) để chấp nhận thiếu lượt."
                    : "Kỳ công hiện không cho phép xử lý ngoại lệ.");
        if (lock) jdbc.queryForList("select id from payroll_periods where period_span @> cast(? as date) order by id for share",
                Long.class, date);
        if (corrections.locked(date, period.id(), ctx.employeeId()))
            throw new ConflictException("Kỳ công hoặc dữ liệu lương đã khóa.");
    }

    private record OvertimeCoverage(long matchId, String calculations, String details) {}

    private OvertimeCoverage overtimeCoverage(Context ctx, boolean lock) {
        if (ctx.sourceType() != SourceType.BASE)
            throw new ConflictException("OT chỉ hỗ trợ lần tính BASE khớp lịch đã duyệt.");
        // Employee and period locks are held. Re-read coverage after waiting for the OT sources.
        if (lock) jdbc.queryForList("""
                select d.id from overtime_calculations c
                join overtime_request_details d on d.id=c.detail_id
                join workflow_requests w on w.id=d.request_id
                join attendance_log_matches m on m.id in (c.in_match_id,c.out_match_id)
                where c.attendance_run_id=? and c.employee_id=? and m.log_id=?
                order by w.id,d.id for share of w,d
                """, Long.class, ctx.runId(), ctx.employeeId(), ctx.logId());
        var rows = jdbc.query("""
                select match_id,calculation_ids,detail_ids from attendance_overtime_coverage where issue_id=?
                """, (rs, n) -> new OvertimeCoverage(rs.getLong(1), rs.getString(2), rs.getString(3)), ctx.issueId());
        if (rows.size() != 1)
            throw new ConflictException("Cần bằng chứng OT đã duyệt bao phủ trọn khoảng vào/ra của lần tính hiện hành.");
        return rows.getFirst();
    }

    private void audit(Context ctx, long period, ReviewAction action, String reason, Timestamp now,
                       OvertimeCoverage overtime) {
        var facts = new HashMap<String, String>();
        facts.put("employeeId", Long.toString(ctx.employeeId()));
        facts.put("periodId", Long.toString(period));
        facts.put("workDate", ctx.workDate().toString());
        facts.put("sourceType", ctx.sourceType().name());
        facts.put("runId", Long.toString(ctx.runId()));
        facts.put("code", ctx.code().name());
        if (action == ReviewAction.ATTENDANCE_CORRECTION) facts.put("affectedDays", ctx.affectedDays().toString());
        if (ctx.resultId() != null) facts.put("resultId", ctx.resultId().toString());
        if (ctx.logId() != null) facts.put("logId", ctx.logId().toString());
        facts.put("grant", ctx.grant().toString());
        if (ctx.protectedGrant() != null) facts.put("protectedGrant", ctx.protectedGrant().toString());
        if (overtime != null) {
            facts.put("overtimeMatchId", Long.toString(overtime.matchId()));
            facts.put("overtimeCalculationIds", overtime.calculations());
            facts.put("overtimeDetailIds", overtime.details());
        }
        facts.put("state", "RESOLVED");
        facts.put("resolution", action.name());
        var actor = em.getReference(UserAccount.class, ctx.actorId());
        var audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction(action.name());
        audit.setEntityType("AttendanceIssue");
        audit.setEntityId(ctx.issueId());
        audit.setReason(reason);
        audit.setBeforeData(new AuditData(1, Map.of("state", "OPEN")));
        audit.setAfterData(new AuditData(1, facts));
        audit.setOccurredAt(now.toInstant().atOffset(ZoneOffset.UTC).toLocalDateTime());
        em.persist(audit);
        em.flush();
    }
}
